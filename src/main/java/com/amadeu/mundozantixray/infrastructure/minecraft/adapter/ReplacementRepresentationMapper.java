package com.amadeu.mundozantixray.infrastructure.minecraft.adapter;

import com.amadeu.mundozantixray.domain.model.ReplacementRepresentation;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Objects;
import java.util.Optional;

public final class ReplacementRepresentationMapper {

    private static final BlockState DEEPSLATE_X = Blocks.DEEPSLATE.defaultBlockState()
            .setValue(RotatedPillarBlock.AXIS, Direction.Axis.X);
    private static final BlockState DEEPSLATE_Z = Blocks.DEEPSLATE.defaultBlockState()
            .setValue(RotatedPillarBlock.AXIS, Direction.Axis.Z);
    private static final BlockState BASALT_X = Blocks.BASALT.defaultBlockState()
            .setValue(RotatedPillarBlock.AXIS, Direction.Axis.X);
    private static final BlockState BASALT_Z = Blocks.BASALT.defaultBlockState()
            .setValue(RotatedPillarBlock.AXIS, Direction.Axis.Z);

    private ReplacementRepresentationMapper() {}

    public static BlockState map(
            ReplacementRepresentation representation
    ) {
        Objects.requireNonNull(
                representation,
                "representation"
        );

        return switch (representation) {
            case STONE -> Blocks.STONE.defaultBlockState();
            case DEEPSLATE -> Blocks.DEEPSLATE.defaultBlockState();
            case NETHERRACK -> Blocks.NETHERRACK.defaultBlockState();
            case END_STONE -> Blocks.END_STONE.defaultBlockState();
            case TUFF -> Blocks.TUFF.defaultBlockState();
            case DEEPSLATE_X -> DEEPSLATE_X;
            case DEEPSLATE_Z -> DEEPSLATE_Z;
            case BASALT -> Blocks.BASALT.defaultBlockState();
            case BASALT_X -> BASALT_X;
            case BASALT_Z -> BASALT_Z;
            case BLACKSTONE -> Blocks.BLACKSTONE.defaultBlockState();
            case GRANITE -> Blocks.GRANITE.defaultBlockState();
            case DIORITE -> Blocks.DIORITE.defaultBlockState();
            case ANDESITE -> Blocks.ANDESITE.defaultBlockState();
        };
    }

    public static Optional<ReplacementRepresentation> map(
            BlockState state
    ) {
        Objects.requireNonNull(state, "state");

        if (state.is(Blocks.STONE)) {
            return Optional.of(ReplacementRepresentation.STONE);
        }
        if (state.is(Blocks.DEEPSLATE)) {
            return Optional.of(switch (state.getValue(RotatedPillarBlock.AXIS)) {
                case Y -> ReplacementRepresentation.DEEPSLATE;
                case X -> ReplacementRepresentation.DEEPSLATE_X;
                case Z -> ReplacementRepresentation.DEEPSLATE_Z;
            });
        }
        if (state.is(Blocks.NETHERRACK)) {
            return Optional.of(ReplacementRepresentation.NETHERRACK);
        }
        if (state.is(Blocks.END_STONE)) {
            return Optional.of(ReplacementRepresentation.END_STONE);
        }
        if (state.is(Blocks.TUFF)) {
            return Optional.of(ReplacementRepresentation.TUFF);
        }
        if (state.is(Blocks.BASALT)) {
            return Optional.of(switch (state.getValue(RotatedPillarBlock.AXIS)) {
                case Y -> ReplacementRepresentation.BASALT;
                case X -> ReplacementRepresentation.BASALT_X;
                case Z -> ReplacementRepresentation.BASALT_Z;
            });
        }
        if (state.is(Blocks.BLACKSTONE)) {
            return Optional.of(ReplacementRepresentation.BLACKSTONE);
        }
        if (state.is(Blocks.GRANITE)) {
            return Optional.of(ReplacementRepresentation.GRANITE);
        }
        if (state.is(Blocks.DIORITE)) {
            return Optional.of(ReplacementRepresentation.DIORITE);
        }
        if (state.is(Blocks.ANDESITE)) {
            return Optional.of(ReplacementRepresentation.ANDESITE);
        }
        return Optional.empty();
    }
}
