package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership;

import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.mutation.MinecraftServerLevelAuthoritativeMutationObserver;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.mutation.MinecraftServerLevelAuthoritativeMutationObserver.ObservationResult;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.occurrence.MinecraftAuthoritativeOccurrenceTracker;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.occurrence.MinecraftAuthoritativeOccurrenceTracker.WatchSnapshot;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.binding.MinecraftResidencySubjectBinder;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.binding.MinecraftResidencySubjectBinder.BindingVisit;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.binding.MinecraftResidencySubjectBinder.BoundCandidate;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/** Hook-free ownership state for one exact authoritative ServerLevel. */
public final class MinecraftServerLevelRepresentationRuntime
        implements AutoCloseable {
    private final MinecraftServer server;
    private final ServerLevel level;
    private final MinecraftAuthoritativeOccurrenceTracker occurrenceTracker;
    private final MinecraftServerLevelAuthoritativeMutationObserver mutationObserver;
    private final Map<ServerPlayer, PlayerResidencies>
            playerResidencies = new IdentityHashMap<>();
    private final List<FailedResidencyCleanup> failedResidencyCleanups =
            new ArrayList<>();
    private final LinkedHashSet<PlayerResidencies> correctionOrder = new LinkedHashSet<>();
    // Exact residency identity keys; independent of both correction rotations.
    private final LinkedHashMap<MinecraftRepresentationResidency, ServerPlayer> observationOrder = new LinkedHashMap<>();
    private boolean correctionStepActive;
    private long lastCorrectionTime = -1;
    private int activeCorrectionAttempts;
    private State state = State.ACTIVE;

    MinecraftServerLevelRepresentationRuntime(
            MinecraftServer server,
            ServerLevel level
    ) {
        this.server = Objects.requireNonNull(server, "server");
        this.level = Objects.requireNonNull(level, "level");
        if (level.getServer() != server) {
            throw new IllegalArgumentException("ServerLevel belongs to another server");
        }
        this.occurrenceTracker = new MinecraftAuthoritativeOccurrenceTracker();
        this.mutationObserver =
                new MinecraftServerLevelAuthoritativeMutationObserver(
                        level,
                        occurrenceTracker
                );
    }

    public ServerLevel level() {
        return level;
    }

    public State state() {
        return state;
    }

    public Optional<MinecraftServerLevelAuthoritativeMutationObserver>
            activeMutationObserver() {
        requireServerThread();
        return state == State.ACTIVE
                ? Optional.of(mutationObserver)
                : Optional.empty();
    }

    /**
     * Reads existing evidence only. Empty means no watch, never unprotected state.
     * Invalidated evidence remains explicit for the caller's continuity failure handling.
     * No interest, watch, binding, repair, or tracker mutation capability is acquired.
     */
    public Optional<WatchSnapshot> queryExistingOccurrence(BlockPos position) {
        Objects.requireNonNull(position, "position");
        requireServerThread();
        requireActive();
        if (level.getServer() != server
                || mutationObserver.state()
                != MinecraftServerLevelAuthoritativeMutationObserver.State.ACTIVE) {
            throw new IllegalStateException("Occurrence query ownership is not usable");
        }
        return occurrenceTracker.query(position);
    }

    public MinecraftRepresentationResidency beginResidency(
            ServerPlayer player,
            ChunkPos chunkPosition
    ) {
        requireActive();
        requireServerThread();
        ServerPlayer requiredPlayer = requirePlayerInLevel(player);
        ChunkPos chunk = immutableValidChunk(chunkPosition);
        PlayerResidencies owned = playerResidencies.get(requiredPlayer);
        if (owned == null) {
            owned = new PlayerResidencies(requiredPlayer);
            playerResidencies.put(requiredPlayer, owned);
            correctionOrder.add(owned);
        }
        Map<ChunkPos, MinecraftRepresentationResidency> residencies = owned.residencies;
        if (residencies.containsKey(chunk)) {
            throw new IllegalStateException(
                    "Representation residency already exists: " + chunk
            );
        }

        MinecraftRepresentationResidency residency =
                new MinecraftRepresentationResidency(chunk, occurrenceTracker);
        residencies.put(chunk, residency);
        observationOrder.put(residency, requiredPlayer);
        return residency;
    }

    public Optional<MinecraftRepresentationResidency> findResidency(
            ServerPlayer player,
            ChunkPos chunkPosition
    ) {
        requireServerThread();
        ServerPlayer requiredPlayer = Objects.requireNonNull(player, "player");
        ChunkPos chunk = immutableValidChunk(chunkPosition);
        PlayerResidencies owned = playerResidencies.get(requiredPlayer);
        Map<ChunkPos, MinecraftRepresentationResidency> residencies = owned == null ? null : owned.residencies;
        return residencies == null
                ? Optional.empty()
                : Optional.ofNullable(residencies.get(chunk));
    }

    /** Latches scope only. No observation, binding acquisition, scheduling or output. */
    public void requireCorrection(
            ServerPlayer player, MinecraftRepresentationResidency expected, BlockPos position
    ) {
        requireExactResidency(player, expected);
        expected.requireCorrection(position);
    }

    /** Conservatively expands required scope without changing protected capability. */
    public void requireWholeChunkCorrection(
            ServerPlayer player, MinecraftRepresentationResidency expected
    ) {
        requireExactResidency(player, expected);
        expected.requireWholeChunkCorrection();
    }

    /** Experimental service-time inputs, not production configuration or latency guarantees. */
    public void requireCorrection(ServerPlayer player, MinecraftRepresentationResidency expected,
                                  BlockPos position, MinecraftRepresentationResidency.CorrectionTiming timing) {
        requireExactResidency(player, expected);
        expected.requireCorrection(position, Objects.requireNonNull(timing, "timing"));
    }

    public void requireWholeChunkCorrection(ServerPlayer player, MinecraftRepresentationResidency expected,
                                            MinecraftRepresentationResidency.CorrectionTiming timing) {
        requireExactResidency(player, expected);
        expected.requireWholeChunkCorrection(Objects.requireNonNull(timing, "timing"));
    }

    public void examineCorrection(ServerPlayer player, MinecraftRepresentationResidency expected,
                                  long now, long proposedDeadline) {
        requireExactResidency(player, expected);
        requireCorrectionTime(now);
        expected.examineCorrection(now, proposedDeadline);
    }

    public Optional<MinecraftRepresentationResidency.CorrectionAttempt> claimCorrection(
            ServerPlayer player, MinecraftRepresentationResidency expected, int positionLimit) {
        requireExactResidency(player, expected);
        var attempt = expected.claimCorrection(positionLimit);
        if (attempt.isPresent()) activeCorrectionAttempts++;
        return attempt;
    }

    /** Read-only admission for the exact claim; never substitutes a newer attempt. */
    public boolean isCurrentCorrectionAttempt(ServerPlayer player, MinecraftRepresentationResidency expected,
                                              MinecraftRepresentationResidency.CorrectionAttempt attempt) {
        requireServerThread();
        Objects.requireNonNull(expected, "expected");
        Objects.requireNonNull(attempt, "attempt");
        if (expected.correctionSummary().scope()
                == MinecraftRepresentationResidency.CorrectionObligation.Scope.ENDED) return false;
        requireExactResidency(player, expected);
        return expected.isActiveCorrectionAttempt(attempt);
    }

    /** Ended old residencies and obsolete attempts cannot affect current ownership. */
    public boolean completeCorrection(ServerPlayer player, MinecraftRepresentationResidency expected,
                                      MinecraftRepresentationResidency.CorrectionAttempt attempt,
                                      MinecraftRepresentationResidency.CorrectionOutcome outcome) {
        requireServerThread();
        Objects.requireNonNull(player, "player");
        Objects.requireNonNull(expected, "expected");
        Objects.requireNonNull(attempt, "attempt");
        Objects.requireNonNull(outcome, "outcome");
        if (expected.correctionSummary().scope()
                == MinecraftRepresentationResidency.CorrectionObligation.Scope.ENDED) return false;
        requireExactResidency(player, expected);
        boolean applied = expected.completeCorrection(attempt, outcome);
        if (applied) activeCorrectionAttempts--;
        return applied;
    }

    /** Validate the owned server before consulting any attachment obtained from the level. */
    public void requireCorrectionServerThread() {
        requireServerThread();
        if (level.getServer() != server) throw new IllegalStateException("Correction level server was replaced");
    }

    public void beginCorrectionStep(long now) {
        requireServerThread();
        requireActive();
        if (correctionStepActive) throw new IllegalStateException("Nested correction service step");
        requireCorrectionTime(now);
        correctionStepActive = true;
    }

    public void endCorrectionStep() {
        requireServerThread();
        correctionStepActive = false;
    }

    private void requireCorrectionTime(long now) {
        if (now < 0 || now < lastCorrectionTime) throw new IllegalArgumentException("Service time moved backwards");
        lastCorrectionTime = now;
    }

    public int correctionPlayerCount() {
        requireServerThread();
        requireActive();
        return correctionOrder.size();
    }

    public int activeCorrectionAttempts() {
        requireServerThread();
        requireActive();
        return activeCorrectionAttempts;
    }

    /** Bounded membership traversal, not a queue of obligations. New members enter at the tail. */
    public Optional<CorrectionTurn> nextCorrectionTurn(int residencyLimit) {
        requireServerThread();
        requireActive();
        if (!correctionStepActive) throw new IllegalStateException("No correction service step");
        if (residencyLimit <= 0) throw new IllegalArgumentException("Nonpositive traversal limit");
        if (correctionOrder.isEmpty()) return Optional.empty();
        PlayerResidencies owned = correctionOrder.getFirst();
        correctionOrder.addLast(owned);
        List<MinecraftRepresentationResidency> candidates = new ArrayList<>();
        var iterator = owned.residencies.values().iterator();
        while (candidates.size() < residencyLimit && iterator.hasNext()) candidates.add(iterator.next());
        return Optional.of(new CorrectionTurn(owned.player, List.copyOf(candidates), owned.deadlineSelections));
    }

    /** Advances only the exact current member; late traversal results cannot rotate a reentry. */
    public void rotateCorrectionResidency(ServerPlayer player, MinecraftRepresentationResidency expected) {
        requireServerThread();
        requireActive();
        PlayerResidencies owned = playerResidencies.get(Objects.requireNonNull(player, "player"));
        if (owned != null && owned.residencies.get(expected.chunkPosition()) == expected) {
            owned.residencies.putLast(expected.chunkPosition(), expected);
        }
    }

    public void recordCorrectionSelection(ServerPlayer player, boolean fair) {
        requireServerThread();
        requireActive();
        PlayerResidencies owned = playerResidencies.get(player);
        if (owned != null) owned.deadlineSelections = fair ? 0
                : owned.deadlineSelections == Integer.MAX_VALUE ? Integer.MAX_VALUE : owned.deadlineSelections + 1;
    }

    private void endCorrectionAttempt(MinecraftRepresentationResidency residency) {
        if (residency.hasActiveCorrectionAttempt()) activeCorrectionAttempts--;
    }

    public record CorrectionTurn(ServerPlayer player, List<MinecraftRepresentationResidency> residencies,
                                 int deadlineSelections) { }

    private static final class PlayerResidencies {
        private final ServerPlayer player;
        private final LinkedHashMap<ChunkPos, MinecraftRepresentationResidency> residencies = new LinkedHashMap<>();
        private int deadlineSelections;
        private PlayerResidencies(ServerPlayer player) { this.player = player; }
    }

    /**
     * Bounded membership examination, including skipped members. New residencies join
     * the tail and cannot overtake continuing members. No iterator or full membership
     * snapshot escapes. This is traversal only, not observation or output admission.
     */
    public ObservationVisit visitObservationMemberships(int budget) {
        requireObservationOwner();
        if (budget < 0) throw new IllegalArgumentException("Negative membership visit budget");
        int count = Math.min(budget, observationOrder.size());
        var members = new ArrayList<ObservationMember>(count);
        for (int i = 0; i < count; i++) {
            var entry = observationOrder.firstEntry();
            observationOrder.putLast(entry.getKey(), entry.getValue());
            var member = new ObservationMember(entry.getValue(), entry.getKey());
            if (observationEligible(member)) members.add(member);
        }
        return new ObservationVisit(count, members);
    }

    /**
     * Counts ALL examined bindings, including disclosed/stale ones. No world reads,
     * inventory acquisition, correction production or collection-wide continuity scan.
     * Callers must independently prove current authoritative availability before future
     * evaluation/output; these references never grant lasting authorization.
     */
    public BindingVisit visitObservationCandidates(ObservationMember member, int budget) {
        requireObservationOwner();
        Objects.requireNonNull(member, "member");
        if (budget < 0) throw new IllegalArgumentException("Negative binding visit budget");
        if (!observationEligible(member)) return new BindingVisit(0, List.of());
        var components = member.residency().protectedState().orElseThrow();
        var visited = components.subjectBinder().visitExistingBindings(budget);
        var candidates = new ArrayList<BoundCandidate>();
        for (var binding : visited.candidates()) {
            if (isCurrentObservationCandidate(member, binding)) candidates.add(binding);
        }
        return new BindingVisit(visited.examined(), candidates);
    }

    /** Revalidate exact membership, subject and occurrence immediately before consumption. */
    public boolean isCurrentObservationCandidate(ObservationMember member, BoundCandidate binding) {
        requireObservationOwner();
        Objects.requireNonNull(member, "member");
        Objects.requireNonNull(binding, "binding");
        if (!observationEligible(member)) return false;
        var components = member.residency().protectedState().orElseThrow();
        return components.subjectBinder().isCurrentBinding(binding)
                && !components.disclosureLifecycle().isVisibilityCommitted(binding.subject());
    }

    private boolean observationEligible(ObservationMember member) {
        var residency = member.residency();
        return member.player().level() == level && !member.player().hasDisconnected()
                && findResidency(member.player(), residency.chunkPosition()).orElse(null) == residency
                && residency.state() == MinecraftRepresentationResidency.State.OPEN_PROTECTED
                && residency.baselineComplete()
                && residency.correctionSummary().scope() == MinecraftRepresentationResidency.CorrectionObligation.Scope.NONE
                && residency.protectedState().orElseThrow().subjectBinder().state() == MinecraftResidencySubjectBinder.State.OPEN;
    }

    private void requireObservationOwner() {
        requireServerThread();
        requireActive();
        if (level.getServer() != server || mutationObserver.state()
                != MinecraftServerLevelAuthoritativeMutationObserver.State.ACTIVE) {
            throw new IllegalStateException("Observation traversal ownership is unavailable");
        }
    }

    public record ObservationMember(ServerPlayer player, MinecraftRepresentationResidency residency) {
        public ObservationMember {
            Objects.requireNonNull(player, "player");
            Objects.requireNonNull(residency, "residency");
        }
    }

    public record ObservationVisit(int examined, List<ObservationMember> members) {
        public ObservationVisit {
            members = List.copyOf(members);
            if (examined < members.size()) throw new IllegalArgumentException("Invalid visit count");
        }
    }

    /** Reserves only synchronous baseline work; does not create membership. */
    public boolean beginBaseline(
            ServerPlayer player, MinecraftRepresentationResidency expected,
            MinecraftRepresentationResidency.ProtectedState protectedState
    ) {
        requireExactResidency(player, expected);
        return expected.beginBaseline(protectedState);
    }

    /** Releases only an owned guard; teardown already clears removed residencies. */
    public void endBaseline(ServerPlayer player, MinecraftRepresentationResidency expected) {
        requireServerThread();
        Objects.requireNonNull(expected, "expected");
        if (findResidency(player, expected.chunkPosition()).orElse(null) == expected) {
            expected.endBaseline();
        }
    }

    /** Coordinator must independently prove complete acquisition and final live eligibility. */
    public void publishBaseline(
            ServerPlayer player, MinecraftRepresentationResidency expected,
            MinecraftRepresentationResidency.ProtectedState protectedState
    ) {
        requireExactResidency(player, expected);
        expected.publishBaseline(protectedState);
    }

    /**
     * Contains proven residency-local setup failure. Caller must first prove shared
     * continuity/accounting trustworthy. Cleanup failure permanently fails this owner.
     */
    public void containBaselineSetupFailure(
            ServerPlayer player, MinecraftRepresentationResidency expected
    ) {
        containCorrectionEvidenceFailure(player, expected);
    }

    /** Terminal recipient-local containment; never recreates protected evidence. */
    public void containCorrectionEvidenceFailure(
            ServerPlayer player, MinecraftRepresentationResidency expected
    ) {
        requireExactResidency(player, expected);
        if (expected.makeVisibleOnly() == MinecraftRepresentationResidency.CleanupResult.FAILED) {
            recordCleanupFailure(player, expected.chunkPosition(), expected);
            failInternal();
        }
    }

    private void requireExactResidency(ServerPlayer player, MinecraftRepresentationResidency expected) {
        requireServerThread();
        requireActive();
        requirePlayerInLevel(player);
        Objects.requireNonNull(expected, "expected");
        if (level.getServer() != server
                || findResidency(player, expected.chunkPosition()).orElse(null) != expected) {
            throw new IllegalStateException("Exact residency is no longer owned");
        }
    }

    /** Exact tracking-exit boundary. Missing residency is an ordering error. */
    public void endResidency(ServerPlayer player, ChunkPos chunkPosition) {
        requireServerThread();
        ServerPlayer requiredPlayer = Objects.requireNonNull(player, "player");
        ChunkPos chunk = immutableValidChunk(chunkPosition);
        PlayerResidencies owned = playerResidencies.get(requiredPlayer);
        Map<ChunkPos, MinecraftRepresentationResidency> residencies = owned == null ? null : owned.residencies;
        MinecraftRepresentationResidency residency = residencies == null
                ? null
                : residencies.remove(chunk);
        if (residency == null) {
            throw new IllegalStateException("Representation residency is absent: " + chunk);
        }
        if (residencies.isEmpty()) {
            playerResidencies.remove(requiredPlayer);
            correctionOrder.remove(owned);
        }

        observationOrder.remove(residency);
        endCorrectionAttempt(residency);
        if (residency.close() == MinecraftRepresentationResidency.CleanupResult.FAILED) {
            recordCleanupFailure(requiredPlayer, chunk, residency);
            failInternal();
        }
    }

    /** Defensive player cleanup; safe after any exact exits already processed. */
    public void closeAllForPlayerIncarnation(ServerPlayer player) {
        requireServerThread();
        ServerPlayer requiredPlayer = Objects.requireNonNull(player, "player");
        PlayerResidencies owned = playerResidencies.remove(requiredPlayer);
        correctionOrder.remove(owned);
        if (owned != null && !closeResidencies(requiredPlayer, owned.residencies)) {
            failInternal();
        }
    }

    /** Initiates tracker invalidation and poisons every continuing residency. */
    public void invalidateAndPoisonChunk(ChunkPos chunkPosition) {
        requireActive();
        requireServerThread();
        ChunkPos chunk = immutableValidChunk(chunkPosition);
        ObservationResult result = mutationObserver.invalidateChunk(chunk);
        if (result == ObservationResult.OBSERVER_UNUSABLE) {
            failInternal();
            return;
        }
        poisonAlreadyInvalidatedChunk(chunk);
    }

    /** Poisons residencies after the mutation observer already invalidated them. */
    public void poisonAlreadyInvalidatedChunk(ChunkPos chunkPosition) {
        requireActive();
        requireServerThread();
        ChunkPos chunk = immutableValidChunk(chunkPosition);
        boolean cleanupComplete = true;
        for (Map.Entry<ServerPlayer, PlayerResidencies> entry
                : playerResidencies.entrySet()) {
            MinecraftRepresentationResidency residency = entry.getValue().residencies.get(chunk);
            if (residency != null
                    && residency.state()
                    == MinecraftRepresentationResidency.State.OPEN_PROTECTED
                    && residency.makeVisibleOnly()
                    == MinecraftRepresentationResidency.CleanupResult.FAILED) {
                recordCleanupFailure(entry.getKey(), chunk, residency);
                cleanupComplete = false;
            }
        }
        if (!cleanupComplete) {
            failInternal();
        }
    }

    public List<FailedResidencyCleanup> failedResidencyCleanups() {
        requireServerThread();
        return List.copyOf(failedResidencyCleanups);
    }

    /** Permanently disables protected work for this level runtime. */
    public void fail() {
        requireServerThread();
        failInternal();
    }

    @Override
    public void close() {
        requireServerThread();
        if (state == State.CLOSED) {
            return;
        }
        if (state == State.FAILED) {
            closeAllResidencies();
            mutationObserver.close();
            return;
        }

        state = State.CLOSED;
        boolean cleanupComplete = closeAllResidencies();
        mutationObserver.close();
        if (!cleanupComplete) {
            state = State.FAILED;
        }
    }

    private void failInternal() {
        if (state == State.FAILED || state == State.CLOSED) {
            return;
        }
        state = State.FAILED;
        for (Map.Entry<ServerPlayer, PlayerResidencies> entry
                : playerResidencies.entrySet()) {
            for (MinecraftRepresentationResidency residency : entry.getValue().residencies.values()) {
                if (residency.state()
                        == MinecraftRepresentationResidency.State.OPEN_PROTECTED) {
                    if (residency.makeVisibleOnly()
                            == MinecraftRepresentationResidency.CleanupResult.FAILED) {
                        recordCleanupFailure(
                                entry.getKey(),
                                residency.chunkPosition(),
                                residency
                        );
                    }
                }
            }
        }
        mutationObserver.close();
    }

    private boolean closeAllResidencies() {
        boolean complete = true;
        for (Map.Entry<ServerPlayer, PlayerResidencies> entry
                : playerResidencies.entrySet()) {
            complete &= closeResidencies(entry.getKey(), entry.getValue().residencies);
        }
        playerResidencies.clear();
        correctionOrder.clear();
        observationOrder.clear();
        return complete;
    }

    private boolean closeResidencies(
            ServerPlayer player,
            Map<ChunkPos, MinecraftRepresentationResidency> residencies
    ) {
        boolean complete = true;
        for (Map.Entry<ChunkPos, MinecraftRepresentationResidency> entry
                : residencies.entrySet()) {
            MinecraftRepresentationResidency residency = entry.getValue();
            observationOrder.remove(residency);
            endCorrectionAttempt(residency);
            if (residency.close()
                    == MinecraftRepresentationResidency.CleanupResult.FAILED) {
                recordCleanupFailure(player, entry.getKey(), residency);
                complete = false;
            }
        }
        residencies.clear();
        return complete;
    }

    private void recordCleanupFailure(
            ServerPlayer player,
            ChunkPos chunkPosition,
            MinecraftRepresentationResidency residency
    ) {
        for (FailedResidencyCleanup failure : failedResidencyCleanups) {
            if (failure.residency() == residency) {
                return;
            }
        }
        failedResidencyCleanups.add(new FailedResidencyCleanup(
                player,
                new ChunkPos(chunkPosition.x(), chunkPosition.z()),
                residency
        ));
    }

    private ServerPlayer requirePlayerInLevel(ServerPlayer player) {
        ServerPlayer requiredPlayer = Objects.requireNonNull(player, "player");
        if (requiredPlayer.level() != level) {
            throw new IllegalArgumentException("ServerPlayer belongs to another level");
        }
        return requiredPlayer;
    }

    private static ChunkPos immutableValidChunk(ChunkPos chunkPosition) {
        ChunkPos requiredChunk = Objects.requireNonNull(chunkPosition, "chunkPosition");
        if (!requiredChunk.isValid()) {
            throw new IllegalArgumentException("Invalid chunk: " + requiredChunk);
        }
        return new ChunkPos(requiredChunk.x(), requiredChunk.z());
    }

    private void requireActive() {
        if (state != State.ACTIVE) {
            throw new IllegalStateException("Level runtime is not active: " + state);
        }
    }

    private void requireServerThread() {
        if (!server.isSameThread()) {
            throw new IllegalStateException("Runtime must run on the server thread");
        }
    }

    public record FailedResidencyCleanup(
            ServerPlayer player,
            ChunkPos chunkPosition,
            MinecraftRepresentationResidency residency
    ) {
        public FailedResidencyCleanup {
            Objects.requireNonNull(player, "player");
            Objects.requireNonNull(chunkPosition, "chunkPosition");
            Objects.requireNonNull(residency, "residency");
            if (residency.state() != MinecraftRepresentationResidency.State.CLEANUP_FAILED) {
                throw new IllegalArgumentException("Residency cleanup did not fail");
            }
        }
    }

    public enum State {
        ACTIVE,
        FAILED,
        CLOSED
    }
}
