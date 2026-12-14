package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.revelation;

import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static com.amadeu.mundozantixray.infrastructure.minecraft.runtime.revelation.MinecraftPendingRevelationWork.Admission.*;
import static com.amadeu.mundozantixray.infrastructure.minecraft.runtime.revelation.MinecraftPendingRevelationWork.Completion.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class MinecraftPendingRevelationWorkTest {
    static { SharedConstants.tryDetectVersion(); Bootstrap.bootStrap(); }
    private final MinecraftServer server = mock(MinecraftServer.class);
    private final ServerLevel level = mock(ServerLevel.class);
    private final ServerChunkCache cache = mock(ServerChunkCache.class);
    private final LevelChunk owner;
    private final long a = BlockPos.asLong(-16, 0, 32);
    private final long b = BlockPos.asLong(-15, 0, 32);
    private final long c = BlockPos.asLong(-14, 0, 32);
    private final long key = ChunkPos.pack(-1, 2);

    MinecraftPendingRevelationWorkTest() {
        when(server.isSameThread()).thenReturn(true);
        when(level.getServer()).thenReturn(server);
        when(level.getChunkSource()).thenReturn(cache);
        when(level.getMinY()).thenReturn(-64);
        when(level.getHeight()).thenReturn(384);
        owner = chunk(-1, 2);
    }

    @AfterEach void releaseMocks() { framework().clearInlineMocks(); }

    private LevelChunk chunk(int x, int z) {
        var chunk = mock(LevelChunk.class);
        when(chunk.getLevel()).thenReturn(level);
        when(chunk.getPos()).thenReturn(new ChunkPos(x, z));
        when(chunk.getMinY()).thenReturn(-64);
        when(chunk.getHeight()).thenReturn(384);
        when(chunk.getFullStatus()).thenReturn(FullChunkStatus.FULL);
        when(cache.getChunkNow(x, z)).thenReturn(chunk);
        return chunk;
    }

    private MinecraftPendingRevelationWork work(int capacity) {
        return new MinecraftPendingRevelationWork(level, capacity, 16, 3);
    }

    @Test void duplicateAdmissionAtCapacityDoesNotEvictOrAllocateAnotherGroup() {
        var work = work(2);
        assertArrayEquals(new MinecraftPendingRevelationWork.Admission[]{ADDED, DUPLICATE, ADDED, CAPACITY_EXHAUSTED, DUPLICATE},
                work.admit(owner, new long[]{a, a, b, c, b}));
        assertEquals(2, work.retainedSize());
        assertEquals(2, work.pendingSize());
        assertEquals(1, work.chunkCount());
        var claim = work.claim(owner, 0, 3).orElseThrow();
        assertEquals(a, claim.position(0));
        assertEquals(b, claim.position(1));
        assertEquals(2, claim.size());
    }

    @Test void zeroCapacityAndEmptyAdmissionCreateNoOwnership() {
        var work = work(0);
        assertArrayEquals(new MinecraftPendingRevelationWork.Admission[]{CAPACITY_EXHAUSTED}, work.admit(owner, new long[]{a}));
        assertEquals(0, work.chunkCount());
        clearInvocations(cache);
        assertEquals(0, work.admit(owner, new long[0]).length);
        verifyNoInteractions(cache);
        assertEquals(0, work.retainedSize());
    }

    @Test void batchSharesExactlyOneNonLoadingResolutionAndReadsNoTerrain() {
        var work = work(8);
        clearInvocations(cache, owner);
        work.admit(owner, new long[]{a, b, c, BlockPos.asLong(-16, 16, 32)});
        verify(cache, times(1)).getChunkNow(-1, 2);
        verifyNoMoreInteractions(cache);
        verify(owner, never()).getBlockState(any(BlockPos.class));
        verify(owner, never()).getSections();
        verify(level, never()).getBlockState(any(BlockPos.class));
        // Presence selection consults stored groups only, never chunk storage or terrain.
        clearInvocations(cache, owner);
        assertTrue(work.hasPending(key, 0));
        assertTrue(work.hasPending(key, 1));
        assertFalse(work.hasPending(key, 2));
        assertFalse(work.hasPending(ChunkPos.pack(99, 99), 0));
        verifyNoInteractions(cache, owner);
    }

    @Test void admissionLimitRejectsBeforeResolutionAndNoPartialAdmissionOnMalformedBatch() {
        var work = new MinecraftPendingRevelationWork(level, 8, 2, 2);
        clearInvocations(cache);
        assertThrows(IllegalArgumentException.class, () -> work.admit(owner, new long[]{a, b, c}));
        assertThrows(IllegalArgumentException.class, () -> work.admit(owner, new long[]{a, BlockPos.asLong(0, 0, 32)}));
        assertThrows(IllegalArgumentException.class, () -> work.admit(owner, new long[]{a, BlockPos.asLong(-16, -65, 32)}));
        assertThrows(IllegalArgumentException.class, () -> work.admit(owner, new long[]{a, BlockPos.asLong(-16, 320, 32)}));
        assertThrows(NullPointerException.class, () -> work.admit(owner, null));
        assertEquals(0, work.retainedSize());
        assertEquals(0, work.chunkCount());
        verifyNoInteractions(cache);
    }

    @Test void packedNegativeCoordinatesAndVerticalExtremesStayInTheirExactGroups() {
        var work = work(4);
        long bottom = BlockPos.asLong(-16, -64, 32), top = BlockPos.asLong(-1, 319, 47);
        var other = chunk(0, 2);
        long adjacent = BlockPos.asLong(0, 0, 32);
        work.admit(owner, new long[]{bottom, top});
        work.admit(other, new long[]{adjacent});
        assertEquals(2, work.chunkCount());
        var low = work.claim(owner, -4, 1).orElseThrow();
        assertEquals(bottom, low.position(0));
        assertEquals(COMPLETED, work.complete(low, true));
        var high = work.claim(owner, 19, 1).orElseThrow();
        assertEquals(top, high.position(0));
        work.complete(high, true);
        assertFalse(work.hasPending(key, 19));
        assertEquals(1, work.chunkCount());
        assertEquals(adjacent, work.claim(other, 0, 1).orElseThrow().position(0));
    }

    @Test void inputArrayIsNotRetainedAndClaimsDoNotExposeMutableStorage() {
        var work = work(3);
        long[] input = {a, b};
        work.admit(owner, input);
        input[0] = c;
        var claim = work.claim(owner, 0, 3).orElseThrow();
        assertEquals(a, claim.position(0));
        assertEquals(b, claim.position(1));
        assertThrows(IndexOutOfBoundsException.class, () -> claim.position(2));
    }

    @Test void claimsRespectCallerAndConfiguredBoundsAndContinueInInsertionOrder() {
        var work = work(8);
        long[] positions = new long[8];
        for (int i = 0; i < positions.length; i++) positions[i] = BlockPos.asLong(-16 + i, 0, 32);
        work.admit(owner, positions);
        assertTrue(work.claim(owner, 0, 0).isEmpty());
        var first = work.claim(owner, 0, 1).orElseThrow();
        assertEquals(1, first.size());
        assertEquals(8, work.retainedSize());
        assertEquals(7, work.pendingSize());
        var independent = work.claim(owner, 0, 2).orElseThrow();
        assertEquals(positions[1], independent.position(0));
        assertEquals(positions[2], independent.position(1));
        work.complete(independent, true);
        work.complete(first, true);
        int visited = 3;
        while (work.hasPending(key, 0)) {
            var claim = work.claim(owner, 0, Integer.MAX_VALUE).orElseThrow();
            assertTrue(claim.size() <= 3);
            for (int i = 0; i < claim.size(); i++) assertEquals(positions[visited++], claim.position(i));
            work.complete(claim, true);
        }
        assertEquals(8, visited);
        assertEquals(0, work.retainedSize());
        assertEquals(0, work.chunkCount());
    }

    @Test void newerSamePositionAndOtherArrivalsSurviveSuccessfulCompletion() {
        var work = work(4);
        work.admit(owner, new long[]{a});
        var old = work.claim(owner, 0, 1).orElseThrow();
        assertArrayEquals(new MinecraftPendingRevelationWork.Admission[]{ADDED, ADDED, DUPLICATE}, work.admit(owner, new long[]{a, b, a}));
        assertEquals(3, work.retainedSize());
        assertEquals(COMPLETED, work.complete(old, true));
        assertEquals(2, work.pendingSize());
        var newer = work.claim(owner, 0, 3).orElseThrow();
        assertEquals(a, newer.position(0));
        assertEquals(b, newer.position(1));
        assertEquals(STALE, work.complete(old, true));
        assertEquals(2, work.retainedSize());
    }

    @Test void outstandingClaimReservesCapacityAndDoesNotPretendNewArrivalIsDuplicate() {
        var work = work(1);
        work.admit(owner, new long[]{a});
        var claim = work.claim(owner, 0, 1).orElseThrow();
        assertArrayEquals(new MinecraftPendingRevelationWork.Admission[]{CAPACITY_EXHAUSTED, CAPACITY_EXHAUSTED},
                work.admit(owner, new long[]{a, b}));
        assertEquals(RESTORED, work.complete(claim, false));
        assertEquals(1, work.retainedSize());
        assertEquals(a, work.claim(owner, 0, 1).orElseThrow().position(0));
    }

    @Test void failedCompletionMergesNewerDuplicatesAndPreservesOtherPendingSections() {
        var work = work(5);
        long upper = BlockPos.asLong(-16, 16, 32);
        work.admit(owner, new long[]{a, b});
        var old = work.claim(owner, 0, 2).orElseThrow();
        work.admit(owner, new long[]{a, c, upper});
        assertEquals(5, work.retainedSize());
        assertEquals(RESTORED, work.complete(old, false));
        assertEquals(4, work.retainedSize());
        assertEquals(4, work.pendingSize());
        assertTrue(work.hasPending(key, 1));
        var restored = work.claim(owner, 0, 3).orElseThrow();
        assertEquals(a, restored.position(0));
        assertEquals(c, restored.position(1));
        assertEquals(b, restored.position(2));
    }

    @Test void fullCapacityFailureRestoresAllReservedEntriesWithoutNewAdmission() {
        var work = work(3);
        work.admit(owner, new long[]{a, b, c});
        for (int i = 0; i < 4; i++) {
            var claim = work.claim(owner, 0, 3).orElseThrow();
            assertEquals(0, work.pendingSize());
            assertEquals(RESTORED, work.complete(claim, false));
            assertEquals(3, work.pendingSize());
            assertEquals(3, work.retainedSize());
        }
    }

    @Test void duplicateAndForeignClaimsCannotSettleAnotherContainersWork() {
        var first = work(2);
        var second = work(2);
        first.admit(owner, new long[]{a});
        second.admit(owner, new long[]{a});
        var claim = first.claim(owner, 0, 1).orElseThrow();
        assertEquals(STALE, second.complete(claim, true));
        assertEquals(1, second.pendingSize());
        assertEquals(COMPLETED, first.complete(claim, true));
        assertEquals(STALE, first.complete(claim, false));
        assertThrows(IllegalStateException.class, claim::size);
        assertThrows(IllegalStateException.class, () -> claim.position(0));
    }

    @Test void unavailableAdmissionDoesNotAcquireOwnershipAndUnavailableClaimDoesNotConsumeWork() {
        var work = work(3);
        when(cache.getChunkNow(-1, 2)).thenReturn(null);
        assertArrayEquals(new MinecraftPendingRevelationWork.Admission[]{UNAVAILABLE}, work.admit(owner, new long[]{a}));
        assertEquals(0, work.chunkCount());
        when(cache.getChunkNow(-1, 2)).thenReturn(owner);
        work.admit(owner, new long[]{a});
        when(owner.getFullStatus()).thenReturn(FullChunkStatus.INACCESSIBLE);
        assertArrayEquals(new MinecraftPendingRevelationWork.Admission[]{UNAVAILABLE}, work.admit(owner, new long[]{b}));
        assertTrue(work.claim(owner, 0, 1).isEmpty());
        assertEquals(1, work.pendingSize());
        when(owner.getFullStatus()).thenReturn(FullChunkStatus.FULL);
        assertEquals(a, work.claim(owner, 0, 1).orElseThrow().position(0));
    }

    @Test void temporaryFullLossOrMissingChunkRestoresEvenRequestedSuccessUntilExplicitUnload() {
        var work = work(2);
        work.admit(owner, new long[]{a});
        var first = work.claim(owner, 0, 1).orElseThrow();
        when(owner.getFullStatus()).thenReturn(FullChunkStatus.INACCESSIBLE);
        assertEquals(RESTORED, work.complete(first, true));
        when(owner.getFullStatus()).thenReturn(FullChunkStatus.FULL);
        var second = work.claim(owner, 0, 1).orElseThrow();
        when(cache.getChunkNow(-1, 2)).thenReturn(null);
        assertEquals(RESTORED, work.complete(second, true));
        assertEquals(1, work.pendingSize());
        assertTrue(work.removeChunk(owner));
        assertEquals(0, work.retainedSize());
    }

    @Test void lookupFailureLeavesClaimAndNewerPendingWorkOwnedUntilExplicitCompletion() {
        var work = work(3);
        work.admit(owner, new long[]{a});
        var claim = work.claim(owner, 0, 1).orElseThrow();
        work.admit(owner, new long[]{b});
        var failure = new IllegalStateException("lookup failed");
        when(cache.getChunkNow(-1, 2)).thenThrow(failure);
        assertSame(failure, assertThrows(IllegalStateException.class, () -> work.complete(claim, true)));
        assertEquals(2, work.retainedSize());
        assertEquals(1, work.pendingSize());
        assertEquals(a, claim.position(0));
        doReturn(owner).when(cache).getChunkNow(-1, 2);
        assertEquals(RESTORED, work.complete(claim, false));
        assertEquals(2, work.pendingSize());
    }

    @Test void replacementAdmissionCancelsOnlyOldOwnerIncludingOutstandingClaim() {
        var work = work(2);
        work.admit(owner, new long[]{a, b});
        var oldClaim = work.claim(owner, 0, 1).orElseThrow();
        var replacement = chunk(-1, 2);
        assertArrayEquals(new MinecraftPendingRevelationWork.Admission[]{ADDED}, work.admit(replacement, new long[]{c}));
        assertEquals(1, work.retainedSize());
        assertEquals(1, work.chunkCount());
        assertThrows(IllegalStateException.class, oldClaim::size);
        assertEquals(STALE, work.complete(oldClaim, false));
        assertFalse(work.removeChunk(owner));
        assertEquals(c, work.claim(replacement, 0, 1).orElseThrow().position(0));
    }

    @Test void staleAdmissionAndClaimCannotTouchReplacementWork() {
        var work = work(3);
        var replacement = chunk(-1, 2);
        work.admit(replacement, new long[]{b});
        assertArrayEquals(new MinecraftPendingRevelationWork.Admission[]{STALE_OWNER}, work.admit(owner, new long[]{a}));
        assertTrue(work.claim(owner, 0, 2).isEmpty());
        assertEquals(b, work.claim(replacement, 0, 2).orElseThrow().position(0));
    }

    @Test void replacementDetectedAtCompletionCannotRestoreOldPositions() {
        var work = work(3);
        work.admit(owner, new long[]{a, b});
        var claim = work.claim(owner, 0, 1).orElseThrow();
        var replacement = chunk(-1, 2);
        assertEquals(STALE, work.complete(claim, false));
        assertEquals(0, work.retainedSize());
        assertEquals(0, work.chunkCount());
        assertTrue(work.claim(replacement, 0, 1).isEmpty());
    }

    @Test void replacementDetectedAtClaimCannotInheritOldPendingWork() {
        var work = work(3);
        work.admit(owner, new long[]{a});
        var replacement = chunk(-1, 2);
        assertTrue(work.claim(replacement, 0, 1).isEmpty());
        assertEquals(0, work.retainedSize());
    }

    @Test void sameCoordinatesInDifferentLevelsAreNotTheSameOwner() {
        var work = work(2);
        work.admit(owner, new long[]{a});
        var foreign = chunk(-1, 2);
        when(foreign.getLevel()).thenReturn(mock(ServerLevel.class));
        assertThrows(IllegalArgumentException.class, () -> work.admit(foreign, new long[]{b}));
        assertThrows(IllegalArgumentException.class, () -> work.claim(foreign, 0, 1));
        assertThrows(IllegalArgumentException.class, () -> work.removeChunk(foreign));
        assertEquals(1, work.retainedSize());
    }

    @Test void unloadReleasesClaimAndOnlyThatChunksPendingWorkWithoutResolution() {
        var work = work(4);
        var other = chunk(0, 2);
        work.admit(owner, new long[]{a, b});
        work.admit(other, new long[]{BlockPos.asLong(0, 0, 32)});
        var claim = work.claim(owner, 0, 1).orElseThrow();
        clearInvocations(cache);
        assertTrue(work.removeChunk(owner));
        assertFalse(work.removeChunk(owner));
        assertEquals(STALE, work.complete(claim, false));
        assertEquals(1, work.retainedSize());
        assertEquals(1, work.chunkCount());
        verifyNoInteractions(cache);
    }

    @Test void levelRemovalOrShutdownClosesAllWorkAndRejectsFutureAdmission() {
        var work = work(4);
        var other = chunk(0, 2);
        work.admit(owner, new long[]{a, b});
        work.admit(other, new long[]{BlockPos.asLong(0, 0, 32)});
        var claim = work.claim(owner, 0, 1).orElseThrow();
        clearInvocations(cache);
        work.close();
        work.close();
        assertEquals(0, work.retainedSize());
        assertEquals(0, work.pendingSize());
        assertEquals(0, work.chunkCount());
        assertEquals(STALE, work.complete(claim, false));
        assertThrows(IllegalStateException.class, claim::size);
        assertThrows(IllegalStateException.class, () -> work.admit(owner, new long[]{a}));
        assertThrows(IllegalStateException.class, () -> work.claim(owner, 0, 1));
        assertThrows(IllegalStateException.class, () -> work.hasPending(key, 0));
        assertFalse(work.removeChunk(owner));
        verifyNoInteractions(cache);
        assertDoesNotThrow(() -> work(0).close());
    }

    @Test void invalidLimitsStructureAndClaimInputsRejectExplicitly() {
        assertThrows(IllegalArgumentException.class, () -> new MinecraftPendingRevelationWork(level, -1, 1, 1));
        assertThrows(IllegalArgumentException.class, () -> new MinecraftPendingRevelationWork(level, 1, 0, 1));
        assertThrows(IllegalArgumentException.class, () -> new MinecraftPendingRevelationWork(level, 1, 1, 0));
        var work = work(3);
        assertThrows(IllegalArgumentException.class, () -> work.claim(owner, 0, -1));
        assertThrows(IllegalArgumentException.class, () -> work.claim(owner, -5, 1));
        assertThrows(IllegalArgumentException.class, () -> work.claim(owner, 20, 1));
        when(owner.getHeight()).thenReturn(16);
        assertThrows(IllegalArgumentException.class, () -> work.admit(owner, new long[]{a}));
        when(level.getHeight()).thenReturn(383);
        assertThrows(IllegalArgumentException.class, () -> work(3));
    }

    @Test void wrongThreadCannotMutatePendingOrClaimOwnership() {
        var work = work(3);
        work.admit(owner, new long[]{a});
        var claim = work.claim(owner, 0, 1).orElseThrow();
        when(server.isSameThread()).thenReturn(false);
        clearInvocations(cache);
        assertThrows(IllegalStateException.class, () -> work(3));
        assertThrows(IllegalStateException.class, () -> work.admit(owner, new long[]{b}));
        assertThrows(IllegalStateException.class, () -> work.claim(owner, 0, 1));
        assertThrows(IllegalStateException.class, () -> work.complete(claim, true));
        assertThrows(IllegalStateException.class, () -> work.removeChunk(owner));
        assertThrows(IllegalStateException.class, work::close);
        verifyNoInteractions(cache);
        when(server.isSameThread()).thenReturn(true);
        assertEquals(1, work.retainedSize());
        assertEquals(RESTORED, work.complete(claim, false));
    }
    @Test void sharedServerLevelAndChunkReservationsIncludeIndependentClaimsAndReleaseExactly() {
        var shared = new MinecraftPendingRevelationWork.Capacity(5);
        var first = new MinecraftPendingRevelationWork(level, 3, 6, 3, 2, shared, ignored -> { });
        var other = chunk(0, 2);
        long d=BlockPos.asLong(0,0,32), e=BlockPos.asLong(1,0,32);
        assertArrayEquals(new MinecraftPendingRevelationWork.Admission[]{ADDED,ADDED,CAPACITY_EXHAUSTED},
                first.admit(owner,new long[]{a,b,c})); // per-chunk
        var old=first.claim(owner,0,1).orElseThrow();
        assertEquals(CAPACITY_EXHAUSTED,first.admit(owner,new long[]{a})[0]); // claimed reservation
        assertArrayEquals(new MinecraftPendingRevelationWork.Admission[]{ADDED,CAPACITY_EXHAUSTED},
                first.admit(other,new long[]{d,e})); // per-level
        var second = new MinecraftPendingRevelationWork(level,3,6,3,2,shared,ignored -> { });
        assertArrayEquals(new MinecraftPendingRevelationWork.Admission[]{ADDED,ADDED},second.admit(owner,new long[]{a,b}));
        assertEquals(CAPACITY_EXHAUSTED,second.admit(other,new long[]{d})[0]); // server-wide
        assertEquals(5,shared.used); assertEquals(4,shared.rejected);
        assertEquals(COMPLETED,first.complete(old,true)); assertEquals(4,shared.used);
        assertEquals(ADDED,second.admit(other,new long[]{d})[0]);
        first.close(); second.close(); assertEquals(0,shared.used);
    }

    @Test void selectiveSettlementPreservesNewerWorkAndOtherClaims() {
        var work=work(8); work.admit(owner,new long[]{a,b});
        var first=work.claim(owner,0,2).orElseThrow();
        work.admit(owner,new long[]{a,c});
        var newer=work.claim(owner,0,2).orElseThrow();
        work.settle(first,new boolean[]{true,false});
        assertEquals(3,work.retainedSize()); assertEquals(0,work.pendingSize());
        assertFalse(first.unsettled(0)); assertTrue(first.unsettled(1));
        assertEquals(RESTORED,work.complete(first,false));
        assertEquals(1,work.pendingSize()); assertEquals(COMPLETED,work.complete(newer,true));
        assertEquals(1,work.retainedSize()); assertEquals(STALE,work.complete(first,true));
    }

}
