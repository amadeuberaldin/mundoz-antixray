package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment;

import com.amadeu.mundozantixray.application.protection.ProtectionEvaluationService;
import com.amadeu.mundozantixray.domain.model.BlockIdentity;
import com.amadeu.mundozantixray.domain.model.ReplacementRepresentation;
import com.amadeu.mundozantixray.domain.model.ReplacementResult;
import com.amadeu.mundozantixray.domain.protection.DefaultBlockProtectionRule;
import com.amadeu.mundozantixray.domain.protection.DefaultProtectionPolicy;
import com.amadeu.mundozantixray.infrastructure.minecraft.adapter.MinecraftProtectedSectionCandidate;
import com.amadeu.mundozantixray.infrastructure.minecraft.adapter.MinecraftProtectedSectionCandidateInventory;
import com.amadeu.mundozantixray.infrastructure.minecraft.adapter.MinecraftSectionBlockPosition;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftResidencyBaselineCoordinator.Result;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.binding.MinecraftResidencySubjectBinder;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.binding.MinecraftResidencySubjectBinder.BindingSuccess;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.occurrence.MinecraftAuthoritativeOccurrenceTracker;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftRepresentationResidency;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftServerLevelRepresentationRuntime;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftServerRepresentationRuntime;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.lang.reflect.Field;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class MinecraftResidencyBaselineCoordinatorTest {
    static {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }
    private static final ChunkPos CHUNK = new ChunkPos(2, -3);
    private static final BlockPos FIRST = new BlockPos(33, -62, -45);
    private static final MinecraftProtectedSectionCandidate DIAMOND = new MinecraftProtectedSectionCandidate(
            new MinecraftSectionBlockPosition(1, 2, 3), BlockIdentity.DIAMOND_ORE);

    @Test
    void coversEveryPositionIncludingEmptySectionsAndNegativeYBeforePublication() {
        Fixture f = fixture();
        AtomicInteger sections = new AtomicInteger();
        doAnswer(call -> {
            assertFalse(f.residency.baselineComplete());
            if (sections.getAndIncrement() > 0) assertTrue(f.tracker.query(FIRST).isPresent());
            return call.callRealMethod();
        }).when(f.inventory).inventory(any());
        assertEquals(Result.COMPLETE, ensure(f));
        assertEquals(3, sections.get());
        assertTrue(f.residency.baselineComplete());
        for (var section : f.sections) {
            verify(section, times(4096)).getBlockState(anyInt(), anyInt(), anyInt());
            verify(section, never()).hasOnlyAir();
            verify(section, never()).copy();
        }
        assertTrue(f.tracker.query(FIRST).isPresent());
        assertTrue(f.tracker.query(new BlockPos(33, -30, -45)).isPresent());
        var bound = ((BindingSuccess) binder(f.residency).bindCompleteInventory(-4, List.of(DIAMOND))).candidates().getFirst();
        assertEquals(FIRST, bound.authoritativePosition());
        var hidden = ReplacementResult.replaceWith(ReplacementRepresentation.STONE);
        assertEquals(hidden, f.residency.protectedState().orElseThrow().disclosureLifecycle().approve(bound.subject(), hidden));
        f.runtime.endResidency(f.player, CHUNK);
        assertFalse(f.residency.baselineComplete());
        assertTrue(f.tracker.query(FIRST).isEmpty());
        verify(f.tracker, times(1)).acquire(eq(FIRST), any());
        verify(f.player, never()).getCamera();
        verify(f.server, never()).getPlayerList();
    }

    @Test
    void completelyUnprotectedChunkPublishesWithZeroInterests() {
        Fixture f = fixture();
        for (var section : f.sections) doReturn(Blocks.AIR.defaultBlockState()).when(section).getBlockState(anyInt(), anyInt(), anyInt());
        assertEquals(Result.COMPLETE, ensure(f));
        assertTrue(f.residency.baselineComplete());
        verify(f.tracker, never()).acquire(any(), any());
        for (var section : f.sections) verify(section, times(4096)).getBlockState(anyInt(), anyInt(), anyInt());
    }

    @Test
    void repeatedSuccessDoesNotScanOrAcquireAndCompletenessIsHistorical() {
        Fixture f = fixture();
        assertEquals(Result.COMPLETE, ensure(f));
        var before = ((BindingSuccess) binder(f.residency).bindCompleteInventory(-4, List.of(DIAMOND))).candidates().getFirst();
        f.tracker.observeTransition(FIRST, Optional.of(BlockIdentity.DIAMOND_ORE), Optional.of(BlockIdentity.GOLD_ORE));
        assertTrue(f.residency.baselineComplete());
        assertFalse(binder(f.residency).isCurrentBinding(before));
        assertEquals(Result.ALREADY_COMPLETE, ensure(f));
        verify(f.inventory, times(3)).inventory(any());
        verify(f.tracker, times(1)).acquire(eq(FIRST), any());
    }

    @Test
    void wrongThreadFailsBeforeOwnershipOrChunkLookup() {
        Fixture f = fixture();
        when(f.server.isSameThread()).thenReturn(false);
        clearInvocations(f.server);
        assertThrows(IllegalStateException.class, () -> ensure(f));
        verify((MinecraftRepresentationRuntimeAccess) f.server, never()).mundozAntiXray$representationRuntimeAttachment();
        verifyNoInteractions(f.inventory, f.tracker);
        verify(f.cache, never()).getChunkNow(anyInt(), anyInt());
    }

    @ParameterizedTest
    @ValueSource(strings = {"player", "residency", "missingResidency", "level", "chunkLevel", "chunkCoordinates", "root"})
    void exactOwnershipErrorsAreNotReadinessMisses(String mismatch) {
        Fixture f = fixture();
        switch (mismatch) {
            case "player" -> when(f.player.level()).thenReturn(mock(ServerLevel.class));
            case "residency" -> {
                var other = player(f.level);
                f.runtime.beginResidency(other, CHUNK);
                assertEquals(Result.OWNERSHIP_REVOKED, f.coordinator.ensureBaseline(f.level, other, f.residency, f.chunk));
                return;
            }
            case "missingResidency" -> f.runtime.endResidency(f.player, CHUNK);
            case "level" -> doReturn(Optional.empty()).when(f.root).findLevel(f.level);
            case "chunkLevel" -> when(f.chunk.getLevel()).thenReturn(mock(ServerLevel.class));
            case "chunkCoordinates" -> when(f.chunk.getPos()).thenReturn(new ChunkPos(3, -3));
            case "root" -> f.root.fail();
        }
        assertEquals(Result.OWNERSHIP_REVOKED, ensure(f));
        assertFalse(f.residency.baselineComplete());
        verifyNoInteractions(f.inventory);
        verify(f.tracker, never()).acquire(any(), any());
    }

    @Test
    void foreignServerRootIsNeverTraversedOrFailed() {
        Fixture f = fixture();
        var foreign = new MinecraftServerRepresentationRuntime(mock(MinecraftServer.class));
        var attachment = mock(MinecraftRepresentationRuntimeAttachment.class);
        when(attachment.snapshot()).thenReturn(new MinecraftRepresentationRuntimeAttachment.AttachmentSnapshot(
                MinecraftRepresentationRuntimeAttachment.State.ACTIVE, Optional.of(foreign)));
        when(((MinecraftRepresentationRuntimeAccess) f.server).mundozAntiXray$representationRuntimeAttachment()).thenReturn(attachment);
        assertThrows(IllegalStateException.class, () -> ensure(f));
        assertEquals(MinecraftServerRepresentationRuntime.State.ACTIVE, foreign.state());
        verifyNoInteractions(f.inventory);
    }

    @ParameterizedTest
    @EnumSource(FullChunkStatus.class)
    void fullEligibilityUsesMappedStatuses(FullChunkStatus status) {
        Fixture f = fixture();
        when(f.chunk.getFullStatus()).thenReturn(status);
        assertEquals(status == FullChunkStatus.INACCESSIBLE ? Result.NOT_READY : Result.COMPLETE, ensure(f));
        if (status == FullChunkStatus.INACCESSIBLE) {
            assertFalse(f.residency.baselineComplete());
            verifyNoInteractions(f.inventory);
            assertHealthy(f);
            when(f.chunk.getFullStatus()).thenReturn(FullChunkStatus.FULL);
            assertEquals(Result.COMPLETE, ensure(f));
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void detachedOrReplacedCandidateIsSideEffectFreeAndRetryable(boolean replaced) {
        Fixture f = fixture();
        when(f.cache.getChunkNow(CHUNK.x(), CHUNK.z())).thenReturn(replaced ? mock(LevelChunk.class) : null);
        assertEquals(Result.NOT_READY, ensure(f));
        assertFalse(f.residency.baselineComplete());
        verifyNoInteractions(f.inventory, f.tracker);
        assertHealthy(f);
        when(f.cache.getChunkNow(CHUNK.x(), CHUNK.z())).thenReturn(f.chunk);
        assertEquals(Result.COMPLETE, ensure(f));
    }

    @ParameterizedTest
    @ValueSource(strings = {"nullArray", "shortArray", "nullSlot", "minY", "height", "count", "roundTrip", "absoluteY", "slot"})
    void malformedLayoutCannotPublishOrAcquire(String malformed) {
        Fixture f = fixture();
        switch (malformed) {
            case "nullArray" -> when(f.chunk.getSections()).thenReturn(null);
            case "shortArray" -> when(f.chunk.getSections()).thenReturn(new LevelChunkSection[]{f.sections[0]});
            case "nullSlot" -> f.sections[2] = null;
            case "minY" -> when(f.chunk.getMinY()).thenReturn(-48);
            case "height" -> when(f.chunk.getHeight()).thenReturn(32);
            case "count" -> when(f.chunk.getSectionsCount()).thenReturn(4);
            case "roundTrip" -> when(f.level.getSectionIndexFromSectionY(-3)).thenReturn(0);
            case "absoluteY" -> when(f.level.getSectionYFromSectionIndex(1)).thenReturn(0);
            case "slot" -> when(f.chunk.getSection(1)).thenReturn(f.sections[0]);
        }
        assertEquals(Result.CHUNK_POISONED, ensure(f));
        assertFalse(f.residency.baselineComplete());
        assertEquals(MinecraftRepresentationResidency.State.VISIBLE_ONLY, f.residency.state());
        verify(f.tracker, never()).acquire(any(), any());
        verifyNoInteractions(f.inventory);
        assertHealthy(f);
    }

    @Test
    void laterSectionSetupFailureCleansOnlyThisResidencyAndPreservesAnotherInterest() {
        Fixture f = fixture();
        var otherPlayer = player(f.level);
        var other = f.runtime.beginResidency(otherPlayer, CHUNK);
        assertEquals(Result.COMPLETE, f.coordinator.ensureBaseline(f.level, otherPlayer, other, f.chunk));
        var otherBinding = ((BindingSuccess) binder(other).bindCompleteInventory(-4, List.of(DIAMOND))).candidates().getFirst();
        doThrow(new IllegalStateException("injected local inventory failure")).when(f.inventory).inventory(f.sections[2]);
        assertEquals(Result.VISIBLE_ONLY, ensure(f));
        assertFalse(f.residency.baselineComplete());
        assertEquals(MinecraftRepresentationResidency.State.VISIBLE_ONLY, f.residency.state());
        assertTrue(other.baselineComplete());
        assertTrue(binder(other).isCurrentBinding(otherBinding));
        verify(f.tracker, times(1)).release(FIRST);
        assertHealthy(f);
        assertEquals(Result.VISIBLE_ONLY, ensure(f));
        f.runtime.endResidency(otherPlayer, CHUNK);
        assertTrue(f.tracker.query(FIRST).isEmpty());
    }

    @Test
    void cleanupFailureRevokesAttachmentAndRetainsDiagnosticsWithoutRetry() {
        Fixture f = fixture();
        doThrow(new IllegalStateException("injected scan failure")).when(f.inventory).inventory(f.sections[2]);
        doThrow(new IllegalStateException("injected release failure")).when(f.tracker).release(FIRST);
        assertEquals(Result.OWNERSHIP_REVOKED, ensure(f));
        assertEquals(MinecraftRepresentationResidency.State.CLEANUP_FAILED, f.residency.state());
        assertEquals(1, f.runtime.failedResidencyCleanups().size());
        assertEquals(Result.OWNERSHIP_REVOKED, ensure(f));
        f.root.close();
        verify(f.tracker, times(1)).release(FIRST);
        assertFalse(f.residency.baselineComplete());
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void ambiguousAcquisitionNeverCompensatesAnotherResidencysInterest(boolean published) {
        Fixture f = fixture();
        var other = f.runtime.beginResidency(player(f.level), CHUNK);
        binder(other).bindCompleteInventory(-4, List.of(DIAMOND));
        var ownBinder = binder(f.residency);
        doAnswer(call -> {
            if (published) call.callRealMethod();
            throw new IllegalStateException("injected ambiguous acquisition");
        }).when(f.tracker).acquire(eq(FIRST), any());
        assertEquals(Result.OWNERSHIP_REVOKED, ensure(f));
        assertEquals(Optional.of(FIRST), ownBinder.ambiguousAcquisition());
        assertEquals(MinecraftRepresentationResidency.State.CLEANUP_FAILED, f.residency.state());
        // Only the other residency's known interest may be released by root cleanup.
        verify(f.tracker, times(1)).release(FIRST);
        assertEquals(published, f.tracker.query(FIRST).isPresent());
        assertEquals(Result.OWNERSHIP_REVOKED, ensure(f));
        verify(f.tracker, times(2)).acquire(eq(FIRST), any());
    }

    @Test
    void sharedInvalidationPoisonsAllContinuingResidencies() {
        Fixture f = fixture();
        var other = f.runtime.beginResidency(player(f.level), CHUNK);
        var old = ((BindingSuccess) binder(other).bindCompleteInventory(-4, List.of(DIAMOND))).candidates().getFirst();
        doAnswer(call -> {
            f.tracker.invalidateChunk(CHUNK);
            return call.callRealMethod();
        }).when(f.inventory).inventory(f.sections[2]);
        assertEquals(Result.CHUNK_POISONED, ensure(f));
        assertEquals(MinecraftRepresentationResidency.State.VISIBLE_ONLY, f.residency.state());
        assertEquals(MinecraftRepresentationResidency.State.VISIBLE_ONLY, other.state());
        assertFalse(f.residency.baselineComplete());
        assertHealthy(f);
        assertTrue(f.tracker.query(old.authoritativePosition()).isEmpty());
    }

    @Test
    void mismatchedAcquisitionUsesExistingFailedBinderEscalation() {
        Fixture f = fixture();
        var other = f.runtime.beginResidency(player(f.level), CHUNK);
        binder(other).bindCompleteInventory(-4, List.of(new MinecraftProtectedSectionCandidate(
                DIAMOND.position(), BlockIdentity.GOLD_ORE)));
        assertEquals(Result.OWNERSHIP_REVOKED, ensure(f));
        assertTrue(other.protectedState().isEmpty());
        assertEquals(MinecraftRepresentationResidency.State.CLEANUP_FAILED, f.residency.state());
        assertFalse(f.residency.baselineComplete());
    }

    @ParameterizedTest
    @ValueSource(strings = {"fullLoss", "candidateReplacement", "sectionReplacement", "remove", "removeReenter", "rootFailure", "attachmentFailure", "staleComponents"})
    void adversarialDriftBeforePublicationCannotPublish(String drift) {
        Fixture f = fixture();
        var captured = f.residency.protectedState().orElseThrow();
        doAnswer(call -> {
            Object result = call.callRealMethod();
            switch (drift) {
                case "fullLoss" -> new MinecraftRepresentationAvailabilityCoordinator().onFullStatusTransition(
                        f.level, CHUNK, FullChunkStatus.FULL, FullChunkStatus.INACCESSIBLE);
                case "candidateReplacement" -> when(f.cache.getChunkNow(CHUNK.x(), CHUNK.z())).thenReturn(mock(LevelChunk.class));
                case "sectionReplacement" -> f.sections[0] = mock(LevelChunkSection.class);
                case "remove" -> f.runtime.endResidency(f.player, CHUNK);
                case "removeReenter" -> {
                    f.runtime.endResidency(f.player, CHUNK);
                    f.runtime.beginResidency(f.player, CHUNK);
                }
                case "rootFailure" -> f.root.fail();
                case "attachmentFailure" -> f.attachment.fail();
                case "staleComponents" -> set(f.residency, "subjectBinder", new MinecraftResidencySubjectBinder(CHUNK, f.tracker));
            }
            return result;
        }).when(f.inventory).inventory(f.sections[2]);
        Result result = ensure(f);
        assertNotEquals(Result.COMPLETE, result);
        assertFalse(f.residency.baselineComplete());
        assertThrows(IllegalStateException.class, () -> f.runtime.publishBaseline(f.player, f.residency, captured));
        if (drift.equals("remove") || drift.equals("removeReenter")) {
            assertEquals(Result.RESIDENCY_ENDED, result);
            assertHealthy(f);
        }
        if (drift.equals("removeReenter")) assertFalse(f.runtime.findResidency(f.player, CHUNK).orElseThrow().baselineComplete());
    }

    @Test
    void fullStatusLossWithoutCallbackDuringAttemptStillPoisonsChunk() {
        Fixture f = fixture();
        doAnswer(call -> {
            when(f.chunk.getFullStatus()).thenReturn(FullChunkStatus.INACCESSIBLE);
            return call.callRealMethod();
        }).when(f.inventory).inventory(f.sections[2]);
        assertEquals(Result.CHUNK_POISONED, ensure(f));
        when(f.chunk.getFullStatus()).thenReturn(FullChunkStatus.FULL);
        assertEquals(Result.VISIBLE_ONLY, ensure(f));
        assertFalse(f.residency.baselineComplete());
    }

    @Test
    void successfulBaselineLossReclaimAndGenuineReentry() {
        Fixture f = fixture();
        assertEquals(Result.COMPLETE, ensure(f));
        new MinecraftRepresentationAvailabilityCoordinator().onFullStatusTransition(
                f.level, CHUNK, FullChunkStatus.FULL, FullChunkStatus.INACCESSIBLE);
        assertFalse(f.residency.baselineComplete());
        assertEquals(Result.VISIBLE_ONLY, ensure(f));
        new MinecraftRepresentationAvailabilityCoordinator().onFullStatusTransition(
                f.level, CHUNK, FullChunkStatus.INACCESSIBLE, FullChunkStatus.FULL);
        assertEquals(Result.VISIBLE_ONLY, ensure(f));
        f.runtime.endResidency(f.player, CHUNK);
        var fresh = f.runtime.beginResidency(f.player, CHUNK);
        assertNotSame(f.residency, fresh);
        assertFalse(fresh.baselineComplete());
        assertEquals(Result.COMPLETE, f.coordinator.ensureBaseline(f.level, f.player, fresh, f.chunk));
        assertTrue(fresh.baselineComplete());
    }

    @Test
    void playersShareTokensButNotSubjectsOrDisclosureAndCloseIndependently() {
        Fixture f = fixture();
        var secondPlayer = player(f.level);
        var second = f.runtime.beginResidency(secondPlayer, CHUNK);
        assertEquals(Result.COMPLETE, ensure(f));
        assertEquals(Result.COMPLETE, f.coordinator.ensureBaseline(f.level, secondPlayer, second, f.chunk));
        var firstState = f.residency.protectedState().orElseThrow();
        var secondState = second.protectedState().orElseThrow();
        var firstBinding = ((BindingSuccess) firstState.subjectBinder().bindCompleteInventory(-4, List.of(DIAMOND))).candidates().getFirst();
        var secondBinding = ((BindingSuccess) secondState.subjectBinder().bindCompleteInventory(-4, List.of(DIAMOND))).candidates().getFirst();
        assertSame(firstBinding.occurrenceToken(), secondBinding.occurrenceToken());
        assertNotSame(firstBinding.subject(), secondBinding.subject());
        assertNotSame(firstState.disclosureLifecycle(), secondState.disclosureLifecycle());
        verify(f.tracker, times(2)).acquire(eq(FIRST), any());
        f.runtime.endResidency(f.player, CHUNK);
        assertTrue(secondState.subjectBinder().isCurrentBinding(secondBinding));
        f.runtime.endResidency(secondPlayer, CHUNK);
        assertTrue(f.tracker.query(FIRST).isEmpty());
    }

    @Test
    void nestedAttemptAcrossCoordinatorInstancesDoesNotAcquireTwice() {
        Fixture f = fixture();
        var otherCoordinator = new MinecraftResidencyBaselineCoordinator(f.inventory);
        doAnswer(call -> {
            assertEquals(Result.IN_PROGRESS, otherCoordinator.ensureBaseline(f.level, f.player, f.residency, f.chunk));
            return call.callRealMethod();
        }).when(f.inventory).inventory(f.sections[0]);
        assertEquals(Result.COMPLETE, ensure(f));
        verify(f.tracker, times(1)).acquire(eq(FIRST), any());
    }

    @Test
    void fatalErrorEscapesWithoutRecoverableConversion() {
        Fixture f = fixture();
        var fatal = new AssertionError("injected fatal inventory failure");
        doThrow(fatal).when(f.inventory).inventory(f.sections[2]);
        assertSame(fatal, assertThrows(AssertionError.class, () -> ensure(f)));
        assertFalse(f.residency.baselineComplete());
    }

    @Test
    void lastBindingQueryCannotPublishThroughRevokedOwnership() throws Exception {
        Fixture f = fixture();
        var binder = spy(binder(f.residency));
        set(f.residency, "subjectBinder", binder);
        AtomicInteger checked = new AtomicInteger();
        doAnswer(call -> {
            boolean current = (boolean) call.callRealMethod();
            if (checked.incrementAndGet() == 2) f.attachment.fail();
            return current;
        }).when(binder).isCurrentBinding(any());
        assertEquals(Result.OWNERSHIP_REVOKED, ensure(f));
        assertFalse(f.residency.baselineComplete());
        assertEquals(MinecraftServerRepresentationRuntime.State.FAILED, f.root.state());
    }

    @Test
    void missingOwnedWatchBeforePublicationEscalatesInsteadOfLocalContainment() {
        Fixture f = fixture();
        doAnswer(call -> {
            f.tracker.release(FIRST);
            return call.callRealMethod();
        }).when(f.inventory).inventory(f.sections[2]);
        assertEquals(Result.OWNERSHIP_REVOKED, ensure(f));
        assertFalse(f.residency.baselineComplete());
        assertEquals(MinecraftRepresentationRuntimeAttachment.State.FAILED, f.attachment.snapshot().state());
    }

    @Test
    void knownAcquisitionUnwindInLaterSectionRemainsResidencyLocal() {
        Fixture f = fixture();
        AtomicInteger subjects = new AtomicInteger();
        try (var creation = mockStatic(com.amadeu.mundozantixray.domain.model.AuthoritativeInformationSubject.class,
                CALLS_REAL_METHODS)) {
            creation.when(com.amadeu.mundozantixray.domain.model.AuthoritativeInformationSubject::create)
                    .thenAnswer(call -> {
                        if (subjects.incrementAndGet() == 2) throw new IllegalStateException("injected later subject failure");
                        return call.callRealMethod();
                    });
            assertEquals(Result.VISIBLE_ONLY, ensure(f));
        }
        assertHealthy(f);
        assertFalse(f.residency.baselineComplete());
        assertTrue(f.tracker.query(FIRST).isEmpty());
        var later = new BlockPos(33, -30, -45);
        assertTrue(f.tracker.query(later).isEmpty());
        verify(f.tracker, times(1)).release(FIRST);
        verify(f.tracker, times(1)).release(later);
    }

    private static Result ensure(Fixture f) {
        return f.coordinator.ensureBaseline(f.level, f.player, f.residency, f.chunk);
    }

    private static MinecraftResidencySubjectBinder binder(MinecraftRepresentationResidency residency) {
        return residency.protectedState().orElseThrow().subjectBinder();
    }

    private static ServerPlayer player(ServerLevel level) {
        var player = mock(ServerPlayer.class);
        when(player.level()).thenReturn(level);
        return player;
    }

    private static void set(Object target, String field, Object value) throws Exception {
        Field declared = target.getClass().getDeclaredField(field);
        declared.setAccessible(true);
        declared.set(target, value);
    }

    private static Fixture fixture() {
        try {
            var server = mock(MinecraftServer.class, withSettings().extraInterfaces(MinecraftRepresentationRuntimeAccess.class));
            when(server.isSameThread()).thenReturn(true);
            var level = mock(ServerLevel.class);
            when(level.getServer()).thenReturn(server);
            var cache = mock(ServerChunkCache.class);
            when(level.getChunkSource()).thenReturn(cache);
            var attachment = new MinecraftRepresentationRuntimeAttachment(server);
            when(((MinecraftRepresentationRuntimeAccess) server).mundozAntiXray$representationRuntimeAttachment()).thenReturn(attachment);
            var root = spy(new MinecraftServerRepresentationRuntime(server));
            var runtime = root.registerLevel(level);
            var tracker = spy(new MinecraftAuthoritativeOccurrenceTracker());
            set(runtime, "occurrenceTracker", tracker);
            set(runtime.activeMutationObserver().orElseThrow(), "occurrenceTracker", tracker);
            attachment.beginStarting(root);
            attachment.activate();
            var player = player(level);
            var residency = runtime.beginResidency(player, CHUNK);
            var sections = new LevelChunkSection[3];
            for (int index = 0; index < sections.length; index++) {
                sections[index] = mock(LevelChunkSection.class);
                when(sections[index].getBlockState(anyInt(), anyInt(), anyInt())).thenReturn(Blocks.AIR.defaultBlockState());
                if (index != 1) when(sections[index].getBlockState(1, 2, 3)).thenReturn(Blocks.DIAMOND_ORE.defaultBlockState());
            }
            var chunk = mock(LevelChunk.class);
            when(chunk.getLevel()).thenReturn(level);
            when(chunk.getPos()).thenReturn(CHUNK);
            when(chunk.getSections()).thenReturn(sections);
            when(chunk.getSection(anyInt())).thenAnswer(call -> sections[call.getArgument(0, Integer.class)]);
            when(chunk.getFullStatus()).thenReturn(FullChunkStatus.FULL);
            when(cache.getChunkNow(CHUNK.x(), CHUNK.z())).thenReturn(chunk);
            height(level);
            height(chunk);
            var inventory = spy(new MinecraftProtectedSectionCandidateInventory(new ProtectionEvaluationService(
                    new DefaultProtectionPolicy(new DefaultBlockProtectionRule()))));
            return new Fixture(server, level, player, cache, chunk, sections, attachment, root, runtime,
                    residency, tracker, inventory, new MinecraftResidencyBaselineCoordinator(inventory));
        } catch (Exception failure) {
            throw new AssertionError(failure);
        }
    }

    private static void height(LevelHeightAccessor height) {
        when(height.getMinY()).thenReturn(-64);
        when(height.getHeight()).thenReturn(48);
        when(height.getMaxY()).thenCallRealMethod();
        when(height.getMinSectionY()).thenCallRealMethod();
        when(height.getMaxSectionY()).thenCallRealMethod();
        when(height.getSectionsCount()).thenCallRealMethod();
        when(height.getSectionYFromSectionIndex(anyInt())).thenCallRealMethod();
        when(height.getSectionIndexFromSectionY(anyInt())).thenCallRealMethod();
        when(height.getSectionIndex(anyInt())).thenCallRealMethod();
        when(height.isOutsideBuildHeight(anyInt())).thenCallRealMethod();
    }

    private static void assertHealthy(Fixture f) {
        assertEquals(MinecraftRepresentationRuntimeAttachment.State.ACTIVE, f.attachment.snapshot().state());
        assertEquals(MinecraftServerRepresentationRuntime.State.ACTIVE, f.root.state());
        assertEquals(MinecraftServerLevelRepresentationRuntime.State.ACTIVE, f.runtime.state());
    }

    private record Fixture(MinecraftServer server, ServerLevel level, ServerPlayer player, ServerChunkCache cache,
                           LevelChunk chunk, LevelChunkSection[] sections, MinecraftRepresentationRuntimeAttachment attachment,
                           MinecraftServerRepresentationRuntime root, MinecraftServerLevelRepresentationRuntime runtime,
                           MinecraftRepresentationResidency residency, MinecraftAuthoritativeOccurrenceTracker tracker,
                           MinecraftProtectedSectionCandidateInventory inventory, MinecraftResidencyBaselineCoordinator coordinator) {}
}
