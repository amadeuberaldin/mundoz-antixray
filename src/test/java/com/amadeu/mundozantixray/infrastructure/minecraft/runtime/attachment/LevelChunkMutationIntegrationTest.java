package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment;

import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.mutation.MinecraftPistonMutationContext;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import static com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftOperationalFixture.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class LevelChunkMutationIntegrationTest {
    private final Fixture f=fixture();
    private final MinecraftRepresentationMutationCoordinator coordinator=new MinecraftRepresentationMutationCoordinator();
    LevelChunkMutationIntegrationTest() {
        when(((MinecraftRepresentationRuntimeAccess)f.server()).mundozAntiXray$isV2RepresentationAuthority()).thenReturn(true);
    }
    @Test void nativeOperationRunsOnceAndAdmissionFailureCannotReplaceItsResult() {
        var count=new AtomicInteger();
        when(f.level().dimension()).thenThrow(new IllegalStateException("admission lookup"));
        var previous=Blocks.STONE.defaultBlockState();
        assertSame(previous,coordinator.observeOperationalSectionWrite(f.chunk(),FIRST,Blocks.AIR.defaultBlockState(),()->{
            count.incrementAndGet(); return previous;
        }));
        assertEquals(1,count.get()); assertNull(f.root().existingRevelation());
    }
    @Test void nativeExceptionsIncludingAfterStorageAreNeverRetriedOrConverted() {
        var count=new AtomicInteger();
        for(Throwable failure:List.of(new IllegalStateException("stored then failed"),new AssertionError("fatal"))) {
            var thrown=assertThrows(failure.getClass(),()->coordinator.observeOperationalSectionWrite(f.chunk(),FIRST,
                    Blocks.AIR.defaultBlockState(),()->{
                        count.incrementAndGet();
                        if(failure instanceof Error e) throw e;
                        throw (RuntimeException)failure;
                    }));
            assertSame(failure,thrown);
        }
        assertEquals(2,count.get()); assertNull(f.root().existingRevelation());
        verifyNoInteractions(f.cache());
    }
    @Test void matchingNoOpConsumesMarkerBeforeStorageAndNestedMutationDoesNotInheritIt() {
        var context=MinecraftPistonMutationContext.begin(f.level(),FIRST);
        try {
            var stone=Blocks.STONE.defaultBlockState();
            assertSame(stone,coordinator.observeOperationalSectionWrite(f.chunk(),FIRST,stone,()->{
                assertFalse(MinecraftPistonMutationContext.consume(f.level(),FIRST));
                assertSame(stone,coordinator.observeOperationalSectionWrite(f.chunk(),FIRST.above(),stone,()->stone));
                return stone;
            }));
            assertFalse(MinecraftPistonMutationContext.consume(f.level(),FIRST));
        } finally { context.close(); }
        assertNull(f.root().existingRevelation());
    }
    @Test void dormantBypassDoesNotCapturePositionOrResolveOwnership() {
        when(((MinecraftRepresentationRuntimeAccess)f.server()).mundozAntiXray$isV2RepresentationAuthority()).thenReturn(false);
        var position=mock(BlockPos.class); var state=Blocks.STONE.defaultBlockState();
        clearInvocations(f.server());
        assertSame(state,coordinator.observeOperationalSectionWrite(f.chunk(),position,state,()->state));
        verifyNoInteractions(position,f.cache());
        verify(f.server(),never()).isSameThread();
        verify((MinecraftRepresentationRuntimeAccess)f.server(),never()).mundozAntiXray$representationRuntimeAttachment();
    }
    @Test void capturesMutablePositionBeforeNativeOperation() {
        when(f.server().getLevel(f.level().dimension())).thenReturn(f.level());
        var mutable=new BlockPos.MutableBlockPos(FIRST.getX(),FIRST.getY(),FIRST.getZ());
        when(f.sections()[0].getBlockState(anyInt(),anyInt(),anyInt())).thenReturn(Blocks.DIAMOND_ORE.defaultBlockState());
        coordinator.observeOperationalSectionWrite(f.chunk(),mutable,Blocks.AIR.defaultBlockState(),()->{
            mutable.set(0,0,0); return Blocks.STONE.defaultBlockState();
        });
        assertNotNull(f.root().existingRevelation());
        assertEquals(6,f.root().existingRevelation().counters().retained());
    }
    public static void verifyTransformedWrapper() throws Exception {
        var f=fixture(); var access=(MinecraftRepresentationRuntimeAccess)f.server();
        when(access.mundozAntiXray$isV2RepresentationAuthority()).thenReturn(true);
        var wrapper=java.util.Arrays.stream(LevelChunk.class.getDeclaredMethods())
                .filter(m->m.getName().contains("mundozAntiXray$observeSectionWrite"))
                .filter(m->java.util.Arrays.equals(m.getParameterTypes(),new Class<?>[]{LevelChunkSection.class,
                        int.class,int.class,int.class,BlockState.class,com.llamalad7.mixinextras.injector.wrapoperation.Operation.class,BlockPos.class}))
                .findFirst().orElseThrow();
        wrapper.setAccessible(true);
        var section=mock(LevelChunkSection.class); var next=Blocks.AIR.defaultBlockState(); var old=Blocks.STONE.defaultBlockState();
        var count=new AtomicInteger();
        com.llamalad7.mixinextras.injector.wrapoperation.Operation<BlockState> original=args->{
            assertArrayEquals(new Object[]{section,1,2,3,next},args);
            assertFalse(MinecraftPistonMutationContext.consume(f.level(),FIRST)); count.incrementAndGet(); return old;
        };
        var context=MinecraftPistonMutationContext.begin(f.level(),FIRST);
        try { assertSame(old,wrapper.invoke(f.chunk(),section,1,2,3,next,original,FIRST)); }
        finally { context.close(); }
        assertEquals(1,count.get()); assertNull(f.root().existingRevelation());
        when(access.mundozAntiXray$isV2RepresentationAuthority()).thenReturn(false);
        var position=mock(BlockPos.class); clearInvocations(f.server(),f.cache());
        assertSame(old,wrapper.invoke(f.chunk(),section,1,2,3,next,original,position));
        for(Throwable failure:List.of(new IllegalStateException("native"),new AssertionError("native"))) {
            com.llamalad7.mixinextras.injector.wrapoperation.Operation<BlockState> throwing=args->{
                count.incrementAndGet(); if(failure instanceof Error e)throw e; throw (RuntimeException)failure;
            };
            var thrown=assertThrows(java.lang.reflect.InvocationTargetException.class,
                    ()->wrapper.invoke(f.chunk(),section,1,2,3,next,throwing,position));
            assertSame(failure,thrown.getCause());
        }
        assertEquals(4,count.get()); verifyNoInteractions(position,f.cache());
        verify(f.server(),never()).isSameThread();
        verify(access,never()).mundozAntiXray$representationRuntimeAttachment();
        System.out.println("TRANSFORMED_MUTATION_WRAPPER_EXECUTED_OK");
    }
}
