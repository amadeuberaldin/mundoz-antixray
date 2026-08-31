package com.amadeu.mundozantixray.infrastructure.minecraft.adapter;

import com.amadeu.mundozantixray.domain.model.BlockIdentity;
import com.amadeu.mundozantixray.domain.model.BlockPosition;
import com.amadeu.mundozantixray.domain.model.ReplacementResult;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Objects;
import java.util.Optional;

public final class MinecraftBlockRepresentationResolver {
    private final MinecraftDesiredBlockStateMapper desiredStateMapper;

    public MinecraftBlockRepresentationResolver(
            MinecraftDesiredBlockStateMapper desiredStateMapper
    ) {
        this.desiredStateMapper = Objects.requireNonNull(
                desiredStateMapper,
                "desiredStateMapper"
        );
    }

    public Optional<BlockState> resolve(
            BlockGetter authoritativeWorld,
            BlockPosition position,
            BlockIdentity expectedIdentity,
            ReplacementResult approvedRepresentation
    ) {
        Objects.requireNonNull(authoritativeWorld, "authoritativeWorld");
        Objects.requireNonNull(position, "position");
        Objects.requireNonNull(expectedIdentity, "expectedIdentity");
        Objects.requireNonNull(approvedRepresentation, "approvedRepresentation");

        BlockState authoritativeState = Objects.requireNonNull(
                authoritativeWorld.getBlockState(
                        BlockPositionMapper.toMinecraft(position)
                ),
                "authoritativeState"
        );

        Optional<BlockIdentity> currentIdentity = BlockIdentityMapper.map(
                authoritativeState
        );
        if (currentIdentity.isEmpty()
                || currentIdentity.orElseThrow() != expectedIdentity) {
            return Optional.empty();
        }

        return Optional.of(
                desiredStateMapper.map(
                        authoritativeState,
                        approvedRepresentation
                )
        );
    }
}
