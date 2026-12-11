package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment;

import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftRepresentationResidency;
import com.amadeu.mundozantixray.infrastructure.minecraft.adapter.MinecraftAdjacencySectionPreparer;
import com.amadeu.mundozantixray.infrastructure.minecraft.adapter.MinecraftSectionRepresentationWriter;
import com.amadeu.mundozantixray.infrastructure.minecraft.adapter.MinecraftDesiredBlockStateMapper;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.binding.MinecraftResidencySubjectBinder.BoundCandidate;
import com.amadeu.mundozantixray.domain.model.ReplacementResult;
import com.amadeu.mundozantixray.domain.model.ReplacementRepresentation;
import net.minecraft.core.BlockPos;
import java.util.ArrayList;
import java.util.List;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftServerLevelRepresentationRuntime;
import io.netty.channel.ChannelFutureListener;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;

import java.util.Objects;

/** One synchronous, non-reentrant vanilla construction/send operation. No activation,
 * ownership acquisition, policy duplication or correction scheduling. The thread-local
 * is only an operation scope, never retained representation ownership. */
public final class MinecraftChunkOutputCoordinator {
    private static final ThreadLocal<Scope> CURRENT = new ThreadLocal<>();
    private final MinecraftSectionRepresentationComposer composer;
    private final MinecraftAdjacencySectionPreparer preparer;
    private final MinecraftSectionRepresentationWriter writer;

    public MinecraftChunkOutputCoordinator() { this(new MinecraftSectionRepresentationComposer()); }

    MinecraftChunkOutputCoordinator(MinecraftSectionRepresentationComposer composer) {
        this(composer, new MinecraftSectionRepresentationWriter(new MinecraftDesiredBlockStateMapper()));
    }

    private MinecraftChunkOutputCoordinator(MinecraftSectionRepresentationComposer composer,
                                            MinecraftSectionRepresentationWriter writer) {
        this(composer, new MinecraftAdjacencySectionPreparer(writer), writer);
    }

    MinecraftChunkOutputCoordinator(MinecraftSectionRepresentationComposer composer,
                                   MinecraftAdjacencySectionPreparer preparer, MinecraftSectionRepresentationWriter writer) {
        this.composer = Objects.requireNonNull(composer);
        this.preparer = Objects.requireNonNull(preparer);
        this.writer = Objects.requireNonNull(writer);
    }

    public static boolean isV2(ServerLevel level) {
        boolean selected = level.getServer() instanceof MinecraftRepresentationRuntimeAccess access
                && access.mundozAntiXray$isV2RepresentationAuthority();
        if (!selected && CURRENT.get() != null) throw rejected("Authority changed inside V2 chunk output");
        return selected;
    }

    public void sendChunk(ServerGamePacketListenerImpl connection, ServerLevel level, LevelChunk chunk, Runnable original) {
        sendChunk(connection, level, chunk, original, null, null);
    }

    /** Terminal correction uses the same vanilla constructor and intercepted section loop.
     * Completion is write notification only; the caller owns the exact correction claim. */
    void sendCorrection(ServerGamePacketListenerImpl connection, ServerLevel level, LevelChunk chunk,
                        MinecraftRepresentationResidency expected, MinecraftRepresentationResidency.CorrectionAttempt attempt,
                        ChannelFutureListener completion) {
        if (!isV2(level) || expected.state() != MinecraftRepresentationResidency.State.VISIBLE_ONLY) {
            throw rejected("Correction requires V2 terminal authority");
        }
        var runtime = ((MinecraftRepresentationRuntimeAccess) level.getServer())
                .mundozAntiXray$representationRuntimeAttachment().snapshot().operationalRoot().orElseThrow()
                .findLevel(level).orElseThrow();
        if (runtime.findResidency(connection.player, chunk.getPos()).orElse(null) != expected) {
            throw rejected("Correction residency changed");
        }
        sendChunk(connection, level, chunk, () -> {
            var packet = createCorrectionPacket(level, chunk);
            handoff(connection, level, chunk, packet, () -> { throw rejected("Correction cannot use V1 output"); });
        }, Objects.requireNonNull(completion), Objects.requireNonNull(attempt));
    }

    ClientboundLevelChunkWithLightPacket createCorrectionPacket(ServerLevel level, LevelChunk chunk) {
        return new ClientboundLevelChunkWithLightPacket(chunk, level.getLightEngine(), null, null);
    }

