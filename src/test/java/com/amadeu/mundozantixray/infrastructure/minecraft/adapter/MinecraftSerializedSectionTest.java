package com.amadeu.mundozantixray.infrastructure.minecraft.adapter;

import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import java.util.Set;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static com.amadeu.mundozantixray.infrastructure.minecraft.adapter.PreparedMinecraftSectionRepresentation.Outcome.*;

class MinecraftSerializedSectionTest {
    final MinecraftSectionRepresentationWriter writer=new MinecraftSectionRepresentationWriter(new MinecraftDesiredBlockStateMapper());

    LevelChunkSection encoded(int expected, int written) {
        var section=mock(LevelChunkSection.class);
        when(section.getSerializedSize()).thenReturn(expected);
        doAnswer(call->{ ((FriendlyByteBuf)call.getArgument(0)).writeZero(written); return null; })
                .when(section).write(any(FriendlyByteBuf.class));
        return section;
    }
    @Test void legacyConstructorAndPublicBytesAreDefensive() {
        byte[] bytes={1,2,3};
        var prepared=new PreparedMinecraftSectionRepresentation(bytes,AUTHORITATIVE,Set.of());
        bytes[0]=9; prepared.serializedBytes()[1]=9;
        assertArrayEquals(new byte[]{1,2,3},prepared.serializedBytes());
        assertThrows(IllegalArgumentException.class,()->new PreparedMinecraftSectionRepresentation(bytes,TRANSFORMED,Set.of()));
        assertThrows(IllegalArgumentException.class,()->new PreparedMinecraftSectionRepresentation(bytes,AUTHORITATIVE,
                Set.of(new MinecraftSectionBlockPosition(1,2,3))));
    }
    @Test void preparedPayloadDoesNotAliasDestinationOrPublicCopy() {
        var section=encoded(8,8); var payload=writer.prepareAuthoritative(section);
        payload.serializedBytes()[0]=5;
        var destination=new FriendlyByteBuf(Unpooled.buffer(8,8));
        try {
            writer.appendSerialized(payload,destination); assertEquals(8,destination.writerIndex());
            destination.setByte(0,9); assertEquals(0,payload.serializedBytes()[0]);
        } finally { destination.release(); }
        verify(section,times(1)).write(any());
    }
    @ParameterizedTest @ValueSource(ints={7,9})
    void transformedGrowthAndShrinkageFallBack(int size) {
        var source=encoded(8,8); var transformed=encoded(size,size);
        var result=writer.preparePrivate(source,transformed);
        assertEquals(AUTHORITATIVE,result.outcome()); assertEquals(8,result.serializedBytes().length);
        verify(transformed).recalcBlockCounts(); verify(source).write(any());
    }
    @Test void exactTransformedBytesAndCounts() {
        var source=encoded(8,8); var transformed=encoded(8,8);
        assertEquals(TRANSFORMED,writer.preparePrivate(source,transformed).outcome());
        verify(source,never()).write(any()); verify(transformed,times(1)).recalcBlockCounts();
    }
    @Test void recalcFailureFallsBackAndAuthoritativeFailurePropagates() {
        var source=encoded(8,8); var transformed=encoded(8,8);
        doThrow(new IllegalStateException("recalc")).when(transformed).recalcBlockCounts();
        assertEquals(AUTHORITATIVE,writer.preparePrivate(source,transformed).outcome());
        var failure=new IllegalStateException("authoritative write"); doThrow(failure).when(source).write(any());
        assertSame(failure,assertThrows(IllegalStateException.class,()->writer.preparePrivate(source,transformed)));
    }
    @Test void transformationWriteFailureFallsBack() {
        var source=encoded(8,8); var transformed=encoded(8,8);
        doThrow(new IllegalStateException("private write")).when(transformed).write(any());
        assertEquals(AUTHORITATIVE,writer.preparePrivate(source,transformed).outcome());
    }
    @Test void structuralAndFatalFailuresDoNotFallBack() {
        var source=encoded(8,8); var transformed=encoded(8,8);
        assertThrows(IllegalArgumentException.class,()->writer.preparePrivate(source,source));
        var fatal=new AssertionError("fatal"); doThrow(fatal).when(transformed).recalcBlockCounts();
        assertSame(fatal,assertThrows(AssertionError.class,()->writer.preparePrivate(source,transformed)));
        verify(source,never()).write(any());
    }
    @Test void preparationFailureLeavesDestinationUnchangedAndAppendDoesNotRetry() {
        var source=encoded(8,7);
        var destination=new FriendlyByteBuf(Unpooled.buffer(2,2)); destination.writeByte(42);
        try {
            assertThrows(IllegalStateException.class,()->writer.appendSerialized(writer.prepareAuthoritative(source),destination));
            assertEquals(1,destination.writerIndex()); assertEquals(42,destination.getByte(0));
            var valid=encoded(8,8); var payload=writer.prepareAuthoritative(valid);
            assertThrows(IndexOutOfBoundsException.class,()->writer.appendSerialized(payload,destination));
            verify(valid,times(1)).write(any()); assertEquals(1,destination.writerIndex());
        } finally { destination.release(); }
    }
    @Test void authoritativeSizeReadFailureIsNotRetriedAsTransformationFailure() {
        var source=encoded(8,8); var transformed=encoded(8,8);
        var failure=new IllegalStateException("source size");
        when(source.getSerializedSize()).thenThrow(failure).thenReturn(8);
        assertSame(failure,assertThrows(IllegalStateException.class,()->writer.preparePrivate(source,transformed)));
        verify(source,times(1)).getSerializedSize();
        verify(source,never()).write(any()); verify(transformed,never()).recalcBlockCounts();
    }
}
