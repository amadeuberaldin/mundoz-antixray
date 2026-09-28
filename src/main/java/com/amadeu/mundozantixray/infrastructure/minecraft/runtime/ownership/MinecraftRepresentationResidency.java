package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership;

import com.amadeu.mundozantixray.application.representation.RepresentationDisclosureLifecycle;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.binding.MinecraftResidencySubjectBinder;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.occurrence.MinecraftAuthoritativeOccurrenceTracker;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;

/** Owns protected components and independent correction scope for one tracking residency. */
public final class MinecraftRepresentationResidency {
    private final ChunkPos chunkPosition;
    private CorrectionObligation correctionObligation = CorrectionObligation.NONE;
    private CorrectionObligation.Scope pendingScope = CorrectionObligation.Scope.NONE;
    private LinkedHashSet<BlockPos> pendingPositions;
    private CorrectionAttempt activeCorrectionAttempt;
    private CorrectionTiming correctionTiming;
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

    /**
     * Immutable historical scope, never readiness or output authority. Materializing a
     * positional snapshot costs the outstanding set size; service uses bounded claims instead.
     */
    public CorrectionObligation correctionObligation() {
        if (correctionObligation == null) {
            if (pendingScope == CorrectionObligation.Scope.ENDED) return CorrectionObligation.ENDED;
            if (pendingScope == CorrectionObligation.Scope.WHOLE_CHUNK || wholeAttempt()) {
                correctionObligation = CorrectionObligation.WHOLE_CHUNK;
            } else {
                Set<BlockPos> positions = new LinkedHashSet<>();
                if (pendingPositions != null) positions.addAll(pendingPositions);
                if (activeCorrectionAttempt != null) positions.addAll(activeCorrectionAttempt.scope.positions());
                correctionObligation = positions.isEmpty() ? CorrectionObligation.NONE
                        : new CorrectionObligation(CorrectionObligation.Scope.POSITIONS, Set.copyOf(positions));
            }
        }
        return correctionObligation;
    }

    public CorrectionSummary correctionSummary() {
        var scope = pendingScope;
        if (scope != CorrectionObligation.Scope.ENDED && activeCorrectionAttempt != null) {
            scope = wholeAttempt() || scope == CorrectionObligation.Scope.WHOLE_CHUNK
                    ? CorrectionObligation.Scope.WHOLE_CHUNK : CorrectionObligation.Scope.POSITIONS;
        }
        return new CorrectionSummary(scope, pendingScope,
                pendingPositions == null ? 0 : pendingPositions.size(), activeCorrectionAttempt != null,
                Optional.ofNullable(correctionTiming));
    }

    void requireCorrection(BlockPos position) {
        requireCorrection(position, null);
    }

    void requireCorrection(BlockPos position, CorrectionTiming timing) {
        requireCorrectionOwnership();
        BlockPos absolute = Objects.requireNonNull(position, "position").immutable();
        if (!chunkPosition.contains(absolute)) {
            throw new IllegalArgumentException("Correction position is outside residency chunk");
        }
        boolean empty = noCorrection();
        if (pendingScope != CorrectionObligation.Scope.WHOLE_CHUNK) {
            if (wholeAttempt()) {
                promoteCorrection(timing);
                return;
            }
            if (pendingPositions == null) {
                var positions = new LinkedHashSet<BlockPos>();
                positions.add(absolute);
                pendingPositions = positions;
                pendingScope = CorrectionObligation.Scope.POSITIONS;
                correctionObligation = null;
            } else if (!pendingPositions.contains(absolute)) {
                // Do not leave a historical cache visible if allocation fails during insertion.
                correctionObligation = null;
                pendingPositions.add(absolute);
            }
        }
        latchTiming(timing, empty);
    }

    void requireWholeChunkCorrection() {
        requireWholeChunkCorrection(null);
    }

    void requireWholeChunkCorrection(CorrectionTiming timing) {
        requireCorrectionOwnership();
        promoteCorrection(timing);
    }

