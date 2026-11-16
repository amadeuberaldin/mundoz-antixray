package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment;

import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftAuthoritativeBlockUpdateCaptureCoordinator.AuthoritativeBlockUpdateCapture;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftAuthoritativeExposureAccountant.Accounted;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.binding.MinecraftResidencySubjectBinder.BoundCandidate;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftServerLevelRepresentationRuntime;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;

import java.util.Objects;
import java.util.Optional;

import static com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftCorrectionService.*;
import static com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftRepresentationResidency.CorrectionObligation.Scope.POSITIONS;
import static com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftRepresentationResidency.State.*;

/**
 * Authoritative-only positional handoff, reused by dormant correction delivery.
 * No direct registration; the authority-gated tick driver services the composed handoff.
 * Each position is freshly prepared, accounted and sent in one uninterrupted server-thread
 * operation. Concrete vanilla getters and the explicit-state packet constructor are assumed
 * non-reentrant; endpoint checks do not establish safety for arbitrary mod callbacks.
 * Captures/bindings never survive a send invocation or escape into transport callbacks.
 * WHOLE_CHUNK, new binding acquisition and block-entity synchronization remain unsupported.
 */
public final class MinecraftAuthoritativePositionCorrectionDelivery implements CorrectionHandoff {
    private final MinecraftServerLevelRepresentationRuntime runtime;
    private final MinecraftCorrectionReadiness readiness;
    private final MinecraftAuthoritativeBlockUpdateCaptureCoordinator captures = new MinecraftAuthoritativeBlockUpdateCaptureCoordinator();
    private final MinecraftAuthoritativeExposureAccountant accountant = new MinecraftAuthoritativeExposureAccountant();

    public MinecraftAuthoritativePositionCorrectionDelivery(MinecraftServerLevelRepresentationRuntime runtime) {
        this.runtime = Objects.requireNonNull(runtime, "runtime");
        this.readiness = new MinecraftCorrectionReadiness(runtime);
    }

    @Override
    public StartResult begin(AttemptView work, Completion completion) {
        Objects.requireNonNull(work, "work");
        Objects.requireNonNull(completion, "completion");
        if (!current(work)) return StartResult.PREPARATION_REJECTED;
        var scope = work.attempt().scope();
        if (scope.scope() != POSITIONS || scope.positions().isEmpty()) return StartResult.PREPARATION_REJECTED;
        var server = runtime.level().getServer();
        var receipt = new MinecraftCorrectionWriteReceipt(scope.positions().size(), server::executeIfPossible,
                runtime::requireCorrectionServerThread, completion);
        boolean accepted = false;
        try {
            int index = 0;
            for (BlockPos position : scope.positions()) {
                if (readiness.check(work.player(), work.residency()) != MinecraftCorrectionReadiness.Result.READY
                        || !current(work)) return StartResult.NOT_READY;
                var chunkPosition = work.residency().chunkPosition();
                LevelChunk chunk = runtime.level().getChunkSource().getChunkNow(chunkPosition.x(), chunkPosition.z());
                if (chunk == null || !live(chunk, work)) return StartResult.NOT_READY;
                var listener = work.player().connection;
                var capability = work.residency().state();
                var components = capability == OPEN_PROTECTED ? readiness.components(work.residency()) : null;
                BlockState state;
                if (capability == OPEN_PROTECTED) {
                    readiness.requireContinuity(work.residency(), components);
                    if (!current(work) || work.residency().state() != capability) return StartResult.NOT_READY;
                    readiness.requireComponents(work.residency(), components);
                    var result = captures.capture(runtime.level(), chunk, position);
                    if (!(result instanceof AuthoritativeBlockUpdateCapture capture)) return StartResult.PREPARATION_REJECTED;
                    if (!current(work) || work.residency().state() != capability) return StartResult.NOT_READY;
                    readiness.requireComponents(work.residency(), components);
                    if (capture.state().hasBlockEntity()) return StartResult.PREPARATION_REJECTED;
                    var binding = capture.occurrenceToken().isEmpty() ? Optional.<BoundCandidate>empty()
                            : components.subjectBinder().existingBinding(position);
                    var accounted = accountant.accountAuthoritativeExposure(capture, work.player(), work.residency(), binding);
                    if (accounted != Accounted.PROTECTED_VISIBILITY_COMMITTED
                            && accounted != Accounted.UNPROTECTED_NO_COMMITMENT) return StartResult.PREPARATION_REJECTED;
                    state = capture.state();
                } else if (capability == VISIBLE_ONLY) {
                    state = terminalState(work, chunk, position);
                    if (state == null || state.hasBlockEntity()) return StartResult.PREPARATION_REJECTED;
                } else {
                    return StartResult.PREPARATION_REJECTED;
                }
                // No world reread to recreate capture. Commitment is never rolled back.
                var packet = new ClientboundBlockUpdatePacket(position.immutable(), state);
                if (!current(work) || work.residency().state() != capability || !live(chunk, work)) {
                    return StartResult.NOT_READY;
                }
                readiness.requireListener(work.player(), listener);
                if (readiness.check(work.player(), work.residency()) != MinecraftCorrectionReadiness.Result.READY
                        || !current(work)
                        || work.residency().state() != capability || !live(chunk, work)) return StartResult.NOT_READY;
                readiness.requireListener(work.player(), listener);
                if (capability == OPEN_PROTECTED) readiness.requireComponents(work.residency(), components);
                listener.send(packet, receipt.listener(index++));
            }
            receipt.seal();
            accepted = true;
            return StartResult.ACCEPTED;
        } finally {
            // Also cancels queued callbacks after a throwing handoff, including fatal Error.
            if (!accepted) receipt.cancel();
        }
    }

