package com.amadeu.mundozantixray.infrastructure.minecraft.adapter;

import com.amadeu.mundozantixray.domain.replacement.DefaultReplacementPolicy;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Predicate;

/**
 * Reads accepted replacement candidates from a chunk section without copying,
 * modifying, or serializing the section.
 */
public final class MinecraftSectionReplacementCandidateSource {

    private static final DefaultReplacementPolicy POLICY = new DefaultReplacementPolicy();
    private static final List<BlockState> ACCEPTED_STATES = DefaultReplacementPolicy.priorityOrder()
            .stream().map(ReplacementRepresentationMapper::map).toList();

    /**
     * No section scan, copy or output. maybeHas is palette availability, not proof of use.
     * Empty means no approved replacement; output fallback belongs to the future caller.
     */
    public Optional<BlockState> selectFrom(LevelChunkSection section) {
        Objects.requireNonNull(section, "section");
        return selectMatching(state -> section.maybeHas(state::equals));
    }

    Optional<BlockState> selectMatching(Predicate<BlockState> sectionContains) {
        Objects.requireNonNull(sectionContains, "sectionContains");
        return POLICY.select(representation -> sectionContains.test(
                ReplacementRepresentationMapper.map(representation)))
                .representation().map(ReplacementRepresentationMapper::map);
    }

    /** Compatibility enumeration for existing dormant/shadow consumers, using the same priority. */
    public List<BlockState> candidatesFrom(
            LevelChunkSection section
    ) {
        Objects.requireNonNull(section, "section");
        return candidatesMatching(
                state -> section.maybeHas(state::equals)
        );
    }

    List<BlockState> candidatesMatching(
            Predicate<BlockState> sectionContains
    ) {
        Objects.requireNonNull(sectionContains, "sectionContains");

        List<BlockState> candidates = new ArrayList<>();
        for (BlockState acceptedState : ACCEPTED_STATES) {
            if (sectionContains.test(acceptedState)) {
                candidates.add(acceptedState);
            }
        }
        return List.copyOf(candidates);
    }
}
