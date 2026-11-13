package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment;

import com.amadeu.mundozantixray.application.protection.ProtectionEvaluationService;
import com.amadeu.mundozantixray.domain.protection.DefaultBlockProtectionRule;
import com.amadeu.mundozantixray.domain.protection.DefaultProtectionPolicy;
import com.amadeu.mundozantixray.infrastructure.minecraft.adapter.MinecraftBlockUpdatePacketAdapter;
import com.amadeu.mundozantixray.infrastructure.minecraft.adapter.MinecraftProtectedSectionCandidateInventory;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftAuthoritativeBlockUpdateCaptureCoordinator.AuthoritativeBlockUpdateCapture;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftAuthoritativeExposureAccountant.Accounted;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.binding.MinecraftResidencySubjectBinder.BindingSuccess;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.binding.MinecraftResidencySubjectBinder.BoundCandidate;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftRepresentationResidency;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftRepresentationResidency.ProtectedState;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftServerLevelRepresentationRuntime;
import io.netty.channel.ChannelFutureListener;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.network.protocol.Packet;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerCommonPacketListenerImpl;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/** Authoritative ordinary deltas only. No observation/replacement policy.
 * All preparation/accounting is one uninterrupted non-reentrant server-thread operation.
 * Incoming packets supply coordinates, never state/occurrence provenance. No evidence
 * survives into a network callback. Failure aborts vanilla's send invocation, never
 * silently forwards the old packet. Successful ordinary output does not clear debt. */
public final class MinecraftOrdinaryBlockUpdateCoordinator {
    private final MinecraftBlockUpdatePacketAdapter packets;
    private final MinecraftProtectedSectionCandidateInventory inventory;
    private final MinecraftAuthoritativeBlockUpdateCaptureCoordinator captures;
    private final MinecraftAuthoritativeExposureAccountant accountant;

    public MinecraftOrdinaryBlockUpdateCoordinator() {
        this(new MinecraftBlockUpdatePacketAdapter(), new MinecraftProtectedSectionCandidateInventory(
                        new ProtectionEvaluationService(new DefaultProtectionPolicy(new DefaultBlockProtectionRule()))),
                new MinecraftAuthoritativeBlockUpdateCaptureCoordinator(), new MinecraftAuthoritativeExposureAccountant());
    }

    MinecraftOrdinaryBlockUpdateCoordinator(MinecraftBlockUpdatePacketAdapter packets,
            MinecraftProtectedSectionCandidateInventory inventory,
            MinecraftAuthoritativeBlockUpdateCaptureCoordinator captures, MinecraftAuthoritativeExposureAccountant accountant) {
        this.packets = Objects.requireNonNull(packets);
        this.inventory = Objects.requireNonNull(inventory);
        this.captures = Objects.requireNonNull(captures);
        this.accountant = Objects.requireNonNull(accountant);
    }

    @FunctionalInterface
    public interface Handoff {
        void send(Packet<?> packet, ChannelFutureListener completion, boolean flush);
    }

