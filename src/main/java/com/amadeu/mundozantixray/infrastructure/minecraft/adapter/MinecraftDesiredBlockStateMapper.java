package com.amadeu.mundozantixray.infrastructure.minecraft.adapter;

import com.amadeu.mundozantixray.domain.model.ReplacementDecision;
import com.amadeu.mundozantixray.domain.model.ReplacementResult;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Objects;

public final class MinecraftDesiredBlockStateMapper {

    public BlockState map(
            BlockState authoritativeState,
            ReplacementResult approvedRepresentation
    ) {
        Objects.requireNonNull(authoritativeState, "authoritativeState");
        Objects.requireNonNull(approvedRepresentation, "approvedRepresentation");

        if (approvedRepresentation.decision() == ReplacementDecision.KEEP_VISIBLE) {
            return authoritativeState;
        }

        return ReplacementRepresentationMapper.map(
                approvedRepresentation.representation().orElseThrow()
        );
    }
}
