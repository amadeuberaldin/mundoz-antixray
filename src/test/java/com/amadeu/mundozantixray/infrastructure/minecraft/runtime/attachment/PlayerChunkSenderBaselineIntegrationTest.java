package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment;

import com.amadeu.mundozantixray.AntiXrayContext;
import com.amadeu.mundozantixray.domain.model.ReplacementRepresentation;
import com.amadeu.mundozantixray.domain.model.ReplacementResult;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.binding.MinecraftResidencySubjectBinder.BindingSuccess;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftRepresentationResidency;
import com.amadeu.mundozantixray.mixin.PlayerChunkSenderBaselineMixin;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.PlayerChunkSender;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.level.chunk.LevelChunk;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftResidencyBaselineCoordinator.Result;
import static com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftResidencyBaselineCoordinatorTest.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Executes the mechanical boundary with real ownership; also run through Fabric's transformed class. */
public class PlayerChunkSenderBaselineIntegrationTest {
    /** Reuses the same inactive-boundary assertions in independently configured diagnostic JVMs. */
    public static void verifyInactiveFoundationWithDiagnostics() throws Throwable {
        new PlayerChunkSenderBaselineIntegrationTest().inactiveBaselinePreservesSendWithoutAcquiringState();
        new ChunkMapTrackingMixinTest().inactiveTrackingPreservesConsumersWithoutCreatingResidencies();
        new ChunkMapAvailabilityMixinTest().inactiveAvailabilityDoesNotCaptureStatusOrCoordinate();
    }

    private boolean transformed;

    @Test
    void inactiveBaselinePreservesSendWithoutAcquiringState() throws Exception {
        var f = fixture();
        var boundary = boundary(f.coordinator());
        var connection = mock(ServerGamePacketListenerImpl.class);
        AtomicInteger calls = new AtomicInteger();
        invoke(boundary, connection, f, args -> {
            assertArrayEquals(new Object[]{connection, f.level(), f.chunk()}, args);
            calls.incrementAndGet(); return null;
        });
        assertEquals(1, calls.get());
        verifyNoInteractions(f.inventory(), f.tracker());
        assertFalse(f.residency().baselineComplete());
        verify((MinecraftRepresentationRuntimeAccess) f.server(), never()).mundozAntiXray$representationRuntimeAttachment();
        for (Throwable failure : List.of(new IllegalStateException("native"), new AssertionError("native"))) {
            assertSame(failure, assertThrows(Throwable.class, () -> invoke(boundary, connection, f, args -> {
                calls.incrementAndGet();
                if (failure instanceof Error e) throw e;
                throw (RuntimeException) failure;
            })));
        }
        assertEquals(3, calls.get()); verifyNoInteractions(f.inventory(), f.tracker());
    }

    private static Fixture authoritativeFixture() {
        var f = MinecraftResidencyBaselineCoordinatorTest.fixture();
        when(((MinecraftRepresentationRuntimeAccess) f.server()).mundozAntiXray$isV2RepresentationAuthority()).thenReturn(true);
        return f;
    }

    @ParameterizedTest
    @EnumSource(Result.class)
    void everyNormalResultContinuesExactVanillaOnce(Result result) throws Exception {
        var f = authoritativeFixture();
        var coordinator = mock(MinecraftResidencyBaselineCoordinator.class);
        var connection = mock(ServerGamePacketListenerImpl.class);
        // The enclosing argument, not connection.player, supplies the exact player.
        connection.player = mock(ServerPlayer.class);
        List<String> order = new ArrayList<>();
        when(coordinator.ensureBaseline(f.level(), f.player(), f.chunk())).thenAnswer(call -> {
            order.add("baseline");
            assertNull(AntiXrayContext.get());
            return result;
        });
        var boundary = boundary(coordinator);
        invoke(boundary, connection, f, args -> {
            assertArrayEquals(new Object[]{connection, f.level(), f.chunk()}, args);
            assertNull(AntiXrayContext.get());
            order.add("vanilla");
            return null;
        });
        assertEquals(List.of("baseline", "vanilla"), order);
        verify(coordinator).ensureBaseline(f.level(), f.player(), f.chunk());
        verifyNoMoreInteractions(coordinator);
        verifyNoInteractions(connection);
    }