    private void sendChunk(ServerGamePacketListenerImpl connection, ServerLevel level, LevelChunk chunk,
                           Runnable original, ChannelFutureListener completion, MinecraftRepresentationResidency.CorrectionAttempt attempt) {
        if (!isV2(level)) {
            original.run();
            return;
        }
        if (CURRENT.get() != null) throw rejected("Nested V2 chunk output");
        if (!level.getServer().isSameThread()) throw rejected("Chunk output requires the server thread");
        var access = (MinecraftRepresentationRuntimeAccess) level.getServer();
        var root = access.mundozAntiXray$representationRuntimeAttachment().snapshot().operationalRoot()
                .orElseThrow(() -> rejected("Chunk output ownership unavailable"));
        var runtime = root.findLevel(level).orElseThrow(() -> rejected("Chunk output level absent"));
        var readiness = new MinecraftCorrectionReadiness(runtime);
        readiness.healthy();
        var player = Objects.requireNonNull(connection.player);
        var residency = runtime.findResidency(player, chunk.getPos())
                .orElseThrow(() -> rejected("Chunk output requires an existing residency"));
        var failure = new FailedChunk(level.getServer(), runtime, player, residency);
        try {
            var scope = new Scope(this, connection, level, chunk, residency, readiness, failure, completion, attempt);
            scope.ready();
            scope.capture();
            CURRENT.set(scope);
            try {
                original.run();
                if (!scope.handedOff) throw rejected("Chunk construction returned without handoff");
            } finally {
                CURRENT.remove();
            }
        } catch (RuntimeException | Error problem) {
            try { failure.retain(); }
            catch (RuntimeException | Error containment) { if (containment != problem) problem.addSuppressed(containment); }
            throw problem;
        }
    }

    /** Called exclusively by the existing section redirect, instead of the V1 writer. */
    public static void writeSection(LevelChunk chunk, LevelChunkSection section, FriendlyByteBuf destination) {
        var scope = requireScope();
        scope.ready();
        if (scope.chunk != chunk || scope.handedOff || scope.next >= scope.sections.length
                || scope.sections[scope.next] != section) throw rejected("Unexpected chunk section/order");
        if (scope.destination == null) {
            if (destination.writerIndex() != 0 || destination.capacity() != scope.totalSize) {
                throw rejected("Unexpected chunk buffer layout");
            }
            scope.destination = destination;
        }
        if (scope.destination != destination || destination.writerIndex() != scope.written) {
            throw rejected("Chunk output destination changed");
        }
        scope.evidence[scope.next].validate(scope);
        if (scope.mode == MinecraftSectionRepresentationComposer.Mode.EVALUATED) {
            // Normal initial sends/resends depend only on current authoritative adjacency.
            var prepared = scope.coordinator.preparer.prepare(scope.level, chunk, scope.next);
            scope.ready();
            scope.evidence[scope.next].validate(scope);
            scope.coordinator.writer.appendSerialized(prepared, destination);
        } else {
            // Transitional existing terminal/pending-correction containment only.
            if (scope.coordinator.composer.composeAndAppend(scope.level, scope.player, scope.residency,
                    chunk, scope.next, scope.mode, destination).isEmpty()) throw rejected("Chunk section composition unavailable");
            scope.evidence[scope.next].rememberDisclosure(scope);
        }
        scope.written += scope.sizes[scope.next++];
        if (destination.writerIndex() != scope.written) throw rejected("Chunk section size changed");
    }

