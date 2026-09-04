package com.amadeu.mundozantixray.infrastructure.minecraft.adapter;

import com.amadeu.mundozantixray.application.protection.ProtectionEvaluationService;
import com.amadeu.mundozantixray.domain.model.BlockIdentity;
import com.amadeu.mundozantixray.domain.model.ProtectionDecision;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class MinecraftProtectedSectionCandidateInventoryTest {

    static {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void inventoriesProtectedCandidatesInYThenZThenXOrder() {
        LevelChunkSection section = mock(LevelChunkSection.class);
        when(section.getBlockState(anyInt(), anyInt(), anyInt()))
                .thenReturn(Blocks.STONE.defaultBlockState());
        when(section.getBlockState(15, 0, 0))
                .thenReturn(Blocks.DIAMOND_ORE.defaultBlockState());
        when(section.getBlockState(0, 0, 1))
                .thenReturn(Blocks.GOLD_ORE.defaultBlockState());
        when(section.getBlockState(0, 1, 0))
                .thenReturn(Blocks.ANCIENT_DEBRIS.defaultBlockState());

        List<MinecraftProtectedSectionCandidate> candidates = inventory(
                blockIdentity -> ProtectionDecision.PROTECTED
        ).inventory(section);

        assertEquals(
                List.of(
                        candidate(15, 0, 0, BlockIdentity.DIAMOND_ORE),
                        candidate(0, 0, 1, BlockIdentity.GOLD_ORE),
                        candidate(0, 1, 0, BlockIdentity.ANCIENT_DEBRIS)
                ),
                candidates
        );
    }

    @Test
    void omitsUnsupportedAndNotProtectedBlocks() {
        LevelChunkSection section = mock(LevelChunkSection.class);
        when(section.getBlockState(anyInt(), anyInt(), anyInt()))
                .thenReturn(Blocks.STONE.defaultBlockState());
        when(section.getBlockState(1, 2, 3))
                .thenReturn(Blocks.AMETHYST_BLOCK.defaultBlockState());
        when(section.getBlockState(4, 5, 6))
                .thenReturn(Blocks.COAL_ORE.defaultBlockState());
        when(section.getBlockState(7, 8, 9))
                .thenReturn(Blocks.DIAMOND_ORE.defaultBlockState());

        List<MinecraftProtectedSectionCandidate> candidates = inventory(
                blockIdentity -> blockIdentity == BlockIdentity.DIAMOND_ORE
                        ? ProtectionDecision.PROTECTED
                        : ProtectionDecision.NOT_PROTECTED
        ).inventory(section);

        assertEquals(
                List.of(candidate(7, 8, 9, BlockIdentity.DIAMOND_ORE)),
                candidates
        );
    }

    @Test
    void currentCompleteSnapshotImplementationReadsEverySectionPosition() {
        LevelChunkSection section = mock(LevelChunkSection.class);
        when(section.getBlockState(anyInt(), anyInt(), anyInt()))
                .thenReturn(Blocks.STONE.defaultBlockState());

        assertEquals(
                List.of(),
                inventory(blockIdentity -> ProtectionDecision.PROTECTED)
                        .inventory(section)
        );

        verify(section, times(4096)).getBlockState(anyInt(), anyInt(), anyInt());
    }

    @Test
    void evaluationFailureDoesNotReturnAPartialInventory() {
        LevelChunkSection section = mock(LevelChunkSection.class);
        when(section.getBlockState(anyInt(), anyInt(), anyInt()))
                .thenReturn(Blocks.STONE.defaultBlockState());
        when(section.getBlockState(0, 0, 0))
                .thenReturn(Blocks.DIAMOND_ORE.defaultBlockState());
        when(section.getBlockState(1, 0, 0))
                .thenReturn(Blocks.GOLD_ORE.defaultBlockState());
        AtomicInteger evaluations = new AtomicInteger();

        MinecraftProtectedSectionCandidateInventory inventory = inventory(
                blockIdentity -> {
                    evaluations.incrementAndGet();
                    if (blockIdentity == BlockIdentity.GOLD_ORE) {
                        throw new IllegalStateException("evaluation failure");
                    }
                    return ProtectionDecision.PROTECTED;
                }
        );

        assertThrows(IllegalStateException.class, () -> inventory.inventory(section));
        assertEquals(2, evaluations.get());
    }

    @Test
    void successfulInventoryIsImmutable() {
        LevelChunkSection section = mock(LevelChunkSection.class);
        when(section.getBlockState(anyInt(), anyInt(), anyInt()))
                .thenReturn(Blocks.STONE.defaultBlockState());
        when(section.getBlockState(1, 2, 3))
                .thenReturn(Blocks.DIAMOND_ORE.defaultBlockState());

        List<MinecraftProtectedSectionCandidate> candidates = inventory(
                blockIdentity -> ProtectionDecision.PROTECTED
        ).inventory(section);

        assertThrows(
                UnsupportedOperationException.class,
                () -> candidates.add(candidate(0, 0, 0, BlockIdentity.LAVA))
        );
    }

    @Test
    void nullInputsAreRejected() {
        assertThrows(
                NullPointerException.class,
                () -> new MinecraftProtectedSectionCandidateInventory(null)
        );
        assertThrows(
                NullPointerException.class,
                () -> inventory(blockIdentity -> ProtectionDecision.PROTECTED)
                        .inventory(null)
        );
        assertThrows(
                NullPointerException.class,
                () -> new MinecraftProtectedSectionCandidate(
                        null,
                        BlockIdentity.DIAMOND_ORE
                )
        );
        assertThrows(
                NullPointerException.class,
                () -> new MinecraftProtectedSectionCandidate(
                        new MinecraftSectionBlockPosition(0, 0, 0),
                        null
                )
        );
    }

    private static MinecraftProtectedSectionCandidateInventory inventory(
            com.amadeu.mundozantixray.domain.protection.ProtectionPolicy policy
    ) {
        return new MinecraftProtectedSectionCandidateInventory(
                new ProtectionEvaluationService(policy)
        );
    }

    private static MinecraftProtectedSectionCandidate candidate(
            int x,
            int y,
            int z,
            BlockIdentity blockIdentity
    ) {
        return new MinecraftProtectedSectionCandidate(
                new MinecraftSectionBlockPosition(x, y, z),
                blockIdentity
        );
    }
}