    private boolean current(AttemptView work) {
        return readiness.current(work.player(), work.residency())
                && runtime.isCurrentCorrectionAttempt(work.player(), work.residency(), work.attempt());
    }

    private boolean live(LevelChunk chunk, AttemptView work) {
        readiness.requireCandidateAssociation(chunk, work.residency());
        return chunk.getFullStatus().isOrAfter(FullChunkStatus.FULL)
                && runtime.level().getChunkSource().getChunkNow(chunk.getPos().x(), chunk.getPos().z()) == chunk
                && chunk.getFullStatus().isOrAfter(FullChunkStatus.FULL);
    }

    /** Terminal reads deliberately have no occurrence/binding/disclosure dependency. */
    private BlockState terminalState(AttemptView work, LevelChunk chunk, BlockPos position) {
        LevelChunkSection section = terminalSection(chunk, position);
        BlockState state = Objects.requireNonNull(chunk.getBlockState(position), "authoritativeState");
        if (!current(work) || work.residency().state() != VISIBLE_ONLY || !live(chunk, work)) return null;
        if (terminalSection(chunk, position) != section) return null;
        BlockState last = Objects.requireNonNull(chunk.getBlockState(position), "finalAuthoritativeState");
        return last == state && current(work) && work.residency().state() == VISIBLE_ONLY && live(chunk, work)
                && terminalSection(chunk, position) == section ? state : null;
    }

    private LevelChunkSection terminalSection(LevelChunk chunk, BlockPos position) {
        var level = runtime.level();
        int y = position.getY(), sectionY = y >> 4, index = chunk.getSectionIndex(y);
        var sections = Objects.requireNonNull(chunk.getSections(), "sections");
        if (!chunk.getPos().contains(position) || level.isOutsideBuildHeight(y) || chunk.isOutsideBuildHeight(y)
                || chunk.getMinY() != level.getMinY() || chunk.getHeight() != level.getHeight()
                || index < 0 || index >= sections.length || sections.length != chunk.getSectionsCount()
                || chunk.getSectionsCount() != level.getSectionsCount() || level.getSectionIndex(y) != index
                || level.getSectionYFromSectionIndex(index) != sectionY
                || chunk.getSectionYFromSectionIndex(index) != sectionY
                || level.getSectionIndexFromSectionY(sectionY) != index
                || chunk.getSectionIndexFromSectionY(sectionY) != index
                || sections[index] == null || chunk.getSection(index) != sections[index]) {
            throw new IllegalStateException("Terminal authoritative section association is invalid");
        }
        return sections[index];
    }
}
