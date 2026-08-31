package com.amadeu.mundozantixray.infrastructure.minecraft.adapter;

import com.amadeu.mundozantixray.domain.model.ReplacementRepresentation;
import com.amadeu.mundozantixray.domain.model.ReplacementResult;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mockStatic;

class MinecraftDesiredBlockStateMapperTest {

    static {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private final MinecraftDesiredBlockStateMapper mapper =
            new MinecraftDesiredBlockStateMapper();

    @Test
    void keepVisibleReturnsExactAuthoritativeState() {
        BlockState authoritative = Blocks.DIAMOND_ORE.defaultBlockState();

        assertSame(
                authoritative,
                mapper.map(authoritative, ReplacementResult.keepVisible())
        );
    }

    @Test
    void replaceMapsExactApprovedRepresentation() {
        assertEquals(
                Blocks.DEEPSLATE.defaultBlockState(),
                mapper.map(
                        Blocks.DIAMOND_ORE.defaultBlockState(),
                        ReplacementResult.replaceWith(
                                ReplacementRepresentation.DEEPSLATE
                        )
                )
        );
    }

    @Test
    void mapperHasNoPolicyOrEvaluationDependencies() {
        assertEquals(
                0,
                MinecraftDesiredBlockStateMapper.class.getDeclaredFields().length
        );
    }

    @Test
    void nullInputsAreRejected() {
        assertThrows(
                NullPointerException.class,
                () -> mapper.map(null, ReplacementResult.keepVisible())
        );
        assertThrows(
                NullPointerException.class,
                () -> mapper.map(
                        Blocks.DIAMOND_ORE.defaultBlockState(),
                        null
                )
        );
    }

    @Test
    void replacementMappingFailurePropagates() {
        try (MockedStatic<ReplacementRepresentationMapper> mapping =
                     mockStatic(ReplacementRepresentationMapper.class)) {
            mapping.when(() -> ReplacementRepresentationMapper.map(
                            ReplacementRepresentation.DEEPSLATE
                    ))
                    .thenThrow(new IllegalStateException("mapping failure"));

            assertThrows(
                    IllegalStateException.class,
                    () -> mapper.map(
                            Blocks.DIAMOND_ORE.defaultBlockState(),
                            ReplacementResult.replaceWith(
                                    ReplacementRepresentation.DEEPSLATE
                            )
                    )
            );
        }
    }
}
