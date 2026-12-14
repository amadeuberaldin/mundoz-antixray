package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.revelation;

import com.amadeu.mundozantixray.infrastructure.minecraft.adapter.MinecraftLocalRevelationEvaluator;
import com.amadeu.mundozantixray.infrastructure.minecraft.adapter.MinecraftLocalRevelationEvaluator.Evaluation;
import io.netty.channel.ChannelFutureListener;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.level.chunk.LevelChunk;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.RejectedExecutionException;

/**
 * Chunk-batched evaluation and positional delivery. Native getters,
 * packet construction and handoff must not reenter world mutation or pump tasks.
 * No evidence/packet is retained for a later send; transport callbacks own counts only.
 */
public final class MinecraftStatelessRevelationDelivery {
    public enum Status {
        PENDING, LOCAL_WRITE_SUCCEEDED, NO_RECIPIENTS, STALE_OWNERSHIP, INVALIDATED_RESULT, DELIVERY_FAILED
    }

    /** Diagnostic evaluation coverage, never reusable authorization or a delivery receipt. */
    public record TargetEvaluation(BlockPos position, Evaluation evaluation) { }

    /** Handoffs count normally returned send calls; even successful writes do not prove client receipt. */
    public record Outcome(Status status, int requestedTargets, List<TargetEvaluation> evaluations,
                          int recipients, int handoffs, int successfulWrites, int failedWrites, boolean deliveredPositives) { }

    private final int positionLimit;
    private final boolean pollCompletions;
    private final MinecraftLocalRevelationEvaluator evaluator;

    public MinecraftStatelessRevelationDelivery(int positionLimit) {
        this(positionLimit, new MinecraftLocalRevelationEvaluator());
    }

    MinecraftStatelessRevelationDelivery(int positionLimit, boolean pollCompletions) {
        this(positionLimit, new MinecraftLocalRevelationEvaluator(), pollCompletions);
    }

    MinecraftStatelessRevelationDelivery(int positionLimit, MinecraftLocalRevelationEvaluator evaluator) {
        this(positionLimit, evaluator, false);
    }

    private MinecraftStatelessRevelationDelivery(int positionLimit, MinecraftLocalRevelationEvaluator evaluator,
            boolean pollCompletions) {
        this.pollCompletions = pollCompletions;
        if (positionLimit <= 0) throw new IllegalArgumentException("Invalid delivery position limit");
        this.positionLimit = positionLimit;
        this.evaluator = Objects.requireNonNull(evaluator, "evaluator");
    }

