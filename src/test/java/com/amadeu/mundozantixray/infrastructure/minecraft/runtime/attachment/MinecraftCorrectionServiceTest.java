package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment;

import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftRepresentationResidency;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;
import java.util.List;
import java.util.OptionalLong;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.CorrectionServiceFixture.*;
import static com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftCorrectionService.*;
import static com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftRepresentationResidency.CorrectionObligation.Scope.*;
import static com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftRepresentationResidency.CorrectionOutcome.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class MinecraftCorrectionServiceTest {
    private final CorrectionServiceFixture f = new CorrectionServiceFixture();
    // Test workloads only. These inputs are not production defaults or latency recommendations.
    private final StepBudget ample = new StepBudget(100, 200, 100, 100, 2, 100, 100, 100);

    @ParameterizedTest @ValueSource(booleans = {false, true})
    void immediateOutcomeIsStagedUntilNormalReturn(boolean success) {
        f.latch();
        var service = service((work, completion) -> {
            assertEquals(CompletionResult.STAGED, completion.complete(success ? SUCCESS : FAILURE));
            assertEquals(Set.of(A), f.residency.correctionObligation().positions());
            assertTrue(f.residency.correctionSummary().activeAttempt());
            return StartResult.ACCEPTED;
        });
        assertEquals(1, service.step(1, ample).attemptsStarted());
        assertEquals(success ? NONE : POSITIONS, f.residency.correctionObligation().scope());
        assertFalse(f.residency.correctionSummary().activeAttempt());
    }

    @ParameterizedTest @ValueSource(strings = {"relatch", "newPosition", "whole", "none"})
    void delayedSuccessClearsOnlyItsClaim(String later) {
        f.latch();
        AtomicReference<Completion> callback = new AtomicReference<>();
        var service = service((work, completion) -> { callback.set(completion); return StartResult.ACCEPTED; });
        service.step(1, ample);
        switch (later) {
            case "relatch" -> f.latch();
            case "newPosition" -> f.runtime.requireCorrection(f.player, f.residency, B);
            case "whole" -> f.runtime.requireWholeChunkCorrection(f.player, f.residency);
        }
        assertEquals(CompletionResult.APPLIED, callback.get().complete(SUCCESS));
        assertEquals(CompletionResult.STALE, callback.get().complete(FAILURE));
        switch (later) {
            case "relatch" -> assertEquals(Set.of(A), f.residency.correctionObligation().positions());
            case "newPosition" -> assertEquals(Set.of(B), f.residency.correctionObligation().positions());
            case "whole" -> assertEquals(WHOLE_CHUNK, f.residency.correctionObligation().scope());
            case "none" -> assertEquals(NONE, f.residency.correctionObligation().scope());
        }
    }

    @Test void delayedFailureAndStaleCallbackCannotClearRetry() {
        f.latch();
        var callbacks = new ArrayList<Completion>();
        var service = service((work, completion) -> { callbacks.add(completion); return StartResult.ACCEPTED; });
        service.step(1, ample);
        assertEquals(CompletionResult.APPLIED, callbacks.getFirst().complete(FAILURE));
        service.step(2, ample);
        assertEquals(CompletionResult.STALE, callbacks.getFirst().complete(SUCCESS));
        assertEquals(Set.of(A), f.residency.correctionObligation().positions());
        assertEquals(CompletionResult.APPLIED, callbacks.getLast().complete(SUCCESS));
        assertEquals(NONE, f.residency.correctionObligation().scope());
    }

    @Test void reentrantLatchSurvivesImmediateSuccess() {
        f.latch();
        service((work, completion) -> {
            completion.complete(SUCCESS);
            f.latch();
            return StartResult.ACCEPTED;
        }).step(1, ample);
        assertEquals(Set.of(A), f.residency.correctionObligation().positions());
    }

    @ParameterizedTest @ValueSource(booleans = {false, true})
    void exceptionAfterReportedSuccessCannotClearDebt(boolean fatal) {
        f.latch();
        Throwable failure = fatal ? new AssertionError("handoff") : new IllegalStateException("handoff");
        AtomicReference<Completion> callback = new AtomicReference<>();
        var service = service((work, completion) -> {
            callback.set(completion);
            completion.complete(SUCCESS);
            if (fatal) throw (AssertionError) failure;
            throw (IllegalStateException) failure;
        });
        assertSame(failure, assertThrows(Throwable.class, () -> service.step(1, ample)));
        assertEquals(Set.of(A), f.residency.correctionObligation().positions());
        assertEquals(fatal, f.residency.correctionSummary().activeAttempt());
        assertEquals(CompletionResult.STALE, callback.get().complete(SUCCESS));
        // The per-level step guard is released even on fatal failure.
        service((work, completion) -> StartResult.NOT_READY).step(2, ample);
    }

    @ParameterizedTest @ValueSource(strings = {"notReady", "rejected", "null", "contradictory"})
    void rejectedPreparationOrMalformedHandoffPreservesDebt(String result) {
        f.latch();
        var service = service((work, completion) -> {
            if (result.equals("contradictory")) completion.complete(SUCCESS);
            return switch (result) {
                case "null" -> null;
                case "notReady" -> StartResult.NOT_READY;
                default -> StartResult.PREPARATION_REJECTED;
            };
        });
        if (result.equals("null") || result.equals("contradictory")) {
            assertThrows(RuntimeException.class, () -> service.step(1, ample));
        } else {
            var report = service.step(1, ample);
            assertEquals(1, report.deferrals().get(result.equals("notReady")
                    ? Deferral.HANDOFF_NOT_READY : Deferral.PREPARATION_REJECTED));
        }
        assertEquals(Set.of(A), f.residency.correctionObligation().positions());
        assertFalse(f.residency.correctionSummary().activeAttempt());
    }

    @Test void callbackMustReturnToServerThread() {
        f.latch();
        AtomicReference<Completion> callback = new AtomicReference<>();
        service((work, completion) -> { callback.set(completion); return StartResult.ACCEPTED; }).step(1, ample);
        when(f.server.isSameThread()).thenReturn(false);
        assertThrows(IllegalStateException.class, () -> callback.get().complete(SUCCESS));
        assertEquals(Set.of(A), f.residency.correctionObligation().positions());
        when(f.server.isSameThread()).thenReturn(true);
        assertEquals(CompletionResult.APPLIED, callback.get().complete(SUCCESS));
    }

    @Test void exitReentryAndLateCallbackAreIndependent() {
        f.latch();
        AtomicReference<Completion> callback = new AtomicReference<>();
        service((work, completion) -> { callback.set(completion); return StartResult.ACCEPTED; }).step(1, ample);
        f.runtime.endResidency(f.player, CHUNK);
        var fresh = f.runtime.beginResidency(f.player, CHUNK);
        f.runtime.requireCorrection(f.player, fresh, B);
        assertEquals(CompletionResult.STALE, callback.get().complete(SUCCESS));
        assertEquals(Set.of(B), fresh.correctionObligation().positions());
        assertEquals(ENDED, f.residency.correctionObligation().scope());
    }

    @Test void nestedServiceEvenFromAnotherInstanceIsRejectedWithoutDroppingClaim() {
        f.latch();
        var other = service((work, completion) -> StartResult.ACCEPTED);
        var service = service((work, completion) -> {
            completion.complete(SUCCESS);
            other.step(1, ample);
            return StartResult.ACCEPTED;
        });
        assertThrows(IllegalStateException.class, () -> service.step(1, ample));
        assertEquals(Set.of(A), f.residency.correctionObligation().positions());
        assertFalse(f.residency.correctionSummary().activeAttempt());
    }

    @Test void nonLoadingRecoveryNeedsNoNewLatchAndCannotReopenTerminalCapability() {
        f.runtime.invalidateAndPoisonChunk(CHUNK);
        when(f.cache.getChunkNow(CHUNK.x(), CHUNK.z())).thenReturn(null);
        var service = successful();
        var first = service.step(1, ample);
        assertEquals(1, first.deferrals().get(Deferral.CHUNK_UNAVAILABLE));
        assertEquals(WHOLE_CHUNK, f.residency.correctionObligation().scope());
        f.available(CHUNK); // A replacement FULL object is allowed for terminal correction.
        assertEquals(1, service.step(2, ample).wholeChunkAttempts());
        assertEquals(NONE, f.residency.correctionObligation().scope());
        assertEquals(MinecraftRepresentationResidency.State.VISIBLE_ONLY, f.residency.state());
        assertTrue(f.residency.protectedState().isEmpty());
    }

    @Test void unknownAgeDeadlineAndRetryAreConservativeWithoutContainment() {
        f.latch();
        var service = service((work, completion) -> { completion.complete(FAILURE); return StartResult.ACCEPTED; });
        var first = service.step(8, ample);
        assertEquals(1, first.unknownAgeExamined());
        assertEquals(1, first.dueExamined());
        assertEquals(0, first.overdueExamined());
        var timing = f.residency.correctionSummary().timing().orElseThrow();
        assertTrue(timing.requiredSince().isEmpty());
        assertEquals(8, timing.deadline());
        var second = service.step(9, ample);
        assertEquals(1, second.overdueExamined());
        assertEquals(timing, f.residency.correctionSummary().timing().orElseThrow());
        assertEquals(MinecraftRepresentationResidency.State.OPEN_PROTECTED, f.residency.state());
        assertFalse(second.examinationCoverageComplete());
        assertThrows(IllegalArgumentException.class, () -> service.step(7, ample));
    }

    @Test void suppliedUrgencyCanShortenButNotPostponeKnownDeadline() {
        f.runtime.requireCorrection(f.player, f.residency, A,
                new MinecraftRepresentationResidency.CorrectionTiming(OptionalLong.of(1), 10));
        AtomicInteger deadline = new AtomicInteger(100);
        var service = new MinecraftCorrectionService(f.runtime, new ServicePolicy((now, work) -> deadline.get(), 1, 1),
                (work, completion) -> StartResult.NOT_READY);
        service.step(2, ample);
        assertEquals(10, f.residency.correctionSummary().timing().orElseThrow().deadline());
        deadline.set(3);
        service.step(3, ample);
        assertEquals(3, f.residency.correctionSummary().timing().orElseThrow().deadline());
    }

    @Test void oneScarceAttemptPerStepRotatesPlayersInsteadOfRestartingAtFirst() {
        var players = List.of(f.player, f.player(), f.player());
        for (int i = 0; i < players.size(); i++) {
            var r = i == 0 ? f.residency : f.runtime.beginResidency(players.get(i), CHUNK);
            f.runtime.requireWholeChunkCorrection(players.get(i), r);
        }
        var seen = new ArrayList<Object>();
        var service = service((work, completion) -> {
            seen.add(work.player()); completion.complete(FAILURE); return StartResult.ACCEPTED;
        });
        var budget = new StepBudget(3, 3, 3, 0, 0, 3, 1, 1);
        for (int i = 0; i < 6; i++) assertEquals(1, service.step(i, budget).attemptsStarted());
        assertEquals(List.of(players.get(0), players.get(1), players.get(2), players.get(0), players.get(1), players.get(2)), seen);
    }

    @Test void boundedDeadlinePreferenceYieldsMandatoryFairTurnsUnderUrgentRelatching() {
        var old = f.residency;
        var urgentChunk = new ChunkPos(3, -3);
        var urgent = f.runtime.beginResidency(f.player, urgentChunk);
        f.available(urgentChunk);
        f.runtime.requireWholeChunkCorrection(f.player, old, timing(100));
        f.runtime.requireWholeChunkCorrection(f.player, urgent, timing(0));
        var seen = new ArrayList<MinecraftRepresentationResidency>();
        var service = new MinecraftCorrectionService(f.runtime, new ServicePolicy(
                (now, work) -> work.residency() == urgent ? 0 : 100, 2, 2), (work, completion) -> {
            seen.add(work.residency());
            f.runtime.requireWholeChunkCorrection(f.player, work.residency());
            completion.complete(SUCCESS);
            return StartResult.ACCEPTED;
        });
        for (int i = 0; i < 6; i++) service.step(i, ample);
        assertEquals(List.of(urgent, urgent, old, urgent, urgent, old), seen);
    }

    @Test void repeatedlyUnavailableUrgentWorkCannotConsumeEveryReadinessOpportunity() {
        f.runtime.requireWholeChunkCorrection(f.player, f.residency, timing(0));
        when(f.cache.getChunkNow(CHUNK.x(), CHUNK.z())).thenReturn(null);
        var position = new ChunkPos(3, -3);
        var ready = f.runtime.beginResidency(f.player, position);
        f.available(position);
        f.runtime.requireWholeChunkCorrection(f.player, ready, timing(100));
        var service = new MinecraftCorrectionService(f.runtime, new ServicePolicy(
                (now, work) -> work.residency() == ready ? 100 : 0, 2, 2), (work, completion) -> {
            assertSame(ready, work.residency()); completion.complete(SUCCESS); return StartResult.ACCEPTED;
        });
        var budget = new StepBudget(1, 2, 1, 0, 0, 1, 1, 1);
        for (int i = 0; i < 3; i++) service.step(i, budget);
        assertEquals(NONE, ready.correctionObligation().scope());
        assertEquals(WHOLE_CHUNK, f.residency.correctionObligation().scope());
    }

    @Test void wholeChunkDoesNotRequirePositionBudgetOrFitInsidePositionBatch() {
        f.latch();
        var whole = f.runtime.beginResidency(f.player, new ChunkPos(3, -3));
        f.available(whole.chunkPosition());
        f.runtime.requireWholeChunkCorrection(f.player, whole);
        var service = new MinecraftCorrectionService(f.runtime, new ServicePolicy((now, work) -> now, 1, 0),
                (work, completion) -> { completion.complete(SUCCESS); return StartResult.ACCEPTED; });
        var budget = new StepBudget(1, 1, 1, 0, 0, 1, 1, 1);
        service.step(0, budget);
        service.step(1, budget);
        assertEquals(NONE, whole.correctionObligation().scope());
        assertEquals(Set.of(A), f.residency.correctionObligation().positions());
    }

    @Test void wholeChunkStormIsBoundedAndEveryRecipientGetsOpportunities() {
        var residencies = new ArrayList<MinecraftRepresentationResidency>();
        residencies.add(f.residency);
        f.runtime.requireWholeChunkCorrection(f.player, f.residency);
        for (int i = 1; i < 24; i++) {
            var player = f.player();
            var r = f.runtime.beginResidency(player, CHUNK);
            residencies.add(r);
            f.runtime.requireWholeChunkCorrection(player, r);
        }
        var service = successful();
        var budget = new StepBudget(4, 4, 4, 0, 0, 3, 3, 3);
        for (int i = 0; i < 8; i++) {
            var report = service.step(i, budget);
            assertEquals(3, report.attemptsStarted());
            assertTrue(report.residenciesExamined() <= 4);
            assertTrue(report.readinessChecks() <= 4);
        }
        assertTrue(residencies.stream().allMatch(r -> r.correctionObligation().scope() == NONE));
    }

    @Test void boundedMembershipReconciliationFindsWorkWithoutEnqueueNotification() {
        for (int i = 0; i < 7; i++) {
            var r = f.runtime.beginResidency(f.player, new ChunkPos(i + 3, -3));
            f.available(r.chunkPosition());
            if (i == 6) f.runtime.requireWholeChunkCorrection(f.player, r);
        }
        var count = new AtomicInteger();
        var service = new MinecraftCorrectionService(f.runtime, new ServicePolicy((now, work) -> now, 1, 0),
                (work, completion) -> { count.incrementAndGet(); completion.complete(SUCCESS); return StartResult.ACCEPTED; });
        for (int i = 0; i < 8; i++) assertTrue(service.step(i, ample).residenciesExamined() <= 1);
        assertEquals(1, count.get());
    }

    @Test void inflightAndPositionBudgetsPreserveUnselectedWork() {
        f.latch();
        f.runtime.requireCorrection(f.player, f.residency, B);
        var callbacks = new ArrayList<Completion>();
        var service = service((work, completion) -> { callbacks.add(completion); return StartResult.ACCEPTED; });
        var budget = new StepBudget(1, 1, 1, 1, 1, 0, 1, 1);
        assertEquals(1, service.step(1, budget).positionsClaimed());
        assertEquals(Set.of(A, B), f.residency.correctionObligation().positions());
        assertEquals(0, service.step(2, budget).attemptsStarted());
        callbacks.getFirst().complete(SUCCESS);
        assertEquals(Set.of(B), f.residency.correctionObligation().positions());
        assertEquals(1, service.step(3, budget).positionsClaimed());
    }

    @Test void multiplayerCompletionAndExitDoNotCrossRecipientBoundaries() {
        f.latch();
        var other = f.player();
        var r = f.runtime.beginResidency(other, CHUNK);
        f.runtime.requireCorrection(other, r, A, timing(5));
        var callbacks = new ArrayList<Completion>();
        service((work, completion) -> { callbacks.add(completion); return StartResult.ACCEPTED; }).step(1, ample);
        callbacks.getFirst().complete(SUCCESS);
        assertEquals(NONE, f.residency.correctionObligation().scope());
        assertEquals(Set.of(A), r.correctionObligation().positions());
        f.runtime.endResidency(f.player, CHUNK);
        assertEquals(CompletionResult.APPLIED, callbacks.getLast().complete(FAILURE));
        assertEquals(Set.of(A), r.correctionObligation().positions());
        assertEquals(5, r.correctionSummary().timing().orElseThrow().deadline());
    }

    @Test void urgencyExceptionPreservesUnclaimedWork() {
        f.latch();
        var failure = new IllegalStateException("policy");
        var service = new MinecraftCorrectionService(f.runtime, new ServicePolicy((now, work) -> { throw failure; }, 1, 1),
                (work, completion) -> { fail("handoff"); return StartResult.ACCEPTED; });
        assertSame(failure, assertThrows(IllegalStateException.class, () -> service.step(1, ample)));
        assertEquals(Set.of(A), f.residency.correctionObligation().positions());
        assertFalse(f.residency.correctionSummary().activeAttempt());
    }

    @Test void delayedInFlightLimitPreservesOtherPlayersNextTurn() {
        f.latch();
        var other = f.player();
        var r = f.runtime.beginResidency(other, CHUNK);
        f.runtime.requireCorrection(other, r, A);
        var seen = new ArrayList<Object>();
        var callbacks = new ArrayList<Completion>();
        var service = service((work, completion) -> {
            seen.add(work.player()); callbacks.add(completion); return StartResult.ACCEPTED;
        });
        var budget = new StepBudget(2, 2, 2, 10, 1, 2, 2, 1);
        service.step(1, budget);
        assertEquals(1, seen.size());
        assertTrue(service.step(2, budget).capacityLimits().contains(Capacity.IN_FLIGHT));
        f.latch();
        callbacks.getFirst().complete(SUCCESS);
        service.step(3, budget);
        assertEquals(List.of(f.player, other), seen);
        assertEquals(Set.of(A), f.residency.correctionObligation().positions());
    }

    @Test void membershipRemovalDuringHandoffCannotCauseSameStepRetry() {
        f.latch();
        var other = f.player();
        f.runtime.beginResidency(other, CHUNK);
        var calls = new AtomicInteger();
        var service = service((work, completion) -> {
            calls.incrementAndGet();
            f.runtime.closeAllForPlayerIncarnation(other);
            completion.complete(FAILURE);
            return StartResult.ACCEPTED;
        });
        service.step(1, ample);
        assertEquals(1, calls.get());
    }

    @Test void zeroBudgetsReportLimitsWithoutRemovingWorkOrChangingCapability() {
        f.latch();
        var report = successful().step(1, new StepBudget(1, 0, 1, 1, 1, 1, 1, 1));
        assertEquals(0, report.attemptsStarted());
        assertTrue(report.capacityLimits().contains(Capacity.EXAMINATION));
        assertEquals(Set.of(A), f.residency.correctionObligation().positions());
        assertEquals(MinecraftRepresentationResidency.State.OPEN_PROTECTED, f.residency.state());
    }

    private MinecraftCorrectionService service(CorrectionHandoff handoff) {
        return new MinecraftCorrectionService(f.runtime, new ServicePolicy((now, work) -> 1000, 8, 2), handoff);
    }
    private MinecraftCorrectionService successful() {
        return service((work, completion) -> { completion.complete(SUCCESS); return StartResult.ACCEPTED; });
    }
    private static MinecraftRepresentationResidency.CorrectionTiming timing(long deadline) {
        return new MinecraftRepresentationResidency.CorrectionTiming(OptionalLong.of(0), deadline);
    }
}
