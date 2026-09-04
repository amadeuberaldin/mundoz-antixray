package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment;

import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftRepresentationRuntimeAttachment.AttachmentSnapshot;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftRepresentationRuntimeAttachment.State;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftServerRepresentationRuntime;
import net.minecraft.server.MinecraftServer;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class MinecraftRepresentationRuntimeAttachmentTest {
    @Test
    void freshHolderIsInactiveWithoutAnyRoot() {
        MinecraftServer server = server();
        MinecraftRepresentationRuntimeAttachment attachment =
                new MinecraftRepresentationRuntimeAttachment(server);

        AttachmentSnapshot snapshot = attachment.snapshot();

        assertEquals(State.INACTIVE, snapshot.state());
        assertTrue(snapshot.diagnosticRoot().isEmpty());
        assertTrue(snapshot.operationalRoot().isEmpty());
    }

    @Test
    void exactServerHoldersNeverShareState() {
        MinecraftServer firstServer = server();
        MinecraftServer secondServer = server();
        MinecraftRepresentationRuntimeAttachment first =
                new MinecraftRepresentationRuntimeAttachment(firstServer);
        MinecraftRepresentationRuntimeAttachment second =
                new MinecraftRepresentationRuntimeAttachment(secondServer);
        MinecraftServerRepresentationRuntime firstRoot =
                new MinecraftServerRepresentationRuntime(firstServer);

        first.beginStarting(firstRoot);

        assertNotSame(first, second);
        assertEquals(State.STARTING, first.snapshot().state());
        assertEquals(State.INACTIVE, second.snapshot().state());
    }

    @Test
    void wrongServerRootIsRejectedWithoutChangingInactiveState() {
        MinecraftServer owner = server();
        MinecraftRepresentationRuntimeAttachment attachment =
                new MinecraftRepresentationRuntimeAttachment(owner);
        MinecraftServerRepresentationRuntime foreignRoot =
                new MinecraftServerRepresentationRuntime(server());

        assertThrows(
                IllegalArgumentException.class,
                () -> attachment.beginStarting(foreignRoot)
        );
        assertEquals(State.INACTIVE, attachment.snapshot().state());
        assertTrue(attachment.snapshot().diagnosticRoot().isEmpty());
    }

    @Test
    void duplicateAttachCannotReplaceTheOriginalRoot() {
        MinecraftServer server = server();
        MinecraftRepresentationRuntimeAttachment attachment =
                new MinecraftRepresentationRuntimeAttachment(server);
        MinecraftServerRepresentationRuntime original =
                new MinecraftServerRepresentationRuntime(server);
        MinecraftServerRepresentationRuntime replacement =
                new MinecraftServerRepresentationRuntime(server);
        attachment.beginStarting(original);

        assertThrows(
                IllegalStateException.class,
                () -> attachment.beginStarting(replacement)
        );
        assertSame(original, attachment.snapshot().diagnosticRoot().orElseThrow());
    }

    @Test
    void onlyActiveStateExposesTheExactRootOperationally() {
        MinecraftServer server = server();
        MinecraftRepresentationRuntimeAttachment attachment =
                new MinecraftRepresentationRuntimeAttachment(server);
        MinecraftServerRepresentationRuntime root =
                new MinecraftServerRepresentationRuntime(server);

        attachment.beginStarting(root);
        AttachmentSnapshot starting = attachment.snapshot();
        assertSame(root, starting.diagnosticRoot().orElseThrow());
        assertTrue(starting.operationalRoot().isEmpty());

        attachment.activate();
        AttachmentSnapshot active = attachment.snapshot();
        assertSame(root, active.diagnosticRoot().orElseThrow());
        assertSame(root, active.operationalRoot().orElseThrow());

        attachment.beginStopping();
        AttachmentSnapshot stopping = attachment.snapshot();
        assertSame(root, stopping.diagnosticRoot().orElseThrow());
        assertTrue(stopping.operationalRoot().isEmpty());
    }

    @Test
    void failureFromEveryConcreteOperationalPhaseRetainsOnlyDiagnosticRoot() {
        for (State phase : new State[]{State.STARTING, State.ACTIVE, State.STOPPING}) {
            MinecraftServer server = server();
            MinecraftRepresentationRuntimeAttachment attachment =
                    attachmentAt(server, phase);
            MinecraftServerRepresentationRuntime root =
                    attachment.snapshot().diagnosticRoot().orElseThrow();

            attachment.fail();

            AttachmentSnapshot failed = attachment.snapshot();
            assertEquals(State.FAILED, failed.state());
            assertSame(root, failed.diagnosticRoot().orElseThrow());
            assertTrue(failed.operationalRoot().isEmpty());
            assertThrows(IllegalStateException.class, attachment::activate);
        }
    }

    @Test
    void stoppingAndFailedCanStopWithoutClosingRootAndStoppedIsTerminal() {
        for (State phase : new State[]{State.STOPPING, State.FAILED}) {
            MinecraftServer server = server();
            MinecraftRepresentationRuntimeAttachment attachment =
                    attachmentAt(server, phase);
            MinecraftServerRepresentationRuntime root =
                    attachment.snapshot().diagnosticRoot().orElseThrow();

            attachment.stop();

            AttachmentSnapshot stopped = attachment.snapshot();
            assertEquals(State.STOPPED, stopped.state());
            assertTrue(stopped.diagnosticRoot().isEmpty());
            assertTrue(stopped.operationalRoot().isEmpty());
            assertEquals(MinecraftServerRepresentationRuntime.State.ACTIVE, root.state());
            assertThrows(IllegalStateException.class, attachment::activate);
            assertThrows(IllegalStateException.class, attachment::beginStopping);
            assertThrows(IllegalStateException.class, attachment::fail);
            assertThrows(IllegalStateException.class, attachment::stop);
        }
    }

    @Test
    void snapshotsAreImmutableValuesAndDoNotAuthorizeEarlierStatesRetroactively() {
        MinecraftServer server = server();
        MinecraftRepresentationRuntimeAttachment attachment =
                new MinecraftRepresentationRuntimeAttachment(server);
        MinecraftServerRepresentationRuntime root =
                new MinecraftServerRepresentationRuntime(server);
        attachment.beginStarting(root);
        AttachmentSnapshot starting = attachment.snapshot();

        attachment.activate();

        assertEquals(State.STARTING, starting.state());
        assertTrue(starting.operationalRoot().isEmpty());
        assertEquals(State.ACTIVE, attachment.snapshot().state());
        assertSame(root, attachment.snapshot().operationalRoot().orElseThrow());
    }

    @Test
    void lifecycleMutationAndSnapshotsRejectWrongThread() {
        MinecraftServer server = server();
        MinecraftRepresentationRuntimeAttachment attachment =
                new MinecraftRepresentationRuntimeAttachment(server);
        MinecraftServerRepresentationRuntime root =
                new MinecraftServerRepresentationRuntime(server);
        when(server.isSameThread()).thenReturn(false);

        assertThrows(IllegalStateException.class, attachment::snapshot);
        assertThrows(IllegalStateException.class, () -> attachment.beginStarting(root));
    }

    private static MinecraftRepresentationRuntimeAttachment attachmentAt(
            MinecraftServer server,
            State phase
    ) {
        MinecraftRepresentationRuntimeAttachment attachment =
                new MinecraftRepresentationRuntimeAttachment(server);
        attachment.beginStarting(new MinecraftServerRepresentationRuntime(server));
        if (phase == State.ACTIVE || phase == State.STOPPING) {
            attachment.activate();
        }
        if (phase == State.STOPPING) {
            attachment.beginStopping();
        }
        if (phase == State.FAILED) {
            attachment.fail();
        }
        return attachment;
    }

    private static MinecraftServer server() {
        MinecraftServer server = mock(MinecraftServer.class);
        when(server.isSameThread()).thenReturn(true);
        return server;
    }
}
