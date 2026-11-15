package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment;

import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftServerLevelRepresentationRuntime;

import java.util.Objects;

import static com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftCorrectionService.*;
import static com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftRepresentationResidency.CorrectionObligation.Scope.*;
import static com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftRepresentationResidency.State.*;

/** Dormant service handoff: supported positions, otherwise terminal complete refresh.
 * No registration, scheduling, binding acquisition or production authority selection. */
public final class MinecraftAuthoritativeCorrectionDelivery implements CorrectionHandoff {
    private final MinecraftServerLevelRepresentationRuntime runtime;
    private final MinecraftCorrectionReadiness readiness;
    private final MinecraftAuthoritativePositionCorrectionDelivery positions;
    private final MinecraftChunkOutputCoordinator chunks;

    public MinecraftAuthoritativeCorrectionDelivery(MinecraftServerLevelRepresentationRuntime runtime) {
        this(runtime, new MinecraftChunkOutputCoordinator());
    }

    MinecraftAuthoritativeCorrectionDelivery(MinecraftServerLevelRepresentationRuntime runtime,
                                              MinecraftChunkOutputCoordinator chunks) {
        this.runtime = Objects.requireNonNull(runtime);
        readiness = new MinecraftCorrectionReadiness(runtime);
        positions = new MinecraftAuthoritativePositionCorrectionDelivery(runtime);
        this.chunks = Objects.requireNonNull(chunks);
    }

    @Override
    public StartResult begin(AttemptView work, Completion completion) {
        Objects.requireNonNull(work);
        Objects.requireNonNull(completion);
        if (!(runtime.level().getServer() instanceof MinecraftRepresentationRuntimeAccess access)
                || !access.mundozAntiXray$isV2RepresentationAuthority()) return StartResult.NOT_READY;
        if (!readiness.current(work.player(), work.residency())
                || !runtime.isCurrentCorrectionAttempt(work.player(), work.residency(), work.attempt())) {
            return StartResult.PREPARATION_REJECTED;
        }
        if (readiness.check(work.player(), work.residency()) != MinecraftCorrectionReadiness.Result.READY) {
            return StartResult.NOT_READY;
        }
        if (work.attempt().scope().scope() == POSITIONS) {
            var result = positions.begin(work, completion);
            if (result == StartResult.PREPARATION_REJECTED && readiness.current(work.player(), work.residency())) {
                // The positional adapter cancels partial write receipts before rejection.
                // A later service turn claims the enlarged scope; never complete this
                // positional claim as though it covered the entire chunk.
                terminal(work);
                runtime.requireWholeChunkCorrection(work.player(), work.residency());
            }
            return result;
        }
        if (work.attempt().scope().scope() != WHOLE_CHUNK) return StartResult.PREPARATION_REJECTED;
        if (work.residency().state() == OPEN_PROTECTED) {
            // Publish terminal recovery work before discarding bindings. Reclaim it
            // on the next turn so the transition's debt belongs to that exact claim.
            readiness.requireContinuity(work.residency(), readiness.components(work.residency()));
            terminal(work);
            return StartResult.PREPARATION_REJECTED;
        }
        if (work.residency().state() != VISIBLE_ONLY) return StartResult.PREPARATION_REJECTED;
        var position = work.residency().chunkPosition();
        var chunk = runtime.level().getChunkSource().getChunkNow(position.x(), position.z());
        if (chunk == null) return StartResult.NOT_READY;
        var server = runtime.level().getServer();
        var receipt = new MinecraftCorrectionWriteReceipt(1, server::executeIfPossible,
                runtime::requireCorrectionServerThread, completion);
        boolean accepted = false;
        try {
            chunks.sendCorrection(work.player().connection, runtime.level(), chunk, work.residency(), work.attempt(), receipt.listener(0));
            receipt.seal();
            accepted = true;
            return StartResult.ACCEPTED;
        } finally {
            if (!accepted) receipt.cancel();
        }
    }

    private void terminal(AttemptView work) {
        if (work.residency().state() == OPEN_PROTECTED) {
            runtime.containCorrectionEvidenceFailure(work.player(), work.residency());
        }
    }
}
