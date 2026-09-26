package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment;

import com.amadeu.mundozantixray.domain.model.BlockIdentity;
import com.amadeu.mundozantixray.infrastructure.minecraft.adapter.MinecraftProtectedSectionCandidate;
import com.amadeu.mundozantixray.infrastructure.minecraft.adapter.MinecraftSectionBlockPosition;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftRepresentationRuntimeAttachment.AttachmentSnapshot;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftRepresentationRuntimeAttachment.State;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.binding.MinecraftResidencySubjectBinder;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftRepresentationResidency;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftServerLevelRepresentationRuntime;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftServerRepresentationRuntime;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.LevelChunk;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.MockedConstruction;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftRepresentationResidency.CorrectionObligation.Scope.*;
import static com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftRepresentationTrackingAdapter.Result.ACCEPTED;
import static com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftRepresentationTrackingAdapter.Result.INACTIVE;
import static com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftRepresentationTrackingAdapter.Result.OWNERSHIP_REVOKED;
import static com.amadeu.mundozantixray.infrastructure.minecraft.runtime.mutation.MinecraftServerLevelAuthoritativeMutationObserver.ObservationResult.UNWATCHED;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

class MinecraftRepresentationTrackingAdapterTest {
    static {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static final ChunkPos CHUNK = new ChunkPos(2, -3);
    private static final ChunkPos OTHER_CHUNK = new ChunkPos(3, -3);
    private static final MinecraftProtectedSectionCandidate DIAMOND =
            new MinecraftProtectedSectionCandidate(new MinecraftSectionBlockPosition(1, 2, 3),
                    BlockIdentity.DIAMOND_ORE);
    private final MinecraftRepresentationTrackingAdapter adapter =
            new MinecraftRepresentationTrackingAdapter();

    @Test
    void activeEntryCreatesExactResidencyWithoutWorldReadsOrWatchAcquisition() {
        Fixture fixture = activeFixture();

        fixture.player.connection = mock(ServerGamePacketListenerImpl.class);
        assertEquals(ACCEPTED, add(fixture));

        MinecraftRepresentationResidency residency = residency(fixture);
        assertEquals(MinecraftRepresentationResidency.State.OPEN_PROTECTED, residency.state());
        assertTrue(residency.protectedState().isPresent());
        assertHealthy(fixture);
        verifyNoInteractions(fixture.player.connection);
        verify(fixture.player, never()).getUUID();
        verify(fixture.level, never()).getChunkSource();
        LevelChunk authoritativeChunk = mock(LevelChunk.class);
        when(authoritativeChunk.getLevel()).thenReturn(fixture.level);
        when(authoritativeChunk.getPos()).thenReturn(CHUNK);
        assertEquals(UNWATCHED, fixture.runtime.activeMutationObserver().orElseThrow().observeTransition(
                authoritativeChunk, new BlockPos(CHUNK.getBlockX(1), 66, CHUNK.getBlockZ(3)),
                Blocks.DIAMOND_ORE.defaultBlockState(), Blocks.AIR.defaultBlockState()));
    }

    @Test
    void removalClosesOnlyExactResidencyAndOtherOwnershipRemainsHealthy() {
        Fixture fixture = activeFixture();
        assertEquals(ACCEPTED, add(fixture));
        MinecraftRepresentationResidency removed = residency(fixture);
        MinecraftRepresentationResidency other = fixture.runtime.beginResidency(fixture.player, OTHER_CHUNK);
        ServerPlayer otherPlayer = player(fixture.level);
        MinecraftRepresentationResidency otherOwner = fixture.runtime.beginResidency(otherPlayer, CHUNK);

        assertEquals(ACCEPTED, remove(fixture));

        assertEquals(MinecraftRepresentationResidency.State.CLOSED, removed.state());
        assertTrue(removed.protectedState().isEmpty());
        assertTrue(fixture.runtime.findResidency(fixture.player, CHUNK).isEmpty());
        assertSame(other, fixture.runtime.findResidency(fixture.player, OTHER_CHUNK).orElseThrow());
        assertSame(otherOwner, fixture.runtime.findResidency(otherPlayer, CHUNK).orElseThrow());
        assertHealthy(fixture);
    }

    @Test
    void normalExitReleasesBoundWatchWithoutFailingLevel() {
        Fixture fixture = activeFixture();
        add(fixture);
        MinecraftResidencySubjectBinder binder = binder(residency(fixture));
        assertInstanceOf(MinecraftResidencySubjectBinder.BindingSuccess.class,
                binder.bindCompleteInventory(4, List.of(DIAMOND)));

        assertEquals(ACCEPTED, remove(fixture));

        assertEquals(MinecraftResidencySubjectBinder.State.CLOSED, binder.state());
        assertTrue(fixture.runtime.failedResidencyCleanups().isEmpty());
        assertHealthy(fixture);
    }

    @Test
    void realExitThenReentryCreatesNewResidency() {
        Fixture fixture = activeFixture();
        add(fixture);
        MinecraftRepresentationResidency old = residency(fixture);
        fixture.runtime.requireWholeChunkCorrection(fixture.player, old);
        remove(fixture);
        assertEquals(ACCEPTED, add(fixture));
        assertNotSame(old, residency(fixture));
        assertEquals(ENDED, old.correctionObligation().scope());
        assertEquals(NONE, residency(fixture).correctionObligation().scope());
        assertEquals(MinecraftRepresentationResidency.State.CLOSED, old.state());
    }

    @Test
    void sameUuidDifferentPlayerObjectsNeverAliasOrUseUuidLookup() {
        Fixture fixture = activeFixture();
        ServerPlayer replacement = player(fixture.level);
        UUID uuid = UUID.randomUUID();
        when(fixture.player.getUUID()).thenReturn(uuid);
        when(replacement.getUUID()).thenReturn(uuid);
        add(fixture);
        MinecraftRepresentationResidency original = residency(fixture);

        assertEquals(ACCEPTED, adapter.onTrackingAdded(fixture.level, replacement, CHUNK));
        MinecraftRepresentationResidency newer = fixture.runtime.findResidency(replacement, CHUNK).orElseThrow();
        assertNotSame(original, newer);
        assertEquals(ACCEPTED, adapter.onTrackingRemoved(fixture.level, replacement, CHUNK));
        assertSame(original, residency(fixture));
        verify(fixture.player, never()).getUUID();
        verify(replacement, never()).getUUID();
    }

    @Test
    void sameCoordinatesInDifferentExactLevelsNeverAlias() {
        Fixture fixture = activeFixture();
        ServerLevel destination = level(fixture.server);
        MinecraftServerLevelRepresentationRuntime destinationRuntime = fixture.root.registerLevel(destination);
        add(fixture);
        MinecraftRepresentationResidency old = residency(fixture);
        when(fixture.player.level()).thenReturn(destination);

        assertEquals(ACCEPTED, adapter.onTrackingAdded(destination, fixture.player, CHUNK));
        assertNotSame(old, destinationRuntime.findResidency(fixture.player, CHUNK).orElseThrow());
        assertSame(old, residency(fixture));
        verify(destination, never()).dimension();
        verify(fixture.level, never()).dimension();
    }

    @Test
    void adapterResolvesEachServerIndependentlyAndNeverCachesOwnership() {
        Fixture first = activeFixture();
        Fixture second = activeFixture();
        add(first);
        add(second);
        MinecraftRepresentationResidency unaffected = residency(second);
        assertEquals(OWNERSHIP_REVOKED, add(first));
        assertEquals(ACCEPTED, remove(second));
        assertEquals(MinecraftRepresentationResidency.State.CLOSED, unaffected.state());
        assertHealthy(second);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void deliberatelyInactiveIsExplicitAndDoesNotConstructOwnership(boolean added) {
        Fixture fixture = fixture(State.INACTIVE);
        assertEquals(INACTIVE, call(fixture, added));
        assertEquals(State.INACTIVE, fixture.attachment.snapshot().state());
        assertTrue(fixture.attachment.snapshot().diagnosticRoot().isEmpty());
        verifyNoInteractions(fixture.root);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void startingTrackingPermanentlyFailsPartialOwnership(boolean added) {
        Fixture fixture = fixture(State.STARTING);
        assertEquals(OWNERSHIP_REVOKED, call(fixture, added));
        assertFailed(fixture);
        assertTrue(fixture.runtime.findResidency(fixture.player, CHUNK).isEmpty());
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void unavailableOperationalRootIsNotDisabledAndRetainsDiagnosticRoot(boolean added) {
        Fixture fixture = activeFixture();
        AttachmentSnapshot current = fixture.attachment.snapshot();
        AttachmentSnapshot unavailable = mock(AttachmentSnapshot.class);
        when(unavailable.state()).thenReturn(State.ACTIVE);
        when(unavailable.diagnosticRoot()).thenReturn(Optional.of(fixture.root));
        when(unavailable.operationalRoot()).thenReturn(Optional.empty());
        doReturn(unavailable, current).when(fixture.attachment).snapshot();

        assertEquals(OWNERSHIP_REVOKED, call(fixture, added));

        doCallRealMethod().when(fixture.attachment).snapshot();
        assertFailed(fixture);
        assertTrue(fixture.runtime.findResidency(fixture.player, CHUNK).isEmpty());
    }

    @Test
    void missingRootCannotOccurInRealActiveSnapshotAndBrokenAccessStillRevokesAttachment() {
        assertThrows(IllegalArgumentException.class,
                () -> new AttachmentSnapshot(State.ACTIVE, Optional.empty()));
        Fixture fixture = activeFixture();
        AttachmentSnapshot current = fixture.attachment.snapshot();
        AttachmentSnapshot unavailable = mock(AttachmentSnapshot.class);
        when(unavailable.state()).thenReturn(State.ACTIVE);
        when(unavailable.diagnosticRoot()).thenReturn(Optional.empty());
        doReturn(unavailable, current).when(fixture.attachment).snapshot();

        assertEquals(OWNERSHIP_REVOKED, add(fixture));

        doCallRealMethod().when(fixture.attachment).snapshot();
        assertEquals(State.FAILED, fixture.attachment.snapshot().state());
        assertTrue(fixture.attachment.snapshot().operationalRoot().isEmpty());
        assertSame(fixture.root, fixture.attachment.snapshot().diagnosticRoot().orElseThrow());
        verify(fixture.root, never()).registerLevel(any());
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void activeAttachmentDoesNotMakeFailedRootOperational(boolean added) {
        Fixture fixture = activeFixture();
        fixture.root.fail();
        assertEquals(State.ACTIVE, fixture.attachment.snapshot().state());
        assertEquals(OWNERSHIP_REVOKED, call(fixture, added));
        assertFailed(fixture);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void closedRootIsNotReplacedOrNormalizedToActive(boolean added) {
        Fixture fixture = activeFixture();
        fixture.root.close();
        assertEquals(OWNERSHIP_REVOKED, call(fixture, added));
        assertEquals(State.FAILED, fixture.attachment.snapshot().state());
        assertSame(fixture.root, fixture.attachment.snapshot().diagnosticRoot().orElseThrow());
        assertEquals(MinecraftServerRepresentationRuntime.State.CLOSED, fixture.root.state());
        assertTrue(fixture.root.registeredLevels().isEmpty());
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void missingExactLevelFailsWithoutRegisteringReplacement(boolean added) {
        Fixture fixture = activeFixture();
        fixture.root.removeLevel(fixture.level);
        assertEquals(OWNERSHIP_REVOKED, call(fixture, added));
        assertEquals(State.FAILED, fixture.attachment.snapshot().state());
        assertEquals(MinecraftServerRepresentationRuntime.State.FAILED, fixture.root.state());
        assertTrue(fixture.root.findLevel(fixture.level).isEmpty());
        verify(fixture.root, never()).registerLevel(any());
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void failedLevelEscalatesEvenWhenAttachmentAndRootWereActive(boolean added) {
        Fixture fixture = activeFixture();
        fixture.runtime.fail();
        assertEquals(State.ACTIVE, fixture.attachment.snapshot().state());
        assertEquals(MinecraftServerRepresentationRuntime.State.ACTIVE, fixture.root.state());
        assertEquals(OWNERSHIP_REVOKED, call(fixture, added));
        assertFailed(fixture);
        assertSame(fixture.runtime, fixture.root.failedLevelRuntimes().getFirst());
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void closedLevelIsNotReplaced(boolean added) {
        Fixture fixture = activeFixture();
        fixture.runtime.close();
        assertEquals(OWNERSHIP_REVOKED, call(fixture, added));
        assertEquals(State.FAILED, fixture.attachment.snapshot().state());
        assertEquals(MinecraftServerRepresentationRuntime.State.FAILED, fixture.root.state());
        assertEquals(MinecraftServerLevelRepresentationRuntime.State.CLOSED, fixture.runtime.state());
        assertSame(fixture.runtime, fixture.root.findLevel(fixture.level).orElseThrow());
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void wrongPlayerLevelFailsSuppliedScopeWithoutFollowingPlayer(boolean added) {
        Fixture fixture = activeFixture();
        add(fixture);
        MinecraftRepresentationResidency original = residency(fixture);
        Fixture foreign = activeFixture();
        add(foreign);
        MinecraftRepresentationResidency unaffected = residency(foreign);
        when(fixture.player.level()).thenReturn(foreign.level);

        assertEquals(OWNERSHIP_REVOKED, call(fixture, added));

        assertFailed(fixture);
        assertSame(original, residency(fixture));
        assertTrue(original.protectedState().isEmpty());
        assertHealthy(foreign);
        assertSame(unaffected, residency(foreign));
    }

    @Test
    void foreignAttachmentFromBrokenAccessorIsNeverTraversedOrFailed() {
        Fixture fixture = activeFixture();
        Fixture foreign = activeFixture();
        when(((MinecraftRepresentationRuntimeAccess) fixture.server)
                .mundozAntiXray$representationRuntimeAttachment()).thenReturn(foreign.attachment);

        assertThrows(IllegalStateException.class, () -> add(fixture));
        assertThrows(IllegalStateException.class, () -> remove(fixture));

        verify(foreign.root, never()).findLevel(any());
        verify(foreign.root, never()).fail();
        verify(foreign.attachment, never()).fail();
        assertHealthy(foreign);
        assertHealthy(fixture);
    }

    @Test
    void duplicateAdditionRevokesButNeverReplacesContinuingHistory() {
        Fixture fixture = activeFixture();
        add(fixture);
        MinecraftRepresentationResidency original = residency(fixture);
        Object disclosure = original.protectedState().orElseThrow().disclosureLifecycle();
        assertSame(disclosure, residency(fixture).protectedState().orElseThrow().disclosureLifecycle());

        assertEquals(OWNERSHIP_REVOKED, add(fixture));

        assertFailed(fixture);
        assertSame(original, residency(fixture));
        assertEquals(MinecraftRepresentationResidency.State.VISIBLE_ONLY, original.state());
        assertTrue(original.protectedState().isEmpty());
        assertEquals(OWNERSHIP_REVOKED, add(fixture));
        assertSame(original, residency(fixture));
    }

    @Test
    void residencyConstructionFailureRevokesWithoutReplacement() {
        Fixture fixture = activeFixture();
        try (MockedConstruction<MinecraftRepresentationResidency> construction = mockConstruction(
                MinecraftRepresentationResidency.class,
                (residency, context) -> { throw new IllegalStateException("creation failed"); })) {
            assertEquals(OWNERSHIP_REVOKED, add(fixture));
            assertFailed(fixture);
            assertTrue(fixture.runtime.findResidency(fixture.player, CHUNK).isEmpty());
        }
    }

    @Test
    void missingActiveResidencyIsAnOrderingFailureNotIdempotentSuccess() {
        Fixture fixture = activeFixture();
        assertEquals(OWNERSHIP_REVOKED, remove(fixture));
        assertFailed(fixture);
        assertTrue(fixture.runtime.findResidency(fixture.player, CHUNK).isEmpty());
    }

    @Test
    void duplicateHealthyRemovalFailsConservatively() {
        Fixture fixture = activeFixture();
        add(fixture);
        assertEquals(ACCEPTED, remove(fixture));
        assertEquals(OWNERSHIP_REVOKED, remove(fixture));
        assertFailed(fixture);
    }

    @Test
    void binderCleanupFailureRetainsDiagnosticAndRevokesEveryLayer() {
        Fixture fixture = activeFixture();
        add(fixture);
        MinecraftRepresentationResidency failed = residency(fixture);
        failBinder(fixture, failed);

        assertEquals(OWNERSHIP_REVOKED, remove(fixture));

        assertFailed(fixture);
        assertTrue(fixture.runtime.findResidency(fixture.player, CHUNK).isEmpty());
        assertEquals(MinecraftRepresentationResidency.State.CLEANUP_FAILED, failed.state());
        assertSame(failed, fixture.runtime.failedResidencyCleanups().getFirst().residency());
        assertSame(fixture.player, fixture.runtime.failedResidencyCleanups().getFirst().player());
        assertSame(fixture.runtime, fixture.root.failedLevelRuntimes().getFirst());
        assertEquals(1, failed.cleanupFailure().orElseThrow().cleanupAttempts());
        assertEquals(OWNERSHIP_REVOKED, remove(fixture));
        assertEquals(1, failed.cleanupFailure().orElseThrow().cleanupAttempts());
        assertEquals(1, fixture.runtime.failedResidencyCleanups().size());
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void rootFailureDuringOperationIsDetectedBeforeAcceptance(boolean added) {
        Fixture fixture = activeFixture();
        if (!added) add(fixture);
        when(fixture.root.state()).thenCallRealMethod().thenAnswer(invocation -> {
            fixture.root.fail();
            return invocation.callRealMethod();
        });
        assertEquals(OWNERSHIP_REVOKED, call(fixture, added));
        assertFailed(fixture);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void levelFailureDuringOperationEscalatesBeforeAcceptance(boolean added) {
        Fixture fixture = activeFixture();
        if (!added) add(fixture);
        when(fixture.root.state()).thenCallRealMethod().thenAnswer(invocation -> {
            fixture.runtime.fail();
            return invocation.callRealMethod();
        });
        assertEquals(OWNERSHIP_REVOKED, call(fixture, added));
        assertFailed(fixture);
    }

    @Test
    void revocationPrecedesFailureCleanupEvenWhenRootFailThrows() {
        Fixture fixture = activeFixture();
        doAnswer(invocation -> {
            assertEquals(State.FAILED, fixture.attachment.snapshot().state());
            assertTrue(fixture.attachment.snapshot().operationalRoot().isEmpty());
            invocation.callRealMethod();
            throw new IllegalStateException("cleanup failure after revocation");
        }).when(fixture.root).fail();
        assertEquals(OWNERSHIP_REVOKED, remove(fixture));
        assertFailed(fixture);
    }

    @Test
    void stoppingAfterRootCleanupAcceptsEmptyTeardownWithoutInventingFailure() {
        Fixture fixture = activeFixture();
        add(fixture);
        MinecraftRepresentationResidency old = residency(fixture);
        new MinecraftServerRepresentationLifecycleCoordinator().onServerStopping(fixture.server);

        assertEquals(OWNERSHIP_REVOKED, remove(fixture));
        assertEquals(OWNERSHIP_REVOKED, remove(fixture));
        assertEquals(OWNERSHIP_REVOKED, add(fixture));
        assertEquals(State.STOPPING, fixture.attachment.snapshot().state());
        assertEquals(MinecraftServerRepresentationRuntime.State.CLOSED, fixture.root.state());
        assertEquals(MinecraftRepresentationResidency.State.CLOSED, old.state());
        assertTrue(fixture.root.registeredLevels().isEmpty());
    }

    @Test
    void stoppingWithRemainingOwnershipEndsOnlyExactResidencyOnce() {
        Fixture fixture = activeFixture();
        add(fixture);
        MinecraftRepresentationResidency old = residency(fixture);
        MinecraftRepresentationResidency remaining = fixture.runtime.beginResidency(fixture.player, OTHER_CHUNK);
        fixture.attachment.beginStopping();

        assertEquals(OWNERSHIP_REVOKED, remove(fixture));
        assertEquals(OWNERSHIP_REVOKED, remove(fixture));
        assertEquals(MinecraftRepresentationResidency.State.CLOSED, old.state());
        assertSame(remaining, fixture.runtime.findResidency(fixture.player, OTHER_CHUNK).orElseThrow());
        assertEquals(State.STOPPING, fixture.attachment.snapshot().state());
        verify(fixture.root, never()).fail();
    }

    @Test
    void stoppingCleanupFailureEscalatesAndDoesNotNormalizeDiagnostics() {
        Fixture fixture = activeFixture();
        add(fixture);
        MinecraftRepresentationResidency failed = residency(fixture);
        failBinder(fixture, failed);
        fixture.attachment.beginStopping();

        assertEquals(OWNERSHIP_REVOKED, remove(fixture));

        assertFailed(fixture);
        assertEquals(MinecraftRepresentationResidency.State.CLEANUP_FAILED, failed.state());
        assertEquals(1, failed.cleanupFailure().orElseThrow().cleanupAttempts());
    }

    @Test
    void failedTeardownCanUseExactOldLevelAfterPlayerMovedAndNeverCreates() {
        Fixture fixture = activeFixture();
        add(fixture);
        MinecraftRepresentationResidency old = residency(fixture);
        fixture.attachment.fail();
        fixture.root.fail();
        ServerLevel destination = level(fixture.server);
        when(fixture.player.level()).thenReturn(destination);

        assertEquals(OWNERSHIP_REVOKED, remove(fixture));
        assertEquals(OWNERSHIP_REVOKED, remove(fixture));
        assertEquals(OWNERSHIP_REVOKED, add(fixture));
        assertTrue(fixture.runtime.findResidency(fixture.player, CHUNK).isEmpty());
        assertEquals(MinecraftRepresentationResidency.State.CLOSED, old.state());
        assertFailed(fixture);
    }

    @Test
    void failedAttachmentWithStillActiveRootRevokesExistingProtectedState() {
        Fixture fixture = activeFixture();
        add(fixture);
        MinecraftRepresentationResidency old = residency(fixture);
        fixture.attachment.fail();

        assertEquals(OWNERSHIP_REVOKED, add(fixture));

        assertFailed(fixture);
        assertSame(old, residency(fixture));
        assertEquals(MinecraftRepresentationResidency.State.VISIBLE_ONLY, old.state());
    }

    @Test
    void failedTeardownAfterRootClosedKeepsFailureAndEmptyOwnership() {
        Fixture fixture = activeFixture();
        add(fixture);
        failBinder(fixture, residency(fixture));
        remove(fixture);
        fixture.root.close();
        assertEquals(OWNERSHIP_REVOKED, remove(fixture));
        assertEquals(State.FAILED, fixture.attachment.snapshot().state());
        assertEquals(MinecraftServerRepresentationRuntime.State.FAILED, fixture.root.state());
        assertTrue(fixture.root.findLevel(fixture.level).isEmpty());
        assertEquals(1, fixture.root.failedLevelRuntimes().size());
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void stoppedIsRevokedAndNeverReattaches(boolean added) {
        Fixture fixture = activeFixture();
        MinecraftServerRepresentationLifecycleCoordinator coordinator =
                new MinecraftServerRepresentationLifecycleCoordinator();
        coordinator.onServerStopping(fixture.server);
        coordinator.onServerStopped(fixture.server);
        assertEquals(OWNERSHIP_REVOKED, call(fixture, added));
        assertEquals(State.STOPPED, fixture.attachment.snapshot().state());
        assertTrue(fixture.attachment.snapshot().diagnosticRoot().isEmpty());
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void wrongThreadNeverReadsAttachmentOrMutatesOwnership(boolean added) {
        Fixture fixture = activeFixture();
        add(fixture);
        MinecraftRepresentationResidency original = residency(fixture);
        clearInvocations(fixture.server, fixture.attachment, fixture.root);
        when(fixture.server.isSameThread()).thenReturn(false);

        assertThrows(IllegalStateException.class, () -> call(fixture, added));

        verify((MinecraftRepresentationRuntimeAccess) fixture.server, never())
                .mundozAntiXray$representationRuntimeAttachment();
        verifyNoInteractions(fixture.attachment, fixture.root);
        when(fixture.server.isSameThread()).thenReturn(true);
        assertSame(original, residency(fixture));
        assertEquals(MinecraftRepresentationResidency.State.OPEN_PROTECTED, original.state());
        assertHealthy(fixture);
    }

    @Test
    void missingAccessorAndNullArgumentsPropagateExecutionContractFailures() {
        Fixture fixture = activeFixture();
        MinecraftServer uninstrumented = mock(MinecraftServer.class);
        when(uninstrumented.isSameThread()).thenReturn(true);
        assertThrows(IllegalStateException.class,
                () -> adapter.onTrackingAdded(level(uninstrumented), fixture.player, CHUNK));
        assertThrows(NullPointerException.class,
                () -> adapter.onTrackingAdded(null, fixture.player, CHUNK));
        assertThrows(NullPointerException.class,
                () -> adapter.onTrackingAdded(fixture.level, null, CHUNK));
        assertThrows(NullPointerException.class,
                () -> adapter.onTrackingRemoved(fixture.level, fixture.player, null));
        assertHealthy(fixture);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void invalidChunkRevokesActiveOwnershipWithoutCreatingHistory(boolean added) {
        Fixture fixture = activeFixture();
        ChunkPos invalid = new ChunkPos(Integer.MAX_VALUE, Integer.MAX_VALUE);
        assertEquals(OWNERSHIP_REVOKED, added
                ? adapter.onTrackingAdded(fixture.level, fixture.player, invalid)
                : adapter.onTrackingRemoved(fixture.level, fixture.player, invalid));
        assertFailed(fixture);
        assertTrue(fixture.runtime.findResidency(fixture.player, CHUNK).isEmpty());
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void wrongExactRuntimeFromLookupIsRejectedBeforeResidencyWork(boolean added) {
        Fixture fixture = activeFixture();
        Fixture foreign = activeFixture();
        doReturn(Optional.of(foreign.runtime)).when(fixture.root).findLevel(fixture.level);

        assertEquals(OWNERSHIP_REVOKED, call(fixture, added));

        doCallRealMethod().when(fixture.root).findLevel(fixture.level);
        assertFailed(fixture);
        assertHealthy(foreign);
        assertTrue(foreign.runtime.findResidency(fixture.player, CHUNK).isEmpty());
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void attachmentRevokedDuringOperationCannotReturnAccepted(boolean added) {
        Fixture fixture = activeFixture();
        if (!added) add(fixture);
        when(fixture.root.state()).thenCallRealMethod().thenAnswer(invocation -> {
            doCallRealMethod().when(fixture.root).state();
            fixture.attachment.beginStopping();
            return invocation.callRealMethod();
        });

        assertEquals(OWNERSHIP_REVOKED, call(fixture, added));

        assertFailed(fixture);
    }

    @Test
    void unusableCreatedResidencyCannotReturnAccepted() {
        Fixture fixture = activeFixture();
        try (MockedConstruction<MinecraftRepresentationResidency> construction = mockConstruction(
                MinecraftRepresentationResidency.class,
                (residency, context) -> when(residency.state())
                        .thenReturn(MinecraftRepresentationResidency.State.CLOSED))) {
            assertEquals(OWNERSHIP_REVOKED, add(fixture));
            assertEquals(1, construction.constructed().size());
            assertSame(construction.constructed().getFirst(), residency(fixture));
            assertFailed(fixture);
        }
    }

    @Test
    void absentAttachmentPropagatesRatherThanPretendingToBeInactive() {
        Fixture fixture = activeFixture();
        when(((MinecraftRepresentationRuntimeAccess) fixture.server)
                .mundozAntiXray$representationRuntimeAttachment()).thenReturn(null);
        assertThrows(NullPointerException.class, () -> add(fixture));
        assertThrows(NullPointerException.class, () -> remove(fixture));
        assertHealthy(fixture);
    }

    @Test
    void addedConsumerFailureRevokesAllExactOwnershipWithoutCompensatingRemoval() {
        Fixture fixture = activeFixture();
        assertEquals(ACCEPTED, add(fixture));
        MinecraftRepresentationResidency added = residency(fixture);
        MinecraftResidencySubjectBinder addedBinder = binder(added);
        MinecraftRepresentationResidency earlier = fixture.runtime.beginResidency(
                fixture.player, OTHER_CHUNK);
        ServerLevel otherLevel = level(fixture.server);
        MinecraftServerLevelRepresentationRuntime otherRuntime = fixture.root.registerLevel(otherLevel);
        MinecraftRepresentationResidency otherPlayer = otherRuntime.beginResidency(
                player(otherLevel), CHUNK);
        clearInvocations(fixture.root);
        RuntimeException original = new IllegalStateException("vanilla add failed");

        adapter.onMinecraftTrackingConsumerFailure(fixture.level, original);

        assertFailed(fixture);
        assertSame(added, residency(fixture));
        assertEquals(MinecraftRepresentationResidency.State.VISIBLE_ONLY, added.state());
        assertTrue(added.protectedState().isEmpty());
        assertTrue(earlier.protectedState().isEmpty());
        assertTrue(otherPlayer.protectedState().isEmpty());
        assertEquals(MinecraftServerLevelRepresentationRuntime.State.FAILED, otherRuntime.state());
        assertEquals(MinecraftResidencySubjectBinder.State.CLOSED, addedBinder.state());
        assertEquals(0, original.getSuppressed().length);
    }

    @Test
    void removedConsumerFailureNeverRecreatesResidencyOrAdmitsFutureProtectedEntry() {
        Fixture fixture = activeFixture();
        add(fixture);
        MinecraftRepresentationResidency removed = residency(fixture);
        MinecraftRepresentationResidency continuing = fixture.runtime.beginResidency(
                fixture.player, OTHER_CHUNK);
        assertEquals(ACCEPTED, remove(fixture));

        adapter.onMinecraftTrackingConsumerFailure(fixture.level,
                new IllegalStateException("vanilla removal failed"));

        assertFailed(fixture);
        assertTrue(fixture.runtime.findResidency(fixture.player, CHUNK).isEmpty());
        assertEquals(MinecraftRepresentationResidency.State.CLOSED, removed.state());
        assertTrue(continuing.protectedState().isEmpty());
        assertEquals(OWNERSHIP_REVOKED, add(fixture));
        assertTrue(fixture.runtime.findResidency(fixture.player, CHUNK).isEmpty());
    }

    @Test
    void repeatedConsumerFailureDoesNotRetryRootOrFailedBinderCleanup() {
        Fixture fixture = activeFixture();
        add(fixture);
        MinecraftRepresentationResidency failed = residency(fixture);
        failBinder(fixture, failed);
        adapter.onMinecraftTrackingConsumerFailure(fixture.level, new IllegalStateException("first"));
        var diagnostic = fixture.runtime.failedResidencyCleanups().getFirst();

        adapter.onMinecraftTrackingConsumerFailure(fixture.level, new IllegalStateException("again"));

        assertFailed(fixture);
        verify(fixture.root, times(1)).fail();
        assertSame(failed, residency(fixture));
        assertSame(diagnostic, fixture.runtime.failedResidencyCleanups().getFirst());
        assertEquals(1, failed.cleanupFailure().orElseThrow().cleanupAttempts());
        assertEquals(1, fixture.runtime.failedResidencyCleanups().size());
    }

    @Test
    void consumerFailureCanRevokeDiagnosticOwnershipWithoutLevelOrOperationalLookup() {
        Fixture fixture = activeFixture();
        add(fixture);
        fixture.root.removeLevel(fixture.level);
        fixture.attachment.fail();
        clearInvocations(fixture.root);

        adapter.onMinecraftTrackingConsumerFailure(fixture.level,
                new IllegalStateException("consumer failed after child removal"));

        assertEquals(State.FAILED, fixture.attachment.snapshot().state());
        assertSame(fixture.root, fixture.attachment.snapshot().diagnosticRoot().orElseThrow());
        assertEquals(MinecraftServerRepresentationRuntime.State.FAILED, fixture.root.state());
        verify(fixture.root, never()).findLevel(any());
        verify(fixture.root, never()).registerLevel(any());
    }

    @Test
    void consumerFailurePreservesClosedRootDiagnostics() {
        Fixture fixture = activeFixture();
        fixture.root.close();

        adapter.onMinecraftTrackingConsumerFailure(fixture.level, new IllegalStateException("late"));

        assertEquals(State.FAILED, fixture.attachment.snapshot().state());
        assertTrue(fixture.attachment.snapshot().operationalRoot().isEmpty());
        assertSame(fixture.root, fixture.attachment.snapshot().diagnosticRoot().orElseThrow());
        assertEquals(MinecraftServerRepresentationRuntime.State.CLOSED, fixture.root.state());
        verify(fixture.root, never()).fail();
        verify(fixture.root, never()).registerLevel(any());
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void consumerFailureDuringStoppingNeverReactivatesOrRetriesClosedRoot(boolean alreadyClosed) {
        Fixture fixture = activeFixture();
        fixture.attachment.beginStopping();
        if (alreadyClosed) fixture.root.close();

        adapter.onMinecraftTrackingConsumerFailure(fixture.level, new IllegalStateException("stopping"));

        assertEquals(State.FAILED, fixture.attachment.snapshot().state());
        assertTrue(fixture.attachment.snapshot().operationalRoot().isEmpty());
        assertSame(fixture.root, fixture.attachment.snapshot().diagnosticRoot().orElseThrow());
        assertEquals(alreadyClosed ? MinecraftServerRepresentationRuntime.State.CLOSED
                : MinecraftServerRepresentationRuntime.State.FAILED, fixture.root.state());
        verify(fixture.root, times(alreadyClosed ? 0 : 1)).fail();
    }

    @Test
    void consumerFailureAfterStoppedCannotReattachOwnership() {
        Fixture fixture = activeFixture();
        MinecraftServerRepresentationLifecycleCoordinator coordinator =
                new MinecraftServerRepresentationLifecycleCoordinator();
        coordinator.onServerStopping(fixture.server);
        coordinator.onServerStopped(fixture.server);
        clearInvocations(fixture.root);

        adapter.onMinecraftTrackingConsumerFailure(fixture.level, new IllegalStateException("stopped"));

        assertEquals(State.STOPPED, fixture.attachment.snapshot().state());
        assertTrue(fixture.attachment.snapshot().diagnosticRoot().isEmpty());
        verifyNoInteractions(fixture.root);
    }

    @Test
    void consumerFailureWhileInactiveDoesNotConstructOwnership() {
        Fixture fixture = fixture(State.INACTIVE);

        adapter.onMinecraftTrackingConsumerFailure(fixture.level, new IllegalStateException("inactive"));

        assertEquals(State.INACTIVE, fixture.attachment.snapshot().state());
        assertTrue(fixture.attachment.snapshot().diagnosticRoot().isEmpty());
        verifyNoInteractions(fixture.root);
    }

    @Test
    void consumerFailureRejectsForeignAccessorWithoutMutatingEitherServer() {
        Fixture fixture = activeFixture();
        Fixture foreign = activeFixture();
        when(((MinecraftRepresentationRuntimeAccess) fixture.server)
                .mundozAntiXray$representationRuntimeAttachment()).thenReturn(foreign.attachment);

        assertThrows(IllegalStateException.class, () -> adapter.onMinecraftTrackingConsumerFailure(
                fixture.level, new IllegalStateException("vanilla")));

        verify(foreign.attachment, never()).fail();
        verify(foreign.root, never()).fail();
        verify(foreign.root, never()).findLevel(any());
        assertHealthy(foreign);
        assertHealthy(fixture);
    }

    @Test
    void consumerFailureWrongThreadIsAContractFailureBeforeAttachmentAccess() {
        Fixture fixture = activeFixture();
        clearInvocations(fixture.server, fixture.attachment, fixture.root);
        when(fixture.server.isSameThread()).thenReturn(false);

        assertThrows(IllegalStateException.class, () -> adapter.onMinecraftTrackingConsumerFailure(
                fixture.level, new IllegalStateException("vanilla")));

        verify((MinecraftRepresentationRuntimeAccess) fixture.server, never())
                .mundozAntiXray$representationRuntimeAttachment();
        verifyNoInteractions(fixture.attachment, fixture.root);
        when(fixture.server.isSameThread()).thenReturn(true);
        assertHealthy(fixture);
    }

    @Test
    void consumerFailureNullInputsAndBrokenAccessorStillPropagateContractFailures() {
        Fixture fixture = activeFixture();
        RuntimeException original = new IllegalStateException("vanilla");
        assertThrows(NullPointerException.class,
                () -> adapter.onMinecraftTrackingConsumerFailure(null, original));
        assertThrows(NullPointerException.class,
                () -> adapter.onMinecraftTrackingConsumerFailure(fixture.level, null));
        MinecraftServer uninstrumented = mock(MinecraftServer.class);
        when(uninstrumented.isSameThread()).thenReturn(true);
        assertThrows(IllegalStateException.class,
                () -> adapter.onMinecraftTrackingConsumerFailure(level(uninstrumented), original));
        when(((MinecraftRepresentationRuntimeAccess) fixture.server)
                .mundozAntiXray$representationRuntimeAttachment()).thenReturn(null);
        assertThrows(NullPointerException.class,
                () -> adapter.onMinecraftTrackingConsumerFailure(fixture.level, original));
        assertHealthy(fixture);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void consumerFailureRevokesAttachmentFirstAndSuppressesCleanupSafely(boolean sameException) {
        Fixture fixture = activeFixture();
        add(fixture);
        RuntimeException original = new IllegalStateException("vanilla");
        RuntimeException cleanup = sameException ? original : new IllegalStateException("cleanup");
        doAnswer(invocation -> {
            assertTrue(fixture.attachment.snapshot().operationalRoot().isEmpty());
            assertEquals(State.FAILED, fixture.attachment.snapshot().state());
            invocation.callRealMethod();
            throw cleanup;
        }).when(fixture.root).fail();

        adapter.onMinecraftTrackingConsumerFailure(fixture.level, original);

        assertFailed(fixture);
        assertArrayEquals(sameException ? new Throwable[0] : new Throwable[]{cleanup},
                original.getSuppressed());
    }

    private MinecraftRepresentationTrackingAdapter.Result add(Fixture fixture) {
        return adapter.onTrackingAdded(fixture.level, fixture.player, CHUNK);
    }

    private MinecraftRepresentationTrackingAdapter.Result remove(Fixture fixture) {
        return adapter.onTrackingRemoved(fixture.level, fixture.player, CHUNK);
    }

    private MinecraftRepresentationTrackingAdapter.Result call(Fixture fixture, boolean added) {
        return added ? add(fixture) : remove(fixture);
    }

    private static Fixture activeFixture() {
        return fixture(State.ACTIVE);
    }

    private static Fixture fixture(State state) {
        MinecraftServer server = mock(MinecraftServer.class,
                withSettings().extraInterfaces(MinecraftRepresentationRuntimeAccess.class));
        when(server.isSameThread()).thenReturn(true);
        ServerLevel level = level(server);
        MinecraftRepresentationRuntimeAttachment attachment =
                spy(new MinecraftRepresentationRuntimeAttachment(server));
        when(((MinecraftRepresentationRuntimeAccess) server)
                .mundozAntiXray$representationRuntimeAttachment()).thenReturn(attachment);
        MinecraftServerRepresentationRuntime root = spy(new MinecraftServerRepresentationRuntime(server));
        MinecraftServerLevelRepresentationRuntime runtime = root.registerLevel(level);
        clearInvocations(root);
        if (state != State.INACTIVE) attachment.beginStarting(root);
        if (state == State.ACTIVE) attachment.activate();
        return new Fixture(server, level, player(level), attachment, root, runtime);
    }

    private static ServerLevel level(MinecraftServer server) {
        ServerLevel level = mock(ServerLevel.class);
        when(level.getServer()).thenReturn(server);
        return level;
    }

    private static ServerPlayer player(ServerLevel level) {
        ServerPlayer player = mock(ServerPlayer.class);
        when(player.level()).thenReturn(level);
        return player;
    }

    private static MinecraftRepresentationResidency residency(Fixture fixture) {
        return fixture.runtime.findResidency(fixture.player, CHUNK).orElseThrow();
    }

    private static MinecraftResidencySubjectBinder binder(MinecraftRepresentationResidency residency) {
        return residency.protectedState().orElseThrow().subjectBinder();
    }

    private static void failBinder(Fixture fixture, MinecraftRepresentationResidency residency) {
        MinecraftResidencySubjectBinder binder = binder(residency);
        binder.bindCompleteInventory(4, List.of(DIAMOND));
        fixture.runtime.activeMutationObserver().orElseThrow().invalidateChunk(CHUNK);
        MinecraftResidencySubjectBinder.BindingFailure failure = assertInstanceOf(
                MinecraftResidencySubjectBinder.BindingFailure.class,
                binder.bindCompleteInventory(4, List.of(DIAMOND)));
        assertEquals(MinecraftResidencySubjectBinder.BindingFailureReason.TRACKER_INVALIDATED,
                failure.reason());
    }

    private static void assertHealthy(Fixture fixture) {
        assertEquals(State.ACTIVE, fixture.attachment.snapshot().state());
        assertSame(fixture.root, fixture.attachment.snapshot().operationalRoot().orElseThrow());
        assertEquals(MinecraftServerRepresentationRuntime.State.ACTIVE, fixture.root.state());
        assertEquals(MinecraftServerLevelRepresentationRuntime.State.ACTIVE, fixture.runtime.state());
    }

    private static void assertFailed(Fixture fixture) {
        assertEquals(State.FAILED, fixture.attachment.snapshot().state());
        assertTrue(fixture.attachment.snapshot().operationalRoot().isEmpty());
        assertSame(fixture.root, fixture.attachment.snapshot().diagnosticRoot().orElseThrow());
        assertEquals(MinecraftServerRepresentationRuntime.State.FAILED, fixture.root.state());
        assertEquals(MinecraftServerLevelRepresentationRuntime.State.FAILED, fixture.runtime.state());
        assertSame(fixture.runtime, fixture.root.findLevel(fixture.level).orElseThrow());
        assertTrue(fixture.root.findActiveLevel(fixture.level).isEmpty());
        verify(fixture.root, never()).registerLevel(any());
    }

    private record Fixture(
            MinecraftServer server,
            ServerLevel level,
            ServerPlayer player,
            MinecraftRepresentationRuntimeAttachment attachment,
            MinecraftServerRepresentationRuntime root,
            MinecraftServerLevelRepresentationRuntime runtime
    ) {
    }
}
