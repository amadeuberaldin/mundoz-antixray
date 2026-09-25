package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment;

import com.amadeu.mundozantixray.infrastructure.minecraft.adapter.BlockIdentityMapper;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftAuthoritativeBlockUpdateCaptureCoordinator.AuthoritativeBlockUpdateCapture;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftAuthoritativeBlockUpdateCaptureCoordinator.CaptureResult;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftAuthoritativeBlockUpdateCaptureCoordinator.Unavailable;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftResidencyBaselineCoordinatorTest.Fixture;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftServerRepresentationRuntime;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftRepresentationResidency;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.occurrence.MinecraftAuthoritativeOccurrenceTracker.WatchSnapshot;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.occurrence.MinecraftAuthoritativeOccurrenceTracker.WatchValidity;
import com.amadeu.mundozantixray.domain.model.BlockIdentity;
import net.minecraft.server.MinecraftServer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

import static com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftResidencyBaselineCoordinatorTest.CHUNK;
import static com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftResidencyBaselineCoordinatorTest.FIRST;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class MinecraftAuthoritativeBlockUpdateCaptureCoordinatorTest {
    private final Fixture f = MinecraftResidencyBaselineCoordinatorTest.fixture();
    private final MinecraftAuthoritativeBlockUpdateCaptureCoordinator coordinator =
            new MinecraftAuthoritativeBlockUpdateCaptureCoordinator();
    private BlockState state = Blocks.DIAMOND_ORE.defaultBlockState();

    MinecraftAuthoritativeBlockUpdateCaptureCoordinatorTest() {
        when(f.chunk().getBlockState(any(BlockPos.class))).thenAnswer(call -> state);
    }

    @Test
    void protectedOccurrenceCapturesExactStateAndToken() {
        var token = watch().currentOccurrenceToken().orElseThrow();
        var capture = success();
        assertSame(state, capture.state());
        assertEquals(FIRST, capture.position());
        assertSame(token, capture.occurrenceToken().orElseThrow());
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void unprotectedAndAirSucceedWithoutWatch(boolean air) {
        state = air ? Blocks.AIR.defaultBlockState() : Blocks.STONE.defaultBlockState();
        assertSame(state, success().state());
        assertTrue(success().occurrenceToken().isEmpty());
        verify(f.tracker(), never()).acquire(any(), any());
    }

    @Test
    void watchedUnprotectedStateSucceedsTokenless() {
        watch();
        transition(Blocks.AIR.defaultBlockState());
        assertTrue(success().occurrenceToken().isEmpty());
    }

    @Test
    void unwatchedProtectedIsExplicitAndDoesNotAcquireAnything() {
        assertEquals(Unavailable.UNWATCHED_PROTECTED, capture());
        assertTrue(f.runtime().queryExistingOccurrence(FIRST).isEmpty());
        verify(f.tracker(), never()).acquire(any(), any());
        verifyNoInteractions(f.inventory());
        assertFalse(f.residency().baselineComplete());
    }

    @Test
    void sameProtectedIdentityPropertiesPreserveTokenAndExactState() {
        state = Blocks.REDSTONE_ORE.defaultBlockState();
        var token = watch().currentOccurrenceToken().orElseThrow();
        var original = success();
        transition(state.setValue(BlockStateProperties.LIT, true));
        var changed = success();
        assertNotSame(original.state(), changed.state());
        assertSame(state, changed.state());
        assertSame(token, changed.occurrenceToken().orElseThrow());
    }

    @Test
    void lavaPropertiesArePreserved() {
        state = Blocks.LAVA.defaultBlockState().setValue(BlockStateProperties.LEVEL, 7);
        watch();
        assertSame(state, success().state());
    }

    @Test
    void callerMutablePositionIsCopiedBeforeReadsAndExplicitPacketRetainsCapture() {
        watch();
        var mutable = FIRST.mutable();
        when(f.chunk().getBlockState(any(BlockPos.class))).thenAnswer(call -> {
            assertEquals(FIRST, call.getArgument(0));
            mutable.set(0, 0, 0);
            return state;
        });
        var result = assertInstanceOf(AuthoritativeBlockUpdateCapture.class,
                coordinator.capture(f.level(), f.chunk(), mutable));
        var packet = new ClientboundBlockUpdatePacket(result.position(), result.state());
        assertEquals(FIRST, packet.getPos());
        assertSame(result.position(), packet.getPos());
        assertSame(result.state(), packet.getBlockState());
        assertFalse(result.position() instanceof BlockPos.MutableBlockPos);
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 2})
    void occurrenceReplacementDuringEitherStateReadRejectsCapture(int read) {
        var old = watch().currentOccurrenceToken().orElseThrow();
        duringRead(read, () -> transition(Blocks.GOLD_ORE.defaultBlockState()));
        assertEquals(Unavailable.OBSERVED_CHANGE, capture());
        assertNotSame(old, f.tracker().query(FIRST).orElseThrow().currentOccurrenceToken().orElseThrow());
        assertHealthy();
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 2})
    void removalAndRecreationCannotReuseOldToken(int read) {
        var old = watch().currentOccurrenceToken().orElseThrow();
        duringRead(read, () -> {
            transition(Blocks.AIR.defaultBlockState());
            transition(Blocks.DIAMOND_ORE.defaultBlockState());
        });
        assertEquals(Unavailable.OBSERVED_CHANGE, capture());
        assertNotSame(old, f.tracker().query(FIRST).orElseThrow().currentOccurrenceToken().orElseThrow());
        assertHealthy();
    }

    @Test
    void propertyDriftAfterCapturedReadRejectsCaptureWithoutChangingToken() {
        state = Blocks.REDSTONE_ORE.defaultBlockState();
        var old = watch().currentOccurrenceToken().orElseThrow();
        duringRead(1, () -> transition(state.setValue(BlockStateProperties.LIT, true)));
        assertEquals(Unavailable.OBSERVED_CHANGE, capture());
        assertSame(old, f.tracker().query(FIRST).orElseThrow().currentOccurrenceToken().orElseThrow());
        assertHealthy();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void protectedBoundaryTransitionCannotYieldWrongProvenance(boolean initiallyProtected) {
        state = initiallyProtected ? Blocks.DIAMOND_ORE.defaultBlockState() : Blocks.STONE.defaultBlockState();
        watch();
        duringRead(1, () -> transition(initiallyProtected
                ? Blocks.STONE.defaultBlockState() : Blocks.DIAMOND_ORE.defaultBlockState()));
        assertEquals(Unavailable.OBSERVED_CHANGE, capture());
        assertHealthy();
    }

    @Test
    void unwatchedUnprotectedToProtectedCannotProduceTokenlessProtectedCapture() {
        state = Blocks.STONE.defaultBlockState();
        duringRead(1, () -> transition(Blocks.DIAMOND_ORE.defaultBlockState()));
        assertEquals(Unavailable.OBSERVED_CHANGE, capture());
        assertTrue(f.runtime().queryExistingOccurrence(FIRST).isEmpty());
    }

    @ParameterizedTest
    @ValueSource(strings = {"protected", "unprotected", "air"})
    void stableTrackerWorldDisagreementIsStructural(String actual) {
        watch();
        state = switch (actual) {
            case "protected" -> Blocks.GOLD_ORE.defaultBlockState();
            case "unprotected" -> Blocks.STONE.defaultBlockState();
            default -> Blocks.AIR.defaultBlockState();
        };
        assertThrows(IllegalStateException.class, this::capture);
        assertEquals(MinecraftRepresentationResidency.State.VISIBLE_ONLY,
                f.residency().state());
        assertHealthy();
    }

    @Test
    void stableTokenlessWatchDisagreeingWithProtectedStateIsStructural() {
        f.tracker().acquire(FIRST, Optional.empty());
        assertThrows(IllegalStateException.class, this::capture);
        assertHealthy();
    }

    @Test
    void invalidatedWatchIsStructural() {
        watch();
        f.tracker().invalidateChunk(CHUNK);
        assertThrows(IllegalStateException.class, this::capture);
        assertHealthy();
    }

    @Test
    void unexpectedWatchLossFailsOwnership() {
        watch();
        duringRead(1, () -> f.tracker().release(FIRST));
        assertThrows(IllegalStateException.class, this::capture);
        assertEquals(MinecraftServerRepresentationRuntime.State.FAILED, f.root().state());
    }

    @ParameterizedTest
    @ValueSource(strings = {"missing", "replacement", "notFull"})
    void unavailableCandidateAtAdmissionHasExplicitResult(String kind) {
        switch (kind) {
            case "missing" -> when(f.cache().getChunkNow(anyInt(), anyInt())).thenReturn(null);
            case "replacement" -> when(f.cache().getChunkNow(anyInt(), anyInt())).thenReturn(mock(LevelChunk.class));
            default -> when(f.chunk().getFullStatus()).thenReturn(FullChunkStatus.INACCESSIBLE);
        }
        assertEquals(Unavailable.CANDIDATE_UNAVAILABLE, capture());
        verify(f.chunk(), never()).getBlockState(any(BlockPos.class));
        verifyNoInteractions(f.tracker());
    }

    @ParameterizedTest
    @ValueSource(strings = {"replacement", "notFull", "section"})
    void unaccountedAssociationLossAfterAdmissionIsStructural(String kind) {
        watch();
        duringRead(1, () -> {
            switch (kind) {
                case "replacement" -> when(f.cache().getChunkNow(anyInt(), anyInt())).thenReturn(mock(LevelChunk.class));
                case "notFull" -> when(f.chunk().getFullStatus()).thenReturn(FullChunkStatus.INACCESSIBLE);
                default -> f.sections()[0] = mock(LevelChunkSection.class);
            }
        });
        assertThrows(IllegalStateException.class, this::capture);
        assertHealthy();
    }

    @Test
    void wrongLevelIsContractFailure() {
        when(f.chunk().getLevel()).thenReturn(mock(ServerLevel.class));
        assertThrows(IllegalArgumentException.class, this::capture);
        assertHealthy();
    }

    @Test
    void wrongPositionIsContractFailure() {
        assertThrows(IllegalArgumentException.class,
                () -> coordinator.capture(f.level(), f.chunk(), BlockPos.ZERO));
        assertHealthy();
    }

    @Test
    void wrongThreadRejectsBeforeWorldRead() {
        when(f.server().isSameThread()).thenReturn(false);
        assertThrows(IllegalStateException.class, this::capture);
        verify(f.chunk(), never()).getBlockState(any(BlockPos.class));
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void inactiveAndStoppedAreExplicitOrdinaryUnavailability(boolean stopped) {
        if (stopped) {
            f.attachment().beginStopping();
            f.root().close();
            f.attachment().stop();
        } else {
            when(((MinecraftRepresentationRuntimeAccess) f.server()).mundozAntiXray$representationRuntimeAttachment())
                    .thenReturn(new MinecraftRepresentationRuntimeAttachment(f.server()));
        }
        assertEquals(stopped ? Unavailable.STOPPED : Unavailable.INACTIVE, capture());
        verify(f.chunk(), never()).getBlockState(any(BlockPos.class));
    }

    @Test
    void failedOwnershipIsNeverOrdinaryUnavailable() {
        f.attachment().fail();
        assertThrows(IllegalStateException.class, this::capture);
        assertEquals(MinecraftServerRepresentationRuntime.State.FAILED, f.root().state());
    }

    @Test
    void ownershipLossDuringReadIsNeverObservedChange() {
        watch();
        duringRead(1, () -> f.attachment().fail());
        assertThrows(IllegalStateException.class, this::capture);
    }

    @Test
    void fatalReadFailurePropagatesUnchanged() {
        var fatal = new AssertionError("fatal capture read");
        when(f.chunk().getBlockState(any(BlockPos.class))).thenThrow(fatal);
        assertSame(fatal, assertThrows(AssertionError.class, this::capture));
        assertHealthy();
    }

    @Test
    void queryIsReadOnlyAndRejectsUnusableOwnership() {
        assertTrue(f.runtime().queryExistingOccurrence(FIRST).isEmpty());
        var watched = watch();
        clearInvocations(f.tracker());
        assertEquals(Optional.of(watched), f.runtime().queryExistingOccurrence(FIRST));
        verify(f.tracker()).query(FIRST);
        verifyNoMoreInteractions(f.tracker());
        f.runtime().activeMutationObserver().orElseThrow().close();
        assertThrows(IllegalStateException.class, () -> f.runtime().queryExistingOccurrence(FIRST));
    }

    @Test
    void queryRequiresServerThread() {
        when(f.server().isSameThread()).thenReturn(false);
        assertThrows(IllegalStateException.class, () -> f.runtime().queryExistingOccurrence(FIRST));
        verifyNoInteractions(f.tracker());
    }

    @Test
    void successHasNoAcquisitionBindingBaselineDisclosureOutputOrWorldMutation() throws Exception {
        var protectedState = f.residency().protectedState().orElseThrow();
        var binder = spy(protectedState.subjectBinder());
        var disclosure = spy(protectedState.disclosureLifecycle());
        var binderField = MinecraftRepresentationResidency.class.getDeclaredField("subjectBinder");
        binderField.setAccessible(true);
        binderField.set(f.residency(), binder);
        var disclosureField = MinecraftRepresentationResidency.class.getDeclaredField("disclosureLifecycle");
        disclosureField.setAccessible(true);
        disclosureField.set(f.residency(), disclosure);
        watch();
        clearInvocations(f.tracker(), f.player(), f.inventory(), f.chunk(), f.cache(), f.sections()[0]);
        success();
        verify(f.tracker(), times(3)).query(FIRST);
        verifyNoMoreInteractions(f.tracker());
        verifyNoInteractions(f.player(), f.inventory(), f.sections()[0], binder, disclosure);
        assertFalse(f.residency().baselineComplete());
        assertTrue(mockingDetails(f.cache()).getInvocations().stream()
                .allMatch(invocation -> invocation.getMethod().getName().equals("getChunkNow")));
        assertTrue(mockingDetails(f.chunk()).getInvocations().stream()
                .allMatch(invocation -> invocation.getMethod().getName().startsWith("get")
                        || invocation.getMethod().getName().equals("isOutsideBuildHeight")));
    }

    @Test
    void captureIsPrivatelyConstructedWithOnlyApprovedPublicPayloadAndCoordinatorRetainsNothing() {
        assertEquals(0, MinecraftAuthoritativeBlockUpdateCaptureCoordinator.class.getDeclaredFields().length);
        assertTrue(Arrays.stream(AuthoritativeBlockUpdateCapture.class.getDeclaredConstructors())
                .allMatch(constructor -> Modifier.isPrivate(constructor.getModifiers())));
        assertTrue(Arrays.stream(AuthoritativeBlockUpdateCapture.class.getDeclaredFields())
                .allMatch(field -> Modifier.isPrivate(field.getModifiers()) && Modifier.isFinal(field.getModifiers())));
        assertEquals(Set.of("position", "state", "occurrenceToken"),
                Arrays.stream(AuthoritativeBlockUpdateCapture.class.getDeclaredMethods())
                        .filter(method -> Modifier.isPublic(method.getModifiers()))
                        .map(java.lang.reflect.Method::getName).collect(Collectors.toSet()));
    }

    @Test
    void capturePrivatelyRetainsExactOriginAssociation() throws Exception {
        watch();
        var result = success();
        var origin = AuthoritativeBlockUpdateCapture.class.getDeclaredField("origin");
        origin.setAccessible(true);
        assertSame(f.runtime(), origin.get(result));
        var candidate = AuthoritativeBlockUpdateCapture.class.getDeclaredField("candidate");
        candidate.setAccessible(true);
        assertSame(f.chunk(), candidate.get(result));
    }

    @Test
    void returnedEvidenceDoesNotClaimFreshnessAfterReturn() {
        watch();
        var old = success();
        transition(Blocks.GOLD_ORE.defaultBlockState());
        var current = success();
        assertSame(Blocks.DIAMOND_ORE.defaultBlockState(), old.state());
        assertNotSame(old.occurrenceToken().orElseThrow(), current.occurrenceToken().orElseThrow());
        assertSame(state, current.state());
    }

    @ParameterizedTest
    @ValueSource(strings = {"closed", "failed", "foreignServer"})
    void queryRejectsUnusableLevelOwnership(String failure) {
        switch (failure) {
            case "closed" -> f.runtime().close();
            case "failed" -> f.runtime().fail();
            default -> when(f.level().getServer()).thenReturn(mock(MinecraftServer.class));
        }
        assertThrows(IllegalStateException.class, () -> f.runtime().queryExistingOccurrence(FIRST));
        verifyNoInteractions(f.tracker());
    }

    @ParameterizedTest
    @ValueSource(strings = {"level", "chunk", "position"})
    void requiredArgumentsAreValidated(String missing) {
        assertThrows(NullPointerException.class, () -> coordinator.capture(
                missing.equals("level") ? null : f.level(),
                missing.equals("chunk") ? null : f.chunk(),
                missing.equals("position") ? null : FIRST));
    }

    @Test
    void missingOwnedLevelFailsRatherThanManufacturingOwnership() {
        f.root().removeLevel(f.level());
        assertThrows(IllegalStateException.class, this::capture);
        assertEquals(MinecraftServerRepresentationRuntime.State.FAILED, f.root().state());
    }

    @Test
    void fatalQueryFailurePropagatesUnchanged() {
        var fatal = new AssertionError("fatal occurrence query");
        doThrow(fatal).when(f.tracker()).query(FIRST);
        assertSame(fatal, assertThrows(AssertionError.class, this::capture));
        assertHealthy();
    }

    @Test
    void inconsistentProtectedSnapshotIsStructural() {
        var inconsistent = mock(WatchSnapshot.class);
        when(inconsistent.validity()).thenReturn(WatchValidity.CURRENT);
        when(inconsistent.currentIdentity()).thenReturn(Optional.of(BlockIdentity.DIAMOND_ORE));
        when(inconsistent.currentOccurrenceToken()).thenReturn(Optional.empty());
        doReturn(Optional.of(inconsistent)).when(f.tracker()).query(FIRST);
        assertThrows(IllegalStateException.class, this::capture);
        assertHealthy();
    }

    @Test
    void sameTokenWithDifferentProtectedIdentityIsStructural() {
        var first = watch();
        var inconsistent = new WatchSnapshot(WatchValidity.CURRENT,
                Optional.of(BlockIdentity.GOLD_ORE), first.currentOccurrenceToken());
        doReturn(Optional.of(first), Optional.of(inconsistent)).when(f.tracker()).query(FIRST);
        assertThrows(IllegalStateException.class, this::capture);
        assertHealthy();
    }

    @Test
    void malformedSectionAssociationIsStructural() {
        when(f.chunk().getSectionIndex(FIRST.getY())).thenReturn(12);
        assertThrows(IllegalStateException.class, this::capture);
        verify(f.chunk(), never()).getBlockState(any(BlockPos.class));
    }

    @Test
    void readFailureIsNotConvertedToUnavailable() {
        var failure = new IllegalArgumentException("read failed");
        when(f.chunk().getBlockState(any(BlockPos.class))).thenThrow(failure);
        assertSame(failure, assertThrows(IllegalArgumentException.class, this::capture));
    }

    @Test
    void failedContainmentUsesExistingBroaderFailure() {
        watch();
        doThrow(new IllegalStateException("containment failed")).when(f.tracker()).invalidateChunk(CHUNK);
        state = Blocks.GOLD_ORE.defaultBlockState();
        assertThrows(IllegalStateException.class, this::capture);
        assertEquals(MinecraftRepresentationRuntimeAttachment.State.FAILED, f.attachment().snapshot().state());
    }

    private WatchSnapshot watch() {
        return f.tracker().acquire(FIRST, BlockIdentityMapper.map(state));
    }

    private void transition(BlockState next) {
        BlockState previous = state;
        state = next;
        f.runtime().activeMutationObserver().orElseThrow().observeTransition(f.chunk(), FIRST, previous, next);
    }

    private void duringRead(int target, Runnable mutation) {
        var reads = new AtomicInteger();
        when(f.chunk().getBlockState(any(BlockPos.class))).thenAnswer(call -> {
            BlockState read = state;
            if (reads.incrementAndGet() == target) mutation.run();
            return read;
        });
    }

    private CaptureResult capture() { return coordinator.capture(f.level(), f.chunk(), FIRST); }
    private AuthoritativeBlockUpdateCapture success() {
        return assertInstanceOf(AuthoritativeBlockUpdateCapture.class, capture());
    }
    private void assertHealthy() {
        assertEquals(MinecraftRepresentationRuntimeAttachment.State.ACTIVE, f.attachment().snapshot().state());
        assertEquals(MinecraftServerRepresentationRuntime.State.ACTIVE, f.root().state());
    }
}
