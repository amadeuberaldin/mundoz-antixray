package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.binding;

import com.amadeu.mundozantixray.domain.model.AuthoritativeInformationSubject;
import com.amadeu.mundozantixray.infrastructure.minecraft.adapter.MinecraftProtectedSectionCandidate;
import com.amadeu.mundozantixray.infrastructure.minecraft.adapter.MinecraftSectionBlockPosition;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.occurrence.MinecraftAuthoritativeOccurrenceTracker;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.occurrence.MinecraftAuthoritativeOccurrenceTracker.AuthoritativeOccurrenceToken;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.occurrence.MinecraftAuthoritativeOccurrenceTracker.WatchSnapshot;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.occurrence.MinecraftAuthoritativeOccurrenceTracker.WatchValidity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.ChunkPos;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Owns occurrence watches and residency-local subjects for one already-known
 * player/chunk representation residency. Calls must run on the authoritative
 * server thread.
 */
public final class MinecraftResidencySubjectBinder implements AutoCloseable {
    private final ChunkPos residencyChunk;
    private final MinecraftAuthoritativeOccurrenceTracker occurrenceTracker;
    private Set<BlockPos> ownedPositions = new HashSet<>();
    private LinkedHashMap<BlockPos, SubjectBinding> bindings = new LinkedHashMap<>();

    private State state = State.OPEN;
    private boolean cleanupPerformed;
    private boolean accountingUntrustworthy;
    private BlockPos ambiguousAcquisition;
    private final Set<BlockPos> uncertainReleases = new HashSet<>();

    public MinecraftResidencySubjectBinder(
            ChunkPos residencyChunk,
            MinecraftAuthoritativeOccurrenceTracker occurrenceTracker
    ) {
        this.residencyChunk = Objects.requireNonNull(
                residencyChunk,
                "residencyChunk"
        );
        if (!residencyChunk.isValid()) {
            throw new IllegalArgumentException(
                    "Invalid residency chunk: " + residencyChunk
            );
        }
        this.occurrenceTracker = Objects.requireNonNull(
                occurrenceTracker,
                "occurrenceTracker"
        );
    }

    public CompleteBindingResult bindCompleteInventory(
            int sectionY,
            List<MinecraftProtectedSectionCandidate> candidates
    ) {
        Objects.requireNonNull(candidates, "candidates");
        if (state != State.OPEN) {
            return new BindingFailure(BindingFailureReason.BINDER_UNUSABLE);
        }

        List<CandidateAtPosition> positionedCandidates = preflight(
                sectionY,
                candidates
        );
        // Reserve the journal before acquiring: recording a known acquisition is
        // a plain array assignment, with no collaborator call or allocation.
        BlockPos[] acquired = new BlockPos[positionedCandidates.size()];
        try {
            List<ValidatedCandidate> validated = new ArrayList<>(positionedCandidates.size());
            for (int index = 0; index < positionedCandidates.size(); index++) {
                CandidateAtPosition positioned = positionedCandidates.get(index);
                Validation validation = validate(positioned, acquired, index);
                if (validation.failureReason != null) {
                    return new BindingFailure(rollback(acquired)
                            ? validation.failureReason : BindingFailureReason.ROLLBACK_FAILED);
                }
                validated.add(new ValidatedCandidate(positioned, validation.token));
            }

            List<BoundCandidate> result = new ArrayList<>(validated.size());
            LinkedHashMap<BlockPos, SubjectBinding> stagedBindings = new LinkedHashMap<>(bindings);
            Set<BlockPos> stagedPositions = new HashSet<>(ownedPositions);
            for (ValidatedCandidate candidate : validated) {
                BlockPos position = candidate.positioned.authoritativePosition;
                SubjectBinding existing = bindings.get(position);
                AuthoritativeInformationSubject subject = existing != null
                        && existing.occurrenceToken == candidate.occurrenceToken
                        ? existing.subject : AuthoritativeInformationSubject.create();
                stagedBindings.put(position, new SubjectBinding(candidate.positioned.candidate, candidate.occurrenceToken, subject));
                stagedPositions.add(position);
                result.add(new BoundCandidate(candidate.positioned.candidate, position,
                        candidate.occurrenceToken, subject));
            }
            BindingSuccess success = new BindingSuccess(result);
            // Only non-throwing reference assignments follow complete construction.
            bindings = stagedBindings;
            ownedPositions = stagedPositions;
            return success;
        } catch (RuntimeException failure) {
            rollback(acquired);
            throw failure;
        }
    }

