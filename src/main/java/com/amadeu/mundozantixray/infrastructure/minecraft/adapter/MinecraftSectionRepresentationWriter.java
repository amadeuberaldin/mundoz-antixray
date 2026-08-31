package com.amadeu.mundozantixray.infrastructure.minecraft.adapter;

import com.amadeu.mundozantixray.domain.model.BlockIdentity;
import com.amadeu.mundozantixray.domain.model.ReplacementDecision;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

public final class MinecraftSectionRepresentationWriter {
    private static final int SECTION_SIZE = 16;

    private final MinecraftDesiredBlockStateMapper desiredStateMapper;

    public MinecraftSectionRepresentationWriter(
            MinecraftDesiredBlockStateMapper desiredStateMapper
    ) {
        this.desiredStateMapper = Objects.requireNonNull(
                desiredStateMapper,
                "desiredStateMapper"
        );
    }

    public void write(
            LevelChunkSection authoritativeSection,
            List<MinecraftSectionBlockRepresentation> representations,
            FriendlyByteBuf destination
    ) {
        Objects.requireNonNull(authoritativeSection, "authoritativeSection");
        Objects.requireNonNull(representations, "representations");
        Objects.requireNonNull(destination, "destination");

        List<MinecraftSectionBlockRepresentation> prepared = List.copyOf(
                representations
        );
        validatePreparedRepresentations(prepared);

        Optional<byte[]> transformedRepresentation;
        try {
            transformedRepresentation = transformedRepresentation(
                    authoritativeSection,
                    prepared
            );
        } catch (RuntimeException transformationFailure) {
            transformedRepresentation = Optional.empty();
        }

        byte[] completeRepresentation = transformedRepresentation.orElseGet(
                () -> serializeAuthoritative(authoritativeSection)
        );
        destination.writeBytes(completeRepresentation);
    }

    private Optional<byte[]> transformedRepresentation(
            LevelChunkSection authoritativeSection,
            List<MinecraftSectionBlockRepresentation> representations
    ) {
        boolean replacementRequired = false;
        for (MinecraftSectionBlockRepresentation representation : representations) {
            BlockState authoritativeState = authoritativeSection.getBlockState(
                    representation.x(),
                    representation.y(),
                    representation.z()
            );
            Optional<BlockIdentity> currentIdentity = BlockIdentityMapper.map(
                    authoritativeState
            );
            if (currentIdentity.isEmpty()
                    || currentIdentity.orElseThrow() != representation.expectedIdentity()) {
                return Optional.empty();
            }

            replacementRequired |= representation.approvedRepresentation().decision()
                    == ReplacementDecision.REPLACE;
        }

        if (!replacementRequired) {
            return Optional.empty();
        }

        LevelChunkSection transformed = authoritativeSection.copy();
        for (MinecraftSectionBlockRepresentation representation : representations) {
            if (representation.approvedRepresentation().decision()
                    == ReplacementDecision.KEEP_VISIBLE) {
                continue;
            }

            BlockState authoritativeState = authoritativeSection.getBlockState(
                    representation.x(),
                    representation.y(),
                    representation.z()
            );
            BlockState desiredState = desiredStateMapper.map(
                    authoritativeState,
                    representation.approvedRepresentation()
            );
            transformed.setBlockState(
                    representation.x(),
                    representation.y(),
                    representation.z(),
                    desiredState,
                    false
            );
        }

        transformed.recalcBlockCounts();
        return Optional.of(serializeExact(
                transformed,
                authoritativeSection.getSerializedSize()
        ));
    }

    private static byte[] serializeAuthoritative(
            LevelChunkSection authoritativeSection
    ) {
        return serializeExact(
                authoritativeSection,
                authoritativeSection.getSerializedSize()
        );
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

    private static void validatePreparedRepresentations(
            List<MinecraftSectionBlockRepresentation> representations
    ) {
        Set<Integer> positions = new HashSet<>();
        for (MinecraftSectionBlockRepresentation representation : representations) {
            validateCoordinate("x", representation.x());
            validateCoordinate("y", representation.y());
            validateCoordinate("z", representation.z());

            int positionKey = representation.x()
                    | representation.z() << 4
                    | representation.y() << 8;
            if (!positions.add(positionKey)) {
                throw new IllegalArgumentException(
                        "Duplicate section position: "
                                + representation.x() + ","
                                + representation.y() + ","
                                + representation.z()
                );
            }
        }
    }

    private static void validateCoordinate(String name, int coordinate) {
        if (coordinate < 0 || coordinate >= SECTION_SIZE) {
            throw new IllegalArgumentException(
                    name + " must be between 0 and 15: " + coordinate
            );
        }
    }
}
