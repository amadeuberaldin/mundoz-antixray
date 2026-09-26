package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment;

import com.amadeu.mundozantixray.domain.model.BlockIdentity;
import com.amadeu.mundozantixray.infrastructure.minecraft.adapter.MinecraftProtectedSectionCandidate;
import com.amadeu.mundozantixray.infrastructure.minecraft.adapter.MinecraftSectionBlockPosition;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftRepresentationAvailabilityCoordinator.Result;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftRepresentationRuntimeAttachment.State;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.binding.MinecraftResidencySubjectBinder;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.binding.MinecraftResidencySubjectBinder.BindingSuccess;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.occurrence.MinecraftAuthoritativeOccurrenceTracker;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftRepresentationResidency;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftServerLevelRepresentationRuntime;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftServerRepresentationRuntime;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;

import static com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftRepresentationResidency.CorrectionObligation.Scope.*;
import static net.minecraft.server.level.FullChunkStatus.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class MinecraftRepresentationAvailabilityCoordinatorTest {
    static {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static final ChunkPos CHUNK = new ChunkPos(2, -3);
    private final MinecraftRepresentationAvailabilityCoordinator coordinator =
            new MinecraftRepresentationAvailabilityCoordinator();

    static Stream<Arguments> transitions() {
        return Arrays.stream(FullChunkStatus.values()).flatMap(oldStatus ->
                Arrays.stream(FullChunkStatus.values()).map(newStatus -> Arguments.of(oldStatus, newStatus)));
    }

    @ParameterizedTest
    @MethodSource("transitions")
    void classifiesEveryMappedStatusPair(FullChunkStatus oldStatus, FullChunkStatus newStatus) {
        Fixture f = fixture(State.ACTIVE);
        var residency = f.runtime.beginResidency(f.player, CHUNK);
        // Explicit enum membership makes the expected result independent of the production predicate.
        boolean loss = List.of(FULL, BLOCK_TICKING, ENTITY_TICKING).contains(oldStatus)
                && newStatus == INACCESSIBLE;
        assertEquals(loss ? Result.CHUNK_POISONED : Result.NO_AVAILABILITY_LOSS,
                coordinator.onFullStatusTransition(f.level, CHUNK, oldStatus, newStatus));
        assertEquals(loss ? MinecraftRepresentationResidency.State.VISIBLE_ONLY
                : MinecraftRepresentationResidency.State.OPEN_PROTECTED, residency.state());
        assertSame(residency, f.runtime.findResidency(f.player, CHUNK).orElseThrow());
        assertHealthy(f);
        verify(f.level, never()).getChunkSource();
        verify(f.server, never()).getPlayerList();
        verify(f.root, never()).registerLevel(any());
    }

    @Test
    void lossInvalidatesEveryPlayersBindingInOnlyTheExactLevelAndChunk() {
        Fixture f = fixture(State.ACTIVE);
        var first = f.runtime.beginResidency(f.player, CHUNK);
        ServerPlayer secondPlayer = player(f.level);
        var second = f.runtime.beginResidency(secondPlayer, CHUNK);
        var otherChunk = f.runtime.beginResidency(f.player, new ChunkPos(3, -3));
        ServerLevel otherLevel = level(f.server);
        var otherRuntime = f.root.registerLevel(otherLevel);
        var other = otherRuntime.beginResidency(player(otherLevel), CHUNK);
        var firstBinder = first.protectedState().orElseThrow().subjectBinder();
        var secondBinder = second.protectedState().orElseThrow().subjectBinder();
        var oldFirst = bind(first);
        var oldSecond = bind(second);
        var otherBinding = bind(other);
        assertSame(oldFirst.occurrenceToken(), oldSecond.occurrenceToken());

        assertEquals(Result.CHUNK_POISONED, loss(f));
        assertFalse(firstBinder.isCurrentBinding(oldFirst));
        assertFalse(secondBinder.isCurrentBinding(oldSecond));
        assertEquals(MinecraftResidencySubjectBinder.State.CLOSED, firstBinder.state());
        assertEquals(MinecraftResidencySubjectBinder.State.CLOSED, secondBinder.state());
        assertEquals(WHOLE_CHUNK, first.correctionObligation().scope());
        assertEquals(WHOLE_CHUNK, second.correctionObligation().scope());
        assertEquals(NONE, otherChunk.correctionObligation().scope());
        assertEquals(NONE, other.correctionObligation().scope());
        assertTrue(first.protectedState().isEmpty());
        assertTrue(second.protectedState().isEmpty());
        assertSame(first, f.runtime.findResidency(f.player, CHUNK).orElseThrow());
        assertSame(second, f.runtime.findResidency(secondPlayer, CHUNK).orElseThrow());
        assertTrue(otherChunk.protectedState().isPresent());
        assertTrue(other.protectedState().orElseThrow().subjectBinder().isCurrentBinding(otherBinding));
        assertHealthy(f);
        assertEquals(MinecraftServerLevelRepresentationRuntime.State.ACTIVE, otherRuntime.state());
    }

    @Test
    void repeatedLossAndReclaimStayTerminalUntilRealMembershipExitAndEntry() {
        Fixture f = fixture(State.ACTIVE);
        var tracking = new MinecraftRepresentationTrackingAdapter();
        assertEquals(MinecraftRepresentationTrackingAdapter.Result.ACCEPTED,
                tracking.onTrackingAdded(f.level, f.player, CHUNK));
        var oldResidency = f.runtime.findResidency(f.player, CHUNK).orElseThrow();
        var oldBinding = bind(oldResidency);
        assertEquals(Result.CHUNK_POISONED, loss(f));
        for (int i = 0; i < 2; i++) {
            // Neither same-object reclaim nor replacement supplies an incarnation to this API.
            assertEquals(Result.NO_AVAILABILITY_LOSS,
                    coordinator.onFullStatusTransition(f.level, CHUNK, INACCESSIBLE, FULL));
            assertEquals(Result.CHUNK_POISONED, loss(f));
            assertSame(oldResidency, f.runtime.findResidency(f.player, CHUNK).orElseThrow());
            assertEquals(MinecraftRepresentationResidency.State.VISIBLE_ONLY, oldResidency.state());
            assertEquals(WHOLE_CHUNK, oldResidency.correctionObligation().scope());
        }
        assertEquals(MinecraftRepresentationTrackingAdapter.Result.ACCEPTED,
                tracking.onTrackingRemoved(f.level, f.player, CHUNK));
        assertEquals(MinecraftRepresentationTrackingAdapter.Result.ACCEPTED,
                tracking.onTrackingAdded(f.level, f.player, CHUNK));
        var fresh = f.runtime.findResidency(f.player, CHUNK).orElseThrow();
        var freshBinding = bind(fresh);
        assertEquals(ENDED, oldResidency.correctionObligation().scope());
        assertEquals(NONE, fresh.correctionObligation().scope());
        assertNotSame(oldResidency, fresh);
        assertNotSame(oldBinding.occurrenceToken(), freshBinding.occurrenceToken());
        assertNotSame(oldBinding.subject(), freshBinding.subject());
        assertEquals(MinecraftRepresentationResidency.State.OPEN_PROTECTED, fresh.state());
    }

    @Test
    void emptyChunkInvalidationDoesNotAcquireHistoryOrCreateOwnership() {
        try (var trackers = mockConstruction(MinecraftAuthoritativeOccurrenceTracker.class)) {
            Fixture f = fixture(State.ACTIVE);
            assertEquals(Result.CHUNK_POISONED, loss(f));
            assertTrue(f.runtime.findResidency(f.player, CHUNK).isEmpty());
            var tracker = trackers.constructed().getFirst();
            verify(tracker).invalidateChunk(CHUNK);
            verifyNoMoreInteractions(tracker);
            verify(f.root, never()).registerLevel(any());
            assertHealthy(f);
        }
    }

    @ParameterizedTest
    @EnumSource(State.class)
    void attachmentStatesNeverReconstruct(State state) {
        Fixture f = fixture(state);
        assertEquals(state == State.ACTIVE ? Result.CHUNK_POISONED
                : state == State.INACTIVE ? Result.INACTIVE : Result.OWNERSHIP_REVOKED, loss(f));
        verify(f.root, never()).registerLevel(any());
        if (state == State.STARTING || state == State.FAILED) assertFailed(f);
        if (state == State.STOPPING || state == State.STOPPED) {
            assertEquals(state, f.attachment.snapshot().state());
            assertEquals(MinecraftServerRepresentationRuntime.State.CLOSED, f.root.state());
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"root", "level", "missing", "observer"})
    void unusableOwnershipIsNeverReplaced(String failure) {
        Fixture f = fixture(State.ACTIVE);
        switch (failure) {
            case "root" -> f.root.fail();
            case "level" -> f.runtime.fail();
            case "missing" -> f.root.removeLevel(f.level);
            case "observer" -> f.runtime.activeMutationObserver().orElseThrow().close();
        }
        assertEquals(Result.OWNERSHIP_REVOKED, loss(f));
        assertFailed(f);
        assertEquals(Result.OWNERSHIP_REVOKED, loss(f));
        verify(f.root, never()).registerLevel(any());
    }

    @Test
    void failedBinderCleanupRevokesAttachmentFirstAndRetainsDiagnosticsWithoutRetry() {
        Fixture f = fixture(State.ACTIVE);
        try (var binders = mockConstruction(MinecraftResidencySubjectBinder.class,
                (binder, context) -> when(binder.state()).thenReturn(MinecraftResidencySubjectBinder.State.FAILED))) {
            var residency = f.runtime.beginResidency(f.player, CHUNK);
            doAnswer(call -> {
                assertEquals(State.FAILED, f.attachment.snapshot().state());
                return call.callRealMethod();
            }).when(f.root).fail();
            assertEquals(Result.OWNERSHIP_REVOKED, loss(f));
            assertFailed(f);
            var diagnostic = f.runtime.failedResidencyCleanups().getFirst();
            assertSame(residency, diagnostic.residency());
            assertEquals(Result.OWNERSHIP_REVOKED, loss(f));
            new MinecraftServerRepresentationLifecycleCoordinator().onServerStopping(f.server);
            assertSame(diagnostic, f.runtime.failedResidencyCleanups().getFirst());
            assertEquals(1, residency.cleanupFailure().orElseThrow().cleanupAttempts());
            verify(binders.constructed().getFirst(), times(1)).close();
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void invalidationFailuresEscalateButFatalErrorsEscape(boolean fatal) {
        try (var trackers = mockConstruction(MinecraftAuthoritativeOccurrenceTracker.class,
                (tracker, context) -> {
                    if (fatal) doThrow(new AssertionError("fatal")).when(tracker).invalidateChunk(any());
                    else doThrow(new IllegalStateException("invalidation")).when(tracker).invalidateChunk(any());
                })) {
            Fixture f = fixture(State.ACTIVE);
            if (fatal) {
                assertThrows(AssertionError.class, () -> loss(f));
                verify(f.root, never()).fail();
            } else {
                assertEquals(Result.OWNERSHIP_REVOKED, loss(f));
                assertFailed(f);
            }
        }
    }

    @Test
    void wrongThreadIsRejectedEvenWithoutLossAndForeignOwnershipIsUntouched() {
        Fixture f = fixture(State.ACTIVE);
        when(f.server.isSameThread()).thenReturn(false);
        assertThrows(IllegalStateException.class, () -> loss(f));
        assertThrows(IllegalStateException.class,
                () -> coordinator.onFullStatusTransition(f.level, CHUNK, FULL, FULL));
        verify(f.root, never()).fail();
        when(f.server.isSameThread()).thenReturn(true);
        Fixture foreign = fixture(State.ACTIVE);
        when(((MinecraftRepresentationRuntimeAccess) f.server)
                .mundozAntiXray$representationRuntimeAttachment()).thenReturn(foreign.attachment);
        assertThrows(IllegalStateException.class, () -> loss(f));
        assertHealthy(foreign);
        verify(foreign.root, never()).fail();
    }

    private Result loss(Fixture f) {
        return coordinator.onFullStatusTransition(f.level, CHUNK, FULL, INACCESSIBLE);
    }

    private static MinecraftResidencySubjectBinder.BoundCandidate bind(MinecraftRepresentationResidency residency) {
        var candidate = new MinecraftProtectedSectionCandidate(
                new MinecraftSectionBlockPosition(1, 2, 3), BlockIdentity.DIAMOND_ORE);
        return ((BindingSuccess) residency.protectedState().orElseThrow().subjectBinder()
                .bindCompleteInventory(4, List.of(candidate))).candidates().getFirst();
    }

    private static Fixture fixture(State state) {
        MinecraftServer server = mock(MinecraftServer.class,
                withSettings().extraInterfaces(MinecraftRepresentationRuntimeAccess.class));
        when(server.isSameThread()).thenReturn(true);
        ServerLevel level = level(server);
        var attachment = new MinecraftRepresentationRuntimeAttachment(server);
        when(((MinecraftRepresentationRuntimeAccess) server)
                .mundozAntiXray$representationRuntimeAttachment()).thenReturn(attachment);
        var root = spy(new MinecraftServerRepresentationRuntime(server));
        var runtime = root.registerLevel(level);
        if (state != State.INACTIVE) attachment.beginStarting(root);
        if (state != State.INACTIVE && state != State.STARTING) attachment.activate();
        if (state == State.FAILED) attachment.fail();
        if (state == State.STOPPING || state == State.STOPPED) {
            attachment.beginStopping();
            root.close();
            if (state == State.STOPPED) attachment.stop();
        }
        clearInvocations(root);
        return new Fixture(server, level, player(level), attachment, root, runtime);
    }

    private static ServerLevel level(MinecraftServer server) {
        ServerLevel level = mock(ServerLevel.class);
        when(level.getServer()).thenReturn(server);
        return level;
    }

    private static ServerPlayer player(ServerLevel level) {
        ServerPlayer player = mock(ServerPlayer.class);
        when(player.level()).thenReturn(level);
        return player;
    }

    private static void assertHealthy(Fixture f) {
        assertEquals(State.ACTIVE, f.attachment.snapshot().state());
        assertEquals(MinecraftServerRepresentationRuntime.State.ACTIVE, f.root.state());
        assertEquals(MinecraftServerLevelRepresentationRuntime.State.ACTIVE, f.runtime.state());
    }

    private static void assertFailed(Fixture f) {
        assertEquals(State.FAILED, f.attachment.snapshot().state());
        assertTrue(f.attachment.snapshot().operationalRoot().isEmpty());
        assertEquals(MinecraftServerRepresentationRuntime.State.FAILED, f.root.state());
    }

    private record Fixture(MinecraftServer server, ServerLevel level, ServerPlayer player,
                           MinecraftRepresentationRuntimeAttachment attachment,
                           MinecraftServerRepresentationRuntime root,
                           MinecraftServerLevelRepresentationRuntime runtime) {}
}