    /**
     * Tests whether this binder still owns the snapshot's current occurrence and
     * residency-local subject. Historical snapshots remain immutable. This query
     * neither acquires interests nor rebinds, repairs, or commits disclosure.
     *
     * <p>Call on the server thread through healthy residency ownership immediately
     * before use. A true result is not an output authorization and cannot be cached
     * across authoritative mutations. Tracker query failures propagate to the caller.</p>
     */
    public boolean isCurrentBinding(BoundCandidate snapshot) {
        Objects.requireNonNull(snapshot, "snapshot");
        if (state != State.OPEN) return false;
        BlockPos position = snapshot.authoritativePosition();
        SubjectBinding binding = bindings.get(position);
        if (!ownedPositions.contains(position) || binding == null
                || binding.subject != snapshot.subject()
                || binding.occurrenceToken != snapshot.occurrenceToken()) {
            return false;
        }
        WatchSnapshot current = occurrenceTracker.query(position).orElse(null);
        return current != null
                && current.validity() == WatchValidity.CURRENT
                && current.currentOccurrenceToken().orElse(null) == snapshot.occurrenceToken()
                && current.currentIdentity().orElse(null) == snapshot.candidate().blockIdentity();
    }

    /** Existing owned snapshot only; no acquisition, repair, or output authorization.
     * The caller must validate healthy residency ownership and currentness before use. */
    public Optional<BoundCandidate> existingBinding(BlockPos position) {
        BlockPos absolute = Objects.requireNonNull(position, "position").immutable();
        if (!residencyChunk.contains(absolute)) throw new IllegalArgumentException("Position outside residency");
        if (state != State.OPEN) return Optional.empty();
        SubjectBinding binding = bindings.get(absolute);
        if (binding == null || !ownedPositions.contains(absolute)) return Optional.empty();
        return Optional.of(new BoundCandidate(binding.candidate, absolute, binding.occurrenceToken, binding.subject));
    }

    /**
     * Visits at most min(budget, entry count) existing entries, moving each to the tail.
     * New entries join the tail; rebinding preserves position in the rotation. Every
     * entry counts, including stale entries. No acquisition, filtering, collection-wide
     * continuity check or map copy occurs here. Closing the binder removes all entries.
     * Results are historical references, NOT authorization: revalidate before use.
     */
    public BindingVisit visitExistingBindings(int budget) {
        if (budget < 0) throw new IllegalArgumentException("Negative binding visit budget");
        int count = state == State.OPEN ? Math.min(budget, bindings.size()) : 0;
        var visited = new ArrayList<BoundCandidate>(count);
        for (int i = 0; i < count; i++) {
            var entry = bindings.firstEntry();
            bindings.putLast(entry.getKey(), entry.getValue());
            var binding = entry.getValue();
            visited.add(new BoundCandidate(binding.candidate, entry.getKey(),
                    binding.occurrenceToken, binding.subject));
        }
        return new BindingVisit(count, visited);
    }

    /** Count includes skipped entries when a consumer filters this bounded result. */
    public record BindingVisit(int examined, List<BoundCandidate> candidates) {
        public BindingVisit {
            candidates = List.copyOf(candidates);
            if (examined < candidates.size()) throw new IllegalArgumentException("Invalid visit count");
        }
    }

    public State state() {
        return state;
    }

