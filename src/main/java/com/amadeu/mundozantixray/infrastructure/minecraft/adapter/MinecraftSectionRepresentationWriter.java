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

    public PreparedMinecraftSectionRepresentation prepare(
            LevelChunkSection authoritativeSection,
            List<MinecraftSectionBlockRepresentation> representations
    ) {
        Objects.requireNonNull(authoritativeSection, "authoritativeSection");
        Objects.requireNonNull(representations, "representations");

        List<MinecraftSectionBlockRepresentation> prepared = List.copyOf(
                representations
        );
        validatePreparedRepresentations(prepared);

        Optional<PreparedMinecraftSectionRepresentation> transformedRepresentation;
        try {
            transformedRepresentation = transformedRepresentation(
                    authoritativeSection,
                    prepared
            );
        } catch (RuntimeException transformationFailure) {
            transformedRepresentation = Optional.empty();
        }

        return transformedRepresentation.orElseGet(
                () -> new PreparedMinecraftSectionRepresentation(
                        serializeAuthoritative(authoritativeSection),
                        PreparedMinecraftSectionRepresentation.Outcome.AUTHORITATIVE,
                        Set.of()
                )
        );
    }

    public void append(
            PreparedMinecraftSectionRepresentation preparedRepresentation,
            FriendlyByteBuf destination
    ) {
        Objects.requireNonNull(preparedRepresentation, "preparedRepresentation");
        Objects.requireNonNull(destination, "destination");

        destination.writeBytes(preparedRepresentation.bytesForAppend());
    }

    private Optional<PreparedMinecraftSectionRepresentation> transformedRepresentation(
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
        Set<MinecraftSectionBlockPosition> replacedPositions = new HashSet<>();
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
            if (desiredState == authoritativeState) {
                continue;
            }

            transformed.setBlockState(
                    representation.x(),
                    representation.y(),
                    representation.z(),
                    desiredState,
                    false
            );
            replacedPositions.add(new MinecraftSectionBlockPosition(
                    representation.x(),
                    representation.y(),
                    representation.z()
            ));
        }

        if (replacedPositions.isEmpty()) {
            return Optional.empty();
        }

        transformed.recalcBlockCounts();
        return Optional.of(new PreparedMinecraftSectionRepresentation(
                serializeExact(
                        transformed,
                        authoritativeSection.getSerializedSize()
                ),
                PreparedMinecraftSectionRepresentation.Outcome.TRANSFORMED,
                replacedPositions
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
