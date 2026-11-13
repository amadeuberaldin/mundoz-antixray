package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment;

import com.amadeu.mundozantixray.application.representation.RepresentationDisclosureLifecycle;
import com.amadeu.mundozantixray.domain.model.AuthoritativeInformationSubject;
import com.amadeu.mundozantixray.domain.model.BlockIdentity;
import com.amadeu.mundozantixray.domain.model.ReplacementRepresentation;
import com.amadeu.mundozantixray.domain.model.ReplacementResult;
import com.amadeu.mundozantixray.infrastructure.minecraft.adapter.BlockIdentityMapper;
import com.amadeu.mundozantixray.infrastructure.minecraft.adapter.MinecraftProtectedSectionCandidate;
import com.amadeu.mundozantixray.infrastructure.minecraft.adapter.MinecraftSectionBlockPosition;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftAuthoritativeBlockUpdateCaptureCoordinator.AuthoritativeBlockUpdateCapture;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftAuthoritativeExposureAccountant.Accounted;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftAuthoritativeExposureAccountant.AccountingResult;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftAuthoritativeExposureAccountant.Rejected;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftResidencyBaselineCoordinatorTest.Fixture;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.binding.MinecraftResidencySubjectBinder;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.binding.MinecraftResidencySubjectBinder.BindingSuccess;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.binding.MinecraftResidencySubjectBinder.BoundCandidate;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftRepresentationResidency;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftServerRepresentationRuntime;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.chunk.LevelChunk;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;

import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