    @Override
    public void close() {
        if (cleanupPerformed) {
            return;
        }
        cleanupPerformed = true;

        boolean cleanupSucceeded = true;
        for (BlockPos position : List.copyOf(ownedPositions)) {
            try {
                occurrenceTracker.release(position);
            } catch (RuntimeException releaseFailure) {
                cleanupSucceeded = false;
                uncertainReleases.add(position);
            }
        }
        ownedPositions.clear();
        bindings.clear();
        state = cleanupSucceeded && state != State.FAILED
                ? State.CLOSED
                : State.FAILED;
    }

    private List<CandidateAtPosition> preflight(
            int sectionY,
            List<MinecraftProtectedSectionCandidate> candidates
    ) {
        long sectionBaseY = (long) sectionY * 16L;
        if (sectionBaseY < Integer.MIN_VALUE
                || sectionBaseY + 15L > Integer.MAX_VALUE) {
            throw new IllegalArgumentException(
                    "Section Y coordinate overflows BlockPos: " + sectionY
            );
        }

        Set<MinecraftSectionBlockPosition> localPositions = new HashSet<>();
        Set<BlockPos> absolutePositions = new HashSet<>();
        List<CandidateAtPosition> positioned = new ArrayList<>(candidates.size());
        for (MinecraftProtectedSectionCandidate candidate : candidates) {
            Objects.requireNonNull(candidate, "candidate");
            if (!localPositions.add(candidate.position())) {
                throw new IllegalArgumentException(
                        "Duplicate section position: " + candidate.position()
                );
            }

            BlockPos absolute = new BlockPos(
                    residencyChunk.getBlockX(candidate.position().x()),
                    SectionPos.sectionToBlockCoord(
                            sectionY,
                            candidate.position().y()
                    ),
                    residencyChunk.getBlockZ(candidate.position().z())
            );
            if (!residencyChunk.equals(ChunkPos.containing(absolute))) {
                throw new IllegalArgumentException(
                        "Candidate position falls outside residency chunk: "
                                + absolute
                );
            }
            if (!absolutePositions.add(absolute)) {
                throw new IllegalArgumentException(
                        "Duplicate authoritative position: " + absolute
                );
            }
            positioned.add(new CandidateAtPosition(candidate, absolute));
        }
        return positioned;
    }

    private Validation validate(CandidateAtPosition candidate, BlockPos[] acquired, int index) {
        BlockPos position = candidate.authoritativePosition;
        boolean alreadyOwned = ownedPositions.contains(position);
        WatchSnapshot snapshot;
        if (alreadyOwned) {
            try {
                snapshot = occurrenceTracker.query(position).orElse(null);
            } catch (RuntimeException failure) {
                accountingUntrustworthy = true;
                state = State.FAILED;
                throw failure;
            }
            if (snapshot == null) {
                accountingUntrustworthy = true;
                state = State.FAILED;
                return Validation.failure(BindingFailureReason.OWNED_WATCH_MISSING);
            }
        } else {
            var identity = Optional.of(candidate.candidate.blockIdentity());
            try {
                snapshot = occurrenceTracker.acquire(position, identity);
                if (snapshot.validity() == WatchValidity.CURRENT) {
                    acquired[index] = position;
                }
            } catch (RuntimeException failure) {
                // No compensation: the collaborator may have published an interest.
                ambiguousAcquisition = position;
                accountingUntrustworthy = true;
                state = State.FAILED;
                throw failure;
            }
        }
        if (snapshot.validity() == WatchValidity.INVALIDATED) {
            state = State.FAILED;
            return Validation.failure(BindingFailureReason.TRACKER_INVALIDATED);
        }
        if (snapshot.currentIdentity().isEmpty()
                || snapshot.currentOccurrenceToken().isEmpty()
                || snapshot.currentIdentity().orElseThrow() != candidate.candidate.blockIdentity()) {
            return Validation.failure(BindingFailureReason.STALE_CANDIDATE);
        }
        return Validation.success(snapshot.currentOccurrenceToken().orElseThrow());
    }

