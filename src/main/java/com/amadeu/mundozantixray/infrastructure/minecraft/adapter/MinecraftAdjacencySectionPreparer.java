package com.amadeu.mundozantixray.infrastructure.minecraft.adapter;

import com.amadeu.mundozantixray.application.protection.ProtectionEvaluationService;
import com.amadeu.mundozantixray.domain.model.ProtectionDecision;
import com.amadeu.mundozantixray.domain.protection.AdjacencyExposurePolicy;
import com.amadeu.mundozantixray.domain.protection.AdjacencyExposurePolicy.Evidence;
import com.amadeu.mundozantixray.domain.protection.AdjacencyExposurePolicy.Face;
import com.amadeu.mundozantixray.domain.protection.DefaultBlockProtectionRule;
import com.amadeu.mundozantixray.domain.protection.DefaultProtectionPolicy;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;

import java.util.Objects;
import java.util.function.Function;

/** Disconnected, synchronous ADR 0012 preparation. Never loads chunks or retains world evidence. */
public final class MinecraftAdjacencySectionPreparer {
    private final ProtectionEvaluationService protection = new ProtectionEvaluationService(
            new DefaultProtectionPolicy(new DefaultBlockProtectionRule()));
    private final AdjacencyExposurePolicy exposure = new AdjacencyExposurePolicy();
    private final MinecraftExposureBlockClassifier classifier = new MinecraftExposureBlockClassifier();
    private final MinecraftSectionReplacementCandidateSource candidates;
    private final MinecraftSectionRepresentationWriter writer;

    public MinecraftAdjacencySectionPreparer(MinecraftSectionRepresentationWriter writer) {
        this(writer, new MinecraftSectionReplacementCandidateSource());
    }

    MinecraftAdjacencySectionPreparer(MinecraftSectionRepresentationWriter writer,
            MinecraftSectionReplacementCandidateSource candidates) {
        this.writer = Objects.requireNonNull(writer, "writer");
        this.candidates = Objects.requireNonNull(candidates, "candidates");
    }

