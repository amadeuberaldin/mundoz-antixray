package com.amadeu.mundozantixray.infrastructure.minecraft.adapter;

import com.amadeu.mundozantixray.domain.model.ReplacementRepresentation;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.RotatedPillarBlock;
import static java.util.Map.entry;
import net.minecraft.world.level.block.Blocks;
import org.junit.jupiter.api.Test;

import java.util.EnumSet;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReplacementRepresentationMapperTest {

    static {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static final Map<ReplacementRepresentation, BlockState> EXPECTED_MAPPINGS =
            Map.ofEntries(
                    entry(ReplacementRepresentation.STONE, Blocks.STONE.defaultBlockState()),
                    entry(ReplacementRepresentation.DEEPSLATE, Blocks.DEEPSLATE.defaultBlockState()),
                    entry(ReplacementRepresentation.NETHERRACK, Blocks.NETHERRACK.defaultBlockState()),
                    entry(ReplacementRepresentation.END_STONE, Blocks.END_STONE.defaultBlockState()),
                    entry(ReplacementRepresentation.TUFF, Blocks.TUFF.defaultBlockState()),
                    entry(ReplacementRepresentation.BLACKSTONE, Blocks.BLACKSTONE.defaultBlockState()),
                    entry(ReplacementRepresentation.GRANITE, Blocks.GRANITE.defaultBlockState()),
                    entry(ReplacementRepresentation.DIORITE, Blocks.DIORITE.defaultBlockState()),
                    entry(ReplacementRepresentation.ANDESITE, Blocks.ANDESITE.defaultBlockState()),
                    entry(ReplacementRepresentation.BASALT, Blocks.BASALT.defaultBlockState()),
                    entry(ReplacementRepresentation.DEEPSLATE_X, Blocks.DEEPSLATE.defaultBlockState().setValue(RotatedPillarBlock.AXIS, Direction.Axis.X)),
                    entry(ReplacementRepresentation.DEEPSLATE_Z, Blocks.DEEPSLATE.defaultBlockState().setValue(RotatedPillarBlock.AXIS, Direction.Axis.Z)),
                    entry(ReplacementRepresentation.BASALT_X, Blocks.BASALT.defaultBlockState().setValue(RotatedPillarBlock.AXIS, Direction.Axis.X)),
                    entry(ReplacementRepresentation.BASALT_Z, Blocks.BASALT.defaultBlockState().setValue(RotatedPillarBlock.AXIS, Direction.Axis.Z))
            );

    @Test
    void installedDefaultOrientationsAreVertical() {
        assertEquals(Direction.Axis.Y, Blocks.DEEPSLATE.defaultBlockState().getValue(RotatedPillarBlock.AXIS));
        assertEquals(Direction.Axis.Y, Blocks.BASALT.defaultBlockState().getValue(RotatedPillarBlock.AXIS));
        assertEquals(3, Blocks.DEEPSLATE.getStateDefinition().getPossibleStates().size());
        assertEquals(3, Blocks.BASALT.getStateDefinition().getPossibleStates().size());
    }

    @Test
    void mappingsCoverEveryReplacementRepresentation() {
        assertEquals(
                EnumSet.allOf(ReplacementRepresentation.class),
                EnumSet.copyOf(EXPECTED_MAPPINGS.keySet())
        );
    }

    @Test
    void everyRepresentationMapsToItsExactConcreteState() {
        for (Map.Entry<ReplacementRepresentation, BlockState> mapping
                : EXPECTED_MAPPINGS.entrySet()) {
            assertEquals(
                    mapping.getValue(),
                    ReplacementRepresentationMapper.map(mapping.getKey()),
                    mapping.getKey().name()
            );
        }
    }

    @Test
    void everyApprovedConcreteStateMapsToItsRepresentation() {
        for (Map.Entry<ReplacementRepresentation, BlockState> mapping
                : EXPECTED_MAPPINGS.entrySet()) {
            assertEquals(
                    mapping.getKey(),
                    ReplacementRepresentationMapper.map(
                            mapping.getValue()
                    ).orElseThrow(),
                    mapping.getKey().name()
            );
        }
    }

    @Test
    void unsafeAndUnsupportedStatesAreNotMapped() {
        assertTrue(
                ReplacementRepresentationMapper.map(
                        Blocks.DIAMOND_ORE.defaultBlockState()
                ).isEmpty()
        );
        assertTrue(
                ReplacementRepresentationMapper.map(
                        Blocks.BEDROCK.defaultBlockState()
                ).isEmpty()
        );
    }

    @Test
    void nullRepresentationIsRejected() {
        assertThrows(
                NullPointerException.class,
                () -> ReplacementRepresentationMapper.map(
                        (ReplacementRepresentation) null
                )
        );
        assertThrows(
                NullPointerException.class,
                () -> ReplacementRepresentationMapper.map(
                        (net.minecraft.world.level.block.state.BlockState) null
                )
        );
    }
}