    @Test
    void establishesBeforeSendAndResendPreservesInterestsSubjectsAndDisclosure() throws Exception {
        var f = authoritativeFixture();
        var boundary = boundary(f.coordinator());
        var connection = mock(ServerGamePacketListenerImpl.class);
        AtomicInteger sends = new AtomicInteger();
        Operation<Void> vanilla = args -> {
            assertTrue(f.residency().baselineComplete());
            sends.incrementAndGet();
            return null;
        };
        invoke(boundary, connection, f, vanilla);
        var protectedState = f.residency().protectedState().orElseThrow();
        var binding = ((BindingSuccess) protectedState.subjectBinder().bindCompleteInventory(-4, List.of(DIAMOND)))
                .candidates().getFirst();
        var hidden = ReplacementResult.replaceWith(ReplacementRepresentation.STONE);
        assertEquals(hidden, protectedState.disclosureLifecycle().approve(binding.subject(), hidden));
        // Test-only prior commitment proves a resend does not replace/reset disclosure state.
        protectedState.disclosureLifecycle().commitVisibility(binding.subject());
        invoke(boundary, connection, f, vanilla);
        assertEquals(2, sends.get());
        assertSame(f.residency(), f.runtime().findResidency(f.player(), CHUNK).orElseThrow());
        assertSame(protectedState.disclosureLifecycle(), f.residency().protectedState().orElseThrow().disclosureLifecycle());
        assertEquals(ReplacementResult.keepVisible(), protectedState.disclosureLifecycle().approve(binding.subject(), hidden));
        assertTrue(protectedState.subjectBinder().isCurrentBinding(binding));
        verify(f.inventory(), times(3)).inventory(any());
        verify(f.tracker(), times(1)).acquire(eq(FIRST), any());
        verify(f.player(), never()).getCamera();
        verifyNoInteractions(connection);
    }

    @Test
    void notReadyStillSendsAndLaterOpportunityUsesSameResidency() throws Exception {
        var f = authoritativeFixture();
        var boundary = boundary(f.coordinator());
        when(f.cache().getChunkNow(CHUNK.x(), CHUNK.z())).thenReturn(null);
        AtomicInteger sends = new AtomicInteger();
        var connection = mock(ServerGamePacketListenerImpl.class);
        invoke(boundary, connection, f, args -> {
            assertFalse(f.residency().baselineComplete());
            sends.incrementAndGet();
            return null;
        });
        verifyNoInteractions(f.inventory(), f.tracker());
        when(f.cache().getChunkNow(CHUNK.x(), CHUNK.z())).thenReturn(f.chunk());
        invoke(boundary, connection, f, args -> {
            assertTrue(f.residency().baselineComplete());
            assertSame(f.residency(), f.runtime().findResidency(f.player(), CHUNK).orElseThrow());
            sends.incrementAndGet();
            return null;
        });
        assertEquals(2, sends.get());
        verify(f.tracker(), times(1)).acquire(eq(FIRST), any());
    }

    @Test
    void localContainmentContinuesSendAndNeverReopens() throws Exception {
        var f = authoritativeFixture();
        doThrow(new IllegalStateException("injected local scan failure")).when(f.inventory()).inventory(f.sections()[2]);
        var boundary = boundary(f.coordinator());
        AtomicInteger sends = new AtomicInteger();
        for (int i = 0; i < 2; i++) invoke(boundary, mock(ServerGamePacketListenerImpl.class), f, args -> {
            assertEquals(MinecraftRepresentationResidency.State.VISIBLE_ONLY, f.residency().state());
            sends.incrementAndGet();
            return null;
        });
        assertEquals(2, sends.get());
        assertEquals(MinecraftRepresentationRuntimeAttachment.State.ACTIVE, f.attachment().snapshot().state());
        assertFalse(f.residency().baselineComplete());
        verify(f.tracker(), times(1)).acquire(eq(FIRST), any());
        verify(f.tracker(), times(1)).release(FIRST);
    }

