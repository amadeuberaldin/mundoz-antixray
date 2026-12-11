package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.mutation;

import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftRepresentationRuntimeAccess;
import com.amadeu.mundozantixray.mixin.PistonBaseMutationMixin;
import com.amadeu.mundozantixray.mixin.PistonFinalizationMutationMixin;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class MinecraftPistonMutationContextTest {
    static { SharedConstants.tryDetectVersion(); Bootstrap.bootStrap(); }
    private final MinecraftServer server = mock(MinecraftServer.class,
            withSettings().extraInterfaces(MinecraftRepresentationRuntimeAccess.class));
    private final ServerLevel level = mock(ServerLevel.class);
    private final BlockPos position = new BlockPos(-17, 32, 15);

    MinecraftPistonMutationContextTest() {
        when(level.getServer()).thenReturn(server);
        when(server.isSameThread()).thenReturn(true);
        when(((MinecraftRepresentationRuntimeAccess) server).mundozAntiXray$isV2RepresentationAuthority()).thenReturn(true);
    }
    @AfterEach void noLeakedMarker() {
        assertFalse(MinecraftPistonMutationContext.consume(level, position));
        framework().clearInlineMocks();
    }

    @Test void matchesExactLevelAndCoordinatesOnlyOnceWithoutWorldReads() {
        var mutable = new BlockPos.MutableBlockPos(position.getX(), position.getY(), position.getZ());
        var context = MinecraftPistonMutationContext.begin(level, mutable);
        try {
            mutable.set(0, 0, 0);
            assertFalse(MinecraftPistonMutationContext.consume(mock(ServerLevel.class), position));
            assertFalse(MinecraftPistonMutationContext.consume(level, position.above()));
            assertTrue(MinecraftPistonMutationContext.consume(level, position));
            assertFalse(MinecraftPistonMutationContext.consume(level, position));
        } finally { context.close(); }
        verify(level, never()).getChunkSource();
        verify(level, never()).getBlockState(any());
    }

    @Test void nestedUnmatchedOrConsumedContextNeverSearchesOuterMarker() {
        var outer = MinecraftPistonMutationContext.begin(level, position);
        try {
            var inner = MinecraftPistonMutationContext.begin(level, position.above());
            try {
                assertFalse(MinecraftPistonMutationContext.consume(level, position));
                assertTrue(MinecraftPistonMutationContext.consume(level, position.above()));
                assertFalse(MinecraftPistonMutationContext.consume(level, position));
            } finally { inner.close(); }
            assertTrue(MinecraftPistonMutationContext.consume(level, position));
            inner = MinecraftPistonMutationContext.begin(level, position);
            try { assertTrue(MinecraftPistonMutationContext.consume(level, position)); }
            finally { inner.close(); }
            assertFalse(MinecraftPistonMutationContext.consume(level, position));
        } finally { outer.close(); }
    }

    @Test void dormantBypassDoesNotReadPositionOrValidateThread() {
        when(((MinecraftRepresentationRuntimeAccess) server).mundozAntiXray$isV2RepresentationAuthority()).thenReturn(false);
        var unread = mock(BlockPos.class);
        assertNull(MinecraftPistonMutationContext.begin(level, unread));
        verifyNoInteractions(unread);
        verify(server, never()).isSameThread();
        assertNull(MinecraftPistonMutationContext.begin(mock(Level.class), unread));
    }

    @Test void activeWrongThreadRejectsBeforeCapturingPosition() {
        when(server.isSameThread()).thenReturn(false);
        var unread = mock(BlockPos.class);
        assertThrows(IllegalStateException.class, () -> MinecraftPistonMutationContext.begin(level, unread));
        verifyNoInteractions(unread);
    }

    @ParameterizedTest
    @ValueSource(strings = {"pistonEventWrite", "pistonMoveWrite", "pistonHeadRemoval",
            "pistonTickWrite", "pistonFinalWrite", "pistonFinalDestroy"})
    void everyWrapperPreservesArgumentsResultExceptionsAndNestedScopes(String name) throws Exception {
        verifyWrapper(name, false);
    }

    public static void verifyTransformedWrappers() throws Exception {
        var fixture = new MinecraftPistonMutationContextTest();
        try {
            for (String name : new String[]{"pistonEventWrite", "pistonMoveWrite", "pistonHeadRemoval",
                    "pistonTickWrite", "pistonFinalWrite", "pistonFinalDestroy"}) fixture.verifyWrapper(name, true);
        } finally { fixture.noLeakedMarker(); }
    }

    private void verifyWrapper(String name, boolean transformed) throws Exception {
        for (boolean active : new boolean[]{false, true}) {
            when(((MinecraftRepresentationRuntimeAccess) server).mundozAntiXray$isV2RepresentationAuthority()).thenReturn(active);
            for (int behavior = 0; behavior < 4; behavior++) {
                int mode = behavior;
                Throwable failure = mode == 3 ? new AssertionError("native") : new IllegalStateException("native");
                boolean base = name.equals("pistonEventWrite") || name.equals("pistonMoveWrite") || name.equals("pistonHeadRemoval");
                Class<?> type = transformed
                        ? (base ? net.minecraft.world.level.block.piston.PistonBaseBlock.class
                                : net.minecraft.world.level.block.piston.PistonMovingBlockEntity.class)
                        : (base ? PistonBaseMutationMixin.class : PistonFinalizationMutationMixin.class);
                var method = Arrays.stream(type.getDeclaredMethods()).filter(m -> m.getName().contains("mundozAntiXray$" + name)).findFirst().orElseThrow();
                method.setAccessible(true);
                Object receiver = Modifier.isStatic(method.getModifiers()) ? null : transformed ? mock(type) : base
                        ? new PistonBaseMutationMixin() { } : new PistonFinalizationMutationMixin() { };
                Object[] nativeArgs = name.equals("pistonFinalDestroy")
                        ? new Object[]{Blocks.STONE.defaultBlockState(), Blocks.AIR.defaultBlockState(), level, position, 3}
                        : name.equals("pistonHeadRemoval") ? new Object[]{level, position, false}
                        : new Object[]{level, position, Blocks.AIR.defaultBlockState(), 82};
                AtomicInteger calls = new AtomicInteger();
                Operation<Object> original = args -> {
                    calls.incrementAndGet(); assertArrayEquals(nativeArgs, args);
                    assertEquals(active, MinecraftPistonMutationContext.consume(level, position));
                    // Includes a no-op return: consumption precedes any state/result comparison.
                    assertFalse(MinecraftPistonMutationContext.consume(level, position));
                    if (mode == 2) throw (RuntimeException) failure;
                    if (mode == 3) throw (Error) failure;
                    return name.equals("pistonFinalDestroy") ? null : mode == 0;
                };
                Object[] args = Arrays.copyOf(nativeArgs, nativeArgs.length + 1);
                args[args.length - 1] = original;
                var outer = MinecraftPistonMutationContext.begin(level, position.above());
                try {
                    if (mode >= 2) {
                        var thrown = assertThrows(InvocationTargetException.class, () -> method.invoke(receiver, args));
                        assertSame(failure, thrown.getCause());
                    } else assertEquals(name.equals("pistonFinalDestroy") ? null : mode == 0, method.invoke(receiver, args));
                    assertEquals(1, calls.get());
                    assertFalse(MinecraftPistonMutationContext.consume(level, position));
                    assertEquals(active, MinecraftPistonMutationContext.consume(level, position.above()));
                } finally { if (outer != null) outer.close(); }
            }
        }
    }

    @Test void callWithoutStorageWriteRestoresOuterContext() {
        var outer = MinecraftPistonMutationContext.begin(level, position);
        try {
            var inner = MinecraftPistonMutationContext.begin(level, position.above());
            try { /* Native operation declines to write. */ } finally { inner.close(); }
            assertTrue(MinecraftPistonMutationContext.consume(level, position));
        } finally { outer.close(); }
    }
}
