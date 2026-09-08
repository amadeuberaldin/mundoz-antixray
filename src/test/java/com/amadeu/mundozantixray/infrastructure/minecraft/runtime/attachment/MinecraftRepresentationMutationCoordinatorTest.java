package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment;

import com.amadeu.mundozantixray.domain.model.BlockIdentity;
import com.amadeu.mundozantixray.domain.model.ReplacementRepresentation;
import com.amadeu.mundozantixray.domain.model.ReplacementResult;
import com.amadeu.mundozantixray.infrastructure.minecraft.adapter.MinecraftProtectedSectionCandidate;
import com.amadeu.mundozantixray.infrastructure.minecraft.adapter.MinecraftSectionBlockPosition;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftRepresentationRuntimeAttachment.State;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.binding.MinecraftResidencySubjectBinder;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.binding.MinecraftResidencySubjectBinder.BindingSuccess;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.binding.MinecraftResidencySubjectBinder.BoundCandidate;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.mutation.MinecraftServerLevelAuthoritativeMutationObserver;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.mutation.MinecraftServerLevelAuthoritativeMutationObserver.ObservationResult;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.occurrence.MinecraftAuthoritativeOccurrenceTracker;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftRepresentationResidency;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftServerLevelRepresentationRuntime;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftServerRepresentationRuntime;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.RedStoneOreBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.MockedConstruction;

import java.util.List;

