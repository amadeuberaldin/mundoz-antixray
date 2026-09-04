package com.amadeu.mundozantixray.infrastructure.minecraft.adapter;

import com.amadeu.mundozantixray.domain.model.BlockIdentity;

import java.util.Objects;

public record MinecraftProtectedSectionCandidate(
        MinecraftSectionBlockPosition position,
        BlockIdentity blockIdentity
) {
    public MinecraftProtectedSectionCandidate {
        Objects.requireNonNull(position, "position");
        Objects.requireNonNull(blockIdentity, "blockIdentity");
    }
}
