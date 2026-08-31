package com.amadeu.mundozantixray.infrastructure.minecraft.adapter;

import com.amadeu.mundozantixray.domain.model.BlockIdentity;
import com.amadeu.mundozantixray.domain.model.BlockPosition;
import com.amadeu.mundozantixray.domain.model.ReplacementRepresentation;
import com.amadeu.mundozantixray.domain.model.ReplacementResult;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class MinecraftBlockRepresentationResolverTest {

    static {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static final BlockPosition POSITION = new BlockPosition(10, 20, 30);
    private static final BlockPos MINECRAFT_POSITION = new BlockPos(10, 20, 30);

    @Test
    void matchingIdentityAndKeepVisibleReturnCurrentAuthoritativeState() {
        BlockState authoritative = Blocks.DIAMOND_ORE.defaultBlockState();
        BlockGetter world = worldReturning(authoritative);
        MinecraftDesiredBlockStateMapper mapper = mock(
                MinecraftDesiredBlockStateMapper.class
        );
        when(mapper.map(authoritative, ReplacementResult.keepVisible()))
                .thenReturn(authoritative);

        Optional<BlockState> result = resolver(mapper).resolve(
                world,
                POSITION,
                BlockIdentity.DIAMOND_ORE,
                ReplacementResult.keepVisible()
        );

        assertSame(authoritative, result.orElseThrow());
        verify(mapper).map(authoritative, ReplacementResult.keepVisible());
    }

    @Test
    void matchingIdentityAndReplaceReturnMappedReplacement() {
        BlockState authoritative = Blocks.DIAMOND_ORE.defaultBlockState();
        ReplacementResult approved = ReplacementResult.replaceWith(
                ReplacementRepresentation.DEEPSLATE
        );
        BlockState replacement = Blocks.DEEPSLATE.defaultBlockState();
        MinecraftDesiredBlockStateMapper mapper = mock(
                MinecraftDesiredBlockStateMapper.class
        );
        when(mapper.map(authoritative, approved)).thenReturn(replacement);

        Optional<BlockState> result = resolver(mapper).resolve(
                worldReturning(authoritative),
                POSITION,
                BlockIdentity.DIAMOND_ORE,
                approved
        );

        assertEquals(replacement, result.orElseThrow());
        verify(mapper).map(authoritative, approved);
    }

    @Test
    void changedProtectedIdentityIsStaleWithoutMapping() {
        MinecraftDesiredBlockStateMapper mapper = mock(
                MinecraftDesiredBlockStateMapper.class
        );

        assertEquals(
                Optional.empty(),
                resolver(mapper).resolve(
                        worldReturning(Blocks.ANCIENT_DEBRIS.defaultBlockState()),
                        POSITION,
                        BlockIdentity.DIAMOND_ORE,
                        ReplacementResult.keepVisible()
                )
        );
        verifyNoInteractions(mapper);
    }

    @Test
    void changedOrdinaryOrUnmappableStateIsStaleWithoutMapping() {
        for (BlockState state : new BlockState[]{
                Blocks.STONE.defaultBlockState(),
                Blocks.AIR.defaultBlockState()
        }) {
            MinecraftDesiredBlockStateMapper mapper = mock(
                    MinecraftDesiredBlockStateMapper.class
            );

            assertEquals(
                    Optional.empty(),
                    resolver(mapper).resolve(
                            worldReturning(state),
                            POSITION,
                            BlockIdentity.DIAMOND_ORE,
                            ReplacementResult.keepVisible()
                    )
            );
            verifyNoInteractions(mapper);
        }
    }

    @Test
    void keepVisibleStillRequiresMatchingIdentity() {
        MinecraftDesiredBlockStateMapper mapper = mock(
                MinecraftDesiredBlockStateMapper.class
        );

        assertEquals(
                Optional.empty(),
                resolver(mapper).resolve(
                        worldReturning(Blocks.LAVA.defaultBlockState()),
                        POSITION,
                        BlockIdentity.DIAMOND_ORE,
                        ReplacementResult.keepVisible()
                )
        );
        verify(
                mapper,
                never()
        ).map(
                Blocks.LAVA.defaultBlockState(),
                ReplacementResult.keepVisible()
        );
    }

    @Test
    void nullDependenciesAndInputsAreRejected() {
        MinecraftDesiredBlockStateMapper mapper = mock(
                MinecraftDesiredBlockStateMapper.class
        );
        MinecraftBlockRepresentationResolver resolver = resolver(mapper);

        assertThrows(
                NullPointerException.class,
                () -> new MinecraftBlockRepresentationResolver(null)
        );
        assertThrows(
                NullPointerException.class,
                () -> resolver.resolve(
                        null,
                        POSITION,
                        BlockIdentity.DIAMOND_ORE,
                        ReplacementResult.keepVisible()
                )
        );
        assertThrows(
                NullPointerException.class,
                () -> resolver.resolve(
                        mock(BlockGetter.class),
                        null,
                        BlockIdentity.DIAMOND_ORE,
                        ReplacementResult.keepVisible()
                )
        );
        assertThrows(
                NullPointerException.class,
                () -> resolver.resolve(
                        mock(BlockGetter.class),
                        POSITION,
                        null,
                        ReplacementResult.keepVisible()
                )
        );
        assertThrows(
                NullPointerException.class,
                () -> resolver.resolve(
                        mock(BlockGetter.class),
                        POSITION,
                        BlockIdentity.DIAMOND_ORE,
                        null
                )
        );
    }

    @Test
    void dependencyFailuresPropagateInsteadOfBecomingStale() {
        BlockGetter world = mock(BlockGetter.class);
        when(world.getBlockState(MINECRAFT_POSITION))
                .thenThrow(new IllegalStateException("world failure"));

        assertThrows(
                IllegalStateException.class,
                () -> resolver(mock(MinecraftDesiredBlockStateMapper.class)).resolve(
                        world,
                        POSITION,
                        BlockIdentity.DIAMOND_ORE,
                        ReplacementResult.keepVisible()
                )
        );

        BlockState authoritative = Blocks.DIAMOND_ORE.defaultBlockState();
        MinecraftDesiredBlockStateMapper mapper = mock(
                MinecraftDesiredBlockStateMapper.class
        );
        when(mapper.map(authoritative, ReplacementResult.keepVisible()))
                .thenThrow(new IllegalStateException("mapping failure"));

        assertThrows(
                IllegalStateException.class,
                () -> resolver(mapper).resolve(
                        worldReturning(authoritative),
                        POSITION,
                        BlockIdentity.DIAMOND_ORE,
                        ReplacementResult.keepVisible()
                )
        );
    }

    @Test
    void repeatedCallsReadCurrentAuthoritativeStateWithoutRetention() {
        BlockGetter world = mock(BlockGetter.class);
        BlockState diamond = Blocks.DIAMOND_ORE.defaultBlockState();
        when(world.getBlockState(MINECRAFT_POSITION))
                .thenReturn(diamond)
                .thenReturn(Blocks.STONE.defaultBlockState());
        MinecraftDesiredBlockStateMapper mapper = mock(
                MinecraftDesiredBlockStateMapper.class
        );
        when(mapper.map(diamond, ReplacementResult.keepVisible()))
                .thenReturn(diamond);
        MinecraftBlockRepresentationResolver resolver = resolver(mapper);

        assertSame(
                diamond,
                resolver.resolve(
                        world,
                        POSITION,
                        BlockIdentity.DIAMOND_ORE,
                        ReplacementResult.keepVisible()
                ).orElseThrow()
        );
        assertEquals(
                Optional.empty(),
                resolver.resolve(
                        world,
                        POSITION,
                        BlockIdentity.DIAMOND_ORE,
                        ReplacementResult.keepVisible()
                )
        );
        verify(world, org.mockito.Mockito.times(2)).getBlockState(MINECRAFT_POSITION);
        verify(mapper).map(diamond, ReplacementResult.keepVisible());
    }

    private static MinecraftBlockRepresentationResolver resolver(
            MinecraftDesiredBlockStateMapper mapper
    ) {
        return new MinecraftBlockRepresentationResolver(mapper);
    }

    private static BlockGetter worldReturning(BlockState state) {
        BlockGetter world = mock(BlockGetter.class);
        when(world.getBlockState(MINECRAFT_POSITION)).thenReturn(state);
        return world;
    }
}