    /**
     * Accept raw eligible candidates or older positive positions. Do not pre-evaluate
     * the same inputs immediately before this call: every distinct position is evaluated
     * here once, then known positives are sent in this uninterrupted server-thread call.
     * Mixed batches send positives but report INVALIDATED_RESULT, never whole-batch success.
     * No result automatically completes pending work; the caller owns that future policy.
     */
    public Attempt evaluateAndDeliver(ServerLevel level, LevelChunk owner, List<BlockPos> candidates) {
        Objects.requireNonNull(level, "level");
        var server = Objects.requireNonNull(level.getServer(), "server");
        requireThread(server);
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(candidates, "candidates");
        if (candidates.isEmpty() || candidates.size() > positionLimit) throw new IllegalArgumentException("Invalid batch size");
        if (owner.getLevel() != level || !owner.getPos().isValid()
                || level.getHeight() <= 0 || (level.getHeight() & 15) != 0 || (level.getMinY() & 15) != 0
                || owner.getMinY() != level.getMinY() || owner.getHeight() != level.getHeight()
                || owner.getSections().length != level.getHeight() / 16) {
            throw new IllegalArgumentException("Foreign or malformed chunk ownership");
        }
        var positions = new LinkedHashSet<BlockPos>();
        for (var candidate : candidates) {
            var position = Objects.requireNonNull(candidate, "candidate").immutable();
            if (!owner.getPos().contains(position) || level.isOutsideBuildHeight(position)) {
                throw new IllegalArgumentException("Candidate outside target chunk/build height");
            }
            positions.add(position);
        }
        if (!current(server, level, owner)) return finished(server, positions.size(), Status.STALE_OWNERSHIP);
        var recipients = new ArrayList<Recipient>();
        for (var player : level.getChunkSource().chunkMap.getPlayers(owner.getPos(), false)) {
            var listener = player.connection;
            if (connected(level, player, listener)) recipients.add(new Recipient(player, listener));
        }
        if (recipients.isEmpty()) return finished(server, positions.size(), Status.NO_RECIPIENTS);

        var evaluations = new ArrayList<TargetEvaluation>(positions.size());
        var packets = new ArrayList<ClientboundBlockUpdatePacket>();
        for (var position : positions) {
            if (!current(server, level, owner)) {
                return finished(server, level, owner, recipients, positions.size(), evaluations, Status.STALE_OWNERSHIP);
            }
            var state = Objects.requireNonNull(owner.getBlockState(position), "authoritative state");
            var evaluation = evaluator.evaluateTarget(level, position);
            evaluations.add(new TargetEvaluation(position, evaluation));
            if (evaluation != Evaluation.EXPOSED) continue;
            if (!current(server, level, owner)) {
                return finished(server, level, owner, recipients, positions.size(), evaluations, Status.STALE_OWNERSHIP);
            }
            if (owner.getBlockState(position) != state || state.hasBlockEntity()) {
                return finished(server, level, owner, recipients, positions.size(), evaluations, Status.INVALIDATED_RESULT);
            }
            packets.add(new ClientboundBlockUpdatePacket(position, state));
        }
        if (packets.isEmpty()) {
            return finished(server, level, owner, recipients, positions.size(), evaluations, Status.INVALIDATED_RESULT);
        }
        // Overflow rejects before output. Fanout remains proportional to native tracker count.
        int writes = Math.multiplyExact(packets.size(), recipients.size());
        var attempt = new Attempt(server, level, owner, recipients, positions.size(), evaluations, writes, pollCompletions);
        boolean returned = false;
        try {
            int index = 0;
            for (var packet : packets) {
                for (var recipient : recipients) {
                    if (!current(server, level, owner) || !tracked(level, owner, recipient)) {
                        attempt.finish(Status.STALE_OWNERSHIP);
                        returned = true;
                        return attempt;
                    }
                    if (owner.getBlockState(packet.getPos()) != packet.getBlockState()) {
                        attempt.finish(Status.INVALIDATED_RESULT);
                        returned = true;
                        return attempt;
                    }
                    try {
                        recipient.listener.send(packet, attempt.listener(index++));
                    } catch (RuntimeException failure) {
                        attempt.finish(Status.DELIVERY_FAILED);
                        returned = true;
                        return attempt;
                    }
                    attempt.handoffs++;
                }
            }
            attempt.seal();
            returned = true;
            return attempt;
        } finally {
            // Unexpected structural exceptions and fatal Errors propagate; late callbacks cannot report success.
            if (!returned) attempt.finish(Status.DELIVERY_FAILED);
        }
    }

    private static boolean current(MinecraftServer server, ServerLevel level, LevelChunk owner) {
        return level.getServer() == server && server.getLevel(level.dimension()) == level
                && level.getChunkSource().getChunkNow(owner.getPos().x(), owner.getPos().z()) == owner
                && owner.getFullStatus().isOrAfter(FullChunkStatus.FULL);
    }

    private static boolean connected(ServerLevel level, ServerPlayer player, ServerGamePacketListenerImpl listener) {
        return player.level() == level && listener != null && player.connection == listener && listener.player == player
                && !player.hasDisconnected() && !player.isRemoved() && listener.isAcceptingMessages();
    }

    private static boolean tracked(ServerLevel level, LevelChunk owner, Recipient recipient) {
        return connected(level, recipient.player, recipient.listener)
                && level.getChunkSource().chunkMap.isChunkTracked(recipient.player, owner.getPos().x(), owner.getPos().z());
    }

    private static void requireThread(MinecraftServer server) {
        if (!server.isSameThread()) throw new IllegalStateException("Revelation delivery requires the server thread");
    }

    private record Recipient(ServerPlayer player, ServerGamePacketListenerImpl listener) { }

    private static Attempt finished(MinecraftServer server, int targets, Status status) {
        return finished(server, null, null, List.of(), targets, List.of(), status);
    }

