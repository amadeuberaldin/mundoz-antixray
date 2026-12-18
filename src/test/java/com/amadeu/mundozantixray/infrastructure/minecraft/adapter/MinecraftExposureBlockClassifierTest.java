package com.amadeu.mundozantixray.infrastructure.minecraft.adapter;

import com.amadeu.mundozantixray.domain.model.ProtectionDecision;
import com.amadeu.mundozantixray.domain.protection.*;
import net.minecraft.SharedConstants;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.level.material.FlowingFluid;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

class MinecraftExposureBlockClassifierTest {
    static { SharedConstants.tryDetectVersion(); Bootstrap.bootStrap(); }
    private final MinecraftExposureBlockClassifier classifier = new MinecraftExposureBlockClassifier();
    private final AdjacencyExposurePolicy policy = new AdjacencyExposurePolicy();
    private static final Set<Block> APPROVED = Set.of(
            Blocks.AIR,
            Blocks.CAVE_AIR,
            Blocks.VOID_AIR,
            Blocks.WATER,
            Blocks.GLASS,
            Blocks.GLASS_PANE,
            Blocks.TINTED_GLASS,
            Blocks.STAINED_GLASS.white(),
            Blocks.STAINED_GLASS.orange(),
            Blocks.STAINED_GLASS.magenta(),
            Blocks.STAINED_GLASS.lightBlue(),
            Blocks.STAINED_GLASS.yellow(),
            Blocks.STAINED_GLASS.lime(),
            Blocks.STAINED_GLASS.pink(),
            Blocks.STAINED_GLASS.gray(),
            Blocks.STAINED_GLASS.lightGray(),
            Blocks.STAINED_GLASS.cyan(),
            Blocks.STAINED_GLASS.purple(),
            Blocks.STAINED_GLASS.blue(),
            Blocks.STAINED_GLASS.brown(),
            Blocks.STAINED_GLASS.green(),
            Blocks.STAINED_GLASS.red(),
            Blocks.STAINED_GLASS.black(),
            Blocks.STAINED_GLASS_PANE.white(),
            Blocks.STAINED_GLASS_PANE.orange(),
            Blocks.STAINED_GLASS_PANE.magenta(),
            Blocks.STAINED_GLASS_PANE.lightBlue(),
            Blocks.STAINED_GLASS_PANE.yellow(),
            Blocks.STAINED_GLASS_PANE.lime(),
            Blocks.STAINED_GLASS_PANE.pink(),
            Blocks.STAINED_GLASS_PANE.gray(),
            Blocks.STAINED_GLASS_PANE.lightGray(),
            Blocks.STAINED_GLASS_PANE.cyan(),
            Blocks.STAINED_GLASS_PANE.purple(),
            Blocks.STAINED_GLASS_PANE.blue(),
            Blocks.STAINED_GLASS_PANE.brown(),
            Blocks.STAINED_GLASS_PANE.green(),
            Blocks.STAINED_GLASS_PANE.red(),
            Blocks.STAINED_GLASS_PANE.black()
    );

    static Stream<Block> approvedBlocks() { return APPROVED.stream(); }

    @ParameterizedTest @MethodSource("approvedBlocks")
    void allApprovedBlockStatesExpose(Block block) {
        for (BlockState state : block.getStateDefinition().getPossibleStates()) {
            assertTrue(classifier.exposes(state), state.toString());
        }
    }

    @Test void exactAllowlistExcludesEveryOtherRegisteredBlock() {
        assertEquals(39, APPROVED.size());
        for (Block block : BuiltInRegistries.BLOCK) {
            assertEquals(APPROVED.contains(block), classifier.exposes(block.defaultBlockState()),
                    BuiltInRegistries.BLOCK.getKey(block).toString());
        }
    }

    @ParameterizedTest @ValueSource(ints = {0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15})
    void allLiquidLevelsUseSameBlockIdentityWithoutWaterloggingInference(int level) {
        BlockState water = Blocks.WATER.defaultBlockState().setValue(LiquidBlock.LEVEL, level);
        BlockState lava = Blocks.LAVA.defaultBlockState().setValue(LiquidBlock.LEVEL, level);
        assertSame(Blocks.WATER, water.getBlock());
        assertSame(Blocks.LAVA, lava.getBlock());
        assertEquals(level >= 8, water.getFluidState().getValue(FlowingFluid.FALLING));
        assertEquals(level >= 8, lava.getFluidState().getValue(FlowingFluid.FALLING));
        assertEquals(level == 0, water.getFluidState().isSource());
        assertEquals(level == 0, lava.getFluidState().isSource());
        assertSame(level == 0 ? Fluids.WATER : Fluids.FLOWING_WATER, water.getFluidState().getType());
        assertSame(level == 0 ? Fluids.LAVA : Fluids.FLOWING_LAVA, lava.getFluidState().getType());
        assertTrue(classifier.exposes(water));
        assertFalse(classifier.exposes(lava));
    }

