package com.amadeu.mundozantixray.infrastructure.minecraft.adapter;

import java.util.Objects;
import java.util.Set;

public final class PreparedMinecraftSectionRepresentation {
    public enum Outcome {
        TRANSFORMED,
        AUTHORITATIVE
    }

    private final MinecraftSerializedSection payload;
    private final Set<MinecraftSectionBlockPosition> replacedPositions;

    PreparedMinecraftSectionRepresentation(
            byte[] serializedBytes,
            Outcome outcome,
            Set<MinecraftSectionBlockPosition> replacedPositions
    ) {
        this(MinecraftSerializedSection.copyOf(serializedBytes, outcome), replacedPositions);
    }

    PreparedMinecraftSectionRepresentation(MinecraftSerializedSection payload,
            Set<MinecraftSectionBlockPosition> replacedPositions) {
        this.payload = Objects.requireNonNull(payload, "payload");
        Outcome outcome = payload.outcome();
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
        return payload.outcome();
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
        return payload.serializedBytes();
    }

    MinecraftSerializedSection payload() {
        return payload;
    }
}
