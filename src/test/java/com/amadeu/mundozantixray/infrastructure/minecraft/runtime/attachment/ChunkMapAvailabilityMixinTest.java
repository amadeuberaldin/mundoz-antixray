package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment;

import com.amadeu.mundozantixray.mixin.ChunkMapAvailabilityMixin;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftServerRepresentationRuntime;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftRepresentationResidency;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ChunkLevel;
import net.minecraft.server.level.DistanceManager;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ChunkMapAvailabilityMixinTest {
    static {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }
    private static final ChunkPos POS = new ChunkPos(2, 3);
    private static final String TARGET = "updateChunkScheduling(JILnet/minecraft/server/level/ChunkHolder;I)Lnet/minecraft/server/level/ChunkHolder;";

    @Test
    void exactTwoRequiredTargetsAndNoPolicyInWrapper() throws Exception {
        var method = wrapper();
        var annotation = method.getAnnotation(WrapOperation.class);
        assertArrayEquals(new String[]{TARGET}, annotation.method());
        assertEquals(2, annotation.require());
        assertEquals(2, annotation.allow());
        assertEquals(-1, annotation.at()[0].ordinal());
        assertEquals("Lnet/minecraft/server/level/ChunkHolder;setTicketLevel(I)V", annotation.at()[0].target());
        var installed = read(ChunkMap.class).methods.stream()
                .filter(m -> (m.name + m.desc).equals(TARGET)).findFirst().orElseThrow();
        assertEquals(2, calls(installed).stream().filter(c -> c.name.equals("setTicketLevel")
                && c.owner.equals("net/minecraft/server/level/ChunkHolder") && c.desc.equals("(I)V")).count());
        var body = read(ChunkMapAvailabilityMixin.class).methods.stream()
                .filter(m -> m.name.equals(method.getName())).findFirst().orElseThrow();
        assertTrue(body.tryCatchBlocks.isEmpty());
        assertEquals(List.of("getServer", "mundozAntiXray$isV2RepresentationAuthority", "valueOf", "call",
                "getFullStatus", "valueOf", "call", "getFullStatus", "getPos", "onFullStatusTransition"),
                calls(body).stream().map(c -> c.name).toList());
    }

    @Test
    void capturesBeforeAndAfterAndDelegatesSynchronouslyWithExactArguments() throws Throwable {
        List<String> order = new ArrayList<>();
        ServerLevel level = mock(ServerLevel.class);
        ChunkHolder holder = mock(ChunkHolder.class);
        when(holder.getPos()).thenReturn(POS);
        AtomicInteger current = new AtomicInteger(33);
        when(holder.getFullStatus()).thenAnswer(call -> {
            order.add("status:" + current.get());
            return ChunkLevel.fullStatus(current.get());
        });
        try (var coordinators = mockConstruction(MinecraftRepresentationAvailabilityCoordinator.class,
                (coordinator, context) -> when(coordinator.onFullStatusTransition(
                        same(level), same(POS), same(FullChunkStatus.FULL), same(FullChunkStatus.INACCESSIBLE)))
                        .thenAnswer(call -> {
                            order.add("coordinate");
                            assertEquals(34, current.get());
                            return MinecraftRepresentationAvailabilityCoordinator.Result.CHUNK_POISONED;
                        }))) {
            Object mixin = instance(level);
            invoke(mixin, holder, 34, arguments -> {
                order.add("vanilla");
                assertSame(holder, arguments[0]);
                assertEquals(34, arguments[1]);
                assertEquals(33, current.getAndSet((int) arguments[1]));
                return null;
            });
            order.add("remaining vanilla");
            assertEquals(List.of("status:33", "vanilla", "status:34", "coordinate", "remaining vanilla"), order);
            verify(coordinators.constructed().getFirst()).onFullStatusTransition(
                    level, POS, FullChunkStatus.FULL, FullChunkStatus.INACCESSIBLE);
            verifyNoMoreInteractions(coordinators.constructed().getFirst());
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void vanillaFailureEscapesWithoutReportingCompletion(boolean fatal) throws Throwable {
        try (var coordinators = mockConstruction(MinecraftRepresentationAvailabilityCoordinator.class)) {
            Object mixin = instance(mock(ServerLevel.class));
            ChunkHolder holder = mock(ChunkHolder.class);
            when(holder.getFullStatus()).thenReturn(FullChunkStatus.FULL);
            Throwable failure = fatal ? new AssertionError("vanilla") : new IllegalStateException("vanilla");
            AtomicInteger attempts = new AtomicInteger();
            assertSame(failure, assertThrows(Throwable.class, () -> invoke(mixin, holder, 34, arguments -> {
                attempts.incrementAndGet();
                if (failure instanceof Error error) throw error;
                throw (RuntimeException) failure;
            })));
            assertEquals(1, attempts.get());
            verify(holder, times(1)).getFullStatus();
            verifyNoInteractions(coordinators.constructed().getFirst());
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void coordinationExceptionsAreNotReinterpretedByMixin(boolean fatal) throws Throwable {
        Throwable failure = fatal ? new AssertionError("coordination") : new IllegalStateException("contract");
        try (var coordinators = mockConstruction(MinecraftRepresentationAvailabilityCoordinator.class,
                (coordinator, context) -> doAnswer(call -> {
                    if (failure instanceof Error error) throw error;
                    throw (RuntimeException) failure;
                }).when(coordinator).onFullStatusTransition(any(), any(), any(), any()))) {
            Object mixin = instance(mock(ServerLevel.class));
            ChunkHolder holder = mock(ChunkHolder.class);
            when(holder.getPos()).thenReturn(POS);
            when(holder.getFullStatus()).thenReturn(FullChunkStatus.FULL, FullChunkStatus.INACCESSIBLE);
            AtomicInteger writes = new AtomicInteger();
            assertSame(failure, assertThrows(Throwable.class, () -> invoke(mixin, holder, 34, arguments -> {
                writes.incrementAndGet();
                return null;
            })));
            assertEquals(1, writes.get());
        }
    }

    @Test
    void realCoordinatorPoisonsAndReclaimCannotRestoreMembership() throws Throwable {
        MinecraftServer server = mock(MinecraftServer.class,
                withSettings().extraInterfaces(MinecraftRepresentationRuntimeAccess.class));
        when(server.isSameThread()).thenReturn(true);
        ServerLevel level = mock(ServerLevel.class);
        when(level.getServer()).thenReturn(server);
        var attachment = new MinecraftRepresentationRuntimeAttachment(server);
        when(((MinecraftRepresentationRuntimeAccess) server).mundozAntiXray$representationRuntimeAttachment())
                .thenReturn(attachment);
        var root = new MinecraftServerRepresentationRuntime(server);
        var runtime = root.registerLevel(level);
        attachment.beginStarting(root);
        attachment.activate();
        ServerPlayer player = mock(ServerPlayer.class);
        when(player.level()).thenReturn(level);
        var residency = runtime.beginResidency(player, POS);
        var other = runtime.beginResidency(player, new ChunkPos(8, 9));
        ChunkHolder holder = mock(ChunkHolder.class);
        when(holder.getPos()).thenReturn(POS);
        AtomicInteger ticket = new AtomicInteger(32);
        when(holder.getFullStatus()).thenAnswer(call -> ChunkLevel.fullStatus(ticket.get()));
        Object mixin = instance(level);
        Operation<Void> setter = args -> { ticket.set((int) args[1]); return null; };
        invoke(mixin, holder, 33, setter); // Still FULL.
        assertEquals(MinecraftRepresentationResidency.State.OPEN_PROTECTED, residency.state());
        invoke(mixin, holder, 34, setter);
        assertEquals(MinecraftRepresentationResidency.State.VISIBLE_ONLY, residency.state());
        invoke(mixin, holder, 34, setter);
        invoke(mixin, holder, 33, setter); // Reclaim-site semantics.
        assertSame(residency, runtime.findResidency(player, POS).orElseThrow());
        assertEquals(MinecraftRepresentationResidency.State.VISIBLE_ONLY, residency.state());
        assertTrue(other.protectedState().isPresent());
        // An unusable observer must cause broader containment but permit vanilla continuation.
        runtime.activeMutationObserver().orElseThrow().close();
        invoke(mixin, holder, 34, setter);
        assertEquals(34, ticket.get());
        assertEquals(MinecraftRepresentationRuntimeAttachment.State.FAILED, attachment.snapshot().state());
        assertTrue(attachment.snapshot().operationalRoot().isEmpty());
        verify(level, never()).getChunkSource();
        verify(server, never()).getPlayerList();
    }

    @Test
    void installedLifecycleUpdatesStatusBeforeFutureProcessing() throws Exception {
        var setter = read(ChunkHolder.class).methods.stream()
                .filter(m -> m.name.equals("setTicketLevel")).findFirst().orElseThrow();
        assertTrue(calls(setter).isEmpty()); // Installed setter is only a field assignment.
        var updates = read(DistanceManager.class).methods.stream()
                .filter(m -> m.name.equals("runAllUpdates")).findFirst().orElseThrow();
        var names = calls(updates).stream().map(c -> c.name).toList();
        assertTrue(names.indexOf("runDistanceUpdates") < names.indexOf("updateHighestAllowedStatus"));
        assertTrue(names.indexOf("updateHighestAllowedStatus") < names.indexOf("updateFutures"));
    }

    @Test
    void inactiveAvailabilityDoesNotCaptureStatusOrCoordinate() throws Throwable {
        ServerLevel level = mock(ServerLevel.class);
        try (var coordinators = mockConstruction(MinecraftRepresentationAvailabilityCoordinator.class)) {
            Object mixin = instance(level);
            when(((MinecraftRepresentationRuntimeAccess) level.getServer()).mundozAntiXray$isV2RepresentationAuthority()).thenReturn(false);
            ChunkHolder holder = mock(ChunkHolder.class);
            AtomicInteger calls = new AtomicInteger();
            invoke(mixin, holder, 34, args -> {
                calls.incrementAndGet(); assertArrayEquals(new Object[]{holder, 34}, args); return null;
            });
            assertEquals(1, calls.get());
            verifyNoInteractions(holder, coordinators.constructed().getFirst());
            for (Throwable failure : List.of(new IllegalStateException("native"), new AssertionError("native"))) {
                assertSame(failure, assertThrows(Throwable.class, () -> invoke(mixin, holder, 34, args -> {
                    calls.incrementAndGet();
                    if (failure instanceof Error e) throw e;
                    throw (RuntimeException) failure;
                })));
            }
            assertEquals(3, calls.get()); verifyNoInteractions(holder, coordinators.constructed().getFirst());
        }
    }

    private static Object instance(ServerLevel level) throws Exception {
        if (level.getServer() == null) {
            when(level.getServer()).thenReturn(mock(MinecraftServer.class,
                    withSettings().extraInterfaces(MinecraftRepresentationRuntimeAccess.class)));
        }
        when(((MinecraftRepresentationRuntimeAccess) level.getServer()).mundozAntiXray$isV2RepresentationAuthority()).thenReturn(true);
        var mixin = new ChunkMapAvailabilityMixin() {};
        var field = ChunkMapAvailabilityMixin.class.getDeclaredField("level");
        field.setAccessible(true);
        field.set(mixin, level);
        return mixin;
    }

    private static Method wrapper() {
        return Arrays.stream(ChunkMapAvailabilityMixin.class.getDeclaredMethods())
                .filter(m -> m.isAnnotationPresent(WrapOperation.class)).findFirst().orElseThrow();
    }

    private static void invoke(Object mixin, ChunkHolder holder, int ticket, Operation<Void> original) throws Throwable {
        var method = wrapper();
        method.setAccessible(true);
        try {
            method.invoke(mixin, holder, ticket, original);
        } catch (InvocationTargetException failure) {
            throw failure.getCause();
        }
    }

    private static ClassNode read(Class<?> type) throws Exception {
        try (var stream = type.getResourceAsStream("/" + type.getName().replace('.', '/') + ".class")) {
            assertNotNull(stream);
            ClassNode node = new ClassNode();
            new ClassReader(stream).accept(node, 0);
            return node;
        }
    }

    private static List<MethodInsnNode> calls(MethodNode method) {
        return Arrays.stream(method.instructions.toArray()).filter(MethodInsnNode.class::isInstance)
                .map(MethodInsnNode.class::cast).toList();
    }
}
