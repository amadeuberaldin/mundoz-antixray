package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment;

import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftRepresentationResidency;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftRepresentationResidency.CorrectionAttempt;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftRepresentationResidency.CorrectionOutcome;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftRepresentationResidency.CorrectionSummary;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftServerLevelRepresentationRuntime;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import static com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftRepresentationResidency.CorrectionObligation.Scope.*;

/**
 * Manually driven, disconnected correction selection with a supplied handoff. There are no
 * production callers or default policy values. Supplied values are experimental inputs,
 * not validated AntiXray configuration. The handoff owns disclosure and packet delivery;
 * selection reports alone do not establish either.
 */
public final class MinecraftCorrectionService {
    private final MinecraftServerLevelRepresentationRuntime runtime;
    private final MinecraftCorrectionReadiness readiness;
    private final ServicePolicy policy;
    private final CorrectionHandoff handoff;

    public MinecraftCorrectionService(MinecraftServerLevelRepresentationRuntime runtime,
                                      ServicePolicy policy, CorrectionHandoff handoff) {
        this.runtime = Objects.requireNonNull(runtime, "runtime");
        this.readiness = new MinecraftCorrectionReadiness(runtime);
        this.policy = Objects.requireNonNull(policy, "policy");
        this.handoff = Objects.requireNonNull(handoff, "handoff");
    }

    public StepReport step(long now, StepBudget budget) {
        Objects.requireNonNull(budget, "budget");
        readiness.healthy();
        runtime.beginCorrectionStep(now);
        try {
            var counts = new Counts();
            int players = runtime.correctionPlayerCount();
            int turns = Math.min(players, budget.playerTurns());
            Set<ServerPlayer> visited = Collections.newSetFromMap(new IdentityHashMap<>());
            for (int turn = 0; turn < turns; turn++) {
                // Stop before advancing another player when this step cannot give it a turn.
                // Otherwise a full traversal under a scarce budget would always favor the first player.
                if (counts.attempts == budget.attemptsStarted()) {
                    counts.limited.add(Capacity.ATTEMPTS);
                    break;
                }
                if (runtime.activeCorrectionAttempts() >= budget.maximumInFlight()) {
                    counts.limited.add(Capacity.IN_FLIGHT);
                    break;
                }
                if (counts.readiness == budget.readinessChecks()) {
                    counts.limited.add(Capacity.READINESS);
                    break;
                }
                if (counts.positions > 0 && counts.positions == budget.positionsClaimed()) {
                    counts.limited.add(Capacity.POSITIONS);
                    break;
                }
                if (counts.whole > 0 && counts.whole == budget.wholeChunkAttempts()) {
                    counts.limited.add(Capacity.WHOLE_CHUNK);
                    break;
                }
                int remaining = budget.residenciesExamined() - counts.examined;
                if (remaining == 0) {
                    counts.limited.add(Capacity.EXAMINATION);
                    break;
                }
                var selectedTurn = runtime.nextCorrectionTurn(Math.min(policy.lookahead(), remaining));
                if (selectedTurn.isEmpty()) break;
                counts.turns++;
                var membership = selectedTurn.orElseThrow();
                // Reentrant membership removal must not give a player a second attempt this step.
                if (!visited.add(membership.player())) break;
                boolean fair = membership.deadlineSelections() >= policy.maximumDeadlineSelections();
                var candidates = new ArrayList<Candidate>();
                for (var residency : membership.residencies()) {
                    counts.examined++;
                    if (!readiness.current(membership.player(), residency)) continue;
                    var summary = residency.correctionSummary();
                    if (summary.scope() == NONE) {
                        runtime.rotateCorrectionResidency(membership.player(), residency);
                        continue;
                    }
                    long deadline = policy.urgency().deadline(now,
                            new SchedulingView(membership.player(), residency, summary));
                    if (!readiness.current(membership.player(), residency)) continue;
                    runtime.examineCorrection(membership.player(), residency, now, deadline);
                    summary = residency.correctionSummary();
                    if (summary.scope() == NONE) continue;
                    var timing = summary.timing().orElseThrow();
                    if (timing.requiredSince().isEmpty()) counts.unknownAge++;
                    if (now >= timing.deadline()) counts.due++;
                    if (now > timing.deadline()) counts.overdue++;
                    if (summary.activeAttempt()) {
                        counts.defer(Deferral.ACTIVE_ATTEMPT);
                        runtime.rotateCorrectionResidency(membership.player(), residency);
                        continue;
                    }
                    candidates.add(new Candidate(residency, timing.deadline()));
                }
                // Sort only the bounded window. Stable ties preserve membership rotation.
                if (!fair) candidates.sort(Comparator.comparingLong(Candidate::deadline));
                boolean preferenceRecorded = false;
                for (Candidate candidate : candidates) {
                    var residency = candidate.residency();
                    var summary = residency.correctionSummary();
                    if (!capacity(summary, budget, counts)) {
                        runtime.rotateCorrectionResidency(membership.player(), residency);
                        continue;
                    }
                    if (counts.readiness == budget.readinessChecks()) {
                        counts.limited.add(Capacity.READINESS);
                        break;
                    }
                    counts.readiness++;
                    // An unavailable preferred candidate also consumes this turn's preference.
                    if (!preferenceRecorded) {
                        runtime.recordCorrectionSelection(membership.player(), fair);
                        preferenceRecorded = true;
                    }
                    var ready = readiness.check(membership.player(), residency);
                    if (ready != MinecraftCorrectionReadiness.Result.READY) {
                        counts.defer(switch (ready) {
                            case ENDED -> Deferral.ENDED;
                            case CONNECTION_UNAVAILABLE -> Deferral.CONNECTION_UNAVAILABLE;
                            case CHUNK_UNAVAILABLE -> Deferral.CHUNK_UNAVAILABLE;
                            case READY -> throw new AssertionError("handled above");
                        });
                        runtime.rotateCorrectionResidency(membership.player(), residency);
                        continue;
                    }
                    summary = residency.correctionSummary();
                    if (!capacity(summary, budget, counts)) {
                        runtime.rotateCorrectionResidency(membership.player(), residency);
                        continue;
                    }
                    int limit = Math.min(budget.positionsPerAttempt(), budget.positionsClaimed() - counts.positions);
                    var claim = runtime.claimCorrection(membership.player(), residency, limit);
                    if (claim.isEmpty()) continue;
                    var attempt = claim.orElseThrow();
                    counts.attempts++;
                    if (attempt.scope().scope() == WHOLE_CHUNK) counts.whole++;
                    else counts.positions += attempt.scope().positions().size();
                    runtime.rotateCorrectionResidency(membership.player(), residency);
                    invoke(membership.player(), residency, attempt, counts);
                    break; // At most one attempt for this player's turn; no same-step retry.
                }
            }
            if (counts.turns < players) counts.limited.add(Capacity.PLAYER_TURNS);
            // A bounded step reports examined work only, never a global absence of overdue debt.
            return counts.report();
        } finally {
            runtime.endCorrectionStep();
        }
    }