    @Test void waterloggedBlockMustQualifyIndependently() {
        for (Block block : new Block[]{Blocks.GLASS_PANE, Blocks.STAINED_GLASS_PANE.red(),
                Blocks.OAK_SLAB, Blocks.OAK_STAIRS, Blocks.OAK_FENCE}) {
            for (boolean wet : new boolean[]{false, true}) {
                BlockState state = block.defaultBlockState().setValue(BlockStateProperties.WATERLOGGED, wet);
                assertEquals(!wet, state.getFluidState().isEmpty());
                assertEquals(APPROVED.contains(block), classifier.exposes(state), state.toString());
            }
        }
    }

    @Test void nonOccludingIsNotExposure() {
        for (Block block : new Block[]{Blocks.LAVA, Blocks.TORCH, Blocks.IRON_BARS}) {
            assertFalse(block.defaultBlockState().canOcclude(), block.toString());
            assertFalse(classifier.exposes(block.defaultBlockState()));
        }
        assertTrue(Blocks.OAK_FENCE.defaultBlockState().canOcclude());
        assertFalse(classifier.exposes(Blocks.OAK_FENCE.defaultBlockState()));
        assertTrue(classifier.exposes(Blocks.TINTED_GLASS.defaultBlockState()));
    }

    @ParameterizedTest @MethodSource("approvedBlocks")
    void lavaNeverVetoesAnotherApprovedNeighbor(Block qualifying) {
        assertFalse(policy.shouldObfuscate(ProtectionDecision.PROTECTED, face -> classifier.exposes(
                (face == AdjacencyExposurePolicy.Face.DOWN ? qualifying : Blocks.LAVA).defaultBlockState())));
    }

    @Test void lavaAloneDoesNotExposeAndDiagonalAirIsNotRequested() {
        assertTrue(policy.shouldObfuscate(ProtectionDecision.PROTECTED,
                face -> classifier.exposes(Blocks.LAVA.defaultBlockState())));
        // Supplied local geometry contains air only at (1, 1, 0), a diagonal.
        assertTrue(policy.shouldObfuscate(ProtectionDecision.PROTECTED, face -> {
            int x = switch (face) { case EAST -> 1; case WEST -> -1; default -> 0; };
            int y = switch (face) { case UP -> 1; case DOWN -> -1; default -> 0; };
            return classifier.exposes((x == 1 && y == 1 ? Blocks.AIR : Blocks.STONE).defaultBlockState());
        }));
    }

    @Test void nullIsNotFabricatedAsAirOrSolid() {
        assertThrows(NullPointerException.class, () -> classifier.exposes(null));
    }

    @Test void actualMinecraftTargetsAreExactlyNineteenOres() {
        var protectedBlocks = Set.of(Blocks.COAL_ORE,
                Blocks.DEEPSLATE_COAL_ORE,
                Blocks.COPPER_ORE,
                Blocks.DEEPSLATE_COPPER_ORE,
                Blocks.REDSTONE_ORE,
                Blocks.DEEPSLATE_REDSTONE_ORE,
                Blocks.LAPIS_ORE,
                Blocks.DEEPSLATE_LAPIS_ORE,
                Blocks.NETHER_QUARTZ_ORE,
                Blocks.DIAMOND_ORE,
                Blocks.DEEPSLATE_DIAMOND_ORE,
                Blocks.ANCIENT_DEBRIS,
                Blocks.IRON_ORE,
                Blocks.DEEPSLATE_IRON_ORE,
                Blocks.GOLD_ORE,
                Blocks.DEEPSLATE_GOLD_ORE,
                Blocks.NETHER_GOLD_ORE,
                Blocks.EMERALD_ORE,
                Blocks.DEEPSLATE_EMERALD_ORE);
        var protection = new DefaultProtectionPolicy(new DefaultBlockProtectionRule());
        int count = 0;
        for (Block block : BuiltInRegistries.BLOCK) {
            for (BlockState state : block.getStateDefinition().getPossibleStates()) {
                boolean selected = BlockIdentityMapper.map(state)
                        .map(id -> protection.evaluate(id) == ProtectionDecision.PROTECTED).orElse(false);
                assertEquals(protectedBlocks.contains(block), selected, state.toString());
            }
            if (protectedBlocks.contains(block)) count++;
        }
        assertEquals(19, count);
    }
}