    private void promoteCorrection(CorrectionTiming timing) {
        boolean empty = noCorrection();
        // No allocation or collaborator precedes publication of terminal correction scope.
        pendingScope = CorrectionObligation.Scope.WHOLE_CHUNK;
        pendingPositions = null;
        correctionObligation = CorrectionObligation.WHOLE_CHUNK;
        latchTiming(timing, empty);
    }

    private void latchTiming(CorrectionTiming timing, boolean wasEmpty) {
        if (timing == null) return;
        if (wasEmpty) {
            correctionTiming = timing;
        } else if (correctionTiming == null) {
            // A timed addition cannot invent the creation time of older untimed debt.
            correctionTiming = new CorrectionTiming(OptionalLong.empty(), timing.deadline());
        } else {
            OptionalLong since = correctionTiming.requiredSince().isPresent() && timing.requiredSince().isPresent()
                    ? OptionalLong.of(Math.min(correctionTiming.requiredSince().getAsLong(), timing.requiredSince().getAsLong()))
                    : OptionalLong.empty();
            correctionTiming = new CorrectionTiming(since, Math.min(correctionTiming.deadline(), timing.deadline()));
        }
    }

    void examineCorrection(long now, long proposedDeadline) {
        requireCorrectionOwnership();
        if (now < 0 || proposedDeadline < 0) throw new IllegalArgumentException("Negative service time");
        if (noCorrection()) return;
        if (correctionTiming == null) {
            correctionTiming = new CorrectionTiming(OptionalLong.empty(), Math.min(now, proposedDeadline));
        } else {
            long deadline = Math.min(correctionTiming.deadline(), proposedDeadline);
            if (correctionTiming.requiredSince().isEmpty()) deadline = Math.min(deadline, now);
            correctionTiming = new CorrectionTiming(correctionTiming.requiredSince(), deadline);
        }
    }

    Optional<CorrectionAttempt> claimCorrection(int positionLimit) {
        requireCorrectionOwnership();
        if (positionLimit < 0) throw new IllegalArgumentException("Negative position limit");
        if (activeCorrectionAttempt != null || pendingScope == CorrectionObligation.Scope.NONE) return Optional.empty();
        CorrectionObligation claimed;
        if (pendingScope == CorrectionObligation.Scope.WHOLE_CHUNK) {
            claimed = CorrectionObligation.WHOLE_CHUNK;
        } else {
            if (positionLimit == 0) return Optional.empty();
            var selected = new LinkedHashSet<BlockPos>();
            var iterator = pendingPositions.iterator();
            while (selected.size() < positionLimit && iterator.hasNext()) selected.add(iterator.next());
            claimed = new CorrectionObligation(CorrectionObligation.Scope.POSITIONS,
                    Collections.unmodifiableSet(selected));
        }
        var attempt = new CorrectionAttempt(claimed);
        var result = Optional.of(attempt);
        // Publish claimed ownership before removing any pending positions.
        activeCorrectionAttempt = attempt;
        if (claimed.scope() == CorrectionObligation.Scope.WHOLE_CHUNK) {
            pendingScope = CorrectionObligation.Scope.NONE;
        } else {
            for (BlockPos position : claimed.positions()) pendingPositions.remove(position);
            if (pendingPositions.isEmpty()) {
                pendingPositions = null;
                pendingScope = CorrectionObligation.Scope.NONE;
            }
        }
        return result;
    }