import static com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftRepresentationMutationCoordinator.Result;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class MinecraftRepresentationMutationCoordinatorTest {
    static {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static final ChunkPos CHUNK = new ChunkPos(2, -3);
    private static final ChunkPos OTHER_CHUNK = new ChunkPos(3, -3);
    private static final BlockPos POSITION = new BlockPos(33, 66, -45);
    private static final ReplacementResult HIDDEN = ReplacementResult.replaceWith(ReplacementRepresentation.STONE);
    private final MinecraftRepresentationMutationCoordinator coordinator = new MinecraftRepresentationMutationCoordinator();

    @ParameterizedTest
    @EnumSource(ObservationResult.class)
    void everyObserverOutcomeCoordinatesTheRequiredScope(ObservationResult outcome) {
        try (var observers = observers(outcome)) {
            Fixture fixture = fixture(State.ACTIVE);
            var affected = fixture.runtime.beginResidency(fixture.player, CHUNK);
            var unaffected = fixture.runtime.beginResidency(fixture.player, OTHER_CHUNK);
            Result expected = switch (outcome) {
                case NO_STATE_CHANGE -> Result.NO_STATE_CHANGE;
                case UNWATCHED -> Result.UNWATCHED;
                case OBSERVED -> Result.OBSERVED;
                case ALREADY_INVALIDATED, INVALIDATED_AFTER_FAILURE, CHUNK_INVALIDATED -> Result.CHUNK_POISONED;
                case OBSERVER_UNUSABLE -> Result.OWNERSHIP_REVOKED;
            };
            assertEquals(expected, transition(fixture));
            assertSame(affected, fixture.runtime.findResidency(fixture.player, CHUNK).orElseThrow());
            if (expected == Result.OWNERSHIP_REVOKED) {
                assertFailed(fixture);
                assertTrue(unaffected.protectedState().isEmpty());
            } else {
                assertHealthy(fixture);
                assertTrue(unaffected.protectedState().isPresent());
                assertEquals(expected == Result.CHUNK_POISONED
                        ? MinecraftRepresentationResidency.State.VISIBLE_ONLY
                        : MinecraftRepresentationResidency.State.OPEN_PROTECTED, affected.state());
            }
            var observer = observers.constructed().getFirst();
            verify(observer).observeTransition(same(fixture.chunk), eq(POSITION),
                    same(Blocks.DIAMOND_ORE.defaultBlockState()), same(Blocks.GOLD_ORE.defaultBlockState()));
            verify(observer, times(expected == Result.CHUNK_POISONED ? 1 : 0)).invalidateChunk(CHUNK);
            verify(fixture.root, never()).registerLevel(any());
        }
    }

    @Test
    void genuineMismatchPoisonsAllPlayersInOnlyTheAffectedChunkAndNeverRestartsThem() {
        Fixture fixture = fixture(State.ACTIVE);
        var first = fixture.runtime.beginResidency(fixture.player, CHUNK);
        ServerPlayer secondPlayer = player(fixture.level);
        var second = fixture.runtime.beginResidency(secondPlayer, CHUNK);
        var other = fixture.runtime.beginResidency(fixture.player, OTHER_CHUNK);
        var firstBinder = binder(first);
        var old = bind(first, BlockIdentity.DIAMOND_ORE);
        bind(second, BlockIdentity.DIAMOND_ORE);
        // The claimed old identity disagrees with the actual watched baseline.
        assertEquals(Result.CHUNK_POISONED, coordinator.onAuthoritativeBlockTransition(
                fixture.level, fixture.chunk, POSITION,
                Blocks.GOLD_ORE.defaultBlockState(), Blocks.AIR.defaultBlockState()));
        assertFalse(firstBinder.isCurrentBinding(old));
        assertEquals(MinecraftRepresentationResidency.State.VISIBLE_ONLY, first.state());
        assertEquals(MinecraftRepresentationResidency.State.VISIBLE_ONLY, second.state());
        assertTrue(other.protectedState().isPresent());
        assertHealthy(fixture);
        assertEquals(Result.UNWATCHED, transition(fixture));
        assertSame(first, fixture.runtime.findResidency(fixture.player, CHUNK).orElseThrow());
        assertEquals(MinecraftRepresentationResidency.State.VISIBLE_ONLY, first.state());
        assertEquals(MinecraftRepresentationTrackingAdapter.Result.ACCEPTED,
                new MinecraftRepresentationTrackingAdapter().onTrackingRemoved(fixture.level, fixture.player, CHUNK));
    }

    @Test
    void repeatedAlreadyInvalidatedResultDoesNotRetryBinderCleanup() {
        try (var observers = observers(ObservationResult.ALREADY_INVALIDATED);
             var binders = mockConstruction(MinecraftResidencySubjectBinder.class,
                     (binder, context) -> when(binder.state()).thenReturn(MinecraftResidencySubjectBinder.State.CLOSED))) {
            Fixture fixture = fixture(State.ACTIVE);
            var residency = fixture.runtime.beginResidency(fixture.player, CHUNK);
            assertEquals(Result.CHUNK_POISONED, transition(fixture));
            assertEquals(Result.CHUNK_POISONED, transition(fixture));
            assertSame(residency, fixture.runtime.findResidency(fixture.player, CHUNK).orElseThrow());
            verify(binders.constructed().getFirst(), times(1)).close();
            assertHealthy(fixture);
        }
    }

    @Test
    void processingRuntimeExceptionCanBeContainedWithoutFailingRoot() {
        try (var observers = observers(ObservationResult.OBSERVED)) {
            Fixture fixture = fixture(State.ACTIVE);
            var residency = fixture.runtime.beginResidency(fixture.player, CHUNK);
            doThrow(new IllegalStateException("tracker query failed"))
                    .when(observers.constructed().getFirst()).observeTransition(any(), any(), any(), any());
            assertEquals(Result.CHUNK_POISONED, transition(fixture));
            assertEquals(MinecraftRepresentationResidency.State.VISIBLE_ONLY, residency.state());
            assertHealthy(fixture);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"throw", "unusable", "binder"})
    void containmentFailureEscalatesAndRetainsDiagnostics(String failure) {
        try (var observers = observers(ObservationResult.INVALIDATED_AFTER_FAILURE)) {
            Fixture fixture = fixture(State.ACTIVE);
            var observer = observers.constructed().getFirst();
            if (failure.equals("throw")) doThrow(new IllegalStateException("invalidation failed"))
                    .when(observer).invalidateChunk(CHUNK);
            if (failure.equals("unusable")) when(observer.invalidateChunk(CHUNK))
                    .thenReturn(ObservationResult.OBSERVER_UNUSABLE);
            try (var binders = mockConstruction(MinecraftResidencySubjectBinder.class,
                    (binder, context) -> when(binder.state()).thenReturn(failure.equals("binder")
                            ? MinecraftResidencySubjectBinder.State.FAILED : MinecraftResidencySubjectBinder.State.CLOSED))) {
                var residency = fixture.runtime.beginResidency(fixture.player, CHUNK);
                assertEquals(Result.OWNERSHIP_REVOKED, transition(fixture));
                assertFailed(fixture);
                assertEquals(Result.OWNERSHIP_REVOKED, transition(fixture));
                if (failure.equals("binder")) {
                    var diagnostic = fixture.runtime.failedResidencyCleanups().getFirst();
                    assertSame(residency, diagnostic.residency());
                    new MinecraftServerRepresentationLifecycleCoordinator().onServerStopping(fixture.server);
                    assertTrue(residency.protectedState().isEmpty());
                    assertSame(diagnostic, fixture.runtime.failedResidencyCleanups().getFirst());
                    assertEquals(1, residency.cleanupFailure().orElseThrow().cleanupAttempts());
                }
                verify(binders.constructed().getFirst(), times(1)).close();
            }
        }
    }

    @Test
    void processingAndContainmentExceptionsKeepOriginalDiagnosticWithoutSelfSuppression() {
        for (boolean same : List.of(false, true)) {
            try (var observers = observers(ObservationResult.OBSERVED)) {
                Fixture fixture = fixture(State.ACTIVE);
                RuntimeException original = new IllegalStateException("processing");
                RuntimeException containment = same ? original : new IllegalStateException("containment");
                var observer = observers.constructed().getFirst();
                doThrow(original).when(observer).observeTransition(any(), any(), any(), any());
                doThrow(containment).when(observer).invalidateChunk(CHUNK);
                assertEquals(Result.OWNERSHIP_REVOKED, transition(fixture));
                assertArrayEquals(same ? new Throwable[0] : new Throwable[]{containment}, original.getSuppressed());
                assertFailed(fixture);
            }
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"root", "level", "missing", "observer", "foreignChunk"})
    void ownershipInconsistencyCannotReturnHealthyOrConstructReplacement(String failure) {
        Fixture fixture = fixture(State.ACTIVE);
        switch (failure) {
            case "root" -> fixture.root.fail();
            case "level" -> fixture.runtime.fail();
            case "missing" -> fixture.root.removeLevel(fixture.level);
            case "observer" -> fixture.runtime.activeMutationObserver().orElseThrow().close();
            case "foreignChunk" -> when(fixture.chunk.getLevel()).thenReturn(mock(ServerLevel.class));
            default -> throw new AssertionError(failure);
        }
        assertEquals(Result.OWNERSHIP_REVOKED, transition(fixture));
        assertEquals(State.FAILED, fixture.attachment.snapshot().state());
        assertTrue(fixture.attachment.snapshot().operationalRoot().isEmpty());
        verify(fixture.root, never()).registerLevel(any());
    }

    @ParameterizedTest
    @EnumSource(State.class)
    void attachmentStatesNeverReopenOrReplaceOwnership(State state) {
        Fixture fixture = fixture(state);
        Result expected = state == State.ACTIVE ? Result.UNWATCHED
                : state == State.INACTIVE ? Result.INACTIVE : Result.OWNERSHIP_REVOKED;
        assertEquals(expected, transition(fixture));
        verify(fixture.root, never()).registerLevel(any());
        if (state == State.FAILED || state == State.STARTING) assertFailed(fixture);
        if (state == State.STOPPING || state == State.STOPPED) {
            assertEquals(state, fixture.attachment.snapshot().state());
            assertEquals(MinecraftServerRepresentationRuntime.State.CLOSED, fixture.root.state());
        }
        if (state == State.INACTIVE) assertTrue(fixture.attachment.snapshot().diagnosticRoot().isEmpty());
    }

    @Test
    void noInterestCreatesNoHistoryAndLaterBindingUsesCurrentBaseline() {
        try (var trackers = mockConstruction(MinecraftAuthoritativeOccurrenceTracker.class)) {
            Fixture fixture = fixture(State.ACTIVE);
            assertEquals(Result.UNWATCHED, transition(fixture));
            assertTrue(fixture.runtime.findResidency(fixture.player, CHUNK).isEmpty());
            var tracker = trackers.constructed().getFirst();
            verify(tracker, never()).acquire(any(), any());
            verify(tracker, never()).observeTransition(any(), any(), any());
            verify(tracker, never()).invalidateChunk(any());
        }
        Fixture fixture = fixture(State.ACTIVE);
        assertEquals(Result.UNWATCHED, transition(fixture));
        var residency = fixture.runtime.beginResidency(fixture.player, CHUNK);
        // The caller's later complete inventory supplies the current GOLD baseline.
        var current = bind(residency, BlockIdentity.GOLD_ORE);
        assertTrue(binder(residency).isCurrentBinding(current));
        assertEquals(HIDDEN, disclosure(residency).approve(current.subject(), HIDDEN));
        verify(fixture.level, never()).getChunkSource();
        verify(fixture.level, never()).getBlockState(any());
        verify(fixture.chunk, never()).getBlockState(any());
        verify(fixture.server, never()).getPlayerList();
    }

    @Test
    void newOccurrenceRejectsDisclosedSnapshotAndRebindsInsideSameResidency() {
        Fixture fixture = fixture(State.ACTIVE);
        var residency = fixture.runtime.beginResidency(fixture.player, CHUNK);
        var lifecycle = disclosure(residency);
        var old = bind(residency, BlockIdentity.DIAMOND_ORE);
        lifecycle.commitVisibility(old.subject());
        assertTrue(binder(residency).isCurrentBinding(old));
        assertEquals(Result.OBSERVED, transition(fixture));
        assertFalse(binder(residency).isCurrentBinding(old));
        var current = bind(residency, BlockIdentity.GOLD_ORE);
        assertNotSame(old.occurrenceToken(), current.occurrenceToken());
        assertNotSame(old.subject(), current.subject());
        assertTrue(binder(residency).isCurrentBinding(current));
        assertFalse(binder(residency).isCurrentBinding(old));
        assertEquals(HIDDEN, lifecycle.approve(current.subject(), HIDDEN));
        assertEquals(ReplacementResult.keepVisible(), lifecycle.approve(old.subject(), HIDDEN));
        assertSame(residency, fixture.runtime.findResidency(fixture.player, CHUNK).orElseThrow());
        assertSame(lifecycle, disclosure(residency));
        assertHealthy(fixture);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void sameProtectedIdentityKeepsOccurrenceSubjectAndDisclosure(boolean lava) {
        Fixture fixture = fixture(State.ACTIVE);
        var residency = fixture.runtime.beginResidency(fixture.player, CHUNK);
        BlockIdentity identity = lava ? BlockIdentity.LAVA : BlockIdentity.REDSTONE_ORE;
        BlockState before = lava ? Blocks.LAVA.defaultBlockState() : Blocks.REDSTONE_ORE.defaultBlockState();
        BlockState after = lava ? before.setValue(LiquidBlock.LEVEL, 5) : before.setValue(RedStoneOreBlock.LIT, true);
        var bound = bind(residency, identity);
        disclosure(residency).commitVisibility(bound.subject());
        assertEquals(Result.OBSERVED, coordinator.onAuthoritativeBlockTransition(
                fixture.level, fixture.chunk, POSITION, before, after));
        assertTrue(binder(residency).isCurrentBinding(bound));
        var rebound = bind(residency, identity);
        assertSame(bound.subject(), rebound.subject());
        assertSame(bound.occurrenceToken(), rebound.occurrenceToken());
        assertEquals(ReplacementResult.keepVisible(), disclosure(residency).approve(rebound.subject(), HIDDEN));
        assertEquals(Result.NO_STATE_CHANGE, coordinator.onAuthoritativeBlockTransition(
                fixture.level, fixture.chunk, POSITION, after, after));
        assertTrue(binder(residency).isCurrentBinding(bound));
    }

    @Test
    void departureAndReturnOfSameMappedIdentityCannotReviveOldSnapshot() {
        Fixture fixture = fixture(State.ACTIVE);
        var residency = fixture.runtime.beginResidency(fixture.player, CHUNK);
        var old = bind(residency, BlockIdentity.DIAMOND_ORE);
        disclosure(residency).commitVisibility(old.subject());
        assertEquals(Result.OBSERVED, coordinator.onAuthoritativeBlockTransition(fixture.level, fixture.chunk,
                POSITION, Blocks.DIAMOND_ORE.defaultBlockState(), Blocks.AIR.defaultBlockState()));
        assertFalse(binder(residency).isCurrentBinding(old));
        assertEquals(Result.OBSERVED, coordinator.onAuthoritativeBlockTransition(fixture.level, fixture.chunk,
                POSITION, Blocks.AIR.defaultBlockState(), Blocks.DIAMOND_ORE.defaultBlockState()));
        assertFalse(binder(residency).isCurrentBinding(old));
        var current = bind(residency, BlockIdentity.DIAMOND_ORE);
        assertEquals(old.candidate(), current.candidate());
        assertNotSame(old.occurrenceToken(), current.occurrenceToken());
        assertTrue(binder(residency).isCurrentBinding(current));
        assertEquals(HIDDEN, disclosure(residency).approve(current.subject(), HIDDEN));
        assertSame(residency, fixture.runtime.findResidency(fixture.player, CHUNK).orElseThrow());
    }

    @Test
    void multiplePlayersShareOccurrenceButKeepFreshnessAndDisclosureResidencyLocal() {
        Fixture fixture = fixture(State.ACTIVE);
        var first = fixture.runtime.beginResidency(fixture.player, CHUNK);
        var second = fixture.runtime.beginResidency(player(fixture.level), CHUNK);
        var oldFirst = bind(first, BlockIdentity.DIAMOND_ORE);
        var oldSecond = bind(second, BlockIdentity.DIAMOND_ORE);
        assertSame(oldFirst.occurrenceToken(), oldSecond.occurrenceToken());
        assertNotSame(oldFirst.subject(), oldSecond.subject());
        assertFalse(binder(second).isCurrentBinding(oldFirst));
        disclosure(first).commitVisibility(oldFirst.subject());
        assertEquals(HIDDEN, disclosure(second).approve(oldSecond.subject(), HIDDEN));
        assertEquals(Result.OBSERVED, transition(fixture));
        assertFalse(binder(first).isCurrentBinding(oldFirst));
        assertFalse(binder(second).isCurrentBinding(oldSecond));
        var newFirst = bind(first, BlockIdentity.GOLD_ORE);
        var newSecond = bind(second, BlockIdentity.GOLD_ORE);
        assertSame(newFirst.occurrenceToken(), newSecond.occurrenceToken());
        assertNotSame(newFirst.subject(), newSecond.subject());
        assertTrue(binder(first).isCurrentBinding(newFirst));
        assertTrue(binder(second).isCurrentBinding(newSecond));
        assertEquals(HIDDEN, disclosure(first).approve(newFirst.subject(), HIDDEN));
        disclosure(first).commitVisibility(newFirst.subject());
        assertEquals(HIDDEN, disclosure(second).approve(newSecond.subject(), HIDDEN));
    }

    @Test
    void positionIsSnapshottedBeforeObserverCanReuseTheCallersMutableObject() {
        try (var observers = observers(ObservationResult.OBSERVED)) {
            Fixture fixture = fixture(State.ACTIVE);
            var mutable = new BlockPos.MutableBlockPos(POSITION.getX(), POSITION.getY(), POSITION.getZ());
            when(observers.constructed().getFirst().observeTransition(any(), any(), any(), any())).thenAnswer(call -> {
                BlockPos supplied = call.getArgument(1);
                mutable.set(0, 0, 0);
                assertNotSame(mutable, supplied);
                assertEquals(POSITION, supplied);
                return ObservationResult.OBSERVED;
            });
            assertEquals(Result.OBSERVED, coordinator.onAuthoritativeBlockTransition(fixture.level, fixture.chunk,
                    mutable, Blocks.DIAMOND_ORE.defaultBlockState(), Blocks.GOLD_ORE.defaultBlockState()));
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void errorsInObservationOrContainmentEscape(boolean duringContainment) {
        try (var observers = observers(ObservationResult.INVALIDATED_AFTER_FAILURE)) {
            Fixture fixture = fixture(State.ACTIVE);
            var observer = observers.constructed().getFirst();
            Error fatal = new AssertionError("fatal");
            if (duringContainment) doThrow(fatal).when(observer).invalidateChunk(CHUNK);
            else doThrow(fatal).when(observer).observeTransition(any(), any(), any(), any());
            assertSame(fatal, assertThrows(Error.class, () -> transition(fixture)));
            verify(fixture.root, never()).fail();
        }
    }

    @Test
    void wrongThreadAndForeignAccessorPropagateWithoutTouchingOwnership() {
        Fixture fixture = fixture(State.ACTIVE);
        when(fixture.server.isSameThread()).thenReturn(false);
        assertThrows(IllegalStateException.class, () -> transition(fixture));
        verify(fixture.root, never()).fail();
        when(fixture.server.isSameThread()).thenReturn(true);
        Fixture other = fixture(State.ACTIVE);
        when(((MinecraftRepresentationRuntimeAccess) fixture.server)
                .mundozAntiXray$representationRuntimeAttachment()).thenReturn(other.attachment);
        assertThrows(IllegalStateException.class, () -> transition(fixture));
        assertHealthy(other);
        verify(other.root, never()).fail();
    }

    private Result transition(Fixture fixture) {
        return coordinator.onAuthoritativeBlockTransition(fixture.level, fixture.chunk, POSITION,
                Blocks.DIAMOND_ORE.defaultBlockState(), Blocks.GOLD_ORE.defaultBlockState());
    }

    private static MockedConstruction<MinecraftServerLevelAuthoritativeMutationObserver> observers(ObservationResult outcome) {
        return mockConstruction(MinecraftServerLevelAuthoritativeMutationObserver.class, (observer, context) -> {
            when(observer.state()).thenReturn(MinecraftServerLevelAuthoritativeMutationObserver.State.ACTIVE);
            when(observer.observeTransition(any(), any(), any(), any())).thenReturn(outcome);
            when(observer.invalidateChunk(any())).thenReturn(ObservationResult.CHUNK_INVALIDATED);
        });
    }

    private static Fixture fixture(State state) {
        MinecraftServer server = mock(MinecraftServer.class,
                withSettings().extraInterfaces(MinecraftRepresentationRuntimeAccess.class));
        when(server.isSameThread()).thenReturn(true);
        ServerLevel level = mock(ServerLevel.class);
        when(level.getServer()).thenReturn(server);
        LevelChunk chunk = mock(LevelChunk.class);
        when(chunk.getLevel()).thenReturn(level);
        when(chunk.getPos()).thenReturn(CHUNK);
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
        return new Fixture(server, level, chunk, player(level), attachment, root, runtime);
    }

    private static ServerPlayer player(ServerLevel level) {
        ServerPlayer player = mock(ServerPlayer.class);
        when(player.level()).thenReturn(level);
        return player;
    }

    private static MinecraftResidencySubjectBinder binder(MinecraftRepresentationResidency residency) {
        return residency.protectedState().orElseThrow().subjectBinder();
    }

    private static com.amadeu.mundozantixray.application.representation.RepresentationDisclosureLifecycle
            disclosure(MinecraftRepresentationResidency residency) {
        return residency.protectedState().orElseThrow().disclosureLifecycle();
    }

    private static BoundCandidate bind(MinecraftRepresentationResidency residency, BlockIdentity identity) {
        var candidate = new MinecraftProtectedSectionCandidate(new MinecraftSectionBlockPosition(1, 2, 3), identity);
        return ((BindingSuccess) binder(residency).bindCompleteInventory(4, List.of(candidate))).candidates().getFirst();
    }

    private static void assertHealthy(Fixture fixture) {
        assertEquals(State.ACTIVE, fixture.attachment.snapshot().state());
        assertSame(fixture.root, fixture.attachment.snapshot().operationalRoot().orElseThrow());
        assertEquals(MinecraftServerRepresentationRuntime.State.ACTIVE, fixture.root.state());
        assertEquals(MinecraftServerLevelRepresentationRuntime.State.ACTIVE, fixture.runtime.state());
    }

    private static void assertFailed(Fixture fixture) {
        assertEquals(State.FAILED, fixture.attachment.snapshot().state());
        assertTrue(fixture.attachment.snapshot().operationalRoot().isEmpty());
        assertEquals(MinecraftServerRepresentationRuntime.State.FAILED, fixture.root.state());
        assertTrue(fixture.root.findActiveLevel(fixture.level).isEmpty());
        verify(fixture.root, never()).registerLevel(any());
    }

    private record Fixture(MinecraftServer server, ServerLevel level, LevelChunk chunk, ServerPlayer player,
                           MinecraftRepresentationRuntimeAttachment attachment, MinecraftServerRepresentationRuntime root,
                           MinecraftServerLevelRepresentationRuntime runtime) {}
}
