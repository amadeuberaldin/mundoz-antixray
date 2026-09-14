package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.occurrence;

import com.amadeu.mundozantixray.domain.model.BlockIdentity;
import com.amadeu.mundozantixray.infrastructure.minecraft.adapter.BlockIdentityMapper;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.occurrence.MinecraftAuthoritativeOccurrenceTracker.AuthoritativeOccurrenceToken;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.occurrence.MinecraftAuthoritativeOccurrenceTracker.WatchSnapshot;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.occurrence.MinecraftAuthoritativeOccurrenceTracker.WatchValidity;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.RedStoneOreBlock;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mockConstruction;

class MinecraftAuthoritativeOccurrenceTrackerTest {
    private static final BlockPos POSITION = new BlockPos(18, 32, -2);

    static {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void injectedSnapshotConstructionFailureDoesNotPublishFirstInterest() {
        var tracker = tracker();
        try (var snapshots = mockConstruction(WatchSnapshot.class, (mock, context) -> {
            throw new IllegalStateException("injected snapshot construction failure");
        })) {
            assertThrows(RuntimeException.class, () -> tracker.acquire(POSITION, id(BlockIdentity.DIAMOND_ORE)));
        }
        assertTrue(tracker.query(POSITION).isEmpty());
    }

    @Test
    void injectedSnapshotConstructionFailureDoesNotIncrementSharedInterest() {
        var tracker = tracker();
        var first = tracker.acquire(POSITION, id(BlockIdentity.DIAMOND_ORE));
        try (var snapshots = mockConstruction(WatchSnapshot.class, (mock, context) -> {
            throw new IllegalStateException("injected snapshot construction failure");
        })) {
            assertThrows(RuntimeException.class, () -> tracker.acquire(POSITION, id(BlockIdentity.DIAMOND_ORE)));
        }
        assertSame(token(first), token(tracker.query(POSITION).orElseThrow()));
        tracker.release(POSITION);
        assertTrue(tracker.query(POSITION).isEmpty());
    }

    @Test
    void protectedBaselineAndSecondInterestShareToken() {
        MinecraftAuthoritativeOccurrenceTracker tracker = tracker();
        WatchSnapshot first = tracker.acquire(POSITION, id(BlockIdentity.DIAMOND_ORE));
        WatchSnapshot second = tracker.acquire(POSITION, id(BlockIdentity.DIAMOND_ORE));

        assertCurrent(first, BlockIdentity.DIAMOND_ORE);
        assertSame(token(first), token(second));
        tracker.release(POSITION);
        assertSame(token(first), token(tracker.query(POSITION).orElseThrow()));
    }

    @Test
    void absenceOfTransitionAndSameProtectedIdentityPreserveToken() {
        MinecraftAuthoritativeOccurrenceTracker tracker = tracker();
        WatchSnapshot baseline = tracker.acquire(POSITION, id(BlockIdentity.DIAMOND_ORE));

        assertSame(token(baseline), token(tracker.query(POSITION).orElseThrow()));
        tracker.observeTransition(
                POSITION,
                id(BlockIdentity.DIAMOND_ORE),
                id(BlockIdentity.DIAMOND_ORE)
        );
        assertSame(token(baseline), token(tracker.query(POSITION).orElseThrow()));
    }

    @Test
    void realRedstoneAndLavaPropertyTransitionsPreserveTokens() {
        Optional<BlockIdentity> unlit = BlockIdentityMapper.map(
                Blocks.REDSTONE_ORE.defaultBlockState()
        );
        Optional<BlockIdentity> lit = BlockIdentityMapper.map(
                Blocks.REDSTONE_ORE.defaultBlockState().setValue(RedStoneOreBlock.LIT, true)
        );
        Optional<BlockIdentity> lavaSource = BlockIdentityMapper.map(
                Blocks.LAVA.defaultBlockState()
        );
        Optional<BlockIdentity> lavaFlowing = BlockIdentityMapper.map(
                Blocks.LAVA.defaultBlockState().setValue(LiquidBlock.LEVEL, 5)
        );
        MinecraftAuthoritativeOccurrenceTracker tracker = tracker();
        BlockPos lavaPosition = POSITION.above();
        WatchSnapshot redstone = tracker.acquire(POSITION, unlit);
        WatchSnapshot lava = tracker.acquire(lavaPosition, lavaSource);

        tracker.observeTransition(POSITION, unlit, lit);
        tracker.observeTransition(lavaPosition, lavaSource, lavaFlowing);

        assertEquals(unlit, lit);
        assertEquals(lavaSource, lavaFlowing);
        assertSame(token(redstone), token(tracker.query(POSITION).orElseThrow()));
        assertSame(token(lava), token(tracker.query(lavaPosition).orElseThrow()));
    }

    @Test
    void differentProtectedIdentityCreatesNewToken() {
        MinecraftAuthoritativeOccurrenceTracker tracker = tracker();
        WatchSnapshot diamond = tracker.acquire(POSITION, id(BlockIdentity.DIAMOND_ORE));

        tracker.observeTransition(
                POSITION,
                id(BlockIdentity.DIAMOND_ORE),
                id(BlockIdentity.GOLD_ORE)
        );

        WatchSnapshot gold = tracker.query(POSITION).orElseThrow();
        assertCurrent(gold, BlockIdentity.GOLD_ORE);
        assertNotSame(token(diamond), token(gold));
    }

    @Test
    void departureRemovesTokenAndReturnCreatesFreshOccurrence() {
        MinecraftAuthoritativeOccurrenceTracker tracker = tracker();
        WatchSnapshot original = tracker.acquire(POSITION, id(BlockIdentity.DIAMOND_ORE));

        tracker.observeTransition(POSITION, id(BlockIdentity.DIAMOND_ORE), Optional.empty());
        assertCurrentWithoutOccurrence(tracker.query(POSITION).orElseThrow());
        tracker.observeTransition(POSITION, Optional.empty(), id(BlockIdentity.DIAMOND_ORE));

        WatchSnapshot recreated = tracker.query(POSITION).orElseThrow();
        assertCurrent(recreated, BlockIdentity.DIAMOND_ORE);
        assertNotSame(token(original), token(recreated));
    }

    @Test
    void pistonStyleIntermediateStateDoesNotTransferOccurrence() {
        MinecraftAuthoritativeOccurrenceTracker tracker = tracker();
        WatchSnapshot original = tracker.acquire(POSITION, id(BlockIdentity.ANCIENT_DEBRIS));

        tracker.observeTransition(POSITION, id(BlockIdentity.ANCIENT_DEBRIS), Optional.empty());
        tracker.observeTransition(POSITION, Optional.empty(), id(BlockIdentity.ANCIENT_DEBRIS));

        assertNotSame(token(original), token(tracker.query(POSITION).orElseThrow()));
    }

    @Test
    void emptyBaselineAndEmptyTransitionHaveNoOccurrenceToken() {
        MinecraftAuthoritativeOccurrenceTracker tracker = tracker();
        WatchSnapshot baseline = tracker.acquire(POSITION, Optional.empty());

        tracker.observeTransition(POSITION, Optional.empty(), Optional.empty());

        assertCurrentWithoutOccurrence(baseline);
        assertCurrentWithoutOccurrence(tracker.query(POSITION).orElseThrow());
    }

    @Test
    void mismatchedAcquisitionInvalidatesWithoutAddingInterest() {
        MinecraftAuthoritativeOccurrenceTracker tracker = tracker();
        tracker.acquire(POSITION, id(BlockIdentity.DIAMOND_ORE));

        WatchSnapshot result = tracker.acquire(POSITION, id(BlockIdentity.GOLD_ORE));

        assertInvalidated(result);
        tracker.release(POSITION);
        assertTrue(tracker.query(POSITION).isEmpty());
    }

    @Test
    void mismatchedObservedPreviousIdentityInvalidates() {
        MinecraftAuthoritativeOccurrenceTracker tracker = tracker();
        tracker.acquire(POSITION, id(BlockIdentity.DIAMOND_ORE));

        tracker.observeTransition(POSITION, id(BlockIdentity.GOLD_ORE), Optional.empty());

        assertInvalidated(tracker.query(POSITION).orElseThrow());
    }

    @Test
    void currentWithoutOccurrenceDiffersFromInvalidatedWithoutStaleToken() {
        MinecraftAuthoritativeOccurrenceTracker tracker = tracker();
        WatchSnapshot currentEmpty = tracker.acquire(POSITION, Optional.empty());

        tracker.invalidateChunk(ChunkPos.containing(POSITION));
        WatchSnapshot invalidated = tracker.query(POSITION).orElseThrow();

        assertCurrentWithoutOccurrence(currentEmpty);
        assertInvalidated(invalidated);
    }

    @Test
    void chunkInvalidationAffectsOnlyItsWatchedPositions() {
        MinecraftAuthoritativeOccurrenceTracker tracker = tracker();
        BlockPos sameChunk = new BlockPos(31, 70, -16);
        BlockPos otherChunk = new BlockPos(32, 70, -16);
        tracker.acquire(POSITION, id(BlockIdentity.DIAMOND_ORE));
        tracker.acquire(sameChunk, id(BlockIdentity.GOLD_ORE));
        WatchSnapshot unaffected = tracker.acquire(otherChunk, id(BlockIdentity.COAL_ORE));

        tracker.invalidateChunk(ChunkPos.containing(POSITION));

        assertInvalidated(tracker.query(POSITION).orElseThrow());
        assertInvalidated(tracker.query(sameChunk).orElseThrow());
        assertSame(token(unaffected), token(tracker.query(otherChunk).orElseThrow()));
    }

    @Test
    void invalidatedWatchCannotReacquireOrTransitionWhileInterestRemains() {
        MinecraftAuthoritativeOccurrenceTracker tracker = tracker();
        tracker.acquire(POSITION, id(BlockIdentity.DIAMOND_ORE));
        tracker.invalidateChunk(ChunkPos.containing(POSITION));

        assertInvalidated(tracker.acquire(POSITION, id(BlockIdentity.DIAMOND_ORE)));
        tracker.observeTransition(
                POSITION,
                id(BlockIdentity.DIAMOND_ORE),
                id(BlockIdentity.GOLD_ORE)
        );
        assertInvalidated(tracker.query(POSITION).orElseThrow());
        tracker.release(POSITION);
        assertTrue(tracker.query(POSITION).isEmpty());
    }

    @Test
    void finalReleaseAndReacquisitionCreateFreshBaseline() {
        MinecraftAuthoritativeOccurrenceTracker tracker = tracker();
        WatchSnapshot first = tracker.acquire(POSITION, id(BlockIdentity.DIAMOND_ORE));
        tracker.release(POSITION);

        WatchSnapshot second = tracker.acquire(POSITION, id(BlockIdentity.DIAMOND_ORE));

        assertNotSame(token(first), token(second));
    }

    @Test
    void mutablePositionIsCopiedAndSnapshotsRemainImmutableFacts() {
        MinecraftAuthoritativeOccurrenceTracker tracker = tracker();
        BlockPos.MutableBlockPos mutable = new BlockPos.MutableBlockPos(1, 2, 3);
        WatchSnapshot original = tracker.acquire(mutable, id(BlockIdentity.DIAMOND_ORE));
        mutable.set(20, 30, 40);

        tracker.observeTransition(
                new BlockPos(1, 2, 3),
                id(BlockIdentity.DIAMOND_ORE),
                Optional.empty()
        );

        assertCurrent(original, BlockIdentity.DIAMOND_ORE);
        assertTrue(tracker.query(new BlockPos(1, 2, 3)).isPresent());
        assertTrue(tracker.query(mutable).isEmpty());
    }

    @Test
    void unwatchedTransitionsAreIgnoredAndReleaseIsStrict() {
        MinecraftAuthoritativeOccurrenceTracker tracker = tracker();
        tracker.observeTransition(POSITION, id(BlockIdentity.DIAMOND_ORE), Optional.empty());

        assertTrue(tracker.query(POSITION).isEmpty());
        assertThrows(IllegalStateException.class, () -> tracker.release(POSITION));
        tracker.acquire(POSITION, Optional.empty());
        tracker.release(POSITION);
        assertThrows(IllegalStateException.class, () -> tracker.release(POSITION));
    }

    @Test
    void nullInputsAreRejected() {
        MinecraftAuthoritativeOccurrenceTracker tracker = tracker();

        assertThrows(NullPointerException.class, () -> tracker.acquire(null, Optional.empty()));
        assertThrows(NullPointerException.class, () -> tracker.acquire(POSITION, null));
        assertThrows(NullPointerException.class, () -> tracker.query(null));
        assertThrows(
                NullPointerException.class,
                () -> tracker.observeTransition(null, Optional.empty(), Optional.empty())
        );
        assertThrows(
                NullPointerException.class,
                () -> tracker.observeTransition(POSITION, null, Optional.empty())
        );
        assertThrows(
                NullPointerException.class,
                () -> tracker.observeTransition(POSITION, Optional.empty(), null)
        );
        assertThrows(NullPointerException.class, () -> tracker.release(null));
        assertThrows(NullPointerException.class, () -> tracker.invalidateChunk(null));
    }

    private static MinecraftAuthoritativeOccurrenceTracker tracker() {
        return new MinecraftAuthoritativeOccurrenceTracker();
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
}