    /** Vanilla's one-argument send has no completion listener. V2 adds failure-only
     * notification through the same listener overload, retaining vanilla flush logic. */
    public static void handoff(ServerGamePacketListenerImpl connection, ServerLevel level, LevelChunk chunk,
                               Packet<?> packet, Runnable original) {
        if (!isV2(level)) {
            original.run();
            return;
        }
        var scope = requireScope();
        scope.ready();
        if (scope.connection != connection || scope.level != level || scope.chunk != chunk || scope.handedOff
                || scope.next != scope.sections.length || scope.destination == null || scope.written != scope.totalSize
                || !(packet instanceof ClientboundLevelChunkWithLightPacket selected)
                || selected.getX() != chunk.getPos().x() || selected.getZ() != chunk.getPos().z()) {
            throw rejected("Incomplete or foreign chunk handoff");
        }
        // Prove this packet owns the exact buffer populated by the section loop.
        var data = selected.getChunkData().getReadBuffer();
        try {
            if (!data.hasArray() || !scope.destination.hasArray() || data.array() != scope.destination.array()
                    || data.arrayOffset() != scope.destination.arrayOffset() || data.readableBytes() != scope.totalSize) {
                throw rejected("Packet does not own composed section bytes");
            }
        } finally { data.release(); }
        scope.ready();
        for (var evidence : scope.evidence) evidence.validate(scope);
        scope.ready();
        scope.handedOff = true; // Also rejects a second handoff if the first throws.
        FailedChunk failure = scope.failure;
        ChannelFutureListener correctionCompletion = scope.completion;
        ChannelFutureListener completion = future -> {
            try { if (!future.isSuccess()) failure.writeFailed(); }
            finally { if (correctionCompletion != null) correctionCompletion.operationComplete(future); }
        };
        connection.send(packet, completion);
    }

    private static Scope requireScope() {
        var scope = CURRENT.get();
        if (scope == null) throw rejected("V2 chunk output has no recipient scope");
        return scope;
    }

    private static IllegalStateException rejected(String reason) { return new IllegalStateException(reason); }

    private static final class Scope {
        final MinecraftChunkOutputCoordinator coordinator;
        final ServerGamePacketListenerImpl connection;
        final ServerPlayer player;
        final ServerLevel level;
        final LevelChunk chunk;
        final MinecraftRepresentationResidency residency;
        final MinecraftCorrectionReadiness readiness;
        final FailedChunk failure;
        final ChannelFutureListener completion;
        final MinecraftRepresentationResidency.CorrectionAttempt attempt;
        final MinecraftRepresentationResidency.ProtectedState components;
        final MinecraftSectionRepresentationComposer.Mode mode;
        final LevelChunkSection[] sections;
        final int[] sizes;
        final int totalSize;
        final SectionEvidence[] evidence;
        FriendlyByteBuf destination;
        int next, written;
        boolean handedOff;

        Scope(MinecraftChunkOutputCoordinator coordinator, ServerGamePacketListenerImpl connection, ServerLevel level,
              LevelChunk chunk, MinecraftRepresentationResidency residency, MinecraftCorrectionReadiness readiness,
              FailedChunk failure, ChannelFutureListener completion, MinecraftRepresentationResidency.CorrectionAttempt attempt) {
            this.coordinator = coordinator;
            this.connection = connection;
            this.player = connection.player;
            this.level = level;
            this.chunk = chunk;
            this.residency = residency;
            this.readiness = readiness;
            this.failure = failure;
            this.completion = completion;
            this.attempt = attempt;
            components = residency.protectedState().orElse(null);
            mode = residency.state() == MinecraftRepresentationResidency.State.VISIBLE_ONLY
                    || residency.correctionSummary().scope() != MinecraftRepresentationResidency.CorrectionObligation.Scope.NONE
                    ? MinecraftSectionRepresentationComposer.Mode.AUTHORITATIVE
                    : MinecraftSectionRepresentationComposer.Mode.EVALUATED;
            sections = chunk.getSections().clone();
            sizes = new int[sections.length];
            int total = 0;
            for (int i = 0; i < sections.length; i++) {
                sizes[i] = sections[i].getSerializedSize();
                total = Math.addExact(total, sizes[i]);
            }
            totalSize = total;
            evidence = new SectionEvidence[sections.length];
        }

        void capture() {
            int minX = chunk.getPos().getMinBlockX(), minZ = chunk.getPos().getMinBlockZ();
            for (int i = 0; i < sections.length; i++) {
                var bindings = new ArrayList<BoundCandidate>();
                if (components != null) {
                    int sectionY = chunk.getSectionYFromSectionIndex(i);
                    for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                        var position = new BlockPos(minX + x, (sectionY << 4) + y, minZ + z);
                        var binding = components.subjectBinder().existingBinding(position).orElse(null);
                        if (binding != null && components.subjectBinder().isCurrentBinding(binding)) bindings.add(binding);
                    }
                }
                evidence[i] = new SectionEvidence(sections[i], sections[i].copy(), List.copyOf(bindings));
            }
            ready();
        }

