package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment;

import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.binding.MinecraftResidencySubjectBinder;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.occurrence.MinecraftAuthoritativeOccurrenceTracker;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftRepresentationResidency;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftServerRepresentationRuntime;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.level.ChunkPos;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.CorrectionServiceFixture.*;
import static com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftCorrectionReadiness.Result.*;
import static com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftRepresentationResidency.CorrectionObligation.Scope.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class MinecraftCorrectionReadinessTest {
    private final CorrectionServiceFixture f = new CorrectionServiceFixture();
    private final MinecraftCorrectionReadiness readiness = new MinecraftCorrectionReadiness(f.runtime);

    @Test void exactReadyAdmissionReadsNoBlockStateAndAcquiresNothing() {
        f.latch();
        var components = f.residency.protectedState().orElseThrow();
        clearInvocations(f.cache, f.chunk, f.player.connection);
        assertEquals(READY, readiness.check(f.player, f.residency));
        assertFalse(f.residency.baselineComplete());
        assertSame(components.subjectBinder(), f.residency.protectedState().orElseThrow().subjectBinder());
        assertSame(components.disclosureLifecycle(), f.residency.protectedState().orElseThrow().disclosureLifecycle());
        assertTrue(mockingDetails(f.cache).getInvocations().stream().allMatch(i -> i.getMethod().getName().equals("getChunkNow")));
        assertTrue(mockingDetails(f.chunk).getInvocations().stream().allMatch(i ->
                java.util.Set.of("getLevel", "getPos", "getFullStatus").contains(i.getMethod().getName())));
        assertTrue(mockingDetails(f.player.connection).getInvocations().stream()
                .allMatch(i -> i.getMethod().getName().equals("isAcceptingMessages")));
        assertEquals(java.util.Set.of(A), f.residency.correctionObligation().positions());
    }

    @ParameterizedTest @ValueSource(strings = {"missing", "notFull", "replacement", "disconnected", "listenerClosed"})
    void ordinaryUnavailabilityDefersWithoutErasingDebt(String cause) {
        f.latch();
        switch (cause) {
            case "missing" -> when(f.cache.getChunkNow(CHUNK.x(), CHUNK.z())).thenReturn(null);
            case "notFull" -> when(f.chunk.getFullStatus()).thenReturn(FullChunkStatus.INACCESSIBLE);
            case "replacement" -> when(f.cache.getChunkNow(CHUNK.x(), CHUNK.z())).thenReturn(f.chunk).thenReturn(null);
            case "disconnected" -> when(f.player.hasDisconnected()).thenReturn(true);
            case "listenerClosed" -> when(f.player.connection.isAcceptingMessages()).thenReturn(false);
        }
        assertEquals(cause.equals("disconnected") || cause.equals("listenerClosed")
                ? CONNECTION_UNAVAILABLE : CHUNK_UNAVAILABLE, readiness.check(f.player, f.residency));
        assertEquals(POSITIONS, f.residency.correctionObligation().scope());
        assertEquals(MinecraftServerRepresentationRuntime.State.ACTIVE, f.root.state());
    }

    @ParameterizedTest @ValueSource(booleans = {false, true})
    void terminalRegainUsesCurrentFullObjectWithoutRestoringProtectedState(boolean replacement) {
        f.runtime.invalidateAndPoisonChunk(CHUNK);
        when(f.cache.getChunkNow(CHUNK.x(), CHUNK.z())).thenReturn(null);
        assertEquals(CHUNK_UNAVAILABLE, readiness.check(f.player, f.residency));
        if (replacement) f.available(CHUNK);
        else when(f.cache.getChunkNow(CHUNK.x(), CHUNK.z())).thenReturn(f.chunk);
        assertEquals(READY, readiness.check(f.player, f.residency));
        assertTrue(f.residency.protectedState().isEmpty());
        assertEquals(WHOLE_CHUNK, f.residency.correctionObligation().scope());
    }

    @ParameterizedTest @ValueSource(strings = {"player", "level", "chunkLevel", "chunkPosition", "listener", "binder", "disclosure", "binderClosed"})
    void structuralAssociationFailureUsesExistingOwnershipFailure(String cause) throws Exception {
        f.latch();
        var player = f.player;
        switch (cause) {
            case "player" -> player = f.player();
            case "level" -> when(f.player.level()).thenReturn(mock(ServerLevel.class));
            case "chunkLevel" -> when(f.chunk.getLevel()).thenReturn(mock(ServerLevel.class));
            case "chunkPosition" -> when(f.chunk.getPos()).thenReturn(new ChunkPos(8, 9));
            case "listener" -> f.player.connection.player = f.player();
            case "binder" -> set(f.residency, "subjectBinder", null);
            case "disclosure" -> set(f.residency, "disclosureLifecycle", null);
            case "binderClosed" -> f.residency.protectedState().orElseThrow().subjectBinder().close();
        }
        var recipient = player;
        assertThrows(RuntimeException.class, () -> readiness.check(recipient, f.residency));
        assertEquals(MinecraftServerRepresentationRuntime.State.FAILED, f.root.state());
        assertEquals(WHOLE_CHUNK, f.residency.correctionObligation().scope());
    }

    @ParameterizedTest @ValueSource(strings = {"exit", "reentry", "component", "listener", "levelOwner", "observer"})
    void revalidationDetectsChangesDuringLookup(String change) {
        f.latch();
        when(f.cache.getChunkNow(CHUNK.x(), CHUNK.z())).thenAnswer(call -> {
            switch (change) {
                case "exit" -> f.runtime.endResidency(f.player, CHUNK);
                case "reentry" -> {
                    f.runtime.endResidency(f.player, CHUNK);
                    f.runtime.beginResidency(f.player, CHUNK);
                }
                case "component" -> set(f.residency, "subjectBinder", new MinecraftResidencySubjectBinder(CHUNK,
                        new MinecraftAuthoritativeOccurrenceTracker()));
                case "listener" -> f.player.connection = mock(ServerGamePacketListenerImpl.class);
                case "levelOwner" -> f.runtime.fail();
                case "observer" -> f.runtime.activeMutationObserver().orElseThrow().close();
            }
            return null; // Even deferral cannot hide ownership drift.
        });
        if (change.equals("exit") || change.equals("reentry")) {
            assertEquals(MinecraftCorrectionReadiness.Result.ENDED, readiness.check(f.player, f.residency));
        } else {
            assertThrows(IllegalStateException.class, () -> readiness.check(f.player, f.residency));
            assertEquals(MinecraftServerRepresentationRuntime.State.FAILED, f.root.state());
        }
    }

    @ParameterizedTest @ValueSource(strings = {"component", "listener", "exit"})
    void readyPathRechecksAssociationAfterLiveLookup(String change) {
        f.latch();
        var calls = new java.util.concurrent.atomic.AtomicInteger();
        when(f.cache.getChunkNow(CHUNK.x(), CHUNK.z())).thenAnswer(call -> {
            if (calls.incrementAndGet() == 2) {
                switch (change) {
                    case "exit" -> f.runtime.endResidency(f.player, CHUNK);
                    case "component" -> set(f.residency, "subjectBinder", new MinecraftResidencySubjectBinder(CHUNK,
                            new MinecraftAuthoritativeOccurrenceTracker()));
                    case "listener" -> f.player.connection = mock(ServerGamePacketListenerImpl.class);
                }
            }
            return f.chunk;
        });
        if (change.equals("exit")) assertEquals(MinecraftCorrectionReadiness.Result.ENDED, readiness.check(f.player, f.residency));
        else assertThrows(IllegalStateException.class, () -> readiness.check(f.player, f.residency));
    }

    @Test void wrongThreadRejectedBeforeWorldLookup() {
        f.latch();
        clearInvocations(f.cache);
        when(f.server.isSameThread()).thenReturn(false);
        assertThrows(IllegalStateException.class, () -> readiness.check(f.player, f.residency));
        verifyNoInteractions(f.cache);
        assertEquals(POSITIONS, f.residency.correctionObligation().scope());
    }

    @ParameterizedTest @ValueSource(booleans = {false, true})
    void unexpectedLookupFailuresPropagateUnchanged(boolean fatal) {
        f.latch();
        Throwable failure = fatal ? new AssertionError("lookup") : new IllegalStateException("lookup");
        when(f.cache.getChunkNow(CHUNK.x(), CHUNK.z())).thenThrow(failure);
        assertSame(failure, assertThrows(Throwable.class, () -> readiness.check(f.player, f.residency)));
        assertEquals(POSITIONS, f.residency.correctionObligation().scope());
    }

    @Test void oldResidencyAfterReentryCannotBeSubstituted() {
        f.latch();
        f.runtime.endResidency(f.player, CHUNK);
        var fresh = f.runtime.beginResidency(f.player, CHUNK);
        assertEquals(MinecraftCorrectionReadiness.Result.ENDED, readiness.check(f.player, f.residency));
        assertEquals(NONE, fresh.correctionObligation().scope());
    }

    @Test void fullLossDuringSecondLookupDefers() {
        f.latch();
        var calls = new java.util.concurrent.atomic.AtomicInteger();
        when(f.cache.getChunkNow(CHUNK.x(), CHUNK.z())).thenAnswer(call -> {
            if (calls.incrementAndGet() == 2) when(f.chunk.getFullStatus()).thenReturn(FullChunkStatus.INACCESSIBLE);
            return f.chunk;
        });
        assertEquals(CHUNK_UNAVAILABLE, readiness.check(f.player, f.residency));
        assertEquals(POSITIONS, f.residency.correctionObligation().scope());
    }

    @Test void attachmentReplacementDuringReadinessFailsOriginalOwnership() {
        f.latch();
        var replacement = new MinecraftRepresentationRuntimeAttachment(f.server);
        when(f.cache.getChunkNow(CHUNK.x(), CHUNK.z())).thenAnswer(call -> {
            when(((MinecraftRepresentationRuntimeAccess) f.server).mundozAntiXray$representationRuntimeAttachment())
                    .thenReturn(replacement);
            return null;
        });
        assertThrows(IllegalStateException.class, () -> readiness.check(f.player, f.residency));
        assertEquals(MinecraftServerRepresentationRuntime.State.FAILED, f.root.state());
        assertEquals(WHOLE_CHUNK, f.residency.correctionObligation().scope());
    }

    @Test void wrongServerCannotManufactureMatchingLevelOwnership() {
        f.latch();
        var other = new CorrectionServiceFixture();
        when(f.level.getServer()).thenReturn(other.server);
        assertThrows(IllegalStateException.class, () -> readiness.check(f.player, f.residency));
        assertEquals(MinecraftServerRepresentationRuntime.State.ACTIVE, other.root.state());
        assertEquals(MinecraftServerRepresentationRuntime.State.ACTIVE, f.root.state());
        assertEquals(POSITIONS, f.residency.correctionObligation().scope());
    }

    private static void set(Object target, String name, Object value) throws Exception {
        var field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }
}
