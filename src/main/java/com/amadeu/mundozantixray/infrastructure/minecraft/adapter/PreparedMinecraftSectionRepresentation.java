package com.amadeu.mundozantixray.infrastructure.minecraft.adapter;

import java.util.Objects;
import java.util.Set;

public final class PreparedMinecraftSectionRepresentation {
    public enum Outcome {
        TRANSFORMED,
        AUTHORITATIVE
    }

    private final byte[] serializedBytes;
    private final Outcome outcome;
    private final Set<MinecraftSectionBlockPosition> replacedPositions;

    PreparedMinecraftSectionRepresentation(
            byte[] serializedBytes,
            Outcome outcome,
            Set<MinecraftSectionBlockPosition> replacedPositions
    ) {
        this.serializedBytes = Objects.requireNonNull(
                serializedBytes,
                "serializedBytes"
        ).clone();
        this.outcome = Objects.requireNonNull(outcome, "outcome");
        this.replacedPositions = Set.copyOf(
                Objects.requireNonNull(replacedPositions, "replacedPositions")
        );

        if (outcome == Outcome.AUTHORITATIVE && !this.replacedPositions.isEmpty()) {
            throw new IllegalArgumentException(
                    "Authoritative representation cannot contain replaced positions"
            );
        }
        if (outcome == Outcome.TRANSFORMED && this.replacedPositions.isEmpty()) {
            throw new IllegalArgumentException(
                    "Transformed representation must contain a replaced position"
            );
        }
    }

    public Outcome outcome() {
        return outcome;
    }

    /**
     * Positions whose selected concrete representation differs from the
     * authoritative section state because an AntiXray replacement was applied.
     * Every other position is authoritative at this representation boundary.
     */
    public Set<MinecraftSectionBlockPosition> replacedPositions() {
        return replacedPositions;
    }

    public byte[] serializedBytes() {
        return serializedBytes.clone();
    }

    byte[] bytesForAppend() {
        return serializedBytes;
    }
}