    boolean completeCorrection(CorrectionAttempt attempt, CorrectionOutcome outcome) {
        Objects.requireNonNull(attempt, "attempt");
        Objects.requireNonNull(outcome, "outcome");
        if (activeCorrectionAttempt != attempt) return false;
        requireCorrectionOwnership();
        if (outcome == CorrectionOutcome.FAILURE) {
            if (wholeAttempt()) {
                promoteCorrection(null);
            } else if (pendingScope != CorrectionObligation.Scope.WHOLE_CHUNK) {
                // Keep the claim outstanding until every restored position is stored.
                if (pendingPositions == null) pendingPositions = new LinkedHashSet<>();
                pendingScope = CorrectionObligation.Scope.POSITIONS;
                pendingPositions.addAll(attempt.scope.positions());
            }
        }
        activeCorrectionAttempt = null;
        correctionObligation = null;
        if (noCorrection()) correctionTiming = null;
        return true;
    }

    boolean isActiveCorrectionAttempt(CorrectionAttempt attempt) {
        return activeCorrectionAttempt != null && activeCorrectionAttempt == attempt;
    }

    boolean hasActiveCorrectionAttempt() { return activeCorrectionAttempt != null; }

    private boolean wholeAttempt() {
        return activeCorrectionAttempt != null
                && activeCorrectionAttempt.scope.scope() == CorrectionObligation.Scope.WHOLE_CHUNK;
    }

    private boolean noCorrection() {
        return pendingScope == CorrectionObligation.Scope.NONE && activeCorrectionAttempt == null;
    }

    private void requireCorrectionOwnership() {
        if (pendingScope == CorrectionObligation.Scope.ENDED
                || (state != State.OPEN_PROTECTED && state != State.VISIBLE_ONLY)) {
            throw new IllegalStateException("Residency cannot accept correction work: " + state);
        }
    }

    public record CorrectionTiming(OptionalLong requiredSince, long deadline) {
        public CorrectionTiming {
            Objects.requireNonNull(requiredSince, "requiredSince");
            if (deadline < 0 || (requiredSince.isPresent() && requiredSince.getAsLong() < 0)) {
                throw new IllegalArgumentException("Negative correction time");
            }
        }
    }

    public record CorrectionSummary(CorrectionObligation.Scope scope, CorrectionObligation.Scope pendingScope,
                                    int pendingPositions, boolean activeAttempt, Optional<CorrectionTiming> timing) { }

    /** Opaque completion correlation only; its immutable scope grants no output authority. */
    public static final class CorrectionAttempt {
        private final CorrectionObligation scope;
        private CorrectionAttempt(CorrectionObligation scope) { this.scope = scope; }
        public CorrectionObligation scope() { return scope; }
    }

    public enum CorrectionOutcome { SUCCESS, FAILURE }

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

        // Publish the stronger scope before cleanup can fail or discard protected evidence.
        promoteCorrection(null);
        state = State.VISIBLE_ONLY;
        return discardProtectedState();
    }

    CleanupResult close() {
        // Genuine exit ends delivery ownership even when cleanup diagnostics must survive.
        correctionObligation = CorrectionObligation.ENDED;
        pendingScope = CorrectionObligation.Scope.ENDED;
        pendingPositions = null;
        activeCorrectionAttempt = null;
        correctionTiming = null;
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

    /**
     * Required correction scope, independent of disclosure and protected components.
     * Retained snapshots describe past scope only and never identify an active attempt.
     */
    public static final class CorrectionObligation {
        private static final CorrectionObligation NONE = new CorrectionObligation(Scope.NONE, Set.of());
        private static final CorrectionObligation WHOLE_CHUNK =
                new CorrectionObligation(Scope.WHOLE_CHUNK, Set.of());
        private static final CorrectionObligation ENDED = new CorrectionObligation(Scope.ENDED, Set.of());

        private final Scope scope;
        private final Set<BlockPos> positions;

        private CorrectionObligation(Scope scope, Set<BlockPos> positions) {
            this.scope = scope;
            this.positions = positions;
        }

        public Scope scope() {
            return scope;
        }

        /** Empty for NONE, WHOLE_CHUNK and ENDED; consult scope before interpreting. */
        public Set<BlockPos> positions() {
            return positions;
        }

        public enum Scope {
            NONE, POSITIONS, WHOLE_CHUNK, ENDED
        }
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
