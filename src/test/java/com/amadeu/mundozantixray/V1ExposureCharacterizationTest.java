package com.amadeu.mundozantixray;

import com.amadeu.mundozantixray.infrastructure.minecraft.adapter.MinecraftExposureBlockClassifier;
import io.netty.buffer.Unpooled;
import net.minecraft.SharedConstants;
import net.minecraft.core.*;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.level.*;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.chunk.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** Exercises production V1 serialization; does not reimplement its exposure predicate. */
class V1ExposureCharacterizationTest {
    static { SharedConstants.tryDetectVersion(); Bootstrap.bootStrap(); }

    static Stream<Arguments> neighbors() {
        return Stream.of(
                sample(Blocks.STONE, false, false), sample(Blocks.AIR, true, true),
                sample(Blocks.CAVE_AIR, true, true), sample(Blocks.VOID_AIR, true, true),
                sample(Blocks.WATER, true, true), sample(Blocks.LAVA, true, false),
                Arguments.of(Blocks.WATER.defaultBlockState().setValue(LiquidBlock.LEVEL, 5), true, true),
                Arguments.of(Blocks.LAVA.defaultBlockState().setValue(LiquidBlock.LEVEL, 5), true, false),
                sample(Blocks.GLASS, true, true), sample(Blocks.STAINED_GLASS.red(), true, true),
                sample(Blocks.GLASS_PANE, true, true), sample(Blocks.STAINED_GLASS_PANE.red(), true, true),
                sample(Blocks.TINTED_GLASS, true, true), sample(Blocks.TORCH, true, false),
                Arguments.of(Blocks.OAK_SLAB.defaultBlockState().setValue(BlockStateProperties.WATERLOGGED, true), true, false),
                Arguments.of(Blocks.GLASS_PANE.defaultBlockState().setValue(BlockStateProperties.WATERLOGGED, true), true, true));
    }

    private static Arguments sample(Block block, boolean v1, boolean approved) {
        return Arguments.of(block.defaultBlockState(), v1, approved);
    }

    @ParameterizedTest @MethodSource("neighbors")
    void sectionOutputCharacterizesPreservationAndIntentionalCorrections(
            BlockState neighbor, boolean v1Exposes, boolean approvedExposes) {
        BlockState stone = Blocks.STONE.defaultBlockState();
        BlockState ore = Blocks.DIAMOND_ORE.defaultBlockState();
        var states = new PalettedContainer<>(stone, Strategy.createForBlockStates(Block.BLOCK_STATE_REGISTRY));
        var ids = new IdMapper<Holder<Biome>>();
        Holder<Biome> biome = Holder.direct(mock(Biome.class));
        ids.add(biome);
        var section = new LevelChunkSection(states, new PalettedContainer<>(biome, Strategy.createForBiomes(ids)));
        section.setBlockState(8, 8, 8, ore, false);
        section.setBlockState(9, 8, 8, neighbor, false);
        section.recalcBlockCounts();
        var level = mock(ServerLevel.class);
        var chunk = mock(LevelChunk.class);
        when(chunk.getLevel()).thenReturn(level);
        when(chunk.getPos()).thenReturn(new ChunkPos(0, 0));
        when(chunk.getMinY()).thenReturn(0);
        when(chunk.getHeight()).thenReturn(16);
        when(chunk.getSections()).thenReturn(new LevelChunkSection[]{section});
        when(level.getBlockState(any())).thenAnswer(call -> {
            BlockPos p = call.getArgument(0);
            return p.equals(new BlockPos(9, 8, 8)) ? neighbor : stone;
        });
        var buffer = new FriendlyByteBuf(Unpooled.buffer());
        AntiXrayContext.set(mock(ServerPlayer.class), level, chunk);
        try {
            AntiXrayObfuscator.writeSection(section, buffer);
            var decoded = section.copy();
            decoded.read(buffer);
            assertEquals(0, buffer.readableBytes());
            assertEquals(v1Exposes ? ore : stone, decoded.getBlockState(8, 8, 8));
            assertEquals(ore, section.getBlockState(8, 8, 8));
            assertEquals(neighbor, section.getBlockState(9, 8, 8));
            assertEquals(approvedExposes, new MinecraftExposureBlockClassifier().exposes(neighbor));
        } finally {
            AntiXrayContext.clear();
            buffer.release();
        }
    }
}
