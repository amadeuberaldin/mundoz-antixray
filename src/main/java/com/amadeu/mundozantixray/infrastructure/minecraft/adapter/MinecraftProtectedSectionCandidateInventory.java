package com.amadeu.mundozantixray.infrastructure.minecraft.adapter;

import com.amadeu.mundozantixray.application.protection.ProtectionEvaluationService;
import com.amadeu.mundozantixray.domain.model.ProtectionDecision;
import net.minecraft.world.level.chunk.LevelChunkSection;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Takes a complete, immutable snapshot of supported protected candidates in a
 * Minecraft chunk section without modifying or retaining its block states.
 */
public final class MinecraftProtectedSectionCandidateInventory {
    private static final int SECTION_SIZE = 16;

    private final ProtectionEvaluationService protectionEvaluation;

    public MinecraftProtectedSectionCandidateInventory(
            ProtectionEvaluationService protectionEvaluation
    ) {
        this.protectionEvaluation = Objects.requireNonNull(
                protectionEvaluation,
                "protectionEvaluation"
        );
    }

    public List<MinecraftProtectedSectionCandidate> inventory(
            LevelChunkSection section
    ) {
        Objects.requireNonNull(section, "section");

        List<MinecraftProtectedSectionCandidate> candidates = new ArrayList<>();
        for (int y = 0; y < SECTION_SIZE; y++) {
            for (int z = 0; z < SECTION_SIZE; z++) {
                for (int x = 0; x < SECTION_SIZE; x++) {
                    int sectionX = x;
                    int sectionY = y;
                    int sectionZ = z;
                    BlockIdentityMapper.map(section.getBlockState(x, y, z))
                            .filter(blockIdentity -> protectionEvaluation.evaluate(
                                    blockIdentity
                            ) == ProtectionDecision.PROTECTED)
                            .ifPresent(blockIdentity -> candidates.add(
                                    new MinecraftProtectedSectionCandidate(
                                            new MinecraftSectionBlockPosition(
                                                    sectionX,
                                                    sectionY,
                                                    sectionZ
                                            ),
                                            blockIdentity
                                    )
                            ));
                }
            }
        }

        return List.copyOf(candidates);
    }
}
