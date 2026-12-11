package com.amadeu.mundozantixray.infrastructure.minecraft.adapter;

import com.amadeu.mundozantixray.application.protection.ProtectionEvaluationService;
import com.amadeu.mundozantixray.domain.model.ProtectionDecision;
import com.amadeu.mundozantixray.domain.protection.AdjacencyExposurePolicy;
import com.amadeu.mundozantixray.domain.protection.DefaultBlockProtectionRule;
import com.amadeu.mundozantixray.domain.protection.DefaultProtectionPolicy;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;

import java.util.Objects;

/** Synchronous ADR 0012 preparation for authority-gated initial chunk output. Never loads chunks or retains world evidence. */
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
        MinecraftAuthoritativeAdjacencyAccess.requireServerThread(level);
        ChunkPos pos = Objects.requireNonNull(chunk.getPos(), "chunk position");
        if (!pos.isValid() || chunk.getLevel() != level
                || level.getChunkSource().getChunkNow(pos.x(), pos.z()) != chunk
                || !chunk.getFullStatus().isOrAfter(FullChunkStatus.FULL)) {
            throw new IllegalArgumentException("Source must be the exact live FULL chunk");
        }
        MinecraftAuthoritativeAdjacencyAccess.validateShape(level, chunk);
        LevelChunkSection[] sections = chunk.getSections();
        if (sectionIndex < 0 || sectionIndex >= sections.length) {
            throw new IllegalArgumentException("Invalid section index");
        }
        LevelChunkSection authoritative = Objects.requireNonNull(sections[sectionIndex], "source section");
        if (!authoritative.maybeHas(this::protectedState)) return writer.prepareAuthoritative(authoritative);
        BlockState replacement = candidates.selectFrom(authoritative).orElse(null);
        if (replacement == null) return writer.prepareAuthoritative(authoritative);

        var neighbors = new MinecraftAuthoritativeAdjacencyAccess.Neighbors(level, chunk, sectionIndex, classifier);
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

}