    @Test
    void fullLossRestorationAndResendCannotReacquire() throws Exception {
        var f = authoritativeFixture();
        var boundary = boundary(f.coordinator());
        AtomicInteger sends = new AtomicInteger();
        Operation<Void> vanilla = args -> { sends.incrementAndGet(); return null; };
        var connection = mock(ServerGamePacketListenerImpl.class);
        invoke(boundary, connection, f, vanilla);
        var availability = new MinecraftRepresentationAvailabilityCoordinator();
        availability.onFullStatusTransition(f.level(), CHUNK, FullChunkStatus.FULL, FullChunkStatus.INACCESSIBLE);
        availability.onFullStatusTransition(f.level(), CHUNK, FullChunkStatus.INACCESSIBLE, FullChunkStatus.FULL);
        invoke(boundary, connection, f, vanilla);
        assertEquals(2, sends.get());
        assertSame(f.residency(), f.runtime().findResidency(f.player(), CHUNK).orElseThrow());
        assertEquals(MinecraftRepresentationResidency.State.VISIBLE_ONLY, f.residency().state());
        assertFalse(f.residency().baselineComplete());
        verify(f.tracker(), times(1)).acquire(eq(FIRST), any());
        verify(f.inventory(), times(3)).inventory(any());
    }

    @ParameterizedTest
    @ValueSource(strings = {"missing", "foreignPlayer", "foreignLevel"})
    void resolutionInconsistencyUsesExistingOwnershipFailureAndDoesNotCreateMembership(String kind) throws Exception {
        var f = authoritativeFixture();
        switch (kind) {
            case "missing" -> f.runtime().endResidency(f.player(), CHUNK);
            case "foreignPlayer" -> when(f.player().level()).thenReturn(mock(ServerLevel.class));
            case "foreignLevel" -> when(f.chunk().getLevel()).thenReturn(mock(ServerLevel.class));
        }
        var boundary = boundary(f.coordinator());
        AtomicInteger sends = new AtomicInteger();
        invoke(boundary, mock(ServerGamePacketListenerImpl.class), f, args -> {
            assertEquals(MinecraftRepresentationRuntimeAttachment.State.FAILED, f.attachment().snapshot().state());
            sends.incrementAndGet();
            return null;
        });
        assertEquals(1, sends.get()); // OWNERSHIP_REVOKED is an existing normal result.
        assertFalse(f.residency().baselineComplete());
        verifyNoInteractions(f.inventory());
        verify(f.tracker(), never()).acquire(any(), any());
    }

