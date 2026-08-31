package com.amadeu.mundozantixray.infrastructure.minecraft.adapter;

import com.amadeu.mundozantixray.domain.model.BlockIdentity;
import com.amadeu.mundozantixray.domain.model.ReplacementResult;

import java.util.Objects;

public record MinecraftSectionBlockRepresentation(
        int x,
        int y,
        int z,
        BlockIdentity expectedIdentity,
        ReplacementResult approvedRepresentation
) {
    public MinecraftSectionBlockRepresentation {
        Objects.requireNonNull(expectedIdentity, "expectedIdentity");
        Objects.requireNonNull(approvedRepresentation, "approvedRepresentation");
    }
}
