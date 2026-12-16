package com.amadeu.mundozantixray.infrastructure.minecraft.adapter;

import net.minecraft.network.FriendlyByteBuf;
import java.util.Objects;

/** Complete immutable section bytes, without discovery or replaced-position metadata. */
public final class MinecraftSerializedSection {
    public enum Outcome { AUTHORITATIVE, TRANSFORMED }
    private final byte[] bytes;
    private final Outcome outcome;

    private MinecraftSerializedSection(byte[] ownedBytes, Outcome outcome) {
        this.bytes = Objects.requireNonNull(ownedBytes, "ownedBytes");
        this.outcome = Objects.requireNonNull(outcome, "outcome");
    }

    // Only the serializer transfers a freshly allocated, unaliased array here.
    static MinecraftSerializedSection takeSerializedBytes(byte[] ownedBytes, Outcome outcome) {
        return new MinecraftSerializedSection(ownedBytes, outcome);
    }

    static MinecraftSerializedSection copyOf(byte[] bytes, Outcome outcome) {
        return new MinecraftSerializedSection(Objects.requireNonNull(bytes, "bytes").clone(), outcome);
    }

    public Outcome outcome() { return outcome; }
    public byte[] serializedBytes() { return bytes.clone(); }

    void appendTo(FriendlyByteBuf destination) {
        Objects.requireNonNull(destination, "destination").writeBytes(bytes);
    }
}