    @Test
    void wrongThreadStillThrowsBeforeLookupAndVanilla() throws Exception {
        var f = authoritativeFixture();
        when(f.server().isSameThread()).thenReturn(false);
        var boundary = boundary(f.coordinator());
        clearInvocations(f.server());
        assertThrows(IllegalStateException.class, () -> invoke(boundary, mock(ServerGamePacketListenerImpl.class),
                f, args -> { fail("Contract failure must escape before vanilla"); return null; }));
        verify((MinecraftRepresentationRuntimeAccess) f.server(), never()).mundozAntiXray$representationRuntimeAttachment();
        verify(f.cache(), never()).getChunkNow(anyInt(), anyInt());
        verifyNoInteractions(f.inventory());
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void escapingCoordinatorFailureIsNeverCaughtOrReinterpreted(boolean fatal) throws Exception {
        var f = authoritativeFixture();
        var coordinator = mock(MinecraftResidencyBaselineCoordinator.class);
        Throwable failure = fatal ? new AssertionError("injected fatal failure") : new IllegalStateException("contract");
        when(coordinator.ensureBaseline(f.level(), f.player(), f.chunk())).thenThrow(failure);
        var boundary = boundary(coordinator);
        assertSame(failure, assertThrows(Throwable.class,
                () -> invoke(boundary, mock(ServerGamePacketListenerImpl.class), f,
                        args -> { fail("Escaping failure must not invoke vanilla"); return null; })));
    }

    @Test
    void vanillaFailureIsNotRetriedAndDoesNotResetBaseline() throws Exception {
        var f = authoritativeFixture();
        var boundary = boundary(f.coordinator());
        RuntimeException failure = new IllegalStateException("injected vanilla failure");
        AtomicInteger sends = new AtomicInteger();
        assertSame(failure, assertThrows(RuntimeException.class, () -> invoke(boundary,
                mock(ServerGamePacketListenerImpl.class), f, args -> { sends.incrementAndGet(); throw failure; })));
        assertEquals(1, sends.get());
        assertTrue(f.residency().baselineComplete());
    }

    /** Real Fabric transformation supplies the same enclosing argument without @Local. */
    public static void verifyTransformedWrapper() throws Exception {
        var test = new PlayerChunkSenderBaselineIntegrationTest();
        test.transformed = true;
        test.inactiveBaselinePreservesSendWithoutAcquiringState();
        for (var result : Result.values()) test.everyNormalResultContinuesExactVanillaOnce(result);
        test.establishesBeforeSendAndResendPreservesInterestsSubjectsAndDisclosure();
        test.notReadyStillSendsAndLaterOpportunityUsesSameResidency();
        test.localContainmentContinuesSendAndNeverReopens();
        test.fullLossRestorationAndResendCannotReacquire();
        for (String kind : List.of("missing", "foreignPlayer", "foreignLevel")) {
            test.resolutionInconsistencyUsesExistingOwnershipFailureAndDoesNotCreateMembership(kind);
        }
        test.wrongThreadStillThrowsBeforeLookupAndVanilla();
        test.escapingCoordinatorFailureIsNeverCaughtOrReinterpreted(false);
        test.escapingCoordinatorFailureIsNeverCaughtOrReinterpreted(true);
        test.vanillaFailureIsNotRetriedAndDoesNotResetBaseline();
        test.delayedReadinessThroughInstalledSenderSkipsBaselineAndPreservesV1Context();
    }

    private void delayedReadinessThroughInstalledSenderSkipsBaselineAndPreservesV1Context() throws Exception {
        var f = fixture();
        var coordinator = spy(f.coordinator());
        var sender = (PlayerChunkSender) boundary(coordinator).instance();
        var connection = mock(ServerGamePacketListenerImpl.class);
        connection.player = f.player();
        f.player().connection = connection;
        setField(ServerGamePacketListenerImpl.class, connection, "chunkSender", sender);
        when(f.player().chunkPosition()).thenReturn(CHUNK);
        var map = mock(net.minecraft.server.level.ChunkMap.class);
        setField(net.minecraft.server.level.ServerChunkCache.class, f.cache(), "chunkMap", map);
        setField(net.minecraft.server.level.ChunkMap.class, map, "level", f.level());
        var players = mock(net.minecraft.server.level.PlayerMap.class);
        when(players.getAllPlayers()).thenReturn(java.util.Set.of(f.player()));
        setField(net.minecraft.server.level.ChunkMap.class, map, "playerMap", players);
        var view = mock(net.minecraft.server.level.ChunkTrackingView.class);
        when(f.player().getChunkTrackingView()).thenReturn(view);
        when(view.contains(CHUNK)).thenReturn(true);
        when(f.level().debugSynchronizers()).thenReturn(mock(net.minecraft.util.debug.LevelDebugSynchronizers.class));
        // Membership already exists, but vanilla's initial readiness check has no chunk.
        var initial = net.minecraft.server.level.ChunkMap.class.getDeclaredMethod("markChunkPendingToSend",
                ServerPlayer.class, net.minecraft.world.level.ChunkPos.class);
        initial.setAccessible(true);
        initial.invoke(map, f.player(), CHUNK);
        assertFalse(sender.isPending(CHUNK.pack()));
        sender.sendNextChunks(f.player());
        verifyNoInteractions(coordinator, connection, f.inventory(), f.tracker());
        assertFalse(f.residency().baselineComplete());
        // Actual installed readiness callback queues this same chunk for the existing view.
        when(map.getChunkToSend(CHUNK.pack())).thenReturn(f.chunk());
        var ready = net.minecraft.server.level.ChunkMap.class.getDeclaredMethod("onChunkReadyToSend",
                net.minecraft.server.level.ChunkHolder.class, LevelChunk.class);
        ready.setAccessible(true);
        ready.invoke(map, mock(net.minecraft.server.level.ChunkHolder.class), f.chunk());
        assertTrue(sender.isPending(CHUNK.pack()));
        try (var packets = mockConstruction(net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket.class,
                (packet, context) -> {
                    assertFalse(f.residency().baselineComplete(), "V1 must not acquire a V2 baseline");
                    assertSame(f.chunk(), context.arguments().getFirst());
                    assertEquals(new AntiXrayContext.Context(f.player(), f.level(), f.chunk()), AntiXrayContext.get());
                })) {
            sender.sendNextChunks(f.player());
            assertNull(AntiXrayContext.get());
            assertFalse(sender.isPending(CHUNK.pack()));
            assertEquals(1, packets.constructed().size());
            verify(connection).send(packets.constructed().getFirst());
            sender.onChunkBatchReceivedByClient(1);
            ready.invoke(map, mock(net.minecraft.server.level.ChunkHolder.class), f.chunk());
            sender.sendNextChunks(f.player());
            assertEquals(2, packets.constructed().size());
            verify(connection).send(packets.constructed().getLast());
        }
        assertNull(AntiXrayContext.get());
        assertSame(f.residency(), f.runtime().findResidency(f.player(), CHUNK).orElseThrow());
        verifyNoInteractions(coordinator, f.tracker(), f.inventory());
        assertFalse(f.residency().baselineComplete());
    }

    private static void setField(Class<?> type, Object target, String name, Object value) throws Exception {
        var field = type.getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    private Boundary boundary(MinecraftResidencyBaselineCoordinator coordinator) throws Exception {
        Class<?> type = transformed ? PlayerChunkSender.class : PlayerChunkSenderBaselineMixin.class;
        Object instance = transformed ? new PlayerChunkSender(false) : new PlayerChunkSenderBaselineMixin();
        var field = Arrays.stream(type.getDeclaredFields()).filter(f -> f.getName().contains("mundozAntiXray$baselineCoordinator"))
                .findFirst().orElseThrow();
        field.setAccessible(true);
        field.set(instance, coordinator);
        Method method = Arrays.stream(type.getDeclaredMethods()).filter(m -> m.getName().contains("mundozAntiXray$establishBaselineBeforeSend") && m.getParameterCount() == 5)
                .findFirst().orElseThrow();
        method.setAccessible(true);
        return new Boundary(instance, method);
    }

    private static void invoke(Boundary boundary, ServerGamePacketListenerImpl connection,
                               Fixture f, Operation<Void> original) throws Exception {
        try {
            boundary.method.invoke(boundary.instance, connection, f.level(), f.chunk(), original, f.player());
        } catch (InvocationTargetException wrapped) {
            if (wrapped.getCause() instanceof Error fatal) throw fatal;
            if (wrapped.getCause() instanceof RuntimeException failure) throw failure;
            throw wrapped;
        }
    }

    private record Boundary(Object instance, Method method) {}
}
