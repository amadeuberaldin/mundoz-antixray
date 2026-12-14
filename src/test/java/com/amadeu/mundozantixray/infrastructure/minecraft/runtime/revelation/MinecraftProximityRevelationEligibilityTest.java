package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.revelation;

import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.*;
import net.minecraft.server.network.PlayerChunkSender;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.Set;

import static com.amadeu.mundozantixray.infrastructure.minecraft.runtime.revelation.MinecraftPendingRevelationWork.Admission.*;
import static com.amadeu.mundozantixray.infrastructure.minecraft.runtime.revelation.MinecraftPendingRevelationWork.Completion.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class MinecraftProximityRevelationEligibilityTest {
    static { SharedConstants.tryDetectVersion(); Bootstrap.bootStrap(); }
    private final MinecraftServer server = mock(MinecraftServer.class);
    private final ServerLevel level = mock(ServerLevel.class);
    private final ServerChunkCache cache = mock(ServerChunkCache.class);
    private final ChunkMap tracking = mock(ChunkMap.class);
    private final MinecraftProximityRevelationEligibility eligibility = spy(new MinecraftProximityRevelationEligibility());
    private final MinecraftPendingRevelationWork work;
    private final LevelChunk owner;
    private List<ServerPlayer> trackers = List.of();
    private final long a = BlockPos.asLong(0, 0, 0);
    private final long b = BlockPos.asLong(1, 0, 0);

    MinecraftProximityRevelationEligibilityTest() throws ReflectiveOperationException {
        when(server.isSameThread()).thenReturn(true);
        when(level.getServer()).thenReturn(server);
        when(level.getChunkSource()).thenReturn(cache);
        when(level.getMinY()).thenReturn(-64);
        when(level.getHeight()).thenReturn(384);
        setField(ServerChunkCache.class, cache, "chunkMap", tracking);
        when(tracking.getPlayers(any(ChunkPos.class), eq(false))).thenAnswer(invocation -> trackers);
        owner = chunk(0, 0);
        work = new MinecraftPendingRevelationWork(level, 32, 16, 3);
    }

    @AfterEach void releaseMocks() { framework().clearInlineMocks(); }

    private static void setField(Class<?> type, Object target, String name, Object value) throws ReflectiveOperationException {
        var field = type.getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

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

    private ServerPlayer player(double x, double y, double z) {
        var player = mock(ServerPlayer.class);
        when(player.level()).thenReturn(level);
        var connection = mock(ServerGamePacketListenerImpl.class);
        connection.player = player;
        player.connection = connection;
        when(connection.isAcceptingMessages()).thenReturn(true);
        move(player, x, y, z);
        return player;
    }

    private static void move(ServerPlayer player, double x, double y, double z) {
        when(player.getX()).thenReturn(x);
        when(player.getY()).thenReturn(y);
        when(player.getZ()).thenReturn(z);
    }

    @Test void emptyPendingWorkDoesNotReadChunksPlayersOrTerrain() {
        clearInvocations(cache, tracking, owner);
        assertTrue(eligibility.select(work, 10, 10).isEmpty());
        verifyNoInteractions(cache, tracking, owner);
        verify(level, never()).players();
        verify(level, never()).getBlockState(any());
        assertEquals(0, work.retainedSize());
    }

    @ParameterizedTest
    @CsvSource({
            "0,0,0,0.5,0.5,0.5,true",
            "0,0,0,20.5,0.5,0.5,true",
            "0,0,0,20.50001,0.5,0.5,false",
            "0,0,0,0.5,20.5,0.5,true",
            "0,0,0,0.5,20.50001,0.5,false",
            "0,0,0,0.5,-19.5,0.5,true",
            "0,0,0,0.5,-19.50001,0.5,false",
            "0,0,0,12.5,16.5,0.5,true",
            "0,0,0,12.5,16.50001,0.5,false",
            "0,0,0,0.5,0.5,20.5,true",
            "-16,-16,-16,4.5,-15.5,-15.5,true",
            "-16,-16,-16,4.50001,-15.5,-15.5,false",
            "15,15,15,35.5,15.5,15.5,true",
            "15,15,15,35.50001,15.5,15.5,false"
    })
    void exactThreeDimensionalCenterDistanceIsInclusive(int x, int y, int z,
            double px, double py, double pz, boolean expected) {
        var targetChunk = chunk(x >> 4, z >> 4);
        long target = BlockPos.asLong(x, y, z);
        trackers = List.of(player(px, py, pz));
        work.admit(targetChunk, new long[]{target});
        var selected = eligibility.select(work, 1, 2);
        assertEquals(expected, selected.isPresent());
        assertEquals(1, work.retainedSize());
        if (expected) {
            assertEquals(target, selected.orElseThrow().position(0));
            assertEquals(0, work.pendingSize());
        } else {
            assertEquals(1, work.pendingSize());
        }
    }

    @Test void multipleNearbyPlayersProduceOneCandidateAndOneTrackerLookup() {
        var first = player(0.5, 0.5, 0.5);
        var second = player(0.5, 0.5, 0.5);
        trackers = List.of(first, second);
        work.admit(owner, new long[]{a, a, b});
        clearInvocations(tracking, cache, first, second);
        var claim = eligibility.select(work, 100, 100).orElseThrow();
        assertEquals(2, claim.size());
        assertEquals(a, claim.position(0));
        assertEquals(b, claim.position(1));
        verify(tracking, times(1)).getPlayers(owner.getPos(), false);
        verify(cache, times(1)).getChunkNow(0, 0);
        verify(eligibility, times(1)).nearCandidate(level, trackers, a);
        verify(eligibility, times(1)).nearCandidate(level, trackers, b);
        verifyNoInteractions(second); // First matching player is sufficient, no activating-player ownership.
    }

    @Test void noTrackersOrDistantSectionPreservesPendingAndAvoidsIndividualExaminations() {
        work.admit(owner, new long[]{a});
        assertTrue(eligibility.select(work, 100, 100).isEmpty());
        trackers = List.of(player(1000, 1000, 1000));
        assertTrue(eligibility.select(work, 100, 100).isEmpty());
        verify(eligibility, never()).nearCandidate(any(), anyList(), anyLong());
        verify(tracking, times(2)).getPlayers(owner.getPos(), false);
        assertEquals(1, work.pendingSize());
        assertEquals(1, work.chunkCount());
    }

    @ParameterizedTest @ValueSource(strings = {"foreignLevel", "removed", "disconnected", "closedConnection", "foreignListener", "noConnection"})
    void ineligiblePlayersCannotActivateWork(String kind) {
        var player = player(0.5, 0.5, 0.5);
        switch (kind) {
            case "foreignLevel" -> when(player.level()).thenReturn(mock(ServerLevel.class));
            case "removed" -> when(player.isRemoved()).thenReturn(true);
            case "disconnected" -> when(player.hasDisconnected()).thenReturn(true);
            case "closedConnection" -> when(player.connection.isAcceptingMessages()).thenReturn(false);
            case "foreignListener" -> player.connection.player = mock(ServerPlayer.class);
            case "noConnection" -> player.connection = null;
            default -> throw new AssertionError(kind);
        }
        trackers = List.of(player);
        work.admit(owner, new long[]{a});
        assertTrue(eligibility.select(work, 1, 2).isEmpty());
        assertEquals(1, work.pendingSize());
    }

    @Test void nativeTrackingExcludesUntrackedAndPendingInitialTransmissions() throws ReflectiveOperationException {
        var player = player(0.5, 0.5, 0.5);
        var playerMap = mock(PlayerMap.class);
        when(playerMap.getAllPlayers()).thenReturn(Set.of(player));
        setField(ChunkMap.class, tracking, "playerMap", playerMap);
        var view = mock(ChunkTrackingView.class);
        when(player.getChunkTrackingView()).thenReturn(view);
        var sender = mock(PlayerChunkSender.class);
        setField(ServerGamePacketListenerImpl.class, player.connection, "chunkSender", sender);
        when(tracking.getPlayers(any(ChunkPos.class), eq(false))).thenCallRealMethod();
        when(tracking.isChunkTracked(eq(player), anyInt(), anyInt())).thenCallRealMethod();
        work.admit(owner, new long[]{a});
        assertTrue(eligibility.select(work, 1, 2).isEmpty()); // Outside native tracking view.
        when(view.contains(0, 0)).thenReturn(true);
        when(sender.isPending(ChunkPos.pack(0, 0))).thenReturn(true);
        assertTrue(eligibility.select(work, 1, 2).isEmpty()); // Tracked but not yet sent.
        when(sender.isPending(ChunkPos.pack(0, 0))).thenReturn(false);
        assertEquals(a, eligibility.select(work, 1, 2).orElseThrow().position(0));
    }

    @Test void movementActivatesOnlyPreviouslyPendingPositions() {
        var player = player(100, 0.5, 0.5);
        trackers = List.of(player);
        work.admit(owner, new long[]{a});
        assertTrue(eligibility.select(work, 1, 2).isEmpty());
        move(player, 0.5, 0.5, 0.5);
        var claim = eligibility.select(work, 1, 2).orElseThrow();
        assertEquals(a, claim.position(0));
        work.complete(claim, true);
        move(player, 1.5, 0.5, 0.5);
        clearInvocations(cache, tracking);
        assertTrue(eligibility.select(work, 1, 2).isEmpty());
        verifyNoInteractions(cache, tracking);
        verify(level, never()).getBlockState(any());
        verify(owner, never()).getBlockState(any());
        verify(owner, never()).getSections();
    }

    @Test void rejectedCandidatesConsumeBudgetAndRotatePastDistantHead() {
        long distant = BlockPos.asLong(15, 0, 0);
        trackers = List.of(player(-5.5, 0.5, 0.5));
        work.admit(owner, new long[]{distant, a});
        assertTrue(eligibility.select(work, 1, 2).isEmpty());
        verify(eligibility, times(1)).nearCandidate(level, trackers, distant);
        verify(eligibility, never()).nearCandidate(level, trackers, a);
        var claim = eligibility.select(work, 1, 2).orElseThrow();
        assertEquals(a, claim.position(0));
        work.complete(claim, true);
        assertEquals(1, work.pendingSize());
        assertEquals(distant, work.claim(owner, 0, 1).orElseThrow().position(0));
    }

    @Test void groupBudgetIncludesCoarseRejectionsAndRotationReachesNextChunk() {
        var far = chunk(100, 100);
        long distant = BlockPos.asLong(1600, 0, 1600);
        work.admit(far, new long[]{distant});
        work.admit(owner, new long[]{a});
        trackers = List.of(player(0.5, 0.5, 0.5));
        clearInvocations(cache, tracking);
        assertTrue(eligibility.select(work, 1, 10).isEmpty());
        verify(tracking).getPlayers(far.getPos(), false);
        verify(tracking, never()).getPlayers(owner.getPos(), false);
        verify(cache, times(1)).getChunkNow(100, 100);
        assertEquals(a, eligibility.select(work, 1, 10).orElseThrow().position(0));
        assertTrue(work.hasPending(far.getPos().pack(), 0));
    }

    @Test void partialSelectionChargesOnlySelectedEntriesAndRetainsDistantWork() {
        long distant = BlockPos.asLong(15, 0, 0);
        var player = player(-5.5, 0.5, 0.5);
        trackers = List.of(player);
        work.admit(owner, new long[]{distant, a});
        var claim = eligibility.select(work, 1, 3).orElseThrow();
        assertEquals(1, claim.size());
        assertEquals(a, claim.position(0));
        assertEquals(2, work.retainedSize());
        assertEquals(1, work.pendingSize());
        when(player.hasDisconnected()).thenReturn(true);
        // Claim ownership is the work/chunk, not the activating player or proof of delivery.
        assertEquals(COMPLETED, work.complete(claim, true));
        assertEquals(1, work.retainedSize());
        assertEquals(distant, work.claim(owner, 0, 1).orElseThrow().position(0));
    }

    @Test void oneSectionPerChunkTurnRotatesAndNeverRepeatsTrackerLookupWithinTurn() {
        long high = BlockPos.asLong(0, 64, 0);
        work.admit(owner, new long[]{high, a});
        trackers = List.of(player(0.5, 0.5, 0.5));
        assertTrue(eligibility.select(work, 100, 100).isEmpty());
        verify(tracking, times(1)).getPlayers(owner.getPos(), false);
        assertEquals(a, eligibility.select(work, 100, 100).orElseThrow().position(0));
        verify(tracking, times(2)).getPlayers(owner.getPos(), false);
        assertTrue(work.hasPending(owner.getPos().pack(), 4));
    }

    @Test void candidateBudgetIsSharedAcrossChunksAndStopsBeforeNextLookup() {
        var next = chunk(-1, 0);
        long distant = BlockPos.asLong(15, 0, 0), near = BlockPos.asLong(-1, 0, 0);
        work.admit(owner, new long[]{distant});
        work.admit(next, new long[]{near});
        trackers = List.of(player(-5.5, 0.5, 0.5));
        assertTrue(eligibility.select(work, 2, 2).isEmpty());
        verify(tracking, never()).getPlayers(next.getPos(), false);
        var claim = eligibility.select(work, 2, 2).orElseThrow();
        assertEquals(near, claim.position(0));
        assertEquals(2, work.retainedSize());
    }

    @Test void sufficientBudgetsVisitDistinctChunksAtMostOnce() {
        var far = chunk(100, 100);
        work.admit(far, new long[]{BlockPos.asLong(1600, 0, 1600)});
        work.admit(owner, new long[]{a, b});
        trackers = List.of(player(0.5, 0.5, 0.5));
        var claim = eligibility.select(work, 100, 100).orElseThrow();
        assertEquals(2, claim.size());
        verify(tracking, times(1)).getPlayers(far.getPos(), false);
        verify(tracking, times(1)).getPlayers(owner.getPos(), false);
    }

    @Test void newArrivalsDoNotStarveExistingCandidatesBehindDistantWork() {
        trackers = List.of(player(-5.5, 0.5, 0.5));
        work.admit(owner, new long[]{BlockPos.asLong(15, 0, 0), BlockPos.asLong(15, 1, 0), a});
        for (int i = 0; i < 2; i++) {
            assertTrue(eligibility.select(work, 1, 2).isEmpty());
            work.admit(owner, new long[]{BlockPos.asLong(15, 2 + i, 0)});
        }
        assertEquals(a, eligibility.select(work, 1, 2).orElseThrow().position(0));
    }

    @Test void newChunkAndSectionArrivalsDoNotPrecedeExistingRotation() {
        var far = chunk(100, 100);
        work.admit(far, new long[]{BlockPos.asLong(1600, 0, 1600)});
        work.admit(owner, new long[]{BlockPos.asLong(0, 64, 0), a});
        trackers = List.of(player(0.5, 0.5, 0.5));
        assertTrue(eligibility.select(work, 1, 2).isEmpty()); // Far chunk.
        var newest = chunk(101, 100);
        work.admit(newest, new long[]{BlockPos.asLong(1616, 0, 1600)});
        assertTrue(eligibility.select(work, 1, 2).isEmpty()); // Old owner's high section.
        work.admit(owner, new long[]{BlockPos.asLong(0, 80, 0)});
        assertTrue(eligibility.select(work, 1, 2).isEmpty()); // Far chunk.
        assertTrue(eligibility.select(work, 1, 2).isEmpty()); // New chunk.
        assertEquals(a, eligibility.select(work, 1, 2).orElseThrow().position(0));
    }

    @Test void configuredClaimLimitPreservesIndependentOutstandingSelection() {
        work.admit(owner, new long[]{a, b, BlockPos.asLong(2, 0, 0), BlockPos.asLong(3, 0, 0)});
        trackers = List.of(player(0.5, 0.5, 0.5));
        var claim = eligibility.select(work, 1, 100).orElseThrow();
        assertEquals(3, claim.size());
        assertEquals(1, work.pendingSize());
        assertEquals(4, work.retainedSize());
        clearInvocations(tracking, cache);
        var independent = eligibility.select(work, 100, 100).orElseThrow();
        assertEquals(BlockPos.asLong(3, 0, 0), independent.position(0));
        assertEquals(4, work.retainedSize());
        work.complete(claim, true);
        assertEquals(1, work.retainedSize());
        assertEquals(COMPLETED, work.complete(independent, true));
    }

    @Test void successPreservesNewerArrivalsAndFailureRestoresWithoutCapacityExpansion() {
        trackers = List.of(player(0.5, 0.5, 0.5));
        var bounded = new MinecraftPendingRevelationWork(level, 2, 2, 2);
        bounded.admit(owner, new long[]{a});
        var old = eligibility.select(bounded, 1, 2).orElseThrow();
        assertArrayEquals(new MinecraftPendingRevelationWork.Admission[]{ADDED, CAPACITY_EXHAUSTED},
                bounded.admit(owner, new long[]{a, b}));
        assertEquals(COMPLETED, bounded.complete(old, true));
        assertEquals(1, bounded.pendingSize());
        var newer = eligibility.select(bounded, 1, 2).orElseThrow();
        bounded.admit(owner, new long[]{a});
        assertEquals(RESTORED, bounded.complete(newer, false));
        assertEquals(1, bounded.retainedSize());
        assertEquals(STALE, bounded.complete(old, true));
        assertEquals(a, eligibility.select(bounded, 1, 2).orElseThrow().position(0));
    }

    @Test void eligibilityFailureCannotLoseAlreadySelectedPositions() {
        trackers = List.of(player(0.5, 0.5, 0.5));
        work.admit(owner, new long[]{a, b});
        var failure = new IllegalStateException("current player lookup failed");
        doThrow(failure).when(eligibility).nearCandidate(eq(level), anyList(), eq(b));
        assertSame(failure, assertThrows(IllegalStateException.class, () -> eligibility.select(work, 1, 3)));
        assertEquals(2, work.pendingSize());
        assertEquals(2, work.retainedSize());
        doCallRealMethod().when(eligibility).nearCandidate(eq(level), anyList(), eq(b));
        var claim = eligibility.select(work, 1, 3).orElseThrow();
        assertEquals(2, claim.size());
        assertEquals(Set.of(a, b), Set.of(claim.position(0), claim.position(1)));
    }

    @Test void unavailableGroupsConsumeTurnsButAreNotLostAndStaleOwnersAreRemoved() {
        work.admit(owner, new long[]{a});
        var next = chunk(-1, 0);
        long near = BlockPos.asLong(-1, 0, 0);
        work.admit(next, new long[]{near});
        trackers = List.of(player(0.5, 0.5, 0.5));
        when(owner.getFullStatus()).thenReturn(FullChunkStatus.INACCESSIBLE);
        assertTrue(eligibility.select(work, 1, 2).isEmpty());
        verifyNoInteractions(tracking);
        assertEquals(1, work.pendingSize());
        var claim = eligibility.select(work, 1, 2).orElseThrow();
        assertEquals(near, claim.position(0));
        work.complete(claim, true);
        var replacement = chunk(0, 0);
        assertTrue(eligibility.select(work, 1, 2).isEmpty());
        assertEquals(0, work.retainedSize());
        work.admit(replacement, new long[]{b});
        assertEquals(b, eligibility.select(work, 1, 2).orElseThrow().position(0));
        assertFalse(work.removeChunk(owner));
    }

    @Test void missingChunkDiscardsObsoleteWorkWithoutTrackingLookup() {
        work.admit(owner, new long[]{a});
        when(cache.getChunkNow(0, 0)).thenReturn(null);
        assertTrue(eligibility.select(work, 1, 2).isEmpty());
        verifyNoInteractions(tracking);
        assertEquals(0, work.pendingSize());
    }

    @Test void ownershipReplacementAndCloseInvalidateEligibleClaims() {
        work.admit(owner, new long[]{a});
        trackers = List.of(player(0.5, 0.5, 0.5));
        var old = eligibility.select(work, 1, 2).orElseThrow();
        var replacement = chunk(0, 0);
        work.admit(replacement, new long[]{b});
        assertEquals(STALE, work.complete(old, false));
        var current = eligibility.select(work, 1, 2).orElseThrow();
        work.close();
        assertEquals(STALE, work.complete(current, true));
        assertThrows(IllegalStateException.class, () -> eligibility.select(work, 1, 2));
    }

    @Test void structuralOwnershipAndThreadFailuresRejectBeforeTracking() {
        work.admit(owner, new long[]{a});
        when(server.isSameThread()).thenReturn(false);
        assertThrows(IllegalStateException.class, () -> eligibility.select(work, 1, 2));
        when(server.isSameThread()).thenReturn(true);
        when(owner.getLevel()).thenReturn(mock(ServerLevel.class));
        assertThrows(IllegalArgumentException.class, () -> eligibility.select(work, 1, 2));
        when(owner.getLevel()).thenReturn(level);
        when(owner.getPos()).thenReturn(new ChunkPos(1, 0));
        assertThrows(IllegalArgumentException.class, () -> eligibility.select(work, 1, 2));
        assertEquals(1, work.pendingSize());
        verifyNoInteractions(tracking);
    }

    @Test void zeroBudgetsDoNotExamineGroupsAndNegativeBudgetsReject() {
        work.admit(owner, new long[]{a});
        clearInvocations(cache);
        assertTrue(eligibility.select(work, 0, 10).isEmpty());
        assertTrue(eligibility.select(work, 10, 0).isEmpty());
        assertThrows(IllegalArgumentException.class, () -> eligibility.select(work, -1, 10));
        assertThrows(IllegalArgumentException.class, () -> eligibility.select(work, 10, -1));
        verifyNoInteractions(cache, tracking);
        assertEquals(1, work.pendingSize());
    }
}