    private static Attempt finished(MinecraftServer server, ServerLevel level, LevelChunk owner,
                                    List<Recipient> recipients, int targets, List<TargetEvaluation> evaluations, Status status) {
        var result = new Attempt(server, level, owner, recipients, targets, evaluations, 0, false);
        result.finish(status);
        return result;
    }

    /**
     * One attempt, not a retry system. Callbacks record counts only. Status becomes terminal
     * on the server thread, after sealing all handoffs and checking ownership again.
     * No packet or BlockState is retained. Cancellation releases outstanding ownership.
     */
    public static final class Attempt {
        private final MinecraftServer server;
        private final boolean pollCompletions;
        private ServerLevel level;
        private LevelChunk owner;
        private List<Recipient> recipients;
        private final int targetCount, recipientCount;
        private final List<TargetEvaluation> evaluations;
        private boolean[] completed;
        private int remaining, handoffs, successfulWrites, failedWrites;
        private boolean sealed, scheduled, dispatchFailed;
        private Status status = Status.PENDING;

        private Attempt(MinecraftServer server, ServerLevel level, LevelChunk owner, List<Recipient> recipients,
                        int targets, List<TargetEvaluation> evaluations, int writes, boolean pollCompletions) {
            this.pollCompletions = pollCompletions;
            this.server = server;
            this.level = level;
            this.owner = owner;
            this.recipients = recipients;
            targetCount = targets;
            recipientCount = recipients.size();
            this.evaluations = List.copyOf(evaluations);
            completed = new boolean[writes];
            remaining = writes;
        }

        public Outcome outcome() {
            requireThread(server);
            if (pollCompletions) {
                boolean ready;
                synchronized (this) {
                    ready = status == Status.PENDING && sealed && (remaining == 0 || failedWrites != 0);
                }
                if (ready) apply();
            }
            synchronized (this) {
                // Rejected callback dispatch is surfaced on the owning thread, without retry infrastructure.
                if (dispatchFailed && status == Status.PENDING) finish(Status.DELIVERY_FAILED);
                return new Outcome(status, targetCount, evaluations, recipientCount, handoffs, successfulWrites, failedWrites,
                        (status == Status.LOCAL_WRITE_SUCCEEDED || status == Status.INVALIDATED_RESULT)
                                && sealed && remaining == 0 && failedWrites == 0 && successfulWrites > 0);
            }
        }

        public void cancel() { finish(Status.STALE_OWNERSHIP); }

        private ChannelFutureListener listener(int index) {
            return future -> {
                synchronized (this) {
                    if (status != Status.PENDING || completed[index]) return;
                    completed[index] = true;
                    remaining--;
                    if (future.isSuccess()) successfulWrites++; else failedWrites++;
                }
                publish();
            };
        }

        private void seal() {
            synchronized (this) { sealed = true; }
            publish();
        }

        private void publish() {
            // Operational callbacks only record transport counts. Ownership finalization
            // occurs in bounded tick polling (or the independently bounded deadline path).
            if (pollCompletions) return;
            synchronized (this) {
                if (status != Status.PENDING || !sealed || scheduled || (remaining != 0 && failedWrites == 0)) return;
                scheduled = true;
            }
            try { server.executeIfPossible(this::apply); }
            catch (RejectedExecutionException failure) {
                synchronized (this) { dispatchFailed = true; }
            }
        }

        private void apply() {
            requireThread(server);
            synchronized (this) { if (status != Status.PENDING) return; }
            if (!current(server, level, owner)) { finish(Status.STALE_OWNERSHIP); return; }
            for (var recipient : recipients) {
                if (!tracked(level, owner, recipient)) { finish(Status.STALE_OWNERSHIP); return; }
            }
            synchronized (this) {
                if (failedWrites != 0) finish(Status.DELIVERY_FAILED);
                else if (evaluations.stream().anyMatch(target -> target.evaluation != Evaluation.EXPOSED)) finish(Status.INVALIDATED_RESULT);
                else finish(Status.LOCAL_WRITE_SUCCEEDED);
            }
        }

        private void finish(Status terminal) {
            requireThread(server);
            synchronized (this) {
                if (status != Status.PENDING) return;
                status = terminal;
                completed = null;
                level = null;
                owner = null;
                recipients = List.of();
            }
        }
    }
}