    private boolean rollback(BlockPos[] acquired) {
        boolean succeeded = true;
        for (int index = acquired.length - 1; index >= 0; index--) {
            BlockPos position = acquired[index];
            if (position == null) continue;
            // Never retry a release, even if its outcome becomes ambiguous.
            acquired[index] = null;
            try {
                occurrenceTracker.release(position);
            } catch (RuntimeException releaseFailure) {
                accountingUntrustworthy = true;
                state = State.FAILED;
                uncertainReleases.add(position);
                succeeded = false;
            }
        }
        return succeeded;
    }

    /** Diagnostics only; an ambiguous acquisition must never be compensated. */
    public Optional<BlockPos> ambiguousAcquisition() {
        return Optional.ofNullable(ambiguousAcquisition);
    }

    /** Diagnostic positions only: failed release outcomes are never retried. */
    public Set<BlockPos> uncertainReleases() {
        return Set.copyOf(uncertainReleases);
    }

    /** Checks this binder's accounting/continuity before claiming an abort is local. */
    public Optional<BindingFailureReason> continuityFailure() {
        if (accountingUntrustworthy) return Optional.of(BindingFailureReason.BINDER_UNUSABLE);
        for (BlockPos position : ownedPositions) {
            WatchSnapshot snapshot = occurrenceTracker.query(position).orElse(null);
            if (snapshot == null) return Optional.of(BindingFailureReason.OWNED_WATCH_MISSING);
            if (snapshot.validity() == WatchValidity.INVALIDATED) {
                return Optional.of(BindingFailureReason.TRACKER_INVALIDATED);
            }
        }
        return Optional.empty();
    }

    public enum State {
        OPEN,
        CLOSED,
        FAILED
    }

    public enum BindingFailureReason {
        BINDER_UNUSABLE,
        STALE_CANDIDATE,
        TRACKER_INVALIDATED,
        OWNED_WATCH_MISSING,
        ROLLBACK_FAILED
    }

    public sealed interface CompleteBindingResult
            permits BindingSuccess, BindingFailure {
    }

    public record BindingSuccess(
            List<BoundCandidate> candidates
    ) implements CompleteBindingResult {
        public BindingSuccess {
            candidates = List.copyOf(
                    Objects.requireNonNull(candidates, "candidates")
            );
        }
    }

    public record BindingFailure(
            BindingFailureReason reason
    ) implements CompleteBindingResult {
        public BindingFailure {
            Objects.requireNonNull(reason, "reason");
        }
    }

    public record BoundCandidate(
            MinecraftProtectedSectionCandidate candidate,
            BlockPos authoritativePosition,
            AuthoritativeOccurrenceToken occurrenceToken,
            AuthoritativeInformationSubject subject
    ) {
        public BoundCandidate {
            Objects.requireNonNull(candidate, "candidate");
            authoritativePosition = Objects.requireNonNull(
                    authoritativePosition,
                    "authoritativePosition"
            ).immutable();
            Objects.requireNonNull(occurrenceToken, "occurrenceToken");
            Objects.requireNonNull(subject, "subject");
        }
    }

    private record CandidateAtPosition(
            MinecraftProtectedSectionCandidate candidate,
            BlockPos authoritativePosition
    ) {
    }

    private record ValidatedCandidate(
            CandidateAtPosition positioned,
            AuthoritativeOccurrenceToken occurrenceToken
    ) {
    }

    private record SubjectBinding(
            MinecraftProtectedSectionCandidate candidate,
            AuthoritativeOccurrenceToken occurrenceToken,
            AuthoritativeInformationSubject subject
    ) {
    }

    private static final class Validation {
        private final AuthoritativeOccurrenceToken token;
        private final BindingFailureReason failureReason;

        private Validation(
                AuthoritativeOccurrenceToken token,
                BindingFailureReason failureReason
        ) {
            this.token = token;
            this.failureReason = failureReason;
        }

        static Validation success(AuthoritativeOccurrenceToken token) {
            return new Validation(token, null);
        }

        static Validation failure(BindingFailureReason reason) {
            return new Validation(null, reason);
        }
    }
}
