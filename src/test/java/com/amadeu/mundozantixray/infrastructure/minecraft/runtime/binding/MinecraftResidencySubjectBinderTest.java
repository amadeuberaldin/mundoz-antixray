package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.binding;

import com.amadeu.mundozantixray.domain.model.AuthoritativeInformationSubject;
import com.amadeu.mundozantixray.domain.model.BlockIdentity;
import com.amadeu.mundozantixray.infrastructure.minecraft.adapter.MinecraftProtectedSectionCandidate;
import com.amadeu.mundozantixray.infrastructure.minecraft.adapter.MinecraftSectionBlockPosition;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.binding.MinecraftResidencySubjectBinder.BindingFailure;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.binding.MinecraftResidencySubjectBinder.BindingFailureReason;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.binding.MinecraftResidencySubjectBinder.BindingSuccess;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.binding.MinecraftResidencySubjectBinder.BoundCandidate;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.binding.MinecraftResidencySubjectBinder.State;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.occurrence.MinecraftAuthoritativeOccurrenceTracker;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.ChunkPos;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.*;

class MinecraftResidencySubjectBinderTest {
    private static final ChunkPos CHUNK = new ChunkPos(2, -3);
    private static final int SECTION_Y = 4;

    static {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void completeBindingPreservesOrderAndConvertsCoordinates() {
        MinecraftAuthoritativeOccurrenceTracker tracker = tracker();
        MinecraftResidencySubjectBinder binder = binder(tracker);
        MinecraftProtectedSectionCandidate first = candidate(
                1, 2, 3, BlockIdentity.DIAMOND_ORE
        );
        MinecraftProtectedSectionCandidate second = candidate(
                15, 0, 0, BlockIdentity.GOLD_ORE
        );

        BindingSuccess success = success(binder.bindCompleteInventory(
                SECTION_Y,
                List.of(first, second)
        ));

        assertEquals(List.of(first, second), success.candidates().stream()
                .map(BoundCandidate::candidate)
                .toList());
        assertEquals(new BlockPos(33, 66, -45), success.candidates().get(0)
                .authoritativePosition());
        assertEquals(new BlockPos(47, 64, -48), success.candidates().get(1)
                .authoritativePosition());
        assertThrows(
                UnsupportedOperationException.class,
                () -> success.candidates().add(success.candidates().getFirst())
        );
    }

    @Test
    void repeatedBindingReusesInterestTokenAndSubject() {
        MinecraftAuthoritativeOccurrenceTracker tracker = tracker();
        MinecraftResidencySubjectBinder binder = binder(tracker);
        MinecraftProtectedSectionCandidate candidate = diamond();
        BoundCandidate first = only(binder.bindCompleteInventory(
                SECTION_Y,
                List.of(candidate)
        ));
        BoundCandidate second = only(binder.bindCompleteInventory(
                SECTION_Y,
                List.of(candidate)
        ));

        assertSame(first.occurrenceToken(), second.occurrenceToken());
        assertSame(first.subject(), second.subject());
        binder.close();
        assertTrue(tracker.query(first.authoritativePosition()).isEmpty());
    }

    @Test
    void separateResidenciesOwnInterestsAndDistinctSubjects() {
        MinecraftAuthoritativeOccurrenceTracker tracker = tracker();
        MinecraftResidencySubjectBinder firstBinder = binder(tracker);
        MinecraftResidencySubjectBinder secondBinder = binder(tracker);
        BoundCandidate first = only(firstBinder.bindCompleteInventory(
                SECTION_Y,
                List.of(diamond())
        ));
        BoundCandidate second = only(secondBinder.bindCompleteInventory(
                SECTION_Y,
                List.of(diamond())
        ));

        assertSame(first.occurrenceToken(), second.occurrenceToken());
        assertNotSame(first.subject(), second.subject());
        firstBinder.close();
        assertTrue(tracker.query(first.authoritativePosition()).isPresent());
        secondBinder.close();
        assertTrue(tracker.query(first.authoritativePosition()).isEmpty());
    }

    @Test
    void occurrenceChangeReplacesSubjectWithoutReacquiringInterest() {
        MinecraftAuthoritativeOccurrenceTracker tracker = tracker();
        MinecraftResidencySubjectBinder binder = binder(tracker);
        BoundCandidate diamond = only(binder.bindCompleteInventory(
                SECTION_Y,
                List.of(diamond())
        ));
        tracker.observeTransition(
                diamond.authoritativePosition(),
                Optional.of(BlockIdentity.DIAMOND_ORE),
                Optional.of(BlockIdentity.GOLD_ORE)
        );

        BoundCandidate gold = only(binder.bindCompleteInventory(
                SECTION_Y,
                List.of(candidate(1, 2, 3, BlockIdentity.GOLD_ORE))
        ));

        assertNotSame(diamond.occurrenceToken(), gold.occurrenceToken());
        assertNotSame(diamond.subject(), gold.subject());
        binder.close();
        assertTrue(tracker.query(gold.authoritativePosition()).isEmpty());
    }

    @Test
    void disappearanceRetainsInterestAndReappearanceGetsFreshSubject() {
        MinecraftAuthoritativeOccurrenceTracker tracker = tracker();
        MinecraftResidencySubjectBinder binder = binder(tracker);
        BoundCandidate original = only(binder.bindCompleteInventory(
                SECTION_Y,
                List.of(diamond())
        ));
        tracker.observeTransition(
                original.authoritativePosition(),
                Optional.of(BlockIdentity.DIAMOND_ORE),
                Optional.empty()
        );

        assertTrue(success(binder.bindCompleteInventory(
                SECTION_Y,
                List.of()
        )).candidates().isEmpty());
        assertTrue(tracker.query(original.authoritativePosition()).isPresent());
        tracker.observeTransition(
                original.authoritativePosition(),
                Optional.empty(),
                Optional.of(BlockIdentity.DIAMOND_ORE)
        );

        BoundCandidate recreated = only(binder.bindCompleteInventory(
                SECTION_Y,
                List.of(diamond())
        ));
        assertNotSame(original.subject(), recreated.subject());
    }

    @Test
    void staleCurrentStateFailsWithoutCreatingSubject() {
        MinecraftAuthoritativeOccurrenceTracker tracker = tracker();
        MinecraftResidencySubjectBinder binder = binder(tracker);
        BlockPos position = absolute(diamond());
        tracker.acquire(position, Optional.empty());

        BindingFailure failure = failure(binder.bindCompleteInventory(
                SECTION_Y,
                List.of(diamond())
        ));

        assertEquals(BindingFailureReason.TRACKER_INVALIDATED, failure.reason());
        assertEquals(State.FAILED, binder.state());
        tracker.release(position);
    }

    @Test
    void ownedCurrentEmptyAndIdentityMismatchFailAsStale() {
        MinecraftAuthoritativeOccurrenceTracker tracker = tracker();
        MinecraftResidencySubjectBinder binder = binder(tracker);
        BoundCandidate original = only(binder.bindCompleteInventory(
                SECTION_Y,
                List.of(diamond())
        ));
        tracker.observeTransition(
                original.authoritativePosition(),
                Optional.of(BlockIdentity.DIAMOND_ORE),
                Optional.empty()
        );

        assertEquals(
                BindingFailureReason.STALE_CANDIDATE,
                failure(binder.bindCompleteInventory(
                        SECTION_Y,
                        List.of(diamond())
                )).reason()
        );
        tracker.observeTransition(
                original.authoritativePosition(),
                Optional.empty(),
                Optional.of(BlockIdentity.GOLD_ORE)
        );
        assertEquals(
                BindingFailureReason.STALE_CANDIDATE,
                failure(binder.bindCompleteInventory(
                        SECTION_Y,
                        List.of(diamond())
                )).reason()
        );
        assertEquals(State.OPEN, binder.state());
    }

    @Test
    void trackerInvalidationAndMissingOwnedWatchPoisonBinder() {
        MinecraftAuthoritativeOccurrenceTracker tracker = tracker();
        MinecraftResidencySubjectBinder invalidatedBinder = binder(tracker);
        BoundCandidate bound = only(invalidatedBinder.bindCompleteInventory(
                SECTION_Y,
                List.of(diamond())
        ));
        tracker.invalidateChunk(CHUNK);
        assertFalse(invalidatedBinder.isCurrentBinding(bound));
        assertEquals(State.OPEN, invalidatedBinder.state());

        assertEquals(
                BindingFailureReason.TRACKER_INVALIDATED,
                failure(invalidatedBinder.bindCompleteInventory(
                        SECTION_Y,
                        List.of(diamond())
                )).reason()
        );
        assertEquals(State.FAILED, invalidatedBinder.state());
        assertFalse(invalidatedBinder.isCurrentBinding(bound));

        MinecraftAuthoritativeOccurrenceTracker otherTracker = tracker();
        MinecraftResidencySubjectBinder missingBinder = binder(otherTracker);
        BoundCandidate missing = only(missingBinder.bindCompleteInventory(
                SECTION_Y,
                List.of(diamond())
        ));
        otherTracker.release(missing.authoritativePosition());
        assertFalse(missingBinder.isCurrentBinding(missing));
        assertEquals(State.OPEN, missingBinder.state());
        assertEquals(
                BindingFailureReason.OWNED_WATCH_MISSING,
                failure(missingBinder.bindCompleteInventory(
                        SECTION_Y,
                        List.of(diamond())
                )).reason()
        );
        assertEquals(State.FAILED, missingBinder.state());
        invalidatedBinder.close();
        assertTrue(tracker.query(bound.authoritativePosition()).isEmpty());
    }

    @Test
    void failedBatchRollsBackOnlyNewAcquisitions() {
        MinecraftAuthoritativeOccurrenceTracker tracker = tracker();
        MinecraftResidencySubjectBinder binder = binder(tracker);
        BoundCandidate owned = only(binder.bindCompleteInventory(
                SECTION_Y,
                List.of(diamond())
        ));
        MinecraftProtectedSectionCandidate newCandidate = candidate(
                4, 5, 6, BlockIdentity.GOLD_ORE
        );
        MinecraftProtectedSectionCandidate staleCandidate = candidate(
                7, 8, 9, BlockIdentity.COAL_ORE
        );
        BlockPos stalePosition = absolute(staleCandidate);
        tracker.acquire(stalePosition, Optional.of(BlockIdentity.IRON_ORE));

        BindingFailure result = failure(binder.bindCompleteInventory(
                SECTION_Y,
                List.of(diamond(), newCandidate, staleCandidate)
        ));

        assertEquals(BindingFailureReason.TRACKER_INVALIDATED, result.reason());
        assertTrue(tracker.query(owned.authoritativePosition()).isPresent());
        assertTrue(tracker.query(absolute(newCandidate)).isEmpty());
        assertTrue(tracker.query(stalePosition).isPresent());
    }

    @Test
    void structuralFailuresOccurBeforeTrackerMutation() {
        MinecraftAuthoritativeOccurrenceTracker tracker = tracker();
        MinecraftResidencySubjectBinder binder = binder(tracker);
        MinecraftProtectedSectionCandidate candidate = diamond();
        List<MinecraftProtectedSectionCandidate> withNull = new ArrayList<>();
        withNull.add(null);

        assertThrows(
                IllegalArgumentException.class,
                () -> binder.bindCompleteInventory(
                        SECTION_Y,
                        List.of(candidate, candidate)
                )
        );
        assertThrows(
                NullPointerException.class,
                () -> binder.bindCompleteInventory(SECTION_Y, withNull)
        );
        assertThrows(
                IllegalArgumentException.class,
                () -> binder.bindCompleteInventory(Integer.MAX_VALUE, List.of(candidate))
        );
        assertTrue(tracker.query(absolute(candidate)).isEmpty());
    }

    @Test
    void closeIsIdempotentAndClosedOrFailedBinderCannotBind() {
        MinecraftAuthoritativeOccurrenceTracker tracker = tracker();
        MinecraftResidencySubjectBinder binder = binder(tracker);
        BoundCandidate bound = only(binder.bindCompleteInventory(
                SECTION_Y,
                List.of(diamond())
        ));

        binder.close();
        binder.close();

        assertEquals(State.CLOSED, binder.state());
        assertFalse(binder.isCurrentBinding(bound));
        assertTrue(tracker.query(bound.authoritativePosition()).isEmpty());
        assertEquals(
                BindingFailureReason.BINDER_UNUSABLE,
                failure(binder.bindCompleteInventory(
                        SECTION_Y,
                        List.of(diamond())
                )).reason()
        );
    }

    @Test
    void freshnessQueriesDoNotAcquireInterestOrAcceptAnotherBinderSnapshot() {
        MinecraftAuthoritativeOccurrenceTracker tracker = tracker();
        MinecraftResidencySubjectBinder first = binder(tracker);
        MinecraftResidencySubjectBinder second = binder(tracker);
        BoundCandidate firstSnapshot = only(first.bindCompleteInventory(SECTION_Y, List.of(diamond())));
        BoundCandidate secondSnapshot = only(second.bindCompleteInventory(SECTION_Y, List.of(diamond())));
        var before = tracker.query(firstSnapshot.authoritativePosition());

        assertSame(firstSnapshot.occurrenceToken(), secondSnapshot.occurrenceToken());
        assertTrue(first.isCurrentBinding(firstSnapshot));
        assertTrue(first.isCurrentBinding(firstSnapshot));
        assertFalse(first.isCurrentBinding(secondSnapshot));
        assertEquals(before, tracker.query(firstSnapshot.authoritativePosition()));
        assertThrows(NullPointerException.class, () -> first.isCurrentBinding(null));

        first.close();
        assertFalse(first.isCurrentBinding(firstSnapshot));
        assertTrue(second.isCurrentBinding(secondSnapshot));
        second.close();
        assertTrue(tracker.query(firstSnapshot.authoritativePosition()).isEmpty());
    }

    @Test
    void nullContractsAreRejected() {
        MinecraftAuthoritativeOccurrenceTracker tracker = tracker();

        assertThrows(
                NullPointerException.class,
                () -> new MinecraftResidencySubjectBinder(null, tracker)
        );
        assertThrows(
                NullPointerException.class,
                () -> new MinecraftResidencySubjectBinder(CHUNK, null)
        );
        assertThrows(
                NullPointerException.class,
                () -> binder(tracker).bindCompleteInventory(SECTION_Y, null)
        );
    }

    @Test
    void subjectConstructionFailureUnwindsKnownAcquisitionAndPreservesCommittedBinding() {
        var tracker = spy(tracker());
        var binder = binder(tracker);
        var committed = only(binder.bindCompleteInventory(SECTION_Y, List.of(diamond())));
        var added = candidate(4, 5, 6, BlockIdentity.GOLD_ORE);
        var failure = new IllegalStateException("injected subject construction failure");
        try (var subjects = mockStatic(AuthoritativeInformationSubject.class)) {
            subjects.when(AuthoritativeInformationSubject::create).thenThrow(failure);
            assertSame(failure, assertThrows(IllegalStateException.class, () ->
                    binder.bindCompleteInventory(SECTION_Y, List.of(diamond(), added))));
        }
        assertEquals(State.OPEN, binder.state());
        assertTrue(binder.isCurrentBinding(committed));
        assertTrue(tracker.query(absolute(added)).isEmpty());
        verify(tracker, times(1)).release(absolute(added));
        verify(tracker, never()).release(committed.authoritativePosition());
        binder.close();
        assertTrue(tracker.query(committed.authoritativePosition()).isEmpty());
    }

    @Test
    void completeResultConstructionFailureCannotPublishBindingsOrLoseInterests() {
        var tracker = spy(tracker());
        var binder = binder(tracker);
        var committed = only(binder.bindCompleteInventory(SECTION_Y, List.of(diamond())));
        var added = candidate(4, 5, 6, BlockIdentity.GOLD_ORE);
        try (var results = mockConstruction(BindingSuccess.class, (mock, context) -> {
            throw new IllegalStateException("injected immutable result construction failure");
        })) {
            assertThrows(RuntimeException.class, () ->
                    binder.bindCompleteInventory(SECTION_Y, List.of(diamond(), added)));
        }
        assertEquals(State.OPEN, binder.state());
        assertTrue(binder.isCurrentBinding(committed));
        assertTrue(tracker.query(absolute(added)).isEmpty());
        verify(tracker, times(1)).release(absolute(added));
        var next = only(binder.bindCompleteInventory(SECTION_Y, List.of(added)));
        assertTrue(binder.isCurrentBinding(next));
        binder.close();
        assertTrue(tracker.query(absolute(added)).isEmpty());
    }

    @Test
    void ambiguousLaterAcquisitionUnwindsOnlyEarlierKnownAcquisitions() {
        var tracker = spy(tracker());
        var binder = binder(tracker);
        var added = candidate(4, 5, 6, BlockIdentity.GOLD_ORE);
        // Another residency's valid interest is present before the ambiguous call.
        tracker.acquire(absolute(added), Optional.of(BlockIdentity.GOLD_ORE));
        doThrow(new IllegalStateException("injected unknown acquire outcome"))
                .when(tracker).acquire(eq(absolute(added)), any());
        assertThrows(IllegalStateException.class, () ->
                binder.bindCompleteInventory(SECTION_Y, List.of(diamond(), added)));
        assertEquals(State.FAILED, binder.state());
        assertEquals(Optional.of(absolute(added)), binder.ambiguousAcquisition());
        verify(tracker, times(1)).release(absolute(diamond()));
        verify(tracker, never()).release(absolute(added));
        assertEquals(BindingFailureReason.BINDER_UNUSABLE,
                failure(binder.bindCompleteInventory(SECTION_Y, List.of(diamond()))).reason());
        binder.close();
        binder.close();
        verify(tracker, never()).release(absolute(added));
        assertTrue(tracker.query(absolute(added)).isPresent());
        tracker.release(absolute(added));
        assertTrue(tracker.query(absolute(added)).isEmpty());
    }

    @Test
    void failedRollbackReleaseIsNeverRetriedByClose() {
        var tracker = spy(tracker());
        var binder = binder(tracker);
        doAnswer(call -> {
            call.callRealMethod();
            throw new IllegalStateException("injected exception after release");
        }).when(tracker).release(absolute(diamond()));
        try (var subjects = mockStatic(AuthoritativeInformationSubject.class)) {
            subjects.when(AuthoritativeInformationSubject::create)
                    .thenThrow(new IllegalStateException("injected local setup failure"));
            assertThrows(IllegalStateException.class, () ->
                    binder.bindCompleteInventory(SECTION_Y, List.of(diamond())));
        }
        assertEquals(State.FAILED, binder.state());
        binder.close();
        binder.close();
        verify(tracker, times(1)).release(absolute(diamond()));
        assertEquals(java.util.Set.of(absolute(diamond())), binder.uncertainReleases());
        assertTrue(tracker.query(absolute(diamond())).isEmpty());
        assertEquals(State.FAILED, binder.state());
    }

    @Test
    void fatalAcquisitionErrorIsNotCaughtAsRecoverableAmbiguity() {
        var tracker = spy(tracker());
        var binder = binder(tracker);
        var fatal = new AssertionError("injected fatal acquisition failure");
        doThrow(fatal).when(tracker).acquire(any(), any());
        assertSame(fatal, assertThrows(AssertionError.class, () ->
                binder.bindCompleteInventory(SECTION_Y, List.of(diamond()))));
        assertTrue(binder.ambiguousAcquisition().isEmpty());
        verify(tracker, never()).release(any());
    }

    private static MinecraftAuthoritativeOccurrenceTracker tracker() {
        return new MinecraftAuthoritativeOccurrenceTracker();
    }

    private static MinecraftResidencySubjectBinder binder(
            MinecraftAuthoritativeOccurrenceTracker tracker
    ) {
        return new MinecraftResidencySubjectBinder(CHUNK, tracker);
    }

    private static MinecraftProtectedSectionCandidate diamond() {
        return candidate(1, 2, 3, BlockIdentity.DIAMOND_ORE);
    }

    private static MinecraftProtectedSectionCandidate candidate(
            int x,
            int y,
            int z,
            BlockIdentity identity
    ) {
        return new MinecraftProtectedSectionCandidate(
                new MinecraftSectionBlockPosition(x, y, z),
                identity
        );
    }

    private static BlockPos absolute(MinecraftProtectedSectionCandidate candidate) {
        return new BlockPos(
                CHUNK.getBlockX(candidate.position().x()),
                SECTION_Y * 16 + candidate.position().y(),
                CHUNK.getBlockZ(candidate.position().z())
        );
    }

    private static BindingSuccess success(Object result) {
        return (BindingSuccess) result;
    }

    private static BindingFailure failure(Object result) {
        return (BindingFailure) result;
    }

    private static BoundCandidate only(Object result) {
        List<BoundCandidate> candidates = success(result).candidates();
        assertEquals(1, candidates.size());
        return candidates.getFirst();
    }
}
