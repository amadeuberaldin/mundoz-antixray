package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership;

import com.amadeu.mundozantixray.domain.model.BlockIdentity;
import com.amadeu.mundozantixray.infrastructure.minecraft.adapter.MinecraftProtectedSectionCandidate;
import com.amadeu.mundozantixray.infrastructure.minecraft.adapter.MinecraftSectionBlockPosition;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.binding.MinecraftResidencySubjectBinder;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftServerLevelRepresentationRuntime.ObservationMember;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.LevelChunk;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.HashSet;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class MinecraftObservationTraversalTest {
    static { SharedConstants.tryDetectVersion(); Bootstrap.bootStrap(); }
    private final MinecraftServer server = mock(MinecraftServer.class);
    private final ServerLevel level = mock(ServerLevel.class);
    private final MinecraftServerRepresentationRuntime root;
    private final MinecraftServerLevelRepresentationRuntime runtime;

    MinecraftObservationTraversalTest() {
        when(server.isSameThread()).thenReturn(true);
        when(level.getServer()).thenReturn(server);
        root = new MinecraftServerRepresentationRuntime(server);
        runtime = root.registerLevel(level);
    }

    @AfterEach void cleanup() { framework().clearInlineMocks(); }

    private ServerPlayer player() {
        var player = mock(ServerPlayer.class);
        when(player.level()).thenReturn(level);
        return player;
    }

    private ObservationMember member(ServerPlayer player, int x) {
        var residency = runtime.beginResidency(player, new ChunkPos(x, 0));
        var state = residency.protectedState().orElseThrow();
        runtime.beginBaseline(player, residency, state);
        runtime.publishBaseline(player, residency, state);
        runtime.endBaseline(player, residency);
        return new ObservationMember(player, residency);
    }

    private MinecraftResidencySubjectBinder binder(ObservationMember member) {
        return member.residency().protectedState().orElseThrow().subjectBinder();
    }

    private static MinecraftProtectedSectionCandidate candidate(int x) {
        return new MinecraftProtectedSectionCandidate(new MinecraftSectionBlockPosition(x, 0, 0), BlockIdentity.DIAMOND_ORE);
    }

    @Test void membershipBudgetCountsSkippedAndZeroDoesNotAdvance() {
        var player = player();
        runtime.beginResidency(player, new ChunkPos(0, 0)); // No baseline.
        var next = member(player, 1);
        assertEquals(0, runtime.visitObservationMemberships(0).examined());
        var skipped = runtime.visitObservationMemberships(1);
        assertEquals(1, skipped.examined()); assertTrue(skipped.members().isEmpty());
        assertEquals(List.of(next), runtime.visitObservationMemberships(1).members());
        assertEquals(2, runtime.visitObservationMemberships(Integer.MAX_VALUE).examined());
        assertThrows(IllegalArgumentException.class, () -> runtime.visitObservationMemberships(-1));
    }

    @Test void insertionCannotOvertakeContinuingMemberships() {
        var player = player(); var first = member(player, 0); var second = member(player, 1);
        assertEquals(List.of(first), runtime.visitObservationMemberships(1).members());
        for (int i = 2; i < 30; i++) {
            member(player, i);
            if (i == 2) assertEquals(List.of(second), runtime.visitObservationMemberships(1).members());
        }
        assertEquals(List.of(first), runtime.visitObservationMemberships(1).members());
    }

    @Test void rotationVisitsEachResidencyOncePerTurnAndAcrossRecipients() {
        var a = member(player(), 0); var b = member(player(), 0); var c = member(a.player(), 1);
        assertEquals(List.of(a, b), runtime.visitObservationMemberships(2).members());
        assertEquals(List.of(c, a), runtime.visitObservationMemberships(2).members());
        assertEquals(3, new HashSet<>(runtime.visitObservationMemberships(99).members()).size());
    }

    @Test void disclosedAndStaleBindingsCountWithoutReleasingWatches() {
        var m = member(player(), 0); var binder = binder(m);
        var bound = (MinecraftResidencySubjectBinder.BindingSuccess) binder.bindCompleteInventory(0, List.of(candidate(0), candidate(1)));
        var first = bound.candidates().getFirst();
        m.residency().protectedState().orElseThrow().disclosureLifecycle().commitVisibility(first.subject());
        var skipped = runtime.visitObservationCandidates(m, 1);
        assertEquals(1, skipped.examined()); assertTrue(skipped.candidates().isEmpty());
        assertTrue(binder.isCurrentBinding(first));
        assertTrue(runtime.queryExistingOccurrence(BlockPos.ZERO).isPresent());
        assertEquals(1, runtime.visitObservationCandidates(m, 1).candidates().size());
        assertEquals(2, runtime.visitObservationCandidates(m, 50).examined());
        assertTrue(runtime.visitObservationCandidates(m, 0).candidates().isEmpty());
        assertThrows(IllegalArgumentException.class, () -> runtime.visitObservationCandidates(m, -1));
    }

    @Test void recipientDisclosureDoesNotTransfer() {
        var a = member(player(), 0); var b = member(player(), 0);
        binder(a).bindCompleteInventory(0, List.of(candidate(0)));
        binder(b).bindCompleteInventory(0, List.of(candidate(0)));
        var subject = binder(a).existingBinding(BlockPos.ZERO).orElseThrow().subject();
        a.residency().protectedState().orElseThrow().disclosureLifecycle().commitVisibility(subject);
        assertTrue(runtime.visitObservationCandidates(a, 1).candidates().isEmpty());
        assertEquals(1, runtime.visitObservationCandidates(b, 1).candidates().size());
    }

    @Test void airTransitionAndRecreationRejectOldTokenWithoutAcquisition() {
        var m = member(player(), 0); var binder = binder(m);
        binder.bindCompleteInventory(0, List.of(candidate(0)));
        var old = runtime.visitObservationCandidates(m, 1).candidates().getFirst();
        var chunk = mock(LevelChunk.class); when(chunk.getLevel()).thenReturn(level); when(chunk.getPos()).thenReturn(new ChunkPos(0, 0));
        var observer = runtime.activeMutationObserver().orElseThrow();
        observer.observeTransition(chunk, BlockPos.ZERO, Blocks.DIAMOND_ORE.defaultBlockState(), Blocks.AIR.defaultBlockState());
        assertEquals(1, runtime.visitObservationCandidates(m, 1).examined());
        assertFalse(runtime.isCurrentObservationCandidate(m, old));
        observer.observeTransition(chunk, BlockPos.ZERO, Blocks.AIR.defaultBlockState(), Blocks.DIAMOND_ORE.defaultBlockState());
        assertTrue(runtime.visitObservationCandidates(m, 1).candidates().isEmpty());
        assertSame(old.subject(), binder.existingBinding(BlockPos.ZERO).orElseThrow().subject());
        binder.bindCompleteInventory(0, List.of(candidate(0))); // Only a complete inventory may rebind.
        var fresh = runtime.visitObservationCandidates(m, 1).candidates().getFirst();
        assertNotSame(old.subject(), fresh.subject()); assertNotSame(old.occurrenceToken(), fresh.occurrenceToken());
    }

    @Test void correctionDebtSkipsEvaluationWithoutChangingObligationOrCursor() {
        var m = member(player(), 0); binder(m).bindCompleteInventory(0, List.of(candidate(0)));
        runtime.requireCorrection(m.player(), m.residency(), BlockPos.ZERO);
        var debt = m.residency().correctionObligation();
        assertEquals(1, runtime.visitObservationMemberships(1).examined());
        assertTrue(runtime.visitObservationCandidates(m, 1).candidates().isEmpty());
        assertSame(debt, m.residency().correctionObligation());
    }

    @Test void correctionAndObservationRotationAreIndependent() {
        var player = player(); var a = member(player, 0); var b = member(player, 1);
        runtime.beginCorrectionStep(0);
        assertEquals(List.of(a.residency(), b.residency()), runtime.nextCorrectionTurn(2).orElseThrow().residencies());
        runtime.visitObservationMemberships(1);
        assertEquals(List.of(a.residency(), b.residency()), runtime.nextCorrectionTurn(2).orElseThrow().residencies());
        runtime.rotateCorrectionResidency(player, a.residency());
        assertEquals(List.of(b), runtime.visitObservationMemberships(1).members());
        runtime.endCorrectionStep();
    }

    @Test void disconnectAndDimensionDepartureRejectSelectedReferences() {
        var m = member(player(), 0); binder(m).bindCompleteInventory(0, List.of(candidate(0)));
        var binding = runtime.visitObservationCandidates(m, 1).candidates().getFirst();
        when(m.player().hasDisconnected()).thenReturn(true);
        assertFalse(runtime.isCurrentObservationCandidate(m, binding));
        assertEquals(1, runtime.visitObservationMemberships(1).examined());
        when(m.player().hasDisconnected()).thenReturn(false);
        when(m.player().level()).thenReturn(mock(ServerLevel.class));
        assertFalse(runtime.isCurrentObservationCandidate(m, binding));
        runtime.closeAllForPlayerIncarnation(m.player());
        assertEquals(0, runtime.visitObservationMemberships(1).examined());
    }

    @Test void exitReentryCannotReuseSelectedMembershipOrBinding() {
        var m = member(player(), 0); binder(m).bindCompleteInventory(0, List.of(candidate(0)));
        var binding = runtime.visitObservationCandidates(m, 1).candidates().getFirst();
        runtime.endResidency(m.player(), m.residency().chunkPosition());
        var replacement = member(m.player(), 0);
        assertEquals(List.of(replacement), runtime.visitObservationMemberships(10).members());
        assertFalse(runtime.isCurrentObservationCandidate(m, binding));
        assertTrue(runtime.visitObservationCandidates(m, 1).candidates().isEmpty());
    }

    @Test void fullLossTerminalStateCannotBeReopenedByTraversal() {
        var m = member(player(), 0); binder(m).bindCompleteInventory(0, List.of(candidate(0)));
        var binding = runtime.visitObservationCandidates(m, 1).candidates().getFirst();
        runtime.invalidateAndPoisonChunk(m.residency().chunkPosition());
        assertFalse(runtime.isCurrentObservationCandidate(m, binding));
        assertTrue(runtime.visitObservationMemberships(1).members().isEmpty());
        assertEquals(MinecraftRepresentationResidency.State.VISIBLE_ONLY, m.residency().state());
    }

    @Test void levelUnloadAndShutdownRejectOldTraversal() {
        var m = member(player(), 0);
        root.removeLevel(level);
        assertThrows(IllegalStateException.class, () -> runtime.visitObservationMemberships(1));
        assertThrows(IllegalStateException.class, () -> runtime.visitObservationCandidates(m, 1));
        var next = root.registerLevel(level); root.close();
        assertThrows(IllegalStateException.class, () -> next.visitObservationMemberships(1));
    }

    @Test void largeMembershipSetOnlyExaminesBudgetedEntries() {
        var player = player();
        for (int i = 0; i < 1000; i++) member(player, i);
        clearInvocations(player, level, server);
        var visit = runtime.visitObservationMemberships(3);
        assertEquals(3, visit.examined()); assertEquals(3, visit.members().size());
        verify(player, times(3)).level(); verify(player, times(3)).hasDisconnected();
        verifyNoMoreInteractions(player);
    }

    @Test void removingMiddleMembershipPreservesRotationAndOldReferencesStayRejected() {
        var player = player(); var a = member(player, 0); var b = member(player, 1); var c = member(player, 2);
        runtime.visitObservationMemberships(1);
        runtime.endResidency(player, b.residency().chunkPosition());
        assertEquals(List.of(c, a), runtime.visitObservationMemberships(2).members());
        assertTrue(runtime.visitObservationCandidates(b, 1).candidates().isEmpty());
    }

    @Test void disclosureAfterSelectionRejectsPreviouslyReturnedCandidate() {
        var m = member(player(), 0); binder(m).bindCompleteInventory(0, List.of(candidate(0)));
        var binding = runtime.visitObservationCandidates(m, 1).candidates().getFirst();
        m.residency().protectedState().orElseThrow().disclosureLifecycle().commitVisibility(binding.subject());
        assertFalse(runtime.isCurrentObservationCandidate(m, binding));
    }

    @Test void wrongThreadAndReplacedServerRejectWithoutAdvancing() {
        var m = member(player(), 0);
        when(server.isSameThread()).thenReturn(false);
        assertThrows(IllegalStateException.class, () -> runtime.visitObservationMemberships(1));
        when(server.isSameThread()).thenReturn(true);
        when(level.getServer()).thenReturn(mock(MinecraftServer.class));
        assertThrows(IllegalStateException.class, () -> runtime.visitObservationMemberships(1));
        when(level.getServer()).thenReturn(server);
        assertEquals(List.of(m), runtime.visitObservationMemberships(1).members());
    }
}
