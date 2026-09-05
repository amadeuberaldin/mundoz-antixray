package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment;

import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftRepresentationRuntimeAttachment.AttachmentSnapshot;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftRepresentationRuntimeAttachment.State;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftServerLevelRepresentationRuntime;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftServerRepresentationRuntime;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.withSettings;
import static org.mockito.Mockito.when;

class MinecraftServerRepresentationLifecycleCoordinatorTest {
    static {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private final MinecraftServerRepresentationLifecycleCoordinator coordinator =
            new MinecraftServerRepresentationLifecycleCoordinator();

    @Test
    void serverStartingAttachesOneExactDiagnosticRootButDoesNotActivateIt() {
        Fixture fixture = fixture();

        coordinator.onServerStarting(fixture.server);

        AttachmentSnapshot starting = fixture.attachment.snapshot();
        assertEquals(State.STARTING, starting.state());
        assertSame(fixture.server,
                starting.diagnosticRoot().orElseThrow().server());
        assertTrue(starting.operationalRoot().isEmpty());
        assertThrows(IllegalStateException.class,
                () -> coordinator.onServerStarting(fixture.server));
        assertSame(starting.diagnosticRoot().orElseThrow(),
                fixture.attachment.snapshot().diagnosticRoot().orElseThrow());
    }

    @Test
    void levelLoadRegistersExactLevelAndDuplicateFailsOriginalOwnership() {
        Fixture fixture = fixture();
        ServerLevel level = level(fixture.server);
        coordinator.onServerStarting(fixture.server);
        MinecraftServerRepresentationRuntime root = diagnosticRoot(fixture);

        coordinator.onLevelLoad(fixture.server, level);
        assertSame(level, root.registeredLevels().getFirst());
        MinecraftServerLevelRepresentationRuntime levelRuntime =
                root.findLevel(level).orElseThrow();

        coordinator.onLevelLoad(fixture.server, level);

        assertEquals(State.FAILED, fixture.attachment.snapshot().state());
        assertSame(root, diagnosticRoot(fixture));
        assertEquals(MinecraftServerRepresentationRuntime.State.FAILED, root.state());
        assertSame(levelRuntime, root.findLevel(level).orElseThrow());
    }

    @Test
    void wrongServerLevelIsRejectedWithoutChangingStartingOwnership() {
        Fixture fixture = fixture();
        coordinator.onServerStarting(fixture.server);
        MinecraftServer otherServer = server();
        ServerLevel foreignLevel = level(otherServer);

        assertThrows(IllegalArgumentException.class,
                () -> coordinator.onLevelLoad(fixture.server, foreignLevel));
        assertEquals(State.STARTING, fixture.attachment.snapshot().state());
        assertTrue(diagnosticRoot(fixture).registeredLevels().isEmpty());
    }

    @Test
    void serverStartedRequiresEveryExactCurrentLevelBeforeActivation() {
        Fixture fixture = fixture();
        ServerLevel level = level(fixture.server);
        when(fixture.server.getAllLevels()).thenReturn(List.of(level));
        coordinator.onServerStarting(fixture.server);
        MinecraftServerRepresentationRuntime root = diagnosticRoot(fixture);

        coordinator.onServerStarted(fixture.server);

        AttachmentSnapshot failed = fixture.attachment.snapshot();
        assertEquals(State.FAILED, failed.state());
        assertTrue(failed.operationalRoot().isEmpty());
        assertSame(root, failed.diagnosticRoot().orElseThrow());
        assertEquals(MinecraftServerRepresentationRuntime.State.FAILED, root.state());
        coordinator.onServerStarted(fixture.server);
        assertEquals(State.FAILED, fixture.attachment.snapshot().state());
    }

    @Test
    void serverStartedRejectsARegistrationForAnotherExactLevelInstance() {
        Fixture fixture = fixture();
        ServerLevel registered = level(fixture.server);
        ServerLevel current = level(fixture.server);
        coordinator.onServerStarting(fixture.server);
        coordinator.onLevelLoad(fixture.server, registered);
        when(fixture.server.getAllLevels()).thenReturn(List.of(current));

        coordinator.onServerStarted(fixture.server);

        assertEquals(State.FAILED, fixture.attachment.snapshot().state());
        assertTrue(fixture.attachment.snapshot().operationalRoot().isEmpty());
    }

    @Test
    void successfulStartupActivatesSameRootWithoutCreatingResidencies() {
        Fixture fixture = fixture();
        ServerLevel level = level(fixture.server);
        when(fixture.server.getAllLevels()).thenReturn(List.of(level));
        coordinator.onServerStarting(fixture.server);
        coordinator.onLevelLoad(fixture.server, level);
        MinecraftServerRepresentationRuntime root = diagnosticRoot(fixture);
        MinecraftServerLevelRepresentationRuntime levelRuntime =
                root.findLevel(level).orElseThrow();

        coordinator.onServerStarted(fixture.server);

        assertEquals(State.ACTIVE, fixture.attachment.snapshot().state());
        assertSame(root, fixture.attachment.snapshot().operationalRoot().orElseThrow());
        assertTrue(levelRuntime.failedResidencyCleanups().isEmpty());
    }

    @Test
    void duplicateActiveLevelLoadFailsOwnershipWithoutReplacingTheRoot() {
        Fixture fixture = activeFixture();
        MinecraftServerRepresentationRuntime root = diagnosticRoot(fixture);
        ServerLevel registered = root.registeredLevels().getFirst();

        coordinator.onLevelLoad(fixture.server, registered);

        assertEquals(State.FAILED, fixture.attachment.snapshot().state());
        assertTrue(fixture.attachment.snapshot().operationalRoot().isEmpty());
        assertSame(root, diagnosticRoot(fixture));
        assertEquals(MinecraftServerRepresentationRuntime.State.FAILED, root.state());
    }

    @Test
    void activeDynamicLevelLoadAndUnloadUseExactRootOwnership() {
        Fixture fixture = activeFixture();
        MinecraftServerRepresentationRuntime root = diagnosticRoot(fixture);
        ServerLevel dynamicLevel = level(fixture.server);

        coordinator.onLevelLoad(fixture.server, dynamicLevel);
        MinecraftServerLevelRepresentationRuntime dynamicRuntime =
                root.findLevel(dynamicLevel).orElseThrow();
        coordinator.onLevelUnload(fixture.server, dynamicLevel);

        assertEquals(MinecraftServerLevelRepresentationRuntime.State.CLOSED,
                dynamicRuntime.state());
        assertTrue(root.findLevel(dynamicLevel).isEmpty());
        assertEquals(State.ACTIVE, fixture.attachment.snapshot().state());
    }

    @Test
    void missingActiveLevelUnloadFailsOperationalOwnership() {
        Fixture fixture = activeFixture();
        MinecraftServerRepresentationRuntime root = diagnosticRoot(fixture);

        coordinator.onLevelUnload(fixture.server, level(fixture.server));

        assertEquals(State.FAILED, fixture.attachment.snapshot().state());
        assertTrue(fixture.attachment.snapshot().operationalRoot().isEmpty());
        assertSame(root, diagnosticRoot(fixture));
        assertEquals(MinecraftServerRepresentationRuntime.State.FAILED, root.state());
    }

    @Test
    void stoppingDuringStartingPermanentlyFailsAndCleansPartialOwnership() {
        Fixture fixture = fixture();
        ServerLevel level = level(fixture.server);
        coordinator.onServerStarting(fixture.server);
        coordinator.onLevelLoad(fixture.server, level);
        MinecraftServerRepresentationRuntime root = diagnosticRoot(fixture);

        coordinator.onServerStopping(fixture.server);

        assertEquals(State.FAILED, fixture.attachment.snapshot().state());
        assertTrue(fixture.attachment.snapshot().operationalRoot().isEmpty());
        assertSame(root, diagnosticRoot(fixture));
        assertEquals(MinecraftServerRepresentationRuntime.State.FAILED, root.state());
        assertTrue(root.registeredLevels().isEmpty());
    }

    @Test
    void firstServerStoppingRevokesAccessBeforeChildFirstRootCleanup() {
        Fixture fixture = activeFixture();
        MinecraftServerRepresentationRuntime root = diagnosticRoot(fixture);
        ServerLevel registered = root.registeredLevels().getFirst();
        MinecraftServerLevelRepresentationRuntime levelRuntime =
                root.findLevel(registered).orElseThrow();

        coordinator.onServerStopping(fixture.server);

        AttachmentSnapshot stopping = fixture.attachment.snapshot();
        assertEquals(State.STOPPING, stopping.state());
        assertTrue(stopping.operationalRoot().isEmpty());
        assertSame(root, stopping.diagnosticRoot().orElseThrow());
        assertEquals(MinecraftServerLevelRepresentationRuntime.State.CLOSED,
                levelRuntime.state());
        assertEquals(MinecraftServerRepresentationRuntime.State.CLOSED, root.state());
        assertTrue(root.registeredLevels().isEmpty());
    }

    @Test
    void repeatedStoppingDoesNotRepeatRootCleanupOrLoseDiagnosticRoot() {
        Fixture fixture = activeFixture();
        MinecraftServerRepresentationRuntime root = diagnosticRoot(fixture);
        coordinator.onServerStopping(fixture.server);

        coordinator.onServerStopping(fixture.server);

        assertEquals(State.STOPPING, fixture.attachment.snapshot().state());
        assertSame(root, diagnosticRoot(fixture));
        assertEquals(MinecraftServerRepresentationRuntime.State.CLOSED, root.state());
        assertTrue(root.registeredLevels().isEmpty());
    }

    @Test
    void failedOwnershipIsNeverReplacedAndShutdownClosesRemainingLevelsOnce() {
        Fixture fixture = fixture();
        ServerLevel level = level(fixture.server);
        coordinator.onServerStarting(fixture.server);
        coordinator.onLevelLoad(fixture.server, level);
        MinecraftServerRepresentationRuntime root = diagnosticRoot(fixture);
        coordinator.onLevelLoad(fixture.server, level);
        assertEquals(State.FAILED, fixture.attachment.snapshot().state());

        coordinator.onServerStopping(fixture.server);
        coordinator.onServerStopping(fixture.server);

        assertSame(root, diagnosticRoot(fixture));
        assertEquals(State.FAILED, fixture.attachment.snapshot().state());
        assertTrue(root.registeredLevels().isEmpty());
    }

    @Test
    void failedOwnershipUnloadClosesRemainingExactLevelOnce() {
        Fixture fixture = fixture();
        ServerLevel level = level(fixture.server);
        coordinator.onServerStarting(fixture.server);
        coordinator.onLevelLoad(fixture.server, level);
        MinecraftServerRepresentationRuntime root = diagnosticRoot(fixture);
        MinecraftServerLevelRepresentationRuntime levelRuntime =
                root.findLevel(level).orElseThrow();
        coordinator.onLevelLoad(fixture.server, level);

        coordinator.onLevelUnload(fixture.server, level);
        coordinator.onLevelUnload(fixture.server, level);

        assertEquals(MinecraftServerLevelRepresentationRuntime.State.FAILED,
                levelRuntime.state());
        assertTrue(root.registeredLevels().isEmpty());
        assertEquals(State.FAILED, fixture.attachment.snapshot().state());
    }

    @Test
    void shutdownUnloadIsAnAssertionOnlyAndDoesNotRepeatLevelCleanup() {
        Fixture fixture = activeFixture();
        MinecraftServerRepresentationRuntime root = diagnosticRoot(fixture);
        ServerLevel level = root.registeredLevels().getFirst();
        MinecraftServerLevelRepresentationRuntime levelRuntime =
                root.findLevel(level).orElseThrow();
        coordinator.onServerStopping(fixture.server);

        coordinator.onLevelUnload(fixture.server, level);

        assertEquals(MinecraftServerLevelRepresentationRuntime.State.CLOSED,
                levelRuntime.state());
        assertTrue(root.registeredLevels().isEmpty());
    }

    @Test
    void serverStoppedDetachesLiveRootAndIsDefensivelyTerminal() {
        Fixture fixture = activeFixture();
        MinecraftServerRepresentationRuntime root = diagnosticRoot(fixture);
        coordinator.onServerStopping(fixture.server);
        coordinator.onServerStopped(fixture.server);

        assertEquals(State.STOPPED, fixture.attachment.snapshot().state());
        assertTrue(fixture.attachment.snapshot().diagnosticRoot().isEmpty());
        assertTrue(fixture.attachment.snapshot().operationalRoot().isEmpty());
        assertEquals(MinecraftServerRepresentationRuntime.State.CLOSED, root.state());

        coordinator.onServerStopped(fixture.server);
        coordinator.onServerStopping(fixture.server);
        assertEquals(State.STOPPED, fixture.attachment.snapshot().state());
    }

    @Test
    void serverStoppedAfterMissedStoppingFailsThenPerformsOneTerminalCleanup() {
        Fixture fixture = activeFixture();
        MinecraftServerRepresentationRuntime root = diagnosticRoot(fixture);

        coordinator.onServerStopped(fixture.server);

        assertEquals(State.STOPPED, fixture.attachment.snapshot().state());
        assertTrue(fixture.attachment.snapshot().diagnosticRoot().isEmpty());
        assertEquals(MinecraftServerRepresentationRuntime.State.FAILED, root.state());
        assertTrue(root.registeredLevels().isEmpty());
    }

    @Test
    void wrongThreadRejectsEveryLifecycleEntry() {
        Fixture fixture = fixture();
        ServerLevel level = level(fixture.server);
        when(fixture.server.isSameThread()).thenReturn(false);

        assertThrows(IllegalStateException.class,
                () -> coordinator.onServerStarting(fixture.server));
        assertThrows(IllegalStateException.class,
                () -> coordinator.onLevelLoad(fixture.server, level));
        assertThrows(IllegalStateException.class,
                () -> coordinator.onServerStarted(fixture.server));
        assertThrows(IllegalStateException.class,
                () -> coordinator.onLevelUnload(fixture.server, level));
        assertThrows(IllegalStateException.class,
                () -> coordinator.onServerStopping(fixture.server));
        assertThrows(IllegalStateException.class,
                () -> coordinator.onServerStopped(fixture.server));
    }

    @Test
    void separateServerInstancesReceiveIndependentRoots() {
        Fixture first = fixture();
        Fixture second = fixture();
        coordinator.onServerStarting(first.server);
        coordinator.onServerStarting(second.server);

        assertNotSame(diagnosticRoot(first), diagnosticRoot(second));
        assertSame(first.server, diagnosticRoot(first).server());
        assertSame(second.server, diagnosticRoot(second).server());
    }

    private Fixture activeFixture() {
        Fixture fixture = fixture();
        ServerLevel level = level(fixture.server);
        when(fixture.server.getAllLevels()).thenReturn(List.of(level));
        coordinator.onServerStarting(fixture.server);
        coordinator.onLevelLoad(fixture.server, level);
        coordinator.onServerStarted(fixture.server);
        return fixture;
    }

    private static Fixture fixture() {
        MinecraftServer server = server();
        MinecraftRepresentationRuntimeAttachment attachment =
                new MinecraftRepresentationRuntimeAttachment(server);
        MinecraftRepresentationRuntimeAccess access =
                (MinecraftRepresentationRuntimeAccess) server;
        when(access.mundozAntiXray$representationRuntimeAttachment())
                .thenReturn(attachment);
        return new Fixture(server, attachment);
    }

    private static MinecraftServer server() {
        MinecraftServer server = mock(
                MinecraftServer.class,
                withSettings().extraInterfaces(MinecraftRepresentationRuntimeAccess.class)
        );
        when(server.isSameThread()).thenReturn(true);
        when(server.getAllLevels()).thenReturn(List.of());
        return server;
    }

    private static ServerLevel level(MinecraftServer server) {
        ServerLevel level = mock(ServerLevel.class);
        when(level.getServer()).thenReturn(server);
        return level;
    }

    private static MinecraftServerRepresentationRuntime diagnosticRoot(Fixture fixture) {
        return fixture.attachment.snapshot().diagnosticRoot().orElseThrow();
    }

    private record Fixture(
            MinecraftServer server,
            MinecraftRepresentationRuntimeAttachment attachment
    ) {
    }
}
