package com.amadeu.mundozantixray.infrastructure.minecraft.adapter;

import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.level.chunk.LevelChunkSection;
import java.util.Objects;

/** Private, exact-size section serialization shared by stateless preparation. */
public final class MinecraftSectionRepresentationWriter {
    public void appendSerialized(MinecraftSerializedSection prepared, FriendlyByteBuf destination) {
        Objects.requireNonNull(prepared, "prepared").appendTo(destination);
    }

    public MinecraftSerializedSection prepareAuthoritative(LevelChunkSection authoritative) {
        Objects.requireNonNull(authoritative, "authoritative");
        return serialize(authoritative, authoritative.getSerializedSize(),
                MinecraftSerializedSection.Outcome.AUTHORITATIVE);
    }

    // The preparer alone supplies its private copy; structural misuse is outside fallback.
    MinecraftSerializedSection preparePrivate(LevelChunkSection authoritative, LevelChunkSection transformed) {
        Objects.requireNonNull(authoritative, "authoritative");
        Objects.requireNonNull(transformed, "transformed");
        if (authoritative == transformed) throw new IllegalArgumentException("Transformation must be private");
        int expectedSize = authoritative.getSerializedSize();
        try {
            transformed.recalcBlockCounts();
            return serialize(transformed, expectedSize,
                    MinecraftSerializedSection.Outcome.TRANSFORMED);
        } catch (RuntimeException transformationFailure) {
            return prepareAuthoritative(authoritative);
        }
    }

    private static MinecraftSerializedSection serialize(LevelChunkSection section, int expectedSize,
            MinecraftSerializedSection.Outcome outcome) {
        return MinecraftSerializedSection.takeSerializedBytes(serializeExact(section, expectedSize), outcome);
    }

    private static byte[] serializeExact(
            LevelChunkSection section,
            int expectedSize
    ) {
        FriendlyByteBuf staging = new FriendlyByteBuf(
                Unpooled.buffer(expectedSize)
        );
        try {
            section.write(staging);
            int actualSize = staging.readableBytes();
            if (actualSize != expectedSize) {
                throw new IllegalStateException(
                        "Section representation size " + actualSize
                                + " does not match authoritative size " + expectedSize
                );
            }

            byte[] completeRepresentation = new byte[actualSize];
            staging.getBytes(staging.readerIndex(), completeRepresentation);
            return completeRepresentation;
        } finally {
            staging.release();
        }
    }

}
