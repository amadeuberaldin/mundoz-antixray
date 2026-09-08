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
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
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
    private final Set<BlockPos> ownedPositions = new HashSet<>();
    private final Map<BlockPos, SubjectBinding> bindings = new HashMap<>();

    private State state = State.OPEN;
    private boolean cleanupPerformed;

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
        List<BlockPos> newlyAcquiredPositions = new ArrayList<>();
        List<ValidatedCandidate> validated = new ArrayList<>(
                positionedCandidates.size()
        );

        for (CandidateAtPosition positioned : positionedCandidates) {
            Validation validation = validate(positioned, newlyAcquiredPositions);
            if (validation.failureReason != null) {
                boolean rollbackSucceeded = rollback(newlyAcquiredPositions);
                if (!rollbackSucceeded) {
                    return new BindingFailure(
                            BindingFailureReason.ROLLBACK_FAILED
                    );
                }
                return new BindingFailure(validation.failureReason);
            }
            validated.add(new ValidatedCandidate(
                    positioned,
                    validation.token
            ));
        }

        List<BoundCandidate> result = new ArrayList<>(validated.size());
        Map<BlockPos, SubjectBinding> stagedBindings = new HashMap<>();
        for (ValidatedCandidate candidate : validated) {
            BlockPos position = candidate.positioned.authoritativePosition;
            SubjectBinding existing = bindings.get(position);
            AuthoritativeInformationSubject subject = existing != null
                    && existing.occurrenceToken == candidate.occurrenceToken
                    ? existing.subject
                    : AuthoritativeInformationSubject.create();
            SubjectBinding binding = new SubjectBinding(
                    candidate.occurrenceToken,
                    subject
            );
            stagedBindings.put(position, binding);
            result.add(new BoundCandidate(
                    candidate.positioned.candidate,
                    position,
                    candidate.occurrenceToken,
                    subject
            ));
        }

        bindings.putAll(stagedBindings);
        ownedPositions.addAll(newlyAcquiredPositions);
        return new BindingSuccess(result);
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

    private Validation validate(
            CandidateAtPosition candidate,
            List<BlockPos> newlyAcquiredPositions
    ) {
        BlockPos position = candidate.authoritativePosition;
        boolean alreadyOwned = ownedPositions.contains(position);
        Optional<WatchSnapshot> queried = alreadyOwned
                ? occurrenceTracker.query(position)
                : Optional.empty();
        if (alreadyOwned && queried.isEmpty()) {
            state = State.FAILED;
            return Validation.failure(BindingFailureReason.OWNED_WATCH_MISSING);
        }

        WatchSnapshot snapshot = alreadyOwned
                ? queried.orElseThrow()
                : occurrenceTracker.acquire(
                        position,
                        Optional.of(candidate.candidate.blockIdentity())
                );
        if (snapshot.validity() == WatchValidity.INVALIDATED) {
            state = State.FAILED;
            return Validation.failure(BindingFailureReason.TRACKER_INVALIDATED);
        }
        if (snapshot.currentIdentity().isEmpty()
                || snapshot.currentOccurrenceToken().isEmpty()
                || snapshot.currentIdentity().orElseThrow()
                != candidate.candidate.blockIdentity()) {
            return Validation.failure(BindingFailureReason.STALE_CANDIDATE);
        }

        if (!alreadyOwned) {
            newlyAcquiredPositions.add(position);
        }
        return Validation.success(snapshot.currentOccurrenceToken().orElseThrow());
    }

    private boolean rollback(List<BlockPos> newlyAcquiredPositions) {
        boolean succeeded = true;
        for (int index = newlyAcquiredPositions.size() - 1; index >= 0; index--) {
            BlockPos position = newlyAcquiredPositions.get(index);
            try {
                occurrenceTracker.release(position);
            } catch (RuntimeException releaseFailure) {
                succeeded = false;
                ownedPositions.add(position);
            }
        }
        if (!succeeded) {
            state = State.FAILED;
        }
        return succeeded;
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
