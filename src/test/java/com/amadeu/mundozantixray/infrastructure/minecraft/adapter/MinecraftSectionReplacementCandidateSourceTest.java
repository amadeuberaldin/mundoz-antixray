package com.amadeu.mundozantixray.infrastructure.minecraft.adapter;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import com.amadeu.mundozantixray.domain.model.ReplacementRepresentation;
import net.minecraft.core.Holder;
import net.minecraft.core.IdMapper;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.Strategy;
import java.util.ArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.any;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class MinecraftSectionReplacementCandidateSourceTest {

    static {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private final MinecraftSectionReplacementCandidateSource source =
            new MinecraftSectionReplacementCandidateSource();

    @ParameterizedTest
    @EnumSource(ReplacementRepresentation.class)
    void selectsEveryConcreteStateFromActualSectionWithoutMutation(ReplacementRepresentation representation) {
        BlockState state = ReplacementRepresentationMapper.map(representation);
        LevelChunkSection section = section(state);
        section.setBlockState(1, 2, 3, Blocks.DIAMOND_ORE.defaultBlockState(), false);
        int size = section.getSerializedSize();
        assertSame(state, source.selectFrom(section).orElseThrow());
        assertSame(state, section.getBlockState(0, 0, 0));
        assertSame(Blocks.DIAMOND_ORE.defaultBlockState(), section.getBlockState(1, 2, 3));
        assertEquals(size, section.getSerializedSize());
    }

    @Test
    void selectionStopsAtFirstMatchAndNeverExceedsFourteenAvailabilityChecks() {
        var ordered = source.candidatesMatching(state -> true);
        assertEquals(14, ordered.size());
        for (int index = 0; index < ordered.size(); index++) {
            var suffix = ordered.subList(index, ordered.size());
            var visits = new ArrayList<BlockState>();
            assertSame(suffix.getFirst(), source.selectMatching(state -> {
                visits.add(state);
                return suffix.contains(state);
            }).orElseThrow());
            assertEquals(ordered.subList(0, index + 1), visits);
        }
        AtomicInteger calls = new AtomicInteger();
        assertTrue(source.selectMatching(state -> { calls.incrementAndGet(); return false; }).isEmpty());
        assertEquals(14, calls.get());
    }

    @Test
    void sectionSelectionUsesOnlyMaybeHasWithoutScanningOrCopying() {
        LevelChunkSection section = mock(LevelChunkSection.class);
        when(section.maybeHas(any())).thenReturn(false);
        assertTrue(source.selectFrom(section).isEmpty());
        verify(section, times(14)).maybeHas(any());
        verifyNoMoreInteractions(section);
    }

    @Test
    void unapprovedMaterialsNeverBecomeFallbacks() {
        // A foreign block state that matches none of the explicit vanilla identities.
        // Do not mutate Minecraft's frozen registry merely to create this fixture.
        BlockState unapprovedModState = mock(BlockState.class);
        when(unapprovedModState.toString()).thenReturn("test:unapproved_material");
        for (BlockState state : List.of(Blocks.DIAMOND_ORE.defaultBlockState(), Blocks.ANCIENT_DEBRIS.defaultBlockState(),
                Blocks.AIR.defaultBlockState(), Blocks.WATER.defaultBlockState(), Blocks.LAVA.defaultBlockState(),
                Blocks.GLASS.defaultBlockState(), Blocks.TINTED_GLASS.defaultBlockState(), Blocks.OAK_PLANKS.defaultBlockState(),
                Blocks.OBSIDIAN.defaultBlockState(), unapprovedModState)) {
            assertTrue(source.selectMatching(state::equals).isEmpty(), state.toString());
            assertTrue(ReplacementRepresentationMapper.map(state).isEmpty(), state.toString());
        }
    }

    @Test
    void retainedUnusedLocalPaletteEntryStillQualifies() {
        LevelChunkSection section = section(Blocks.DIAMOND_ORE.defaultBlockState());
        section.setBlockState(0, 0, 0, Blocks.STONE.defaultBlockState(), false);
        section.setBlockState(0, 0, 0, Blocks.DIAMOND_ORE.defaultBlockState(), false);
        for (int x = 0; x < 16; x++) for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) {
            assertSame(Blocks.DIAMOND_ORE.defaultBlockState(), section.getBlockState(x, y, z));
        }
        assertFalse(section.maybeHas(state -> false)); // Still local, not the global palette.
        assertSame(Blocks.STONE.defaultBlockState(), source.selectFrom(section).orElseThrow());
    }

    @Test
    void globalPaletteMayAcceptStoneWithoutAnyApprovedStateInSection() {
        LevelChunkSection section = section(Blocks.DIAMOND_ORE.defaultBlockState());
        int index = 0;
        for (BlockState state : Block.BLOCK_STATE_REGISTRY) {
            if (ReplacementRepresentationMapper.map(state).isPresent()) continue;
            section.setBlockState(index & 15, (index >> 8) & 15, (index >> 4) & 15, state, false);
            if (++index == 257) break;
        }
        assertEquals(257, index);
        assertTrue(section.maybeHas(state -> false)); // Installed GlobalPalette's conservative contract.
        assertSame(Blocks.STONE.defaultBlockState(), source.selectFrom(section).orElseThrow());
        for (int x = 0; x < 16; x++) for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) {
            assertTrue(ReplacementRepresentationMapper.map(section.getBlockState(x, y, z)).isEmpty());
        }
    }

    private static LevelChunkSection section(BlockState initial) {
        var states = new PalettedContainer<>(initial, Strategy.createForBlockStates(Block.BLOCK_STATE_REGISTRY));
        var ids = new IdMapper<Holder<Biome>>();
        var biome = Holder.direct(mock(Biome.class));
        ids.add(biome);
        return new LevelChunkSection(states, new PalettedContainer<>(biome, Strategy.createForBiomes(ids)));
    }

    @Test
    void returnsAcceptedSectionStatesInReplacementPriorityOrder() {
        Set<BlockState> sectionStates = Set.of(
                Blocks.TUFF.defaultBlockState(),
                Blocks.DIAMOND_ORE.defaultBlockState(),
                Blocks.NETHERRACK.defaultBlockState(),
                Blocks.STONE.defaultBlockState()
        );

        assertEquals(
                List.of(
                        Blocks.STONE.defaultBlockState(),
                        Blocks.NETHERRACK.defaultBlockState(),
                        Blocks.TUFF.defaultBlockState()
                ),
                source.candidatesMatching(sectionStates::contains)
        );
    }

    @Test
    void rejectsUnsafeAndUnsupportedSectionStates() {
        Set<BlockState> sectionStates = Set.of(
                Blocks.AIR.defaultBlockState(),
                Blocks.DIAMOND_ORE.defaultBlockState(),
                Blocks.BEDROCK.defaultBlockState(),
                Blocks.BARRIER.defaultBlockState(),
                Blocks.OBSIDIAN.defaultBlockState(),
                Blocks.CRYING_OBSIDIAN.defaultBlockState(),
                Blocks.OAK_PLANKS.defaultBlockState()
        );

        assertEquals(
                List.of(),
                source.candidatesMatching(sectionStates::contains)
        );
    }

    @Test
    void resultIsImmutable() {
        List<BlockState> candidates = source.candidatesMatching(
                Blocks.STONE.defaultBlockState()::equals
        );

        assertThrows(
                UnsupportedOperationException.class,
                () -> candidates.add(Blocks.TUFF.defaultBlockState())
        );
    }

    @Test
    void nullInputsAreRejected() {
        assertThrows(NullPointerException.class, () -> source.selectFrom(null));
        assertThrows(NullPointerException.class, () -> source.selectMatching(null));
        assertThrows(
                NullPointerException.class,
                () -> source.candidatesFrom(null)
        );
        assertThrows(
                NullPointerException.class,
                () -> source.candidatesMatching(null)
        );
    }
}
