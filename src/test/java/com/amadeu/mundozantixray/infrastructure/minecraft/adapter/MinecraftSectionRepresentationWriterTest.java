package com.amadeu.mundozantixray.infrastructure.minecraft.adapter;

import com.amadeu.mundozantixray.domain.model.BlockIdentity;
import com.amadeu.mundozantixray.domain.model.ReplacementRepresentation;
import com.amadeu.mundozantixray.domain.model.ReplacementResult;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.ByteBufUtil;
import io.netty.buffer.Unpooled;
import net.minecraft.SharedConstants;
import net.minecraft.core.Holder;
import net.minecraft.core.IdMapper;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.Strategy;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class MinecraftSectionRepresentationWriterTest {
    private static final int X = 2;
    private static final int Y = 3;
    private static final int Z = 4;

    static {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void transformedSectionRoundTripsWithoutChangingAuthoritativeSource() {
        LevelChunkSection authoritative = section(Blocks.STONE.defaultBlockState());
        authoritative.setBlockState(
                X,
                Y,
                Z,
                Blocks.DIAMOND_ORE.defaultBlockState(),
                false
        );
        authoritative.recalcBlockCounts();
        byte[] before = serialize(authoritative);

        byte[] output = write(
                writer(new MinecraftDesiredBlockStateMapper()),
                authoritative,
                List.of(replace(X, Y, Z))
        );
        LevelChunkSection decoded = decode(output, authoritative);

        assertEquals(authoritative.getSerializedSize(), output.length);
        assertEquals(Blocks.STONE.defaultBlockState(), decoded.getBlockState(X, Y, Z));
        assertEquals(
                Blocks.DIAMOND_ORE.defaultBlockState(),
                authoritative.getBlockState(X, Y, Z)
        );
        assertArrayEquals(before, serialize(authoritative));
        assertEquals(4096, unsignedShort(output, 0));
        assertEquals(0, unsignedShort(output, 2));
    }

    @Test
    void recalculatedOutputCountsMatchFluidReplacement() {
        LevelChunkSection authoritative = section(Blocks.STONE.defaultBlockState());
        authoritative.setBlockState(X, Y, Z, Blocks.LAVA.defaultBlockState(), false);
        authoritative.recalcBlockCounts();

        byte[] output = write(
                writer(new MinecraftDesiredBlockStateMapper()),
                authoritative,
                List.of(new MinecraftSectionBlockRepresentation(
                        X,
                        Y,
                        Z,
                        BlockIdentity.LAVA,
                        replaceResult()
                ))
        );
        LevelChunkSection decoded = decode(output, authoritative);

        assertEquals(4096, unsignedShort(output, 0));
        assertEquals(0, unsignedShort(output, 2));
        assertEquals(
                Blocks.STONE.defaultBlockState(),
                decoded.getBlockState(X, Y, Z)
        );
        assertEquals(
                Blocks.LAVA.defaultBlockState(),
                authoritative.getBlockState(X, Y, Z)
        );
    }

    @Test
    void replacementChangesOnlyPreparedOutputPosition() {
        LevelChunkSection authoritative = section(Blocks.STONE.defaultBlockState());
        authoritative.setBlockState(
                X,
                Y,
                Z,
                Blocks.DIAMOND_ORE.defaultBlockState(),
                false
        );
        authoritative.setBlockState(
                5,
                6,
                7,
                Blocks.GOLD_ORE.defaultBlockState(),
                false
        );
        authoritative.recalcBlockCounts();

        LevelChunkSection decoded = decode(
                write(
                        writer(new MinecraftDesiredBlockStateMapper()),
                        authoritative,
                        List.of(replace(X, Y, Z))
                ),
                authoritative
        );

        assertEquals(Blocks.STONE.defaultBlockState(), decoded.getBlockState(X, Y, Z));
        assertEquals(
                Blocks.GOLD_ORE.defaultBlockState(),
                decoded.getBlockState(5, 6, 7)
        );
    }

    @Test
    void keepVisibleOnlyBatchProducesAuthoritativeBytesWithoutMapping() {
        LevelChunkSection authoritative = section(Blocks.STONE.defaultBlockState());
        authoritative.setBlockState(
                X,
                Y,
                Z,
                Blocks.DIAMOND_ORE.defaultBlockState(),
                false
        );
        authoritative.recalcBlockCounts();
        MinecraftDesiredBlockStateMapper mapper = mock(
                MinecraftDesiredBlockStateMapper.class
        );

        byte[] output = write(
                writer(mapper),
                authoritative,
                List.of(keepVisible(X, Y, Z))
        );

        assertArrayEquals(serialize(authoritative), output);
        verifyNoInteractions(mapper);
    }

    @Test
    void staleIdentityProducesCompleteAuthoritativeFallback() {
        LevelChunkSection authoritative = section(Blocks.STONE.defaultBlockState());
        authoritative.setBlockState(X, Y, Z, Blocks.GOLD_ORE.defaultBlockState(), false);
        authoritative.recalcBlockCounts();
        MinecraftDesiredBlockStateMapper mapper = mock(
                MinecraftDesiredBlockStateMapper.class
        );

        byte[] output = write(
                writer(mapper),
                authoritative,
                List.of(replace(X, Y, Z))
        );

        assertArrayEquals(serialize(authoritative), output);
        verifyNoInteractions(mapper);
    }

    @Test
    void oneStaleItemPreventsEveryTransformation() {
        LevelChunkSection authoritative = section(Blocks.STONE.defaultBlockState());
        authoritative.setBlockState(
                X,
                Y,
                Z,
                Blocks.DIAMOND_ORE.defaultBlockState(),
                false
        );
        authoritative.setBlockState(8, 9, 10, Blocks.GOLD_ORE.defaultBlockState(), false);
        authoritative.recalcBlockCounts();
        MinecraftDesiredBlockStateMapper mapper = mock(
                MinecraftDesiredBlockStateMapper.class
        );

        byte[] output = write(
                writer(mapper),
                authoritative,
                List.of(
                        replace(X, Y, Z),
                        replace(8, 9, 10)
                )
        );

        assertArrayEquals(serialize(authoritative), output);
        verifyNoInteractions(mapper);
    }

    @Test
    void transformedMappingFailureProducesFreshAuthoritativeFallback() {
        LevelChunkSection authoritative = section(Blocks.STONE.defaultBlockState());
        BlockState diamond = Blocks.DIAMOND_ORE.defaultBlockState();
        authoritative.setBlockState(X, Y, Z, diamond, false);
        authoritative.recalcBlockCounts();
        MinecraftDesiredBlockStateMapper mapper = mock(
                MinecraftDesiredBlockStateMapper.class
        );
        when(mapper.map(diamond, replaceResult()))
                .thenThrow(new IllegalStateException("mapping failure"));

        byte[] output = write(
                writer(mapper),
                authoritative,
                List.of(replace(X, Y, Z))
        );

        assertArrayEquals(serialize(authoritative), output);
        verify(mapper).map(diamond, replaceResult());
    }

    @Test
    void absentReplacementPaletteEntryCharacterizesGrowthAndTriggersFallback() {
        LevelChunkSection authoritative = section(Blocks.AIR.defaultBlockState());
        authoritative.setBlockState(
                X,
                Y,
                Z,
                Blocks.DIAMOND_ORE.defaultBlockState(),
                false
        );
        authoritative.recalcBlockCounts();

        LevelChunkSection independentlyTransformed = authoritative.copy();
        independentlyTransformed.setBlockState(
                X,
                Y,
                Z,
                Blocks.STONE.defaultBlockState(),
                false
        );
        independentlyTransformed.recalcBlockCounts();

        assertNotEquals(
                authoritative.getSerializedSize(),
                independentlyTransformed.getSerializedSize()
        );

        byte[] output = write(
                writer(new MinecraftDesiredBlockStateMapper()),
                authoritative,
                List.of(replace(X, Y, Z))
        );

        assertArrayEquals(serialize(authoritative), output);
        assertEquals(
                Blocks.DIAMOND_ORE.defaultBlockState(),
                decode(output, authoritative).getBlockState(X, Y, Z)
        );
    }

    @Test
    void finalAppendOccursExactlyOnceWithCompleteBytes() {
        LevelChunkSection authoritative = section(Blocks.STONE.defaultBlockState());
        FriendlyByteBuf destination = mock(FriendlyByteBuf.class);

        writer(new MinecraftDesiredBlockStateMapper()).write(
                authoritative,
                List.of(),
                destination
        );

        ArgumentCaptor<byte[]> bytes = ArgumentCaptor.forClass(byte[].class);
        verify(destination, times(1)).writeBytes(bytes.capture());
        assertArrayEquals(serialize(authoritative), bytes.getValue());
    }

    @Test
    void failedFinalAppendPropagatesWithoutMutatingFixedDestination() {
        LevelChunkSection authoritative = section(Blocks.STONE.defaultBlockState());
        ByteBuf backing = Unpooled.buffer(1, 1);
        FriendlyByteBuf destination = new FriendlyByteBuf(backing);
        try {
            destination.writeByte(0x5A);

            assertThrows(
                    IndexOutOfBoundsException.class,
                    () -> writer(new MinecraftDesiredBlockStateMapper()).write(
                            authoritative,
                            List.of(),
                            destination
                    )
            );

            assertEquals(1, destination.writerIndex());
            assertEquals(0x5A, destination.getUnsignedByte(0));
        } finally {
            destination.release();
        }
    }

    @Test
    void duplicateAndInvalidCoordinatesAreProgrammingErrors() {
        LevelChunkSection authoritative = section(Blocks.STONE.defaultBlockState());
        MinecraftSectionBlockRepresentation prepared = keepVisible(X, Y, Z);

        assertThrows(
                IllegalArgumentException.class,
                () -> write(writer(new MinecraftDesiredBlockStateMapper()),
                        authoritative, List.of(prepared, prepared))
        );

        for (MinecraftSectionBlockRepresentation invalid : List.of(
                keepVisible(-1, 0, 0),
                keepVisible(16, 0, 0),
                keepVisible(0, -1, 0),
                keepVisible(0, 16, 0),
                keepVisible(0, 0, -1),
                keepVisible(0, 0, 16)
        )) {
            assertThrows(
                    IllegalArgumentException.class,
                    () -> write(writer(new MinecraftDesiredBlockStateMapper()),
                            authoritative, List.of(invalid))
            );
        }
    }

    @Test
    void nullContractsAreRejectedBeforeFallback() {
        LevelChunkSection authoritative = section(Blocks.STONE.defaultBlockState());
        MinecraftSectionRepresentationWriter writer = writer(
                new MinecraftDesiredBlockStateMapper()
        );
        FriendlyByteBuf destination = new FriendlyByteBuf(Unpooled.buffer());
        try {
            assertThrows(
                    NullPointerException.class,
                    () -> new MinecraftSectionRepresentationWriter(null)
            );
            assertThrows(
                    NullPointerException.class,
                    () -> writer.write(null, List.of(), destination)
            );
            assertThrows(
                    NullPointerException.class,
                    () -> writer.write(authoritative, null, destination)
            );
            assertThrows(
                    NullPointerException.class,
                    () -> writer.write(authoritative, List.of(), null)
            );

            List<MinecraftSectionBlockRepresentation> withNull =
                    new ArrayList<>();
            withNull.add(null);
            assertThrows(
                    NullPointerException.class,
                    () -> writer.write(authoritative, withNull, destination)
            );
            assertThrows(
                    NullPointerException.class,
                    () -> new MinecraftSectionBlockRepresentation(
                            0, 0, 0, null, ReplacementResult.keepVisible())
            );
            assertThrows(
                    NullPointerException.class,
                    () -> new MinecraftSectionBlockRepresentation(
                            0, 0, 0, BlockIdentity.DIAMOND_ORE, null)
            );
            assertEquals(0, destination.writerIndex());
        } finally {
            destination.release();
        }
    }

    @Test
    void authoritativeSerializationFailurePropagatesWithoutAppend() {
        LevelChunkSection authoritative = mock(LevelChunkSection.class);
        when(authoritative.getSerializedSize()).thenReturn(8);
        IllegalStateException failure = new IllegalStateException(
                "authoritative serialization failure"
        );
        org.mockito.Mockito.doThrow(failure)
                .when(authoritative)
                .write(any(FriendlyByteBuf.class));
        FriendlyByteBuf destination = mock(FriendlyByteBuf.class);

        assertSame(
                failure,
                assertThrows(
                        IllegalStateException.class,
                        () -> writer(new MinecraftDesiredBlockStateMapper()).write(
                                authoritative,
                                List.of(),
                                destination
                        )
                )
        );
        verify(authoritative).write(any(FriendlyByteBuf.class));
        verify(destination, never()).writeBytes(any(byte[].class));
    }

    @Test
    void errorsAreNotContainedOrRetried() {
        LevelChunkSection authoritative = mock(LevelChunkSection.class);
        when(authoritative.getSerializedSize()).thenReturn(8);
        AssertionError failure = new AssertionError("fatal");
        org.mockito.Mockito.doThrow(failure)
                .when(authoritative)
                .write(any(FriendlyByteBuf.class));
        FriendlyByteBuf destination = mock(FriendlyByteBuf.class);

        assertSame(
                failure,
                assertThrows(
                        AssertionError.class,
                        () -> writer(new MinecraftDesiredBlockStateMapper()).write(
                                authoritative,
                                List.of(),
                                destination
                        )
                )
        );
        verify(authoritative).write(any(FriendlyByteBuf.class));
        verify(destination, never()).writeBytes(any(byte[].class));
    }

    private static MinecraftSectionRepresentationWriter writer(
            MinecraftDesiredBlockStateMapper mapper
    ) {
        return new MinecraftSectionRepresentationWriter(mapper);
    }

    private static MinecraftSectionBlockRepresentation replace(
            int x,
            int y,
            int z
    ) {
        return new MinecraftSectionBlockRepresentation(
                x,
                y,
                z,
                BlockIdentity.DIAMOND_ORE,
                replaceResult()
        );
    }

    private static MinecraftSectionBlockRepresentation keepVisible(
            int x,
            int y,
            int z
    ) {
        return new MinecraftSectionBlockRepresentation(
                x,
                y,
                z,
                BlockIdentity.DIAMOND_ORE,
                ReplacementResult.keepVisible()
        );
    }

    private static ReplacementResult replaceResult() {
        return ReplacementResult.replaceWith(ReplacementRepresentation.STONE);
    }

    private static byte[] write(
            MinecraftSectionRepresentationWriter writer,
            LevelChunkSection authoritative,
            List<MinecraftSectionBlockRepresentation> representations
    ) {
        FriendlyByteBuf destination = new FriendlyByteBuf(Unpooled.buffer());
        try {
            writer.write(authoritative, representations, destination);
            return ByteBufUtil.getBytes(destination);
        } finally {
            destination.release();
        }
    }

    private static byte[] serialize(LevelChunkSection section) {
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            section.write(buffer);
            return ByteBufUtil.getBytes(buffer);
        } finally {
            buffer.release();
        }
    }

    private static LevelChunkSection decode(
            byte[] bytes,
            LevelChunkSection template
    ) {
        LevelChunkSection decoded = template.copy();
        FriendlyByteBuf buffer = new FriendlyByteBuf(
                Unpooled.wrappedBuffer(bytes)
        );
        try {
            decoded.read(buffer);
            assertEquals(0, buffer.readableBytes());
            return decoded;
        } finally {
            buffer.release();
        }
    }

    private static int unsignedShort(byte[] bytes, int index) {
        ByteBuf buffer = Unpooled.wrappedBuffer(bytes);
        try {
            return buffer.getUnsignedShort(index);
        } finally {
            buffer.release();
        }
    }

    private static LevelChunkSection section(BlockState initialState) {
        PalettedContainer<BlockState> states = new PalettedContainer<>(
                initialState,
                Strategy.createForBlockStates(Block.BLOCK_STATE_REGISTRY)
        );
        IdMapper<Holder<Biome>> biomeIds = new IdMapper<>();
        Holder<Biome> biome = Holder.direct(mock(Biome.class));
        biomeIds.add(biome);
        PalettedContainer<Holder<Biome>> biomes = new PalettedContainer<>(
                biome,
                Strategy.createForBiomes(biomeIds)
        );
        return new LevelChunkSection(states, biomes);
    }
}
