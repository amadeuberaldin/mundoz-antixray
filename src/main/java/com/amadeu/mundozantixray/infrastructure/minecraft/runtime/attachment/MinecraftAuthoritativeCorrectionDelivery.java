package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment;

import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftServerLevelRepresentationRuntime;

import java.util.Objects;

import static com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftCorrectionService.*;
import static com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftRepresentationResidency.CorrectionObligation.Scope.*;
import static com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftRepresentationResidency.State.*;

/** Disconnected legacy positional handoff; whole-chunk recovery is retired.
 * No registration, scheduling, binding acquisition or production authority selection. */
public final class MinecraftAuthoritativeCorrectionDelivery implements CorrectionHandoff {
    private final MinecraftServerLevelRepresentationRuntime runtime;
    private final MinecraftCorrectionReadiness readiness;
    private final MinecraftAuthoritativePositionCorrectionDelivery positions;

    public MinecraftAuthoritativeCorrectionDelivery(MinecraftServerLevelRepresentationRuntime runtime) {
        this.runtime = Objects.requireNonNull(runtime);
        readiness = new MinecraftCorrectionReadiness(runtime);
        positions = new MinecraftAuthoritativePositionCorrectionDelivery(runtime);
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
        // Whole-chunk recovery was retired in A4.4b.1. This legacy adapter has no runtime caller.
        return StartResult.PREPARATION_REJECTED;
    }

    private void terminal(AttemptView work) {
        if (work.residency().state() == OPEN_PROTECTED) {
            runtime.containCorrectionEvidenceFailure(work.player(), work.residency());
        }
    }
}
