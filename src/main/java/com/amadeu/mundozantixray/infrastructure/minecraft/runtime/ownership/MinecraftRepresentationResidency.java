package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership;

import com.amadeu.mundozantixray.application.representation.RepresentationDisclosureLifecycle;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.binding.MinecraftResidencySubjectBinder;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.occurrence.MinecraftAuthoritativeOccurrenceTracker;
import net.minecraft.world.level.ChunkPos;

import java.util.Objects;
import java.util.Optional;

/** Owns protected state for one actual player/chunk tracking residency. */
public final class MinecraftRepresentationResidency {
    private final ChunkPos chunkPosition;
    private MinecraftResidencySubjectBinder subjectBinder;
    private MinecraftResidencySubjectBinder failedCleanupBinder;
    private RepresentationDisclosureLifecycle disclosureLifecycle;
    private int cleanupAttempts;
    private boolean baselineComplete;
    private boolean baselineAttemptActive;
    private State state = State.OPEN_PROTECTED;

    MinecraftRepresentationResidency(
            ChunkPos chunkPosition,
            MinecraftAuthoritativeOccurrenceTracker occurrenceTracker
    ) {
        ChunkPos requiredChunk = Objects.requireNonNull(
                chunkPosition,
                "chunkPosition"
        );
        if (!requiredChunk.isValid()) {
            throw new IllegalArgumentException("Invalid residency chunk: " + requiredChunk);
        }
        this.chunkPosition = new ChunkPos(requiredChunk.x(), requiredChunk.z());
        this.subjectBinder = new MinecraftResidencySubjectBinder(
                this.chunkPosition,
                Objects.requireNonNull(occurrenceTracker, "occurrenceTracker")
        );
        this.disclosureLifecycle = new RepresentationDisclosureLifecycle();
    }

    public ChunkPos chunkPosition() {
        return chunkPosition;
    }

    public State state() {
        return state;
    }

    /**
     * Returns protected state only while this residency is protected-capable.
     * Callers must not retain the returned component beyond one server-thread
     * operation.
     */
    public Optional<ProtectedState> protectedState() {
        return state == State.OPEN_PROTECTED
                ? Optional.of(new ProtectedState(subjectBinder, disclosureLifecycle))
                : Optional.empty();
    }

    /** Historical complete baseline coverage, never current-binding or output approval. */
    public boolean baselineComplete() {
        return state == State.OPEN_PROTECTED && baselineComplete;
    }

    boolean beginBaseline(ProtectedState expected) {
        requireProtectedComponents(expected);
        if (baselineComplete || baselineAttemptActive) return false;
        baselineAttemptActive = true;
        return true;
    }

    void endBaseline() {
        baselineAttemptActive = false;
    }

    void publishBaseline(ProtectedState expected) {
        requireProtectedComponents(expected);
        if (!baselineAttemptActive || baselineComplete) {
            throw new IllegalStateException("No unpublished baseline attempt");
        }
        baselineComplete = true;
    }

    private void requireProtectedComponents(ProtectedState expected) {
        Objects.requireNonNull(expected, "expected");
        if (state != State.OPEN_PROTECTED
                || subjectBinder != expected.subjectBinder()
                || disclosureLifecycle != expected.disclosureLifecycle()
                || subjectBinder.state() != MinecraftResidencySubjectBinder.State.OPEN) {
            throw new IllegalStateException("Exact protected components are unavailable");
        }
    }

    CleanupResult makeVisibleOnly() {
        if (state == State.VISIBLE_ONLY) {
            return CleanupResult.COMPLETE;
        }
        if (state == State.CLOSED) {
            throw new IllegalStateException("Closed residency cannot become visible-only");
        }
        if (state == State.CLEANUP_FAILED) {
            return CleanupResult.FAILED;
        }

        state = State.VISIBLE_ONLY;
        return discardProtectedState();
    }

    CleanupResult close() {
        if (state == State.CLOSED) {
            return CleanupResult.COMPLETE;
        }
        if (state == State.CLEANUP_FAILED) {
            return CleanupResult.FAILED;
        }

        state = State.CLOSED;
        return discardProtectedState();
    }

    public Optional<CleanupFailureDiagnostic> cleanupFailure() {
        return state == State.CLEANUP_FAILED
                ? Optional.of(new CleanupFailureDiagnostic(
                        chunkPosition,
                        failedCleanupBinder.state(),
                        cleanupAttempts
                ))
                : Optional.empty();
    }

    private CleanupResult discardProtectedState() {
        baselineComplete = false;
        baselineAttemptActive = false;
        MinecraftResidencySubjectBinder binder = subjectBinder;
        subjectBinder = null;
        disclosureLifecycle = null;
        if (binder == null) {
            return CleanupResult.COMPLETE;
        }

        cleanupAttempts++;
        binder.close();
        if (binder.state() == MinecraftResidencySubjectBinder.State.CLOSED) {
            return CleanupResult.COMPLETE;
        }

        failedCleanupBinder = binder;
        state = State.CLEANUP_FAILED;
        return CleanupResult.FAILED;
    }

    public enum State {
        OPEN_PROTECTED,
        VISIBLE_ONLY,
        CLEANUP_FAILED,
        CLOSED
    }

    enum CleanupResult {
        COMPLETE,
        FAILED
    }

    public record ProtectedState(
            MinecraftResidencySubjectBinder subjectBinder,
            RepresentationDisclosureLifecycle disclosureLifecycle
    ) {
        public ProtectedState {
            Objects.requireNonNull(subjectBinder, "subjectBinder");
            Objects.requireNonNull(disclosureLifecycle, "disclosureLifecycle");
        }
    }

    public record CleanupFailureDiagnostic(
            ChunkPos chunkPosition,
            MinecraftResidencySubjectBinder.State binderState,
            int cleanupAttempts
    ) {
        public CleanupFailureDiagnostic {
            Objects.requireNonNull(chunkPosition, "chunkPosition");
            Objects.requireNonNull(binderState, "binderState");
            if (cleanupAttempts < 1) {
                throw new IllegalArgumentException("cleanupAttempts must be positive");
            }
        }
    }
}
