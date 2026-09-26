package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership;

import com.amadeu.mundozantixray.domain.model.AuthoritativeInformationSubject;
import com.amadeu.mundozantixray.domain.model.ReplacementResult;
import com.amadeu.mundozantixray.domain.model.ReplacementRepresentation;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.binding.MinecraftResidencySubjectBinder;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.level.ChunkPos;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Set;

import static com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftRepresentationResidency.CorrectionObligation.Scope.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class MinecraftRepresentationCorrectionObligationTest {
    static {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static final ChunkPos CHUNK = new ChunkPos(2, -3);
    private static final BlockPos A = new BlockPos(33, 66, -45);
    private static final BlockPos B = A.above();
    private final MinecraftServer server = mock(MinecraftServer.class);
    private final ServerLevel level = mock(ServerLevel.class);
    private final ServerPlayer player = mock(ServerPlayer.class);
    private final MinecraftServerRepresentationRuntime root;
    private final MinecraftServerLevelRepresentationRuntime runtime;
    private final MinecraftRepresentationResidency residency;

    MinecraftRepresentationCorrectionObligationTest() {
        when(server.isSameThread()).thenReturn(true);
        when(level.getServer()).thenReturn(server);
        when(player.level()).thenReturn(level);
        root = new MinecraftServerRepresentationRuntime(server);
        runtime = root.registerLevel(level);
        residency = runtime.beginResidency(player, CHUNK);
    }

    @Test
    void newResidencyHasNoWork() {
        assertEquals(NONE, residency.correctionObligation().scope());
        assertTrue(residency.correctionObligation().positions().isEmpty());
    }

    @Test
    void positionalLatchingCopiesMutableInputAndDeduplicatesByValue() {
        var mutable = new BlockPos.MutableBlockPos(A.getX(), A.getY(), A.getZ());
        runtime.requireCorrection(player, residency, mutable);
        var first = residency.correctionObligation();
        mutable.set(B);
        runtime.requireCorrection(player, residency, new BlockPos(A.getX(), A.getY(), A.getZ()));
        assertSame(first, residency.correctionObligation());
        assertEquals(POSITIONS, first.scope());
        assertEquals(Set.of(A), first.positions());
        assertThrows(UnsupportedOperationException.class, () -> first.positions().clear());
        runtime.requireCorrection(player, residency, B);
        assertEquals(Set.of(A, B), residency.correctionObligation().positions());
        assertEquals(Set.of(A), first.positions());
    }

    @Test
    void disclosureAndBaselineInteractionsCannotEraseRequiredCorrection() {
        runtime.requireCorrection(player, residency, A);
        var obligation = residency.correctionObligation();
        var components = residency.protectedState().orElseThrow();
        var subject = AuthoritativeInformationSubject.create();
        var hidden = ReplacementResult.replaceWith(ReplacementRepresentation.STONE);
        assertEquals(hidden, components.disclosureLifecycle().approve(subject, hidden));
        assertSame(obligation, residency.correctionObligation());
        components.disclosureLifecycle().commitVisibility(subject);
        assertEquals(ReplacementResult.keepVisible(), components.disclosureLifecycle().approve(subject, hidden));
        assertTrue(runtime.beginBaseline(player, residency, components));
        runtime.publishBaseline(player, residency, components);
        runtime.endBaseline(player, residency);
        assertSame(obligation, residency.correctionObligation());
        // Observation/occlusion is deliberately absent from the obligation API.
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void wholeChunkPromotionIsIdempotentAndDominatesPositions(boolean positional) {
        if (positional) runtime.requireCorrection(player, residency, A);
        runtime.requireWholeChunkCorrection(player, residency);
        var whole = residency.correctionObligation();
        runtime.requireCorrection(player, residency, B);
        runtime.requireWholeChunkCorrection(player, residency);
        assertSame(whole, residency.correctionObligation());
        assertEquals(WHOLE_CHUNK, whole.scope());
        assertTrue(whole.positions().isEmpty());
        assertEquals(MinecraftRepresentationResidency.State.OPEN_PROTECTED, residency.state());
    }

    @ParameterizedTest
    @ValueSource(strings = {"chunk", "baseline", "level", "root"})
    void containmentPromotesBeforeDiscardingProtectedComponents(String containment) {
        runtime.requireCorrection(player, residency, A);
        var binder = residency.protectedState().orElseThrow().subjectBinder();
        switch (containment) {
            case "chunk" -> runtime.invalidateAndPoisonChunk(CHUNK);
            case "baseline" -> runtime.containBaselineSetupFailure(player, residency);
            case "level" -> runtime.fail();
            case "root" -> root.fail();
        }
        assertEquals(WHOLE_CHUNK, residency.correctionObligation().scope());
        assertEquals(MinecraftRepresentationResidency.State.VISIBLE_ONLY, residency.state());
        assertTrue(residency.protectedState().isEmpty());
        assertFalse(residency.baselineComplete());
        assertEquals(MinecraftResidencySubjectBinder.State.CLOSED, binder.state());
        if (runtime.state() == MinecraftServerLevelRepresentationRuntime.State.ACTIVE) {
            runtime.requireCorrection(player, residency, B);
            runtime.requireWholeChunkCorrection(player, residency);
            assertEquals(MinecraftRepresentationResidency.State.VISIBLE_ONLY, residency.state());
            assertTrue(residency.protectedState().isEmpty());
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"success", "failed", "exception", "fatal"})
    void terminalScopeIsPublishedBeforeCleanupEvenWhenCleanupFails(String outcome) {
        try (var binders = mockConstruction(MinecraftResidencySubjectBinder.class)) {
            var target = runtime.beginResidency(player, new ChunkPos(3, -3));
            var binder = binders.constructed().getFirst();
            when(binder.state()).thenReturn(outcome.equals("failed")
                    ? MinecraftResidencySubjectBinder.State.FAILED
                    : MinecraftResidencySubjectBinder.State.CLOSED);
            Throwable failure = outcome.equals("fatal")
                    ? new AssertionError("cleanup") : new IllegalStateException("cleanup");
            doAnswer(call -> {
                assertEquals(WHOLE_CHUNK, target.correctionObligation().scope());
                assertEquals(MinecraftRepresentationResidency.State.VISIBLE_ONLY, target.state());
                assertTrue(target.protectedState().isEmpty());
                if (outcome.equals("fatal") || outcome.equals("exception")) throw failure;
                return null;
            }).when(binder).close();
            if (outcome.equals("fatal") || outcome.equals("exception")) {
                assertSame(failure, assertThrows(Throwable.class, target::makeVisibleOnly));
            } else {
                target.makeVisibleOnly();
            }
            assertEquals(WHOLE_CHUNK, target.correctionObligation().scope());
            if (outcome.equals("failed")) {
                assertEquals(MinecraftRepresentationResidency.State.CLEANUP_FAILED, target.state());
                assertThrows(IllegalStateException.class, () -> target.requireCorrection(new BlockPos(49, 66, -45)));
            }
            target.close();
            assertEquals(ENDED, target.correctionObligation().scope());
            verify(binder, times(1)).close();
        }
    }

    @Test
    void exitAndReentryCannotShareOrReopenOldWork() {
        runtime.requireCorrection(player, residency, A);
        var historical = residency.correctionObligation();
        runtime.endResidency(player, CHUNK);
        var fresh = runtime.beginResidency(player, CHUNK);
        assertEquals(ENDED, residency.correctionObligation().scope());
        assertTrue(residency.correctionObligation().positions().isEmpty());
        assertEquals(Set.of(A), historical.positions());
        assertEquals(NONE, fresh.correctionObligation().scope());
        assertThrows(IllegalStateException.class, () -> runtime.requireCorrection(player, residency, B));
        assertThrows(IllegalStateException.class, () -> runtime.requireWholeChunkCorrection(player, residency));
        assertThrows(IllegalStateException.class, () -> residency.requireCorrection(B));
        assertThrows(IllegalStateException.class, residency::requireWholeChunkCorrection);
        runtime.requireCorrection(player, fresh, B);
        assertEquals(Set.of(B), fresh.correctionObligation().positions());
        assertEquals(ENDED, residency.correctionObligation().scope());
    }

    @ParameterizedTest
    @ValueSource(strings = {"exit", "player", "level", "root"})
    void everyGenuineTeardownEndsCorrectionOwnership(String teardown) {
        runtime.requireWholeChunkCorrection(player, residency);
        switch (teardown) {
            case "exit" -> runtime.endResidency(player, CHUNK);
            case "player" -> runtime.closeAllForPlayerIncarnation(player);
            case "level" -> runtime.close();
            case "root" -> root.close();
        }
        assertEquals(ENDED, residency.correctionObligation().scope());
        residency.close();
        assertEquals(ENDED, residency.correctionObligation().scope());
    }

    @Test
    void playersChunksAndLevelsHaveIndependentScope() {
        var otherPlayer = mock(ServerPlayer.class);
        when(otherPlayer.level()).thenReturn(level);
        var otherRecipient = runtime.beginResidency(otherPlayer, CHUNK);
        var otherChunk = runtime.beginResidency(player, new ChunkPos(3, -3));
        var otherLevel = mock(ServerLevel.class);
        when(otherLevel.getServer()).thenReturn(server);
        var otherRuntime = root.registerLevel(otherLevel);
        var foreignPlayer = mock(ServerPlayer.class);
        when(foreignPlayer.level()).thenReturn(otherLevel);
        var foreignResidency = otherRuntime.beginResidency(foreignPlayer, CHUNK);
        runtime.requireCorrection(player, residency, A);
        assertEquals(NONE, otherRecipient.correctionObligation().scope());
        assertEquals(NONE, otherChunk.correctionObligation().scope());
        assertEquals(NONE, foreignResidency.correctionObligation().scope());
        runtime.requireWholeChunkCorrection(otherPlayer, otherRecipient);
        assertEquals(Set.of(A), residency.correctionObligation().positions());
    }

    @ParameterizedTest
    @ValueSource(strings = {"thread", "player", "level", "position", "null", "failed", "foreignOwner"})
    void invalidAdmissionThrowsWithoutClaimingEmptyOrSuccessfulWork(String invalid) {
        runtime.requireCorrection(player, residency, A);
        Runnable action = () -> runtime.requireCorrection(player, residency, B);
        switch (invalid) {
            case "thread" -> when(server.isSameThread()).thenReturn(false);
            case "player" -> {
                var other = mock(ServerPlayer.class);
                when(other.level()).thenReturn(level);
                action = () -> runtime.requireCorrection(other, residency, B);
            }
            case "level" -> when(player.level()).thenReturn(mock(ServerLevel.class));
            case "position" -> action = () -> runtime.requireCorrection(player, residency, A.offset(16, 0, 0));
            case "null" -> action = () -> runtime.requireCorrection(player, residency, null);
            case "failed" -> runtime.fail();
            case "foreignOwner" -> {
                var other = new MinecraftServerLevelRepresentationRuntime(server, level);
                action = () -> other.requireCorrection(player, residency, B);
            }
        }
        var before = residency.correctionObligation();
        assertThrows(RuntimeException.class, action::run);
        assertSame(before, residency.correctionObligation());
    }

    @Test
    void latchingDoesNotAccessWorldProtectedCollaboratorsOrOutput() {
        player.connection = mock(ServerGamePacketListenerImpl.class);
        var components = residency.protectedState().orElseThrow();
        clearInvocations(server, level, player);
        runtime.requireCorrection(player, residency, A);
        runtime.requireWholeChunkCorrection(player, residency);
        verify(server, atLeastOnce()).isSameThread();
        verify(level, times(2)).getServer();
        verify(player, times(2)).level();
        verifyNoMoreInteractions(server, level, player);
        verifyNoInteractions(player.connection);
        assertSame(components.subjectBinder(), residency.protectedState().orElseThrow().subjectBinder());
        assertSame(components.disclosureLifecycle(), residency.protectedState().orElseThrow().disclosureLifecycle());
        assertFalse(residency.baselineComplete());
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void collaboratorFailuresPropagateWithoutLosingExistingScope(boolean fatal) {
        runtime.requireCorrection(player, residency, A);
        var before = residency.correctionObligation();
        Throwable failure = fatal ? new AssertionError("fatal") : new IllegalStateException("unexpected");
        when(level.getServer()).thenThrow(failure);
        assertSame(failure, assertThrows(Throwable.class,
                () -> runtime.requireCorrection(player, residency, B)));
        assertSame(before, residency.correctionObligation());
    }
}