import static com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftResidencyBaselineCoordinatorTest.CHUNK;
import static com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftResidencyBaselineCoordinatorTest.FIRST;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class MinecraftAuthoritativeExposureAccountantTest {
    private final Fixture f = MinecraftResidencyBaselineCoordinatorTest.fixture();
    private final MinecraftAuthoritativeExposureAccountant accountant = new MinecraftAuthoritativeExposureAccountant();
    private final MinecraftResidencySubjectBinder binder;
    private final RepresentationDisclosureLifecycle disclosure;
    private BlockState state = Blocks.DIAMOND_ORE.defaultBlockState();
    private BoundCandidate binding;

    MinecraftAuthoritativeExposureAccountantTest() throws Exception {
        var components = f.residency().protectedState().orElseThrow();
        binder = spy(components.subjectBinder());
        disclosure = spy(components.disclosureLifecycle());
        set(f.residency(), "subjectBinder", binder);
        set(f.residency(), "disclosureLifecycle", disclosure);
        when(f.chunk().getBlockState(any(BlockPos.class))).thenAnswer(call -> state);
        binding = bind(f.residency());
        clearInvocations(binder, disclosure, f.tracker());
    }

    @Test
    void exactCurrentBindingCommitsWithoutBaselineApprovalOrAcquisition() {
        assertFalse(f.residency().baselineComplete());
        var capture = capture();
        clearInvocations(f.chunk(), f.sections()[0], f.sections()[1], f.sections()[2], f.level(), f.cache(),
                f.inventory(), binder, disclosure, f.tracker(), f.player());
        assertEquals(Accounted.PROTECTED_VISIBILITY_COMMITTED, account(capture));
        verify(disclosure).commitVisibility(binding.subject());
        verifyNoMoreInteractions(disclosure);
        verify(binder, never()).bindCompleteInventory(anyInt(), anyList());
        verify(binder, never()).close();
        verify(f.tracker(), never()).acquire(any(), any());
        verify(f.tracker(), never()).observeTransition(any(), any(), any());
        verify(f.tracker(), never()).release(any());
        verify(f.chunk(), never()).getBlockState(any());
        verify(f.level(), never()).getBlockState(any());
        verifyNoInteractions(f.inventory(), f.sections()[0], f.sections()[1], f.sections()[2]);
        assertTrue(mockingDetails(f.cache()).getInvocations().stream()
                .allMatch(i -> i.getMethod().getName().equals("getChunkNow")));
        assertTrue(mockingDetails(f.player()).getInvocations().stream()
                .allMatch(i -> i.getMethod().getName().equals("level")));
        assertFalse(f.residency().baselineComplete());
        committed(disclosure, binding, true);
    }

    @Test
    void alreadyVisibleCommitmentIsIdempotent() {
        var capture = capture();
        assertEquals(Accounted.PROTECTED_VISIBILITY_COMMITTED, account(capture));
        assertEquals(Accounted.PROTECTED_VISIBILITY_COMMITTED, account(capture));
        verify(disclosure, times(2)).commitVisibility(binding.subject());
        committed(disclosure, binding, true);
    }

    @Test
    void exceptionAfterCommitmentCannotRollItBack() {
        var capture = capture();
        var failure = new IllegalStateException("failure after commitment");
        doAnswer(call -> {
            call.callRealMethod();
            throw failure;
        }).when(disclosure).commitVisibility(binding.subject());
        assertSame(failure, assertThrows(IllegalStateException.class, () -> account(capture)));
        committed(disclosure, binding, true);
    }

    @Test
    void commitmentRemainsRecipientLocalForSharedOccurrence() {
        var otherPlayer = player(f.level());
        var other = f.runtime().beginResidency(otherPlayer, CHUNK);
        var otherBinding = bind(other);
        assertSame(binding.occurrenceToken(), otherBinding.occurrenceToken());
        assertNotSame(binding.subject(), otherBinding.subject());
        assertEquals(Accounted.PROTECTED_VISIBILITY_COMMITTED, account(capture()));
        committed(disclosure, binding, true);
        committed(other.protectedState().orElseThrow().disclosureLifecycle(), otherBinding, false);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void tokenlessStoneAndAirDoNotUseOldProtectedSubject(boolean air) {
        transition(air ? Blocks.AIR.defaultBlockState() : Blocks.STONE.defaultBlockState());
        var capture = capture();
        assertTrue(capture.occurrenceToken().isEmpty());
        clearInvocations(binder, disclosure, f.tracker(), f.chunk());
        assertEquals(Accounted.UNPROTECTED_NO_COMMITMENT, account(capture));
        assertEquals(Accounted.UNPROTECTED_NO_COMMITMENT,
                accountant.accountAuthoritativeExposure(capture, f.player(), f.residency(), Optional.empty()));
        verifyNoInteractions(binder, disclosure, f.tracker());
        verify(f.chunk(), never()).getBlockState(any());
    }

    @Test
    void tokenlessUnwatchedCaptureDoesNotCreateProtectedState() {
        var other = MinecraftResidencyBaselineCoordinatorTest.fixture();
        when(other.chunk().getBlockState(any())).thenReturn(Blocks.AIR.defaultBlockState());
        var capture = assertInstanceOf(AuthoritativeBlockUpdateCapture.class,
                new MinecraftAuthoritativeBlockUpdateCaptureCoordinator().capture(other.level(), other.chunk(), FIRST));
        assertEquals(Accounted.UNPROTECTED_NO_COMMITMENT,
                accountant.accountAuthoritativeExposure(capture, other.player(), other.residency(), Optional.empty()));
        verify(other.tracker(), never()).acquire(any(), any());
        assertFalse(other.residency().baselineComplete());
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void tokenlessCrossLevelAndCrossServerCannotBorrowCoordinates(boolean otherServer) {
        transition(Blocks.AIR.defaultBlockState());
        var capture = capture();
        ServerPlayer wrongPlayer;
        MinecraftRepresentationResidency wrongResidency;
        if (otherServer) {
            var other = MinecraftResidencyBaselineCoordinatorTest.fixture();
            wrongPlayer = other.player();
            wrongResidency = other.residency();
        } else {
            var level = mock(ServerLevel.class);
            when(level.getServer()).thenReturn(f.server());
            var runtime = f.root().registerLevel(level);
            wrongPlayer = player(level);
            wrongResidency = runtime.beginResidency(wrongPlayer, CHUNK);
        }
        assertThrows(IllegalStateException.class, () -> accountant.accountAuthoritativeExposure(
                capture, wrongPlayer, wrongResidency, Optional.empty()));
        verifyNoInteractions(disclosure);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void terminalClassificationDoesNotAccessOrRebuildDisposedComponents(boolean protectedCapture) {
        // Another recipient keeps a trustworthy watch for a protected capture.
        var other = f.runtime().beginResidency(player(f.level()), CHUNK);
        bind(other);
        f.runtime().containBaselineSetupFailure(f.player(), f.residency());
        if (!protectedCapture) transition(Blocks.AIR.defaultBlockState());
        var capture = capture();
        clearInvocations(binder, disclosure, f.tracker());
        assertEquals(Accounted.TERMINAL_VISIBLE_ONLY, account(capture));
        assertEquals(Accounted.TERMINAL_VISIBLE_ONLY, account(capture));
        assertEquals(MinecraftRepresentationResidency.State.VISIBLE_ONLY, f.residency().state());
        assertTrue(f.residency().protectedState().isEmpty());
        assertFalse(f.residency().baselineComplete());
        assertSame(f.residency(), f.runtime().findResidency(f.player(), CHUNK).orElseThrow());
        verifyNoInteractions(binder, disclosure, f.tracker());
        // There is no delivery/correction state in the result or accountant.
        assertEquals(0, MinecraftAuthoritativeExposureAccountant.class.getDeclaredFields().length);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void closedResidencyAndExitReentryRejectOldWork(boolean reenter) {
        var capture = capture();
        f.runtime().endResidency(f.player(), CHUNK);
        MinecraftRepresentationResidency fresh = reenter ? f.runtime().beginResidency(f.player(), CHUNK) : null;
        assertEquals(Rejected.RESIDENCY_ENDED, account(capture));
        if (fresh != null) {
            assertNotSame(f.residency(), fresh);
            assertFalse(fresh.baselineComplete());
        }
        verifyNoInteractions(disclosure);
        healthy();
    }

    @Test
    void endedResidencyRejectsBeforeFollowingPlayerToNewLevel() {
        var capture = capture();
        f.runtime().endResidency(f.player(), CHUNK);
        when(f.player().level()).thenReturn(mock(ServerLevel.class));
        assertEquals(Rejected.RESIDENCY_ENDED, account(capture));
        healthy();
    }

    @Test
    void wrongPlayerCannotUseAnotherPlayersResidency() {
        var capture = capture();
        assertThrows(IllegalStateException.class, () -> accountant.accountAuthoritativeExposure(
                capture, player(f.level()), f.residency(), Optional.of(binding)));
        failed();
        verifyNoInteractions(disclosure);
    }

    @Test
    void wrongLevelWithStillOwnedResidencyIsStructural() {
        var capture = capture();
        when(f.player().level()).thenReturn(mock(ServerLevel.class));
        assertThrows(IllegalStateException.class, () -> account(capture));
        failed();
    }

    @Test
    void wrongResidencyChunkIsContractFailure() {
        var capture = capture();
        var other = f.runtime().beginResidency(f.player(), new ChunkPos(3, -3));
        assertThrows(IllegalArgumentException.class, () -> accountant.accountAuthoritativeExposure(
                capture, f.player(), other, Optional.of(binding)));
        healthy();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void wrongAbsoluteOrLocalPositionIsContractFailure(boolean local) {
        var capture = capture();
        var wrong = new BoundCandidate(local ? new MinecraftProtectedSectionCandidate(
                new MinecraftSectionBlockPosition(2, 2, 3), BlockIdentity.DIAMOND_ORE) : binding.candidate(),
                local ? FIRST : FIRST.above(), binding.occurrenceToken(), binding.subject());
        assertThrows(IllegalArgumentException.class, () -> accountant.accountAuthoritativeExposure(
                capture, f.player(), f.residency(), Optional.of(wrong)));
        healthy();
        verifyNoInteractions(disclosure);
    }

    @Test
    void missingProtectedBindingDoesNotAcquireOne() {
        var capture = capture();
        clearInvocations(binder, f.tracker());
        assertEquals(Rejected.MISSING_BINDING, accountant.accountAuthoritativeExposure(
                capture, f.player(), f.residency(), Optional.empty()));
        verify(binder, never()).bindCompleteInventory(anyInt(), anyList());
        verify(f.tracker(), never()).acquire(any(), any());
        verifyNoInteractions(disclosure);
        healthy();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void otherRecipientsBindingOrInventedSubjectIsStale(boolean invented) {
        var other = f.runtime().beginResidency(player(f.level()), CHUNK);
        var supplied = invented ? new BoundCandidate(binding.candidate(), FIRST, binding.occurrenceToken(),
                AuthoritativeInformationSubject.create()) : bind(other);
        assertEquals(Rejected.STALE_BINDING, accountant.accountAuthoritativeExposure(
                capture(), f.player(), f.residency(), Optional.of(supplied)));
        verifyNoInteractions(disclosure);
        healthy();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void newOccurrenceRejectsOldBindingWithoutCommittingIt(boolean airReturn) {
        if (airReturn) transition(Blocks.AIR.defaultBlockState());
        transition(airReturn ? Blocks.DIAMOND_ORE.defaultBlockState() : Blocks.GOLD_ORE.defaultBlockState());
        var capture = capture();
        assertNotSame(binding.occurrenceToken(), capture.occurrenceToken().orElseThrow());
        assertEquals(Rejected.STALE_BINDING, account(capture));
        verifyNoInteractions(disclosure);
        healthy();
        BoundCandidate old = binding;
        binding = bind(f.residency());
        assertEquals(Accounted.PROTECTED_VISIBILITY_COMMITTED, account(capture));
        committed(disclosure, old, false);
        committed(disclosure, binding, true);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void propertyChangesBeforeCaptureRetainOccurrenceSubject(boolean lava) {
        transition(lava ? Blocks.LAVA.defaultBlockState() : Blocks.REDSTONE_ORE.defaultBlockState());
        binding = bind(f.residency());
        var token = binding.occurrenceToken();
        var subject = binding.subject();
        transition(lava ? state.setValue(BlockStateProperties.LEVEL, 5) : state.setValue(BlockStateProperties.LIT, true));
        var capture = capture();
        assertSame(state, capture.state());
        assertSame(token, capture.occurrenceToken().orElseThrow());
        assertEquals(Accounted.PROTECTED_VISIBILITY_COMMITTED, account(capture));
        var rebound = bind(f.residency());
        assertSame(subject, rebound.subject());
        committed(disclosure, rebound, true);
    }

    @ParameterizedTest
    @ValueSource(strings = {"token", "identity"})
    void currentBindingContradictingSameOperationCapturePoisonsOnlyItsChunk(String kind) {
        var capture = capture();
        var otherChunk = f.runtime().beginResidency(f.player(), new ChunkPos(3, -3));
        var token = kind.equals("token") ? f.tracker().acquire(FIRST.above(), Optional.of(BlockIdentity.DIAMOND_ORE))
                .currentOccurrenceToken().orElseThrow() : binding.occurrenceToken();
        var candidate = kind.equals("identity") ? new MinecraftProtectedSectionCandidate(
                binding.candidate().position(), BlockIdentity.GOLD_ORE) : binding.candidate();
        var contradiction = new BoundCandidate(candidate, FIRST, token, binding.subject());
        // Deliberately inconsistent collaborator; no intervening world mutation.
        doReturn(true).when(binder).isCurrentBinding(contradiction);
        assertThrows(IllegalStateException.class, () -> accountant.accountAuthoritativeExposure(
                capture, f.player(), f.residency(), Optional.of(contradiction)));
        assertEquals(MinecraftRepresentationResidency.State.VISIBLE_ONLY, f.residency().state());
        assertEquals(MinecraftRepresentationResidency.State.OPEN_PROTECTED, otherChunk.state());
        verify(f.tracker()).invalidateChunk(CHUNK);
        verifyNoInteractions(disclosure);
        healthy();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void invalidatedAndMissingOwnedWatchesHaveDifferentFailureScopes(boolean missing) {
        var capture = capture();
        if (missing) f.tracker().release(FIRST);
        else f.tracker().invalidateChunk(CHUNK);
        assertThrows(IllegalStateException.class, () -> account(capture));
        if (missing) failed();
        else {
            assertEquals(MinecraftRepresentationResidency.State.VISIBLE_ONLY, f.residency().state());
            healthy();
        }
        verifyNoInteractions(disclosure);
    }

    @ParameterizedTest
    @ValueSource(strings = {"attachment", "root", "level", "observer", "binder", "disclosure"})
    void finalQueryCannotBypassOwnershipOrComponentReplacement(String kind) {
        var capture = capture();
        var calls = new AtomicInteger();
        doAnswer(call -> {
            boolean current = (boolean) call.callRealMethod();
            if (calls.incrementAndGet() == 2) {
                switch (kind) {
                    case "attachment" -> when(((MinecraftRepresentationRuntimeAccess) f.server())
                            .mundozAntiXray$representationRuntimeAttachment()).thenReturn(new MinecraftRepresentationRuntimeAttachment(f.server()));
                    case "root" -> f.attachment().fail();
                    case "level" -> { f.root().removeLevel(f.level()); f.root().registerLevel(f.level()); }
                    case "observer" -> f.runtime().activeMutationObserver().orElseThrow().close();
                    case "binder" -> set(f.residency(), "subjectBinder", new MinecraftResidencySubjectBinder(CHUNK, f.tracker()));
                    case "disclosure" -> set(f.residency(), "disclosureLifecycle", new RepresentationDisclosureLifecycle());
                }
            }
            return current;
        }).when(binder).isCurrentBinding(binding);
        assertThrows(IllegalStateException.class, () -> account(capture));
        failed();
        verifyNoInteractions(disclosure);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void finalQueryObservesGenuineExitOrTerminalContainment(boolean terminal) {
        var capture = capture();
        var calls = new AtomicInteger();
        doAnswer(call -> {
            boolean current = (boolean) call.callRealMethod();
            if (calls.incrementAndGet() == 2) {
                if (terminal) f.runtime().invalidateAndPoisonChunk(CHUNK);
                else f.runtime().endResidency(f.player(), CHUNK);
            }
            return current;
        }).when(binder).isCurrentBinding(binding);
        assertEquals(terminal ? Accounted.TERMINAL_VISIBLE_ONLY : Rejected.RESIDENCY_ENDED, account(capture));
        verifyNoInteractions(disclosure);
        healthy();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void transitionObservedAfterFirstCurrentnessQueryRejectsBeforeCommit(boolean airReturn) {
        var capture = capture();
        var queries = new AtomicInteger();
        doAnswer(call -> {
            boolean current = (boolean) call.callRealMethod();
            if (queries.incrementAndGet() == 1) {
                if (airReturn) transition(Blocks.AIR.defaultBlockState());
                transition(airReturn ? Blocks.DIAMOND_ORE.defaultBlockState() : Blocks.GOLD_ORE.defaultBlockState());
            }
            return current;
        }).when(binder).isCurrentBinding(binding);
        assertEquals(Rejected.STALE_BINDING, account(capture));
        verifyNoInteractions(disclosure);
        healthy();
    }

    @Test
    void missingBindingCannotMaskMissingOwnedWatch() {
        var capture = capture();
        f.tracker().release(FIRST);
        assertThrows(IllegalStateException.class, () -> accountant.accountAuthoritativeExposure(
                capture, f.player(), f.residency(), Optional.empty()));
        failed();
    }

    @Test
    void terminalClassificationDoesNotClaimCandidateReadiness() {
        transition(Blocks.AIR.defaultBlockState());
        f.runtime().containBaselineSetupFailure(f.player(), f.residency());
        var capture = capture();
        when(f.chunk().getFullStatus()).thenReturn(FullChunkStatus.INACCESSIBLE);
        clearInvocations(binder, disclosure, f.chunk(), f.cache());
        assertEquals(Accounted.TERMINAL_VISIBLE_ONLY, account(capture));
        verifyNoInteractions(binder, disclosure, f.chunk(), f.cache());
        assertTrue(f.residency().protectedState().isEmpty());
        healthy();
    }

    @Test
    void unusableOpenBinderIsNotOrdinaryStaleWork() {
        var capture = capture();
        binder.close();
        assertThrows(IllegalStateException.class, () -> account(capture));
        failed();
    }

    @ParameterizedTest
    @ValueSource(strings = {"subjectBinder", "disclosureLifecycle"})
    void missingOpenProtectedComponentFailsOwnership(String field) throws Exception {
        var capture = capture();
        set(f.residency(), field, null);
        assertThrows(NullPointerException.class, () -> account(capture));
        failed();
        verifyNoInteractions(disclosure);
    }

    @Test
    void originRuntimeReplacementBeforeAccountingCannotBorrowNewOwnership() {
        var capture = capture();
        f.root().removeLevel(f.level());
        var replacement = f.root().registerLevel(f.level());
        var fresh = replacement.beginResidency(f.player(), CHUNK);
        assertThrows(IllegalStateException.class, () -> accountant.accountAuthoritativeExposure(
                capture, f.player(), fresh, Optional.of(binding)));
        failed();
        verifyNoInteractions(disclosure);
    }

    @Test
    void candidateDriftAfterAdmissionUsesChunkContainment() {
        var capture = capture();
        doAnswer(call -> {
            boolean current = (boolean) call.callRealMethod();
            when(f.cache().getChunkNow(CHUNK.x(), CHUNK.z())).thenReturn(mock(LevelChunk.class));
            return current;
        }).when(binder).isCurrentBinding(binding);
        assertThrows(IllegalStateException.class, () -> account(capture));
        assertEquals(MinecraftRepresentationResidency.State.VISIBLE_ONLY, f.residency().state());
        verifyNoInteractions(disclosure);
        healthy();
    }

    @Test
    void finalTokenlessCandidateCheckCannotBypassResidencyExit() {
        transition(Blocks.AIR.defaultBlockState());
        var capture = capture();
        var checks = new AtomicInteger();
        when(f.cache().getChunkNow(CHUNK.x(), CHUNK.z())).thenAnswer(call -> {
            if (checks.incrementAndGet() == 2) f.runtime().endResidency(f.player(), CHUNK);
            return f.chunk();
        });
        assertEquals(Rejected.RESIDENCY_ENDED, account(capture));
        verifyNoInteractions(disclosure);
        healthy();
    }

    @ParameterizedTest
    @ValueSource(strings = {"capture", "player", "residency", "binding"})
    void requiredArgumentsRejectNull(String missing) {
        var capture = capture();
        assertThrows(NullPointerException.class, () -> accountant.accountAuthoritativeExposure(
                missing.equals("capture") ? null : capture,
                missing.equals("player") ? null : f.player(),
                missing.equals("residency") ? null : f.residency(),
                missing.equals("binding") ? null : Optional.of(binding)));
        verifyNoInteractions(disclosure);
    }

    @ParameterizedTest
    @ValueSource(strings = {"query", "current", "commit"})
    void unexpectedExceptionsPropagateUnchanged(String stage) {
        var capture = capture();
        var failure = new IllegalArgumentException("unexpected " + stage);
        switch (stage) {
            case "query" -> doThrow(failure).when(f.tracker()).query(any());
            case "current" -> doThrow(failure).when(binder).isCurrentBinding(any());
            case "commit" -> doThrow(failure).when(disclosure).commitVisibility(any());
        }
        assertSame(failure, assertThrows(IllegalArgumentException.class, () -> account(capture)));
        if (!stage.equals("commit")) verifyNoInteractions(disclosure);
        committed(disclosure, binding, false);
    }

    @ParameterizedTest
    @ValueSource(strings = {"query", "current", "commit", "containment"})
    void fatalErrorsPropagateUnchanged(String stage) {
        var capture = capture();
        var fatal = new AssertionError("fatal " + stage);
        switch (stage) {
            case "query" -> doThrow(fatal).when(f.tracker()).query(any());
            case "current" -> doThrow(fatal).when(binder).isCurrentBinding(any());
            case "commit" -> doThrow(fatal).when(disclosure).commitVisibility(any());
            case "containment" -> {
                f.tracker().invalidateChunk(CHUNK);
                doThrow(fatal).when(f.tracker()).invalidateChunk(CHUNK);
            }
        }
        assertSame(fatal, assertThrows(AssertionError.class, () -> account(capture)));
        if (!stage.equals("commit")) verifyNoInteractions(disclosure);
    }

    @Test
    void failedChunkContainmentEscalates() {
        var capture = capture();
        f.tracker().invalidateChunk(CHUNK);
        doThrow(new IllegalStateException("failed cleanup")).when(f.tracker()).release(FIRST);
        assertThrows(IllegalStateException.class, () -> account(capture));
        failed();
        assertEquals(MinecraftRepresentationResidency.State.CLEANUP_FAILED, f.residency().state());
        verify(f.tracker(), times(1)).release(FIRST);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void candidateUnavailableAtAdmissionRejectsWithoutReconstructingState(boolean replacement) {
        var capture = capture();
        if (replacement) when(f.cache().getChunkNow(CHUNK.x(), CHUNK.z())).thenReturn(mock(LevelChunk.class));
        else when(f.chunk().getFullStatus()).thenReturn(FullChunkStatus.INACCESSIBLE);
        clearInvocations(f.chunk());
        assertEquals(Rejected.CANDIDATE_UNAVAILABLE, account(capture));
        verify(f.chunk(), never()).getBlockState(any());
        verifyNoInteractions(disclosure);
        healthy();
    }

    @Test
    void wrongThreadFailsBeforeOwnershipQueries() {
        var capture = capture();
        when(f.server().isSameThread()).thenReturn(false);
        assertThrows(IllegalStateException.class, () -> account(capture));
        verifyNoInteractions(disclosure);
    }

    @Test
    void provenanceSeamIsPackageScopedAndPublicPayloadIsUnchanged() throws Exception {
        assertSame(f.runtime(), capture().origin());
        for (String method : List.of("origin", "hasCurrentCandidate")) {
            int modifiers = AuthoritativeBlockUpdateCapture.class.getDeclaredMethod(method).getModifiers();
            assertFalse(Modifier.isPublic(modifiers) || Modifier.isProtected(modifiers) || Modifier.isPrivate(modifiers));
        }
        assertEquals(Set.of("position", "state", "occurrenceToken"), Arrays.stream(
                AuthoritativeBlockUpdateCapture.class.getDeclaredMethods()).filter(m -> Modifier.isPublic(m.getModifiers()))
                .map(m -> m.getName()).collect(Collectors.toSet()));
    }

    @Test
    void compiledAccountantHasOnlyApprovedDisconnectedCallerAndNoForbiddenWork() throws Exception {
        String prefix = "com/amadeu/mundozantixray/infrastructure/minecraft/runtime/attachment/";
        String accountantName = prefix + "MinecraftAuthoritativeExposureAccountant";
        String lifecycle = "com/amadeu/mundozantixray/application/representation/RepresentationDisclosureLifecycle";
        Set<String> commitCallers = new HashSet<>();
        Set<String> forbidden = Set.of("approve", "getBlockState", "setBlockState", "prepare", "resolve", "evaluate",
                "collect", "inventory", "ensureBaseline", "beginBaseline", "publishBaseline", "bindCompleteInventory",
                "acquire", "beginResidency", "containBaselineSetupFailure", "send", "append", "write", "schedule");
        Path classes = Path.of(MinecraftAuthoritativeExposureAccountant.class.getProtectionDomain()
                .getCodeSource().getLocation().toURI());
        try (var files = Files.walk(classes)) {
            for (Path file : files.filter(p -> p.toString().endsWith(".class")).toList()) {
                var node = new ClassNode();
                new ClassReader(Files.readAllBytes(file)).accept(node, 0);
                for (var method : node.methods) {
                    for (var instruction : method.instructions) {
                        if (!(instruction instanceof MethodInsnNode call)) continue;
                        if (!node.name.startsWith(accountantName)
                                && !node.name.equals(prefix + "MinecraftAuthoritativePositionCorrectionDelivery")
                                && !node.name.equals(prefix + "MinecraftOrdinaryBlockUpdateCoordinator")) {
                            assertNotEquals(accountantName, call.owner, "Production accountant caller: " + node.name);
                        }
                        if (call.owner.equals(lifecycle) && call.name.equals("commitVisibility")) commitCallers.add(node.name);
                        if (node.name.startsWith(accountantName)) {
                            assertFalse(forbidden.contains(call.name), call.owner + "." + call.name);
                            assertFalse(call.owner.startsWith("net/minecraft/network/"), call.owner);
                            assertFalse(call.owner.contains("RepresentationWriter"), call.owner);
                            assertFalse(call.owner.contains("RepresentationPreparer"), call.owner);
                        }
                    }
                }
            }
        }
        assertEquals(Set.of(accountantName, prefix + "MinecraftCurrentBindingRepresentationDelivery",
                prefix + "MinecraftSectionRepresentationComposer"), commitCallers);
    }

    private AccountingResult account(AuthoritativeBlockUpdateCapture capture) {
        return accountant.accountAuthoritativeExposure(capture, f.player(), f.residency(), Optional.of(binding));
    }

    private AuthoritativeBlockUpdateCapture capture() {
        return assertInstanceOf(AuthoritativeBlockUpdateCapture.class,
                new MinecraftAuthoritativeBlockUpdateCaptureCoordinator().capture(f.level(), f.chunk(), FIRST));
    }

    private BoundCandidate bind(MinecraftRepresentationResidency residency) {
        var candidate = new MinecraftProtectedSectionCandidate(new MinecraftSectionBlockPosition(1, 2, 3),
                BlockIdentityMapper.map(state).orElseThrow());
        return ((BindingSuccess) residency.protectedState().orElseThrow().subjectBinder()
                .bindCompleteInventory(-4, List.of(candidate))).candidates().getFirst();
    }

    private void transition(BlockState next) {
        BlockState before = state;
        state = next;
        f.runtime().activeMutationObserver().orElseThrow().observeTransition(f.chunk(), FIRST, before, next);
    }

    private static ServerPlayer player(ServerLevel level) {
        var player = mock(ServerPlayer.class);
        when(player.level()).thenReturn(level);
        return player;
    }

    private static void set(Object target, String name, Object value) throws Exception {
        var field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    private static void committed(RepresentationDisclosureLifecycle lifecycle, BoundCandidate bound, boolean expected) {
        var hidden = ReplacementResult.replaceWith(ReplacementRepresentation.STONE);
        assertEquals(expected ? ReplacementResult.keepVisible() : hidden, lifecycle.approve(bound.subject(), hidden));
    }

    private void healthy() {
        assertEquals(MinecraftRepresentationRuntimeAttachment.State.ACTIVE, f.attachment().snapshot().state());
        assertEquals(MinecraftServerRepresentationRuntime.State.ACTIVE, f.root().state());
    }

    private void failed() {
        assertEquals(MinecraftRepresentationRuntimeAttachment.State.FAILED, f.attachment().snapshot().state());
        assertEquals(MinecraftServerRepresentationRuntime.State.FAILED, f.root().state());
    }
}
