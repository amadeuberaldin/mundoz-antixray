package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership;

import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.OptionalLong;
import java.util.Set;

import static com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftRepresentationResidency.CorrectionObligation.Scope.*;
import static com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftRepresentationResidency.CorrectionOutcome.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class MinecraftRepresentationCorrectionAttemptTest {
    static { SharedConstants.tryDetectVersion(); Bootstrap.bootStrap(); }
    private static final ChunkPos CHUNK = new ChunkPos(2, -3);
    private static final BlockPos A = new BlockPos(33, 66, -45), B = A.above(), C = B.above();
    private final MinecraftServer server = mock(MinecraftServer.class);
    private final ServerLevel level = mock(ServerLevel.class);
    private final ServerPlayer player = mock(ServerPlayer.class);
    private final MinecraftServerRepresentationRuntime root;
    private final MinecraftServerLevelRepresentationRuntime runtime;
    private final MinecraftRepresentationResidency residency;

    MinecraftRepresentationCorrectionAttemptTest() {
        when(server.isSameThread()).thenReturn(true);
        when(level.getServer()).thenReturn(server);
        when(player.level()).thenReturn(level);
        root = new MinecraftServerRepresentationRuntime(server);
        runtime = root.registerLevel(level);
        residency = runtime.beginResidency(player, CHUNK);
    }

    @ParameterizedTest @ValueSource(booleans = {false, true})
    void exactClaimSuccessPreservesSamePositionRelatch(boolean relatch) {
        latch(A, B, C);
        var before = residency.correctionObligation();
        var attempt = runtime.claimCorrection(player, residency, 1).orElseThrow();
        assertEquals(Set.of(A), attempt.scope().positions());
        assertEquals(Set.of(A, B, C), residency.correctionObligation().positions());
        assertEquals(2, residency.correctionSummary().pendingPositions());
        assertTrue(runtime.claimCorrection(player, residency, 1).isEmpty());
        if (relatch) latch(A);
        assertTrue(runtime.completeCorrection(player, residency, attempt, SUCCESS));
        assertEquals(relatch ? Set.of(A, B, C) : Set.of(B, C), residency.correctionObligation().positions());
        assertEquals(Set.of(A, B, C), before.positions());
        assertEquals(0, runtime.activeCorrectionAttempts());
        assertFalse(runtime.completeCorrection(player, residency, attempt, SUCCESS));
    }

    @Test void newPositionAndOldCallbackCannotAffectLaterAttempt() {
        latch(A);
        var first = runtime.claimCorrection(player, residency, 2).orElseThrow();
        latch(B);
        assertTrue(runtime.completeCorrection(player, residency, first, SUCCESS));
        var second = runtime.claimCorrection(player, residency, 2).orElseThrow();
        assertNotSame(first, second);
        assertFalse(runtime.completeCorrection(player, residency, first, FAILURE));
        assertEquals(Set.of(B), residency.correctionObligation().positions());
        assertTrue(runtime.completeCorrection(player, residency, second, SUCCESS));
        assertEquals(NONE, residency.correctionObligation().scope());
    }

    @Test void failureRestoresClaimAndKeepsEarliestTimingAcrossRetry() {
        var time = new MinecraftRepresentationResidency.CorrectionTiming(OptionalLong.of(3), 7);
        runtime.requireCorrection(player, residency, A, time);
        var first = runtime.claimCorrection(player, residency, 1).orElseThrow();
        runtime.requireCorrection(player, residency, B,
                new MinecraftRepresentationResidency.CorrectionTiming(OptionalLong.of(5), 20));
        assertTrue(runtime.completeCorrection(player, residency, first, FAILURE));
        assertEquals(Set.of(A, B), residency.correctionObligation().positions());
        var second = runtime.claimCorrection(player, residency, 2).orElseThrow();
        assertEquals(time, residency.correctionSummary().timing().orElseThrow());
        runtime.completeCorrection(player, residency, second, SUCCESS);
        assertTrue(residency.correctionSummary().timing().isEmpty());
    }

    @ParameterizedTest @ValueSource(strings = {"none", "position", "whole", "failure"})
    void wholeChunkIsAllOrNothingAndNewWorkSurvives(String subsequent) {
        runtime.requireWholeChunkCorrection(player, residency);
        var attempt = runtime.claimCorrection(player, residency, 0).orElseThrow();
        assertEquals(WHOLE_CHUNK, residency.correctionObligation().scope());
        assertEquals(WHOLE_CHUNK, attempt.scope().scope());
        if (subsequent.equals("position")) latch(A);
        if (subsequent.equals("whole")) runtime.requireWholeChunkCorrection(player, residency);
        runtime.completeCorrection(player, residency, attempt, subsequent.equals("failure") ? FAILURE : SUCCESS);
        assertEquals(subsequent.equals("none") ? NONE : WHOLE_CHUNK, residency.correctionObligation().scope());
        assertEquals(MinecraftRepresentationResidency.State.OPEN_PROTECTED, residency.state());
    }

    @ParameterizedTest @ValueSource(booleans = {false, true})
    void promotionDuringPositionAttemptCannotBeClearedByOldOutcome(boolean success) {
        latch(A);
        var attempt = runtime.claimCorrection(player, residency, 1).orElseThrow();
        runtime.invalidateAndPoisonChunk(CHUNK);
        runtime.completeCorrection(player, residency, attempt, success ? SUCCESS : FAILURE);
        assertEquals(WHOLE_CHUNK, residency.correctionObligation().scope());
        assertTrue(residency.protectedState().isEmpty());
        var whole = runtime.claimCorrection(player, residency, 0).orElseThrow();
        runtime.completeCorrection(player, residency, whole, SUCCESS);
        assertEquals(NONE, residency.correctionObligation().scope());
        assertEquals(MinecraftRepresentationResidency.State.VISIBLE_ONLY, residency.state());
        assertTrue(residency.protectedState().isEmpty());
    }

    @ParameterizedTest @ValueSource(strings = {"exit", "player", "level", "root"})
    void teardownEndsPendingAndClaimedWork(String path) {
        latch(A, B);
        var attempt = runtime.claimCorrection(player, residency, 1).orElseThrow();
        switch (path) {
            case "exit" -> runtime.endResidency(player, CHUNK);
            case "player" -> runtime.closeAllForPlayerIncarnation(player);
            case "level" -> runtime.close();
            case "root" -> root.close();
        }
        assertEquals(ENDED, residency.correctionObligation().scope());
        assertFalse(residency.correctionSummary().activeAttempt());
        assertFalse(runtime.completeCorrection(player, residency, attempt, SUCCESS));
        if (path.equals("exit") || path.equals("player")) {
            var fresh = runtime.beginResidency(player, CHUNK);
            assertEquals(NONE, fresh.correctionObligation().scope());
            runtime.requireCorrection(player, fresh, B);
            assertFalse(runtime.completeCorrection(player, residency, attempt, FAILURE));
            assertEquals(Set.of(B), fresh.correctionObligation().positions());
            assertEquals(0, runtime.activeCorrectionAttempts());
        }
    }

    @Test void timingNeverPostponesAndUnknownAgeIsNotInvented() {
        latch(A);
        runtime.examineCorrection(player, residency, 10, 100);
        assertEquals(new MinecraftRepresentationResidency.CorrectionTiming(OptionalLong.empty(), 10),
                residency.correctionSummary().timing().orElseThrow());
        runtime.requireCorrection(player, residency, A,
                new MinecraftRepresentationResidency.CorrectionTiming(OptionalLong.of(12), 30));
        runtime.examineCorrection(player, residency, 12, 40);
        assertEquals(10, residency.correctionSummary().timing().orElseThrow().deadline());
        runtime.requireCorrection(player, residency, A,
                new MinecraftRepresentationResidency.CorrectionTiming(OptionalLong.of(12), 5));
        assertEquals(5, residency.correctionSummary().timing().orElseThrow().deadline());
        assertTrue(residency.correctionSummary().timing().orElseThrow().requiredSince().isEmpty());
        assertThrows(IllegalArgumentException.class, () -> runtime.examineCorrection(player, residency, 11, 40));
    }

    @ParameterizedTest @ValueSource(strings = {"player", "thread", "level", "foreignAttempt"})
    void invalidOwnerCannotCompleteClaim(String mismatch) {
        latch(A);
        var attempt = runtime.claimCorrection(player, residency, 1).orElseThrow();
        var other = mock(ServerPlayer.class);
        when(other.level()).thenReturn(level);
        var otherResidency = runtime.beginResidency(other, CHUNK);
        runtime.requireCorrection(other, otherResidency, B);
        var otherAttempt = runtime.claimCorrection(other, otherResidency, 1).orElseThrow();
        if (mismatch.equals("thread")) when(server.isSameThread()).thenReturn(false);
        if (mismatch.equals("level")) when(player.level()).thenReturn(mock(ServerLevel.class));
        if (mismatch.equals("foreignAttempt")) {
            assertFalse(runtime.completeCorrection(player, residency, otherAttempt, SUCCESS));
        } else {
            assertThrows(RuntimeException.class, () -> runtime.completeCorrection(
                    mismatch.equals("player") ? other : player, residency, attempt, SUCCESS));
        }
        assertEquals(Set.of(A), residency.correctionObligation().positions());
        assertEquals(Set.of(B), otherResidency.correctionObligation().positions());
    }

    @Test void boundedImmutableClaimCopiesPositionAndDoesNotRetainWorldEvidence() {
        var mutable = new BlockPos.MutableBlockPos(A.getX(), A.getY(), A.getZ());
        latch(mutable, B);
        mutable.set(C);
        var attempt = runtime.claimCorrection(player, residency, 1).orElseThrow();
        assertEquals(Set.of(A), attempt.scope().positions());
        assertThrows(UnsupportedOperationException.class, () -> attempt.scope().positions().clear());
        assertThrows(IllegalArgumentException.class, () -> runtime.claimCorrection(player, residency, -1));
    }

    private void latch(BlockPos... positions) {
        for (var position : positions) runtime.requireCorrection(player, residency, position);
    }
}