    public MinecraftSerializedSection prepare(ServerLevel level, LevelChunk chunk, int sectionIndex) {
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(chunk, "chunk");
        if (!Objects.requireNonNull(level.getServer(), "server").isSameThread()) {
            throw new IllegalStateException("Section preparation requires the server thread");
        }
        ChunkPos pos = Objects.requireNonNull(chunk.getPos(), "chunk position");
        if (!pos.isValid() || chunk.getLevel() != level
                || level.getChunkSource().getChunkNow(pos.x(), pos.z()) != chunk
                || !chunk.getFullStatus().isOrAfter(FullChunkStatus.FULL)) {
            throw new IllegalArgumentException("Source must be the exact live FULL chunk");
        }
        validateShape(level, chunk);
        LevelChunkSection[] sections = chunk.getSections();
        if (sectionIndex < 0 || sectionIndex >= sections.length) {
            throw new IllegalArgumentException("Invalid section index");
        }
        LevelChunkSection authoritative = Objects.requireNonNull(sections[sectionIndex], "source section");
        if (!authoritative.maybeHas(this::protectedState)) return writer.prepareAuthoritative(authoritative);
        BlockState replacement = candidates.selectFrom(authoritative).orElse(null);
        if (replacement == null) return writer.prepareAuthoritative(authoritative);

        Neighbors neighbors = new Neighbors(level, chunk, sectionIndex, classifier);
        LevelChunkSection transformed = null;
        for (int y = 0; y < 16; y++) {
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    if (!protectedState(authoritative.getBlockState(x, y, z))) continue;
                    neighbors.x = x;
                    neighbors.y = y;
                    neighbors.z = z;
                    // Authoritative access and structural failures are deliberately outside fallback.
                    if (exposure.evaluateEvidence(ProtectionDecision.PROTECTED, neighbors)
                            != AdjacencyExposurePolicy.Evaluation.ENCLOSED) continue;
                    if (transformed == null) {
                        try {
                            transformed = authoritative.copy();
                        } catch (RuntimeException copyFailure) {
                            return writer.prepareAuthoritative(authoritative);
                        }
                        if (transformed == null || transformed == authoritative) {
                            throw new IllegalStateException("Section copy did not produce a private section");
                        }
                    }
                    try {
                        transformed.setBlockState(x, y, z, replacement, false);
                    } catch (RuntimeException transformationFailure) {
                        return writer.prepareAuthoritative(authoritative);
                    }
                }
            }
        }
        return transformed == null ? writer.prepareAuthoritative(authoritative)
                : writer.preparePrivate(authoritative, transformed);
    }

    private boolean protectedState(BlockState state) {
        var identity = BlockIdentityMapper.map(state);
        return identity.isPresent() && protection.evaluate(identity.orElseThrow()) == ProtectionDecision.PROTECTED;
    }

    private static void validateShape(ServerLevel level, LevelChunk chunk) {
        int height = level.getHeight();
        if (height <= 0 || (height & 15) != 0 || (level.getMinY() & 15) != 0
                || chunk.getMinY() != level.getMinY() || chunk.getHeight() != height
                || chunk.getSections().length != height / 16) {
            throw new IllegalArgumentException("Inconsistent chunk/build-height structure");
        }
    }

    /** One invocation-local reader. Four lazily resolved cardinal references, never retained across calls. */
    private static final class Neighbors implements Function<Face, Evidence> {
        private final ServerLevel level;
        private final LevelChunk source;
        private final int sectionIndex;
        private final MinecraftExposureBlockClassifier classifier;
        private final LevelChunk[] horizontal = new LevelChunk[4];
        private int resolved;
        private int x, y, z;

        Neighbors(ServerLevel level, LevelChunk source, int sectionIndex, MinecraftExposureBlockClassifier classifier) {
            this.level = level;
            this.source = source;
            this.sectionIndex = sectionIndex;
            this.classifier = classifier;
        }

        @Override public Evidence apply(Face face) {
            int nx = x, ny = y, nz = z;
            switch (face) {
                case NORTH -> nz--;
                case SOUTH -> nz++;
                case EAST -> nx++;
                case WEST -> nx--;
                case UP -> ny++;
                case DOWN -> ny--;
            }
            int targetSection = sectionIndex + (ny >> 4);
            if (targetSection < 0 || targetSection >= source.getSections().length) {
                return Evidence.NON_EXPOSING; // Known world boundary, not unavailable data or synthetic air.
            }
            LevelChunk chunk = source;
            if (nx < 0 || nx > 15 || nz < 0 || nz > 15) {
                int slot = nz < 0 ? 0 : nz > 15 ? 1 : nx > 15 ? 2 : 3;
                if ((resolved & (1 << slot)) == 0) {
                    int cx = source.getPos().x() + (nx >> 4);
                    int cz = source.getPos().z() + (nz >> 4);
                    LevelChunk neighbor = level.getChunkSource().getChunkNow(cx, cz);
                    if (neighbor != null) {
                        ChunkPos neighborPos = Objects.requireNonNull(neighbor.getPos(), "neighbor position");
                        if (neighbor.getLevel() != level || neighborPos.x() != cx || neighborPos.z() != cz) {
                            throw new IllegalArgumentException("Foreign neighboring chunk");
                        }
                        if (neighbor.getFullStatus().isOrAfter(FullChunkStatus.FULL)) {
                            validateShape(level, neighbor);
                            horizontal[slot] = neighbor;
                        }
                    }
                    resolved |= 1 << slot;
                }
                chunk = horizontal[slot];
                if (chunk == null) return Evidence.UNAVAILABLE;
            }
            LevelChunkSection section = Objects.requireNonNull(chunk.getSections()[targetSection], "neighbor section");
            BlockState state = section.getBlockState(nx & 15, ny & 15, nz & 15);
            return classifier.exposes(state) ? Evidence.EXPOSING : Evidence.NON_EXPOSING;
        }
    }
}