    private boolean capacity(CorrectionSummary summary, StepBudget budget, Counts counts) {
        if (summary.scope() == NONE || summary.scope() == ENDED || summary.activeAttempt()) return false;
        if (counts.attempts >= budget.attemptsStarted()) {
            counts.limited.add(Capacity.ATTEMPTS);
            return false;
        }
        if (runtime.activeCorrectionAttempts() >= budget.maximumInFlight()) {
            counts.limited.add(Capacity.IN_FLIGHT);
            return false;
        }
        if (summary.pendingScope() == WHOLE_CHUNK) {
            if (counts.whole < budget.wholeChunkAttempts()) return true;
            counts.limited.add(Capacity.WHOLE_CHUNK);
        } else {
            if (counts.positions < budget.positionsClaimed() && budget.positionsPerAttempt() > 0) return true;
            counts.limited.add(Capacity.POSITIONS);
        }
        return false;
    }

    private void invoke(ServerPlayer player, MinecraftRepresentationResidency residency,
                        CorrectionAttempt attempt, Counts counts) {
        var completion = new Receipt(player, residency, attempt);
        boolean returned = false;
        try {
            if (!readiness.current(player, residency)) return;
            StartResult result = Objects.requireNonNull(handoff.begin(
                    new AttemptView(player, residency, attempt), completion), "handoff result");
            if (result != StartResult.ACCEPTED && completion.staged != null) {
                throw new IllegalStateException("Rejected handoff also reported completion");
            }
            returned = true;
            completion.armed = true;
            if (result != StartResult.ACCEPTED) {
                counts.defer(result == StartResult.NOT_READY ? Deferral.HANDOFF_NOT_READY : Deferral.PREPARATION_REJECTED);
                completion.complete(CorrectionOutcome.FAILURE);
            } else if (completion.staged != null) {
                completion.complete(completion.staged);
            }
        } catch (RuntimeException failure) {
            // A synchronous reported success has not been applied if begin itself threw.
            if (!returned) {
                completion.staged = null;
                completion.armed = true;
                try {
                    completion.complete(CorrectionOutcome.FAILURE);
                } catch (RuntimeException cleanupFailure) {
                    if (cleanupFailure != failure) failure.addSuppressed(cleanupFailure);
                }
            }
            throw failure;
        } finally {
            // Fatal Errors escape unchanged. An unresolved claim remains outstanding,
            // and a callback from the failed invocation cannot subsequently clear it.
            if (!returned) completion.cancelled = true;
        }
    }

