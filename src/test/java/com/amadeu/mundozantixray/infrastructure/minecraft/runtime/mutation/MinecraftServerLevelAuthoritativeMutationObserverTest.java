package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.mutation;

import com.amadeu.mundozantixray.domain.model.BlockIdentity;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.mutation.MinecraftServerLevelAuthoritativeMutationObserver.ObservationResult;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.mutation.MinecraftServerLevelAuthoritativeMutationObserver.State;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.occurrence.MinecraftAuthoritativeOccurrenceTracker;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.occurrence.MinecraftAuthoritativeOccurrenceTracker.AuthoritativeOccurrenceToken;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.occurrence.MinecraftAuthoritativeOccurrenceTracker.WatchSnapshot;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.occurrence.MinecraftAuthoritativeOccurrenceTracker.WatchValidity;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.RedStoneOreBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class MinecraftServerLevelAuthoritativeMutationObserverTest {
    private static final ChunkPos CHUNK_POSITION = new ChunkPos(2, -3);
    private static final BlockPos POSITION = new BlockPos(33, 70, -47);

    static {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void unwatchedTransitionIsIgnoredWithoutAcquiringInterest() {
        Fixture fixture = fixture();

        ObservationResult result = fixture.observer.observeTransition(
                fixture.chunk,
                POSITION,
                Blocks.DIAMOND_ORE.defaultBlockState(),
                Blocks.AIR.defaultBlockState()
        );

        assertEquals(ObservationResult.UNWATCHED, result);
        assertTrue(fixture.tracker.query(POSITION).isEmpty());
    }

    @Test
    void canonicalSameStateDoesNotNotifyTracker() {
        Fixture fixture = fixture();
        BlockState diamond = Blocks.DIAMOND_ORE.defaultBlockState();
        WatchSnapshot original = fixture.tracker.acquire(
                POSITION,
                id(BlockIdentity.DIAMOND_ORE)
        );

        ObservationResult result = fixture.observer.observeTransition(
                fixture.chunk,
                POSITION,
                diamond,
                diamond
        );

        assertEquals(ObservationResult.NO_STATE_CHANGE, result);
        assertSame(token(original), token(fixture.tracker.query(POSITION).orElseThrow()));
    }

    @Test
    void diamondDepartureAndReturnCreateNewOccurrence() {
        Fixture fixture = fixture();
        WatchSnapshot original = fixture.tracker.acquire(
                POSITION,
                id(BlockIdentity.DIAMOND_ORE)
        );

        assertEquals(
                ObservationResult.OBSERVED,
                fixture.observer.observeTransition(
                        fixture.chunk,
                        POSITION,
                        Blocks.DIAMOND_ORE.defaultBlockState(),
                        Blocks.AIR.defaultBlockState()
                )
        );
        assertCurrentWithoutOccurrence(fixture.tracker.query(POSITION).orElseThrow());
        assertEquals(
                ObservationResult.OBSERVED,
                fixture.observer.observeTransition(
                        fixture.chunk,
                        POSITION,
                        Blocks.AIR.defaultBlockState(),
                        Blocks.DIAMOND_ORE.defaultBlockState()
                )
        );

        WatchSnapshot recreated = fixture.tracker.query(POSITION).orElseThrow();
        assertCurrent(recreated, BlockIdentity.DIAMOND_ORE);
        assertNotSame(token(original), token(recreated));
    }

    @Test
    void airToDiamondCreatesProtectedOccurrence() {
        Fixture fixture = fixture();
        fixture.tracker.acquire(POSITION, Optional.empty());

        ObservationResult result = fixture.observer.observeTransition(
                fixture.chunk,
                POSITION,
                Blocks.AIR.defaultBlockState(),
                Blocks.DIAMOND_ORE.defaultBlockState()
        );

        assertEquals(ObservationResult.OBSERVED, result);
        assertCurrent(
                fixture.tracker.query(POSITION).orElseThrow(),
                BlockIdentity.DIAMOND_ORE
        );
    }

    @Test
    void diamondToGoldReplacesOccurrence() {
        Fixture fixture = fixture();
        WatchSnapshot diamond = fixture.tracker.acquire(
                POSITION,
                id(BlockIdentity.DIAMOND_ORE)
        );

        assertEquals(
                ObservationResult.OBSERVED,
                fixture.observer.observeTransition(
                        fixture.chunk,
                        POSITION,
                        Blocks.DIAMOND_ORE.defaultBlockState(),
                        Blocks.GOLD_ORE.defaultBlockState()
                )
        );

        WatchSnapshot gold = fixture.tracker.query(POSITION).orElseThrow();
        assertCurrent(gold, BlockIdentity.GOLD_ORE);
        assertNotSame(token(diamond), token(gold));
    }

    @Test
    void redstoneAndLavaPropertyTransitionsPreserveOccurrences() {
        Fixture fixture = fixture();
        BlockPos lavaPosition = POSITION.above();
        BlockState unlit = Blocks.REDSTONE_ORE.defaultBlockState();
        BlockState lit = unlit.setValue(RedStoneOreBlock.LIT, true);
        BlockState lavaSource = Blocks.LAVA.defaultBlockState();
        BlockState lavaFlowing = lavaSource.setValue(LiquidBlock.LEVEL, 5);
        WatchSnapshot redstone = fixture.tracker.acquire(
                POSITION,
                id(BlockIdentity.REDSTONE_ORE)
        );
        WatchSnapshot lava = fixture.tracker.acquire(
                lavaPosition,
                id(BlockIdentity.LAVA)
        );

        fixture.observer.observeTransition(fixture.chunk, POSITION, unlit, lit);
        fixture.observer.observeTransition(
                fixture.chunk,
                lavaPosition,
                lavaSource,
                lavaFlowing
        );

        assertSame(
                token(redstone),
                token(fixture.tracker.query(POSITION).orElseThrow())
        );
        assertSame(
                token(lava),
                token(fixture.tracker.query(lavaPosition).orElseThrow())
        );
    }

    @Test
    void twoInterestsShareOneObservedTransition() {
        Fixture fixture = fixture();
        WatchSnapshot first = fixture.tracker.acquire(
                POSITION,
                id(BlockIdentity.DIAMOND_ORE)
        );
        WatchSnapshot second = fixture.tracker.acquire(
                POSITION,
                id(BlockIdentity.DIAMOND_ORE)
        );
        assertSame(token(first), token(second));

        fixture.observer.observeTransition(
                fixture.chunk,
                POSITION,
                Blocks.DIAMOND_ORE.defaultBlockState(),
                Blocks.GOLD_ORE.defaultBlockState()
        );

        WatchSnapshot changed = fixture.tracker.query(POSITION).orElseThrow();
        assertNotSame(token(first), token(changed));
        fixture.tracker.release(POSITION);
        assertSame(token(changed), token(fixture.tracker.query(POSITION).orElseThrow()));
    }

    @Test
    void alreadyInvalidatedWatchIsNotRepaired() {
        Fixture fixture = fixture();
        fixture.tracker.acquire(POSITION, id(BlockIdentity.DIAMOND_ORE));
        fixture.tracker.invalidateChunk(CHUNK_POSITION);

        ObservationResult result = fixture.observer.observeTransition(
                fixture.chunk,
                POSITION,
                Blocks.DIAMOND_ORE.defaultBlockState(),
                Blocks.GOLD_ORE.defaultBlockState()
        );

        assertEquals(ObservationResult.ALREADY_INVALIDATED, result);
        assertInvalidated(fixture.tracker.query(POSITION).orElseThrow());
    }

    @Test
    void mismatchedPreviousIdentityReportsInvalidatedContinuity() {
        Fixture fixture = fixture();
        fixture.tracker.acquire(POSITION, id(BlockIdentity.DIAMOND_ORE));

        ObservationResult result = fixture.observer.observeTransition(
                fixture.chunk,
                POSITION,
                Blocks.GOLD_ORE.defaultBlockState(),
                Blocks.AIR.defaultBlockState()
        );

        assertEquals(ObservationResult.INVALIDATED_AFTER_FAILURE, result);
        assertInvalidated(fixture.tracker.query(POSITION).orElseThrow());
    }

    @Test
    void positionChunkMismatchInvalidatesSuppliedChunk() {
        Fixture fixture = fixture();
        fixture.tracker.acquire(POSITION, id(BlockIdentity.DIAMOND_ORE));
        BlockPos outside = new BlockPos(48, 70, -47);

        ObservationResult result = fixture.observer.observeTransition(
                fixture.chunk,
                outside,
                Blocks.DIAMOND_ORE.defaultBlockState(),
                Blocks.AIR.defaultBlockState()
        );

        assertEquals(ObservationResult.INVALIDATED_AFTER_FAILURE, result);
        assertInvalidated(fixture.tracker.query(POSITION).orElseThrow());
        assertTrue(fixture.tracker.query(outside).isEmpty());
    }

    @Test
    void explicitChunkInvalidationDelegatesToTracker() {
        Fixture fixture = fixture();
        fixture.tracker.acquire(POSITION, id(BlockIdentity.DIAMOND_ORE));

        assertEquals(
                ObservationResult.CHUNK_INVALIDATED,
                fixture.observer.invalidateChunk(CHUNK_POSITION)
        );
        assertInvalidated(fixture.tracker.query(POSITION).orElseThrow());
    }

    @Test
    void levelAndServerThreadContractsAreEnforced() {
        Fixture fixture = fixture();
        ServerLevel otherLevel = mock(ServerLevel.class);
        LevelChunk otherChunk = mock(LevelChunk.class);
        when(otherChunk.getLevel()).thenReturn(otherLevel);
        when(otherChunk.getPos()).thenReturn(CHUNK_POSITION);

        assertThrows(
                IllegalArgumentException.class,
                () -> fixture.observer.observeTransition(
                        otherChunk,
                        POSITION,
                        Blocks.DIAMOND_ORE.defaultBlockState(),
                        Blocks.AIR.defaultBlockState()
                )
        );

        when(fixture.server.isSameThread()).thenReturn(false);
        assertThrows(
                IllegalStateException.class,
                () -> fixture.observer.observeTransition(
                        fixture.chunk,
                        POSITION,
                        Blocks.DIAMOND_ORE.defaultBlockState(),
                        Blocks.AIR.defaultBlockState()
                )
        );
    }

    @Test
    void closeIsIdempotentAndDoesNotReleaseResidencyInterests() {
        Fixture fixture = fixture();
        fixture.tracker.acquire(POSITION, id(BlockIdentity.DIAMOND_ORE));

        fixture.observer.close();
        fixture.observer.close();

        assertEquals(State.CLOSED, fixture.observer.state());
        assertTrue(fixture.tracker.query(POSITION).isPresent());
        assertThrows(
                IllegalStateException.class,
                () -> fixture.observer.observeTransition(
                        fixture.chunk,
                        POSITION,
                        Blocks.DIAMOND_ORE.defaultBlockState(),
                        Blocks.AIR.defaultBlockState()
                )
        );
    }

    @Test
    void nullContractsAreRejected() {
        Fixture fixture = fixture();

        assertThrows(
                NullPointerException.class,
                () -> new MinecraftServerLevelAuthoritativeMutationObserver(
                        null,
                        fixture.tracker
                )
        );
        assertThrows(
                NullPointerException.class,
                () -> new MinecraftServerLevelAuthoritativeMutationObserver(
                        fixture.level,
                        null
                )
        );
        assertThrows(
                NullPointerException.class,
                () -> fixture.observer.observeTransition(
                        null,
                        POSITION,
                        Blocks.DIAMOND_ORE.defaultBlockState(),
                        Blocks.AIR.defaultBlockState()
                )
        );
        assertThrows(
                NullPointerException.class,
                () -> fixture.observer.invalidateChunk(null)
        );
    }

    private static Fixture fixture() {
        MinecraftServer server = mock(MinecraftServer.class);
        ServerLevel level = mock(ServerLevel.class);
        LevelChunk chunk = mock(LevelChunk.class);
        MinecraftAuthoritativeOccurrenceTracker tracker =
                new MinecraftAuthoritativeOccurrenceTracker();
        when(level.getServer()).thenReturn(server);
        when(server.isSameThread()).thenReturn(true);
        when(chunk.getLevel()).thenReturn(level);
        when(chunk.getPos()).thenReturn(CHUNK_POSITION);
        return new Fixture(
                server,
                level,
                chunk,
                tracker,
                new MinecraftServerLevelAuthoritativeMutationObserver(level, tracker)
        );
    }

    private static Optional<BlockIdentity> id(BlockIdentity identity) {
        return Optional.of(identity);
    }

    private static AuthoritativeOccurrenceToken token(WatchSnapshot snapshot) {
        return snapshot.currentOccurrenceToken().orElseThrow();
    }

    private static void assertCurrent(WatchSnapshot snapshot, BlockIdentity identity) {
        assertEquals(WatchValidity.CURRENT, snapshot.validity());
        assertEquals(Optional.of(identity), snapshot.currentIdentity());
        assertTrue(snapshot.currentOccurrenceToken().isPresent());
    }

    private static void assertCurrentWithoutOccurrence(WatchSnapshot snapshot) {
        assertEquals(WatchValidity.CURRENT, snapshot.validity());
        assertTrue(snapshot.currentIdentity().isEmpty());
        assertTrue(snapshot.currentOccurrenceToken().isEmpty());
    }

    private static void assertInvalidated(WatchSnapshot snapshot) {
        assertEquals(WatchValidity.INVALIDATED, snapshot.validity());
        assertTrue(snapshot.currentIdentity().isEmpty());
        assertTrue(snapshot.currentOccurrenceToken().isEmpty());
    }

    private record Fixture(
            MinecraftServer server,
            ServerLevel level,
            LevelChunk chunk,
            MinecraftAuthoritativeOccurrenceTracker tracker,
            MinecraftServerLevelAuthoritativeMutationObserver observer
    ) {
    }
}