    public void send(MinecraftServer server, ServerCommonPacketListenerImpl recipient, Packet<?> incoming,
                     ChannelFutureListener completion, boolean flush, Handoff original) {
        // The default is false even when foundation ownership is ACTIVE. Do not read
        // packets, attachment, player, world, or connection admission on this fast path.
        if (!(server instanceof MinecraftRepresentationRuntimeAccess access)
                || !access.mundozAntiXray$isV2RepresentationAuthority()) {
            original.send(incoming, completion, flush);
            return;
        }
        var plan = packets.inspect(incoming);
        var positions = plan.positions();
        if (positions.isEmpty()) {
            original.send(incoming, completion, flush);
            return;
        }
        if (!server.isSameThread()) throw rejected("Ordinary update accounting requires the server thread");
        if (!(recipient instanceof ServerGamePacketListenerImpl listener)) throw rejected("Update has no gameplay recipient");
        ServerPlayer player = Objects.requireNonNull(listener.player, "recipient.player");
        ServerLevel level = player.level();
        if (level.getServer() != server || player.connection != listener) throw rejected("Foreign update recipient");
        var attachment = Objects.requireNonNull(access.mundozAntiXray$representationRuntimeAttachment());
        var root = attachment.snapshot().operationalRoot().orElseThrow(() -> rejected("Update ownership is unavailable"));
        if (root.server() != server) throw rejected("Foreign update root");
        var runtime = root.findLevel(level).orElseThrow(() -> rejected("Update level is absent"));
        var readiness = new MinecraftCorrectionReadiness(runtime);
        readiness.healthy();
        var owners = new HashMap<ChunkPos, Owner>();
        var memberships = new LinkedHashMap<BlockPos, MinecraftRepresentationResidency>();
        try {
            for (var position : positions) {
                if (level.isOutsideBuildHeight(position.getY())) throw rejected("Update position is outside build height");
                ChunkPos chunkPosition = ChunkPos.containing(position);
                Owner owner = owners.get(chunkPosition);
                if (owner == null) {
                    var residency = runtime.findResidency(player, chunkPosition)
                            .orElseThrow(() -> rejected("Update has no existing residency"));
                    if (!readiness.current(player, residency)) throw rejected("Update residency ended");
                    readiness.requireListener(player, listener);
                    owner = new Owner(runtime, readiness, player, listener, residency, readiness.components(residency));
                    owners.put(chunkPosition, owner);
                }
                memberships.put(position, owner.residency());
            }
            var prepared = new ArrayList<Position>();
            var acquired = new HashSet<SectionPos>();
            Map<BlockPos, BlockState> states = new LinkedHashMap<>();
            Map<BlockPos, LevelChunkSection> sections = new HashMap<>();
            for (var position : positions) {
                Owner owner = owners.get(ChunkPos.containing(position));
                owner.ready();
                var chunkPos = owner.residency().chunkPosition();
                LevelChunk chunk = level.getChunkSource().getChunkNow(chunkPos.x(), chunkPos.z());
                if (chunk == null) throw rejected("Update chunk is unavailable");
                readiness.requireCandidateAssociation(chunk, owner.residency());
                LevelChunkSection section = associatedSection(level, chunk, position);
                AuthoritativeBlockUpdateCapture capture = null;
                BoundCandidate binding = null;
                BlockState state;
                if (owner.components() != null) {
                    readiness.requireContinuity(owner.residency(), owner.components());
                    var result = captures.capture(level, chunk, position);
                    var binder = owner.components().subjectBinder();
                    if (result instanceof AuthoritativeBlockUpdateCapture current) {
                        capture = current;
                        binding = current.occurrenceToken().isEmpty() ? null : binder.existingBinding(position).orElse(null);
                    }
                    boolean miss = result == MinecraftAuthoritativeBlockUpdateCaptureCoordinator.Unavailable.UNWATCHED_PROTECTED
                            || (capture != null && capture.occurrenceToken().isPresent()
                                && (binding == null || !binder.isCurrentBinding(binding)));
                    if (miss) {
                        if (!acquired.add(SectionPos.of(position))) throw rejected("Binding changed after section acquisition");
                        owner.ready();
                        var candidates = inventory.inventory(section); // Complete inventory, only on a genuine miss.
                        if (!(binder.bindCompleteInventory(position.getY() >> 4, candidates) instanceof BindingSuccess)) {
                            owner.ready();
                            readiness.requireContinuity(owner.residency(), owner.components());
                            throw rejected("Complete section binding acquisition failed");
                        }
                        owner.ready();
                        result = captures.capture(level, chunk, position);
                        capture = result instanceof AuthoritativeBlockUpdateCapture current ? current : null;
                        binding = capture == null || capture.occurrenceToken().isEmpty() ? null
                                : binder.existingBinding(position).orElse(null);
                    }
                    if (capture == null || (capture.occurrenceToken().isPresent()
                            && (binding == null || !binder.isCurrentBinding(binding)))) throw rejected("No current update evidence");
                    state = capture.state();
                } else {
                    state = Objects.requireNonNull(chunk.getBlockState(position));
                }
                states.put(position, state);
                sections.put(position, section);
                prepared.add(new Position(owner, chunk, section, position, state, capture, binding));
            }
            Packet<?> output = packets.prepare(plan, states, sections);
            // Validate the whole batch before the first irreversible commitment.
            for (var position : prepared) validate(position);
            for (var position : prepared) {
                if (position.capture() == null) continue; // Existing terminal VISIBLE_ONLY, ADR 0011.
                var result = accountant.accountAuthoritativeExposure(position.capture(), player,
                        position.owner().residency(), Optional.ofNullable(position.binding()));
                if (result != Accounted.PROTECTED_VISIBILITY_COMMITTED && result != Accounted.UNPROTECTED_NO_COMMITMENT) {
                    throw rejected("Update exposure accounting rejected");
                }
            }
            for (var owner : owners.values()) owner.ready();
            // All bytes/states selected already; no policy, fresh reconstruction or recursive send.
            var failures = new FailedUpdate(server, runtime, player, Map.copyOf(memberships));
            ChannelFutureListener accountedCompletion = future -> {
                try {
                    if (!future.isSuccess()) failures.writeFailed();
                } finally {
                    if (completion != null) completion.operationComplete(future);
                }
            };
            original.send(output, accountedCompletion, flush);
        } catch (RuntimeException | Error failure) {
            try {
                new FailedUpdate(server, runtime, player, Map.copyOf(memberships)).retain();
            } catch (RuntimeException | Error accountingFailure) {
                if (accountingFailure != failure) failure.addSuppressed(accountingFailure);
            }
            throw failure;
        }
    }

