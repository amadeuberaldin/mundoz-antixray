package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment;

import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.binding.MinecraftResidencySubjectBinder;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftRepresentationResidency;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftServerLevelRepresentationRuntime;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftServerRepresentationRuntime;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftRepresentationResidency.CorrectionObligation.Scope.*;
import static com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftRepresentationRuntimeAttachment.State;
import static com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftRepresentationTrackingAdapter.Result.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class MinecraftPlayerRemovalCleanupTest {
    static {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static final ChunkPos CHUNK = new ChunkPos(2, -3);
    private static final ChunkPos OTHER = new ChunkPos(3, -3);
    private final MinecraftRepresentationTrackingAdapter adapter = new MinecraftRepresentationTrackingAdapter();
    private final MinecraftServer server = mock(MinecraftServer.class,
            withSettings().extraInterfaces(MinecraftRepresentationRuntimeAccess.class));
    private final ServerLevel level = mock(ServerLevel.class);
    private final ServerPlayer player = mock(ServerPlayer.class);
    private final MinecraftRepresentationRuntimeAttachment attachment;
    private final MinecraftServerRepresentationRuntime root;
    private final MinecraftServerLevelRepresentationRuntime runtime;

    MinecraftPlayerRemovalCleanupTest() {
        when(server.isSameThread()).thenReturn(true);
        when(level.getServer()).thenReturn(server);
        when(player.level()).thenReturn(level);
        attachment = new MinecraftRepresentationRuntimeAttachment(server);
        when(((MinecraftRepresentationRuntimeAccess) server)
                .mundozAntiXray$representationRuntimeAttachment()).thenReturn(attachment);
        root = new MinecraftServerRepresentationRuntime(server);
        runtime = root.registerLevel(level);
        attachment.beginStarting(root);
        attachment.activate();
    }

    @Test
    void normalTrackingRemovalCompletesBeforeDefensiveCleanupAndEmptyRepeatsAreHarmless() {
        var residency = runtime.beginResidency(player, CHUNK);
        AtomicInteger removals = new AtomicInteger();
        adapter.removePlayerWithCleanup(level, player, () -> {
            removals.incrementAndGet();
            assertSame(residency, runtime.findResidency(player, CHUNK).orElseThrow());
            assertEquals(ACCEPTED, adapter.onTrackingRemoved(level, player, CHUNK));
        });
        assertEquals(1, removals.get());
        assertEquals(MinecraftRepresentationResidency.State.CLOSED, residency.state());
        assertEquals(ACCEPTED, adapter.onPlayerRemoved(level, player));
        assertEquals(ACCEPTED, adapter.onPlayerRemoved(level, player));
        assertEquals(State.ACTIVE, attachment.snapshot().state());
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 2})
    void skippedChunkRemovalClosesEveryRemainingChunkForExactPlayer(int chunks) {
        var first = runtime.beginResidency(player, CHUNK);
        var second = chunks == 2 ? runtime.beginResidency(player, OTHER) : first;
        runtime.requireWholeChunkCorrection(player, first);
        adapter.removePlayerWithCleanup(level, player, () -> {});
        assertEquals(ENDED, first.correctionObligation().scope());
        assertEquals(ENDED, second.correctionObligation().scope());
        assertEquals(MinecraftRepresentationResidency.State.CLOSED, first.state());
        assertEquals(MinecraftRepresentationResidency.State.CLOSED, second.state());
        assertTrue(runtime.findResidency(player, CHUNK).isEmpty());
        assertTrue(runtime.findResidency(player, OTHER).isEmpty());
        assertEquals(State.ACTIVE, attachment.snapshot().state());
    }

    @Test
    void respawnOldObjectCleanupNeverMatchesSameUuidReplacement() {
        ServerPlayer replacement = mock(ServerPlayer.class);
        when(replacement.level()).thenReturn(level);
        UUID uuid = UUID.randomUUID();
        when(player.getUUID()).thenReturn(uuid);
        when(replacement.getUUID()).thenReturn(uuid);
        var old = runtime.beginResidency(player, CHUNK);
        var current = runtime.beginResidency(replacement, CHUNK);
        adapter.removePlayerWithCleanup(level, player, () -> {});
        assertEquals(MinecraftRepresentationResidency.State.CLOSED, old.state());
        assertSame(current, runtime.findResidency(replacement, CHUNK).orElseThrow());
        assertTrue(current.protectedState().isPresent());
        verify(player, never()).getUUID();
        verify(replacement, never()).getUUID();
    }

    @Test
    void crossDimensionCleanupUsesOldExactLevelEvenIfDestinationAlreadyHasSamePlayer() {
        var old = runtime.beginResidency(player, CHUNK);
        ServerLevel destination = mock(ServerLevel.class);
        when(destination.getServer()).thenReturn(server);
        var destinationRuntime = root.registerLevel(destination);
        when(player.level()).thenReturn(destination);
        var current = destinationRuntime.beginResidency(player, CHUNK);
        adapter.removePlayerWithCleanup(level, player, () -> {});
        adapter.removePlayerWithCleanup(level, player, () -> {});
        assertEquals(MinecraftRepresentationResidency.State.CLOSED, old.state());
        assertSame(current, destinationRuntime.findResidency(player, CHUNK).orElseThrow());
        assertTrue(current.protectedState().isPresent());
        assertEquals(State.ACTIVE, attachment.snapshot().state());
        verify(level, never()).dimension();
        verify(destination, never()).dimension();
    }

    @ParameterizedTest
    @ValueSource(strings = {"attachment", "root", "level", "consumer"})
    void failedOwnershipStillClosesExactPlayerWithoutRestoringCapability(String failure) {
        var residency = runtime.beginResidency(player, CHUNK);
        switch (failure) {
            case "attachment" -> attachment.fail();
            case "root" -> root.fail();
            case "level" -> runtime.fail();
            case "consumer" -> adapter.onMinecraftTrackingConsumerFailure(level,
                    new IllegalStateException("incomplete vanilla teardown"));
            default -> throw new AssertionError(failure);
        }
        adapter.removePlayerWithCleanup(level, player, () -> {});
        assertEquals(MinecraftRepresentationResidency.State.CLOSED, residency.state());
        assertTrue(runtime.findResidency(player, CHUNK).isEmpty());
        assertEquals(State.FAILED, attachment.snapshot().state());
        assertTrue(attachment.snapshot().operationalRoot().isEmpty());
        assertEquals(MinecraftServerRepresentationRuntime.State.FAILED, root.state());
        assertEquals(OWNERSHIP_REVOKED, adapter.onPlayerRemoved(level, player));
    }

    @Test
    void stoppingThenStoppedCleanupNeverReopensAlreadyClosedOwnership() {
        var residency = runtime.beginResidency(player, CHUNK);
        var binder = residency.protectedState().orElseThrow().subjectBinder();
        var coordinator = new MinecraftServerRepresentationLifecycleCoordinator();
        coordinator.onServerStopping(server);
        assertEquals(State.STOPPING, attachment.snapshot().state());
        adapter.removePlayerWithCleanup(level, player, () -> {});
        adapter.removePlayerWithCleanup(level, player, () -> {});
        assertEquals(State.STOPPING, attachment.snapshot().state());
        assertEquals(MinecraftServerRepresentationRuntime.State.CLOSED, root.state());
        assertEquals(MinecraftResidencySubjectBinder.State.CLOSED, binder.state());
        assertTrue(root.registeredLevels().isEmpty());
        coordinator.onServerStopped(server);
        adapter.removePlayerWithCleanup(level, player, () -> {});
        assertEquals(State.STOPPED, attachment.snapshot().state());
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void binderFailureRetainsDiagnosticsAndNeverRetriesEvenAfterShutdown(boolean failedBeforeRemoval) {
        try (var binders = mockConstruction(MinecraftResidencySubjectBinder.class,
                (binder, context) -> when(binder.state()).thenReturn(MinecraftResidencySubjectBinder.State.FAILED))) {
            var residency = runtime.beginResidency(player, CHUNK);
            if (failedBeforeRemoval) runtime.fail();
            adapter.removePlayerWithCleanup(level, player, () -> {});
            var diagnostic = runtime.failedResidencyCleanups().getFirst();
            assertSame(residency, diagnostic.residency());
            assertSame(player, diagnostic.player());
            assertTrue(runtime.findResidency(player, CHUNK).isEmpty());
            assertEquals(State.FAILED, attachment.snapshot().state());
            adapter.removePlayerWithCleanup(level, player, () -> {});
            new MinecraftServerRepresentationLifecycleCoordinator().onServerStopping(server);
            adapter.removePlayerWithCleanup(level, player, () -> {});
            assertSame(diagnostic, runtime.failedResidencyCleanups().getFirst());
            assertEquals(1, runtime.failedResidencyCleanups().size());
            assertEquals(1, residency.cleanupFailure().orElseThrow().cleanupAttempts());
            verify(binders.constructed().getFirst(), times(1)).close();
            assertSame(runtime, root.failedLevelRuntimes().getFirst());
            assertTrue(attachment.snapshot().operationalRoot().isEmpty());
        }
    }

    @Test
    void partialVanillaRemovalThrowsOriginalAfterCleaningAllLeftoversWithoutRetry() {
        var ended = runtime.beginResidency(player, CHUNK);
        var leftover = runtime.beginResidency(player, OTHER);
        RuntimeException original = new IllegalStateException("partial removal");
        AtomicInteger calls = new AtomicInteger();
        assertSame(original, assertThrows(RuntimeException.class,
                () -> adapter.removePlayerWithCleanup(level, player, () -> {
                    calls.incrementAndGet();
                    assertEquals(ACCEPTED, adapter.onTrackingRemoved(level, player, CHUNK));
                    throw original;
                })));
        assertEquals(1, calls.get());
        assertEquals(MinecraftRepresentationResidency.State.CLOSED, ended.state());
        assertEquals(MinecraftRepresentationResidency.State.CLOSED, leftover.state());
    }

    @Test
    void cleanupRuntimeExceptionIsSuppressedUnderOriginalVanillaRuntimeException() {
        RuntimeException original = new IllegalStateException("vanilla");
        RuntimeException cleanup = new IllegalStateException("attachment access");
        when(((MinecraftRepresentationRuntimeAccess) server)
                .mundozAntiXray$representationRuntimeAttachment()).thenThrow(cleanup);
        assertSame(original, assertThrows(RuntimeException.class,
                () -> adapter.removePlayerWithCleanup(level, player, () -> { throw original; })));
        assertArrayEquals(new Throwable[]{cleanup}, original.getSuppressed());
    }

    @Test
    void vanillaErrorEscapesWithoutConversionWhenFinallyCleanupSucceeds() {
        var residency = runtime.beginResidency(player, CHUNK);
        Error fatal = new AssertionError("vanilla");
        assertSame(fatal, assertThrows(Error.class,
                () -> adapter.removePlayerWithCleanup(level, player, () -> { throw fatal; })));
        assertEquals(MinecraftRepresentationResidency.State.CLOSED, residency.state());
        assertEquals(0, fatal.getSuppressed().length);
    }

    @Test
    void cleanupContractFailureWithoutVanillaFailurePropagates() {
        when(server.isSameThread()).thenReturn(false);
        assertThrows(IllegalStateException.class,
                () -> adapter.removePlayerWithCleanup(level, player, () -> {}));
    }

    @Test
    void selfSuppressionIsAvoided() {
        RuntimeException same = new IllegalStateException("same");
        when(((MinecraftRepresentationRuntimeAccess) server)
                .mundozAntiXray$representationRuntimeAttachment()).thenThrow(same);
        assertSame(same, assertThrows(RuntimeException.class,
                () -> adapter.removePlayerWithCleanup(level, player, () -> { throw same; })));
        assertEquals(0, same.getSuppressed().length);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void fatalCleanupIsNeverSuppressedEvenUnderVanillaRuntimeException(boolean vanillaFails) {
        RuntimeException original = new IllegalStateException("vanilla");
        Error fatal = new AssertionError("fatal cleanup");
        when(((MinecraftRepresentationRuntimeAccess) server)
                .mundozAntiXray$representationRuntimeAttachment()).thenThrow(fatal);
        assertSame(fatal, assertThrows(Error.class,
                () -> adapter.removePlayerWithCleanup(level, player, () -> {
                    if (vanillaFails) throw original;
                })));
        assertEquals(0, original.getSuppressed().length);
    }
}