        void ready() {
            if (attempt != null && !readiness.currentAttempt(player, residency, attempt)) {
                throw rejected("Correction claim changed during construction");
            }
            if (connection.player != player || !isV2(level) || readiness.check(player, residency) != MinecraftCorrectionReadiness.Result.READY) {
                throw rejected("Chunk output ownership/availability changed");
            }
            readiness.requireListener(player, connection);
            if ((components == null) != (residency.state() == MinecraftRepresentationResidency.State.VISIBLE_ONLY)
                    || (mode == MinecraftSectionRepresentationComposer.Mode.EVALUATED
                    && residency.correctionSummary().scope() != MinecraftRepresentationResidency.CorrectionObligation.Scope.NONE)) {
                throw rejected("Chunk output capability or correction admission changed");
            }
            if (components != null) readiness.requireComponents(residency, components);
            readiness.requireCandidateAssociation(chunk, residency);
            if (level.getChunkSource().getChunkNow(chunk.getPos().x(), chunk.getPos().z()) != chunk
                    || chunk.getSectionsCount() != sections.length || chunk.getSections().length != sections.length) {
                throw rejected("Chunk output candidate/layout changed");
            }
            for (int i = 0; i < sections.length; i++) {
                if (chunk.getSection(i) != sections[i] || chunk.getSections()[i] != sections[i]
                        || sections[i].getSerializedSize() != sizes[i]) throw rejected("Chunk section layout changed");
            }
        }
    }

    /** Operation-local freshness only, never durable authorization. No serialization
     * or observation policy is rerun at handoff. The lifecycle probe asks whether
     * replacement remains admissible; its STONE value is never selected for output. */
    private static final class SectionEvidence {
        private static final ReplacementResult PROBE = ReplacementResult.replaceWith(ReplacementRepresentation.STONE);
        final LevelChunkSection live, captured;
        final List<BoundCandidate> bindings;
        List<ReplacementResult> disclosureAfterAppend;

        SectionEvidence(LevelChunkSection live, LevelChunkSection captured, List<BoundCandidate> bindings) {
            this.live = live;
            this.captured = captured;
            this.bindings = bindings;
        }

        void rememberDisclosure(Scope scope) {
            disclosureAfterAppend = bindings.stream()
                    .map(b -> scope.components.disclosureLifecycle().approve(b.subject(), PROBE)).toList();
        }

        void validate(Scope scope) {
            for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                if (live.getBlockState(x, y, z) != captured.getBlockState(x, y, z)) {
                    throw rejected("Chunk state changed during construction");
                }
            }
            for (int y = 0; y < 4; y++) for (int z = 0; z < 4; z++) for (int x = 0; x < 4; x++) {
                if (live.getNoiseBiome(x, y, z) != captured.getNoiseBiome(x, y, z)) {
                    throw rejected("Chunk biome changed during construction");
                }
            }
            for (int i = 0; i < bindings.size(); i++) {
                var binding = bindings.get(i);
                if (!scope.components.subjectBinder().isCurrentBinding(binding)) {
                    throw rejected("Chunk occurrence/binding changed during construction");
                }
                if (disclosureAfterAppend != null && !disclosureAfterAppend.get(i).equals(
                        scope.components.disclosureLifecycle().approve(binding.subject(), PROBE))) {
                    throw rejected("Chunk disclosure changed after section append");
                }
            }
        }
    }

    /** Failure metadata only. No packet, section, state, subject or commitment token. */
    private record FailedChunk(MinecraftServer server, MinecraftServerLevelRepresentationRuntime runtime,
                               ServerPlayer player, MinecraftRepresentationResidency residency) {
        void writeFailed() {
            if (server.isSameThread()) retain();
            else server.executeIfPossible(this::retain);
        }

        void retain() {
            if (!server.isSameThread()) throw rejected("Failure accounting requires server thread");
            if (runtime.state() != MinecraftServerLevelRepresentationRuntime.State.ACTIVE
                    || residency.state() == MinecraftRepresentationResidency.State.CLOSED
                    || runtime.findResidency(player, residency.chunkPosition()).orElse(null) != residency) return;
            var readiness = new MinecraftCorrectionReadiness(runtime);
            if (readiness.current(player, residency)) runtime.requireWholeChunkCorrection(player, residency);
        }
    }
}