    /** Failure correlation only: no packet, capture, concrete state, binding or subject.
     * Successful writes never clear or relatch correction attempts. */
    private record FailedUpdate(MinecraftServer server, MinecraftServerLevelRepresentationRuntime runtime,
                                ServerPlayer player, Map<BlockPos, MinecraftRepresentationResidency> memberships) {
        void writeFailed() {
            if (server.isSameThread()) retain();
            else server.executeIfPossible(this::retain);
        }

        void retain() {
            if (!server.isSameThread()) throw rejected("Write failure accounting requires the server thread");
            for (var entry : memberships.entrySet()) {
                var residency = entry.getValue();
                if (residency.state() == MinecraftRepresentationResidency.State.CLOSED
                        || runtime.findResidency(player, residency.chunkPosition()).orElse(null) != residency) continue;
                // Failed ownership is not repaired here. Existing failure containment owns it.
                if (runtime.state() != MinecraftServerLevelRepresentationRuntime.State.ACTIVE) continue;
                var readiness = new MinecraftCorrectionReadiness(runtime);
                if (!readiness.current(player, residency)) continue;
                runtime.requireCorrection(player, residency, entry.getKey());
            }
        }
    }

    private void validate(Position position) {
        var owner = position.owner();
        owner.ready();
        var level = owner.runtime().level();
        var chunk = position.chunk();
        if (level.getChunkSource().getChunkNow(chunk.getPos().x(), chunk.getPos().z()) != chunk
                || associatedSection(level, chunk, position.position()) != position.section()
                || chunk.getBlockState(position.position()) != position.state()) throw rejected("Prepared update is stale");
        if (position.capture() != null) {
            var current = captures.capture(level, chunk, position.position());
            if (!(current instanceof AuthoritativeBlockUpdateCapture fresh)
                    || fresh.state() != position.state()
                    || !fresh.occurrenceToken().equals(position.capture().occurrenceToken())) {
                throw rejected("Prepared update occurrence is stale");
            }
            if (position.binding() != null && !owner.components().subjectBinder().isCurrentBinding(position.binding())) {
                throw rejected("Prepared update binding is stale");
            }
        }
        owner.ready();
    }

    private static LevelChunkSection associatedSection(ServerLevel level, LevelChunk chunk, BlockPos position) {
        int y = position.getY(), sectionY = y >> 4, index = chunk.getSectionIndex(y);
        var sections = Objects.requireNonNull(chunk.getSections());
        if (!chunk.getPos().contains(position) || level.isOutsideBuildHeight(y) || chunk.isOutsideBuildHeight(y)
                || chunk.getMinY() != level.getMinY() || chunk.getHeight() != level.getHeight()
                || index < 0 || index >= sections.length || sections.length != chunk.getSectionsCount()
                || chunk.getSectionsCount() != level.getSectionsCount() || level.getSectionIndex(y) != index
                || level.getSectionYFromSectionIndex(index) != sectionY
                || level.getSectionIndexFromSectionY(sectionY) != index
                || chunk.getSectionYFromSectionIndex(index) != sectionY
                || chunk.getSectionIndexFromSectionY(sectionY) != index
                || sections[index] == null || chunk.getSection(index) != sections[index]) {
            throw rejected("Update section association is invalid");
        }
        return sections[index];
    }

    private static IllegalStateException rejected(String message) { return new IllegalStateException(message); }

    private record Owner(MinecraftServerLevelRepresentationRuntime runtime, MinecraftCorrectionReadiness readiness,
                         ServerPlayer player, ServerGamePacketListenerImpl listener,
                         MinecraftRepresentationResidency residency, ProtectedState components) {
        void ready() {
            if (readiness.check(player, residency) != MinecraftCorrectionReadiness.Result.READY) {
                throw rejected("Update recipient or authoritative data unavailable");
            }
            readiness.requireListener(player, listener);
            if (components != null) readiness.requireComponents(residency, components);
            else if (residency.state() != MinecraftRepresentationResidency.State.VISIBLE_ONLY) {
                throw rejected("Terminal update capability changed");
            }
        }
    }

    private record Position(Owner owner, LevelChunk chunk, LevelChunkSection section, BlockPos position,
                            BlockState state, AuthoritativeBlockUpdateCapture capture, BoundCandidate binding) { }
}
