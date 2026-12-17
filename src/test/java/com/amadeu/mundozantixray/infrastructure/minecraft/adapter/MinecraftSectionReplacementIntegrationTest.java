package com.amadeu.mundozantixray.infrastructure.minecraft.adapter;

import com.amadeu.mundozantixray.domain.model.ReplacementRepresentation;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.core.Direction;
import org.junit.jupiter.api.Test;
import java.util.Set;
import static org.junit.jupiter.api.Assertions.*;

class MinecraftSectionReplacementIntegrationTest {
    static { SharedConstants.tryDetectVersion(); Bootstrap.bootStrap(); }
    private final MinecraftSectionReplacementCandidateSource source = new MinecraftSectionReplacementCandidateSource();

    @Test void sectionSelectionPreservesEveryConcreteRepresentation() {
        for (var representation : ReplacementRepresentation.values()) {
            var state = ReplacementRepresentationMapper.map(representation);
            assertSame(state, source.selectMatching(state::equals).orElseThrow());
        }
    }
    @Test void nondefaultDeepslateBeatsLowerPriorityNetherrack() {
        var x = Blocks.DEEPSLATE.defaultBlockState().setValue(RotatedPillarBlock.AXIS, Direction.Axis.X);
        assertSame(x, source.selectMatching(Set.of(x, Blocks.NETHERRACK.defaultBlockState())::contains).orElseThrow());
    }
    @Test void sectionWithoutApprovedTerrainSelectsNoReplacement() {
        assertTrue(source.selectMatching(Set.of(Blocks.BEDROCK.defaultBlockState(), Blocks.OBSIDIAN.defaultBlockState())::contains).isEmpty());
    }
}