    private final class Receipt implements Completion {
        private final ServerPlayer player;
        private final MinecraftRepresentationResidency residency;
        private final CorrectionAttempt attempt;
        private CorrectionOutcome staged;
        private boolean armed;
        private boolean finished;
        private boolean cancelled;

        private Receipt(ServerPlayer player, MinecraftRepresentationResidency residency, CorrectionAttempt attempt) {
            this.player = player;
            this.residency = residency;
            this.attempt = attempt;
        }

        @Override
        public CompletionResult complete(CorrectionOutcome outcome) {
            Objects.requireNonNull(outcome, "outcome");
            if (!runtime.level().getServer().isSameThread()) {
                throw new IllegalStateException("Completion must return to the server thread");
            }
            if (finished || cancelled || residency.correctionSummary().scope() == ENDED) return CompletionResult.STALE;
            if (!armed) {
                if (staged != null) return CompletionResult.STALE;
                staged = outcome;
                return CompletionResult.STAGED;
            }
            if (!readiness.current(player, residency)) return CompletionResult.STALE;
            boolean applied = runtime.completeCorrection(player, residency, attempt, outcome);
            finished = true;
            return applied ? CompletionResult.APPLIED : CompletionResult.STALE;
        }
    }

    /** No default values: all fields are experimental service-policy inputs. */
    public record ServicePolicy(UrgencyPolicy urgency, int lookahead, int maximumDeadlineSelections) {
        public ServicePolicy {
            Objects.requireNonNull(urgency, "urgency");
            if (lookahead <= 0 || maximumDeadlineSelections < 0) throw new IllegalArgumentException("Invalid selection policy");
        }
    }

    @FunctionalInterface
    public interface UrgencyPolicy {
        /** Read-only, bounded scheduling computation. Returns an absolute service-time deadline. */
        long deadline(long now, SchedulingView work);
    }

    public record SchedulingView(ServerPlayer player, MinecraftRepresentationResidency residency,
                                 CorrectionSummary summary) { }

    public record StepBudget(int playerTurns, int residenciesExamined, int readinessChecks, int positionsClaimed,
                             int positionsPerAttempt, int wholeChunkAttempts, int attemptsStarted, int maximumInFlight) {
        public StepBudget {
            if (playerTurns < 0 || residenciesExamined < 0 || readinessChecks < 0 || positionsClaimed < 0
                    || positionsPerAttempt < 0 || wholeChunkAttempts < 0 || attemptsStarted < 0 || maximumInFlight < 0) {
                throw new IllegalArgumentException("Negative service budget");
            }
        }
    }

    @FunctionalInterface
    public interface CorrectionHandoff {
        StartResult begin(AttemptView work, Completion completion);
    }

    public record AttemptView(ServerPlayer player, MinecraftRepresentationResidency residency, CorrectionAttempt attempt) { }

    @FunctionalInterface
    public interface Completion {
        CompletionResult complete(CorrectionOutcome outcome);
    }

    public enum StartResult { ACCEPTED, NOT_READY, PREPARATION_REJECTED }
    public enum CompletionResult { STAGED, APPLIED, STALE }
    public enum Deferral { ACTIVE_ATTEMPT, ENDED, CONNECTION_UNAVAILABLE, CHUNK_UNAVAILABLE, HANDOFF_NOT_READY, PREPARATION_REJECTED }
    public enum Capacity { PLAYER_TURNS, EXAMINATION, READINESS, POSITIONS, WHOLE_CHUNK, ATTEMPTS, IN_FLIGHT }

    public record StepReport(int playerTurns, int residenciesExamined, int readinessChecks, int positionsClaimed,
                             int wholeChunkAttempts, int attemptsStarted, int dueExamined, int overdueExamined,
                             int unknownAgeExamined, Map<Deferral, Integer> deferrals, Set<Capacity> capacityLimits) {
        public StepReport {
            deferrals = Map.copyOf(deferrals);
            capacityLimits = Set.copyOf(capacityLimits);
        }
        /** This report never implies a complete level-wide timing audit. */
        public boolean examinationCoverageComplete() { return false; }
    }

    private record Candidate(MinecraftRepresentationResidency residency, long deadline) { }

    private static final class Counts {
        private int turns, examined, readiness, positions, whole, attempts, due, overdue, unknownAge;
        private final Map<Deferral, Integer> deferrals = new EnumMap<>(Deferral.class);
        private final Set<Capacity> limited = EnumSet.noneOf(Capacity.class);
        private void defer(Deferral reason) { deferrals.merge(reason, 1, Integer::sum); }
        private StepReport report() {
            return new StepReport(turns, examined, readiness, positions, whole, attempts, due, overdue, unknownAge,
                    deferrals, limited);
        }
    }
}
