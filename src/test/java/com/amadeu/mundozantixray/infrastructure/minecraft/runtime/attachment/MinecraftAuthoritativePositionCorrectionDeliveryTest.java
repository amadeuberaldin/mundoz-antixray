package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment;

import com.amadeu.mundozantixray.domain.model.ReplacementRepresentation;
import com.amadeu.mundozantixray.domain.model.ReplacementResult;
import com.amadeu.mundozantixray.infrastructure.minecraft.adapter.BlockIdentityMapper;
import com.amadeu.mundozantixray.infrastructure.minecraft.adapter.MinecraftProtectedSectionCandidate;
import com.amadeu.mundozantixray.infrastructure.minecraft.adapter.MinecraftSectionBlockPosition;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.binding.MinecraftResidencySubjectBinder.BindingSuccess;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.binding.MinecraftResidencySubjectBinder.BoundCandidate;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftRepresentationResidency;
import io.netty.channel.ChannelFutureListener;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftCorrectionService.*;
import static com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftCorrectionWriteReceiptTest.future;
import static com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftResidencyBaselineCoordinatorTest.*;
import static com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftRepresentationResidency.CorrectionObligation.Scope.*;
import static com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftRepresentationResidency.CorrectionOutcome.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class MinecraftAuthoritativePositionCorrectionDeliveryTest {
    private final Fixture f = fixture();
    private final ServerGamePacketListenerImpl listener = mock(ServerGamePacketListenerImpl.class);
    private final List<ChannelFutureListener> writes = new ArrayList<>();
    private final List<ClientboundBlockUpdatePacket> packets = new ArrayList<>();
    private final List<Runnable> tasks = new ArrayList<>();
    private BlockState state = Blocks.DIAMOND_ORE.defaultBlockState();
    private final BoundCandidate binding;
    private final MinecraftAuthoritativePositionCorrectionDelivery delivery;
    private final MinecraftCorrectionService service;
    // Experimental test workload only, not production values.
    private final StepBudget budget = new StepBudget(4, 8, 4, 8, 8, 4, 4, 8);
    private long now;

    MinecraftAuthoritativePositionCorrectionDeliveryTest() {
        f.player().connection = listener;
        listener.player = f.player();
        when(listener.isAcceptingMessages()).thenReturn(true);
        when(f.chunk().getBlockState(any(BlockPos.class))).thenAnswer(call -> state);
        binding = bind(FIRST);
        doAnswer(call -> { tasks.add(call.getArgument(0)); return null; }).when(f.server()).executeIfPossible(any());
        doAnswer(call -> {
            packets.add(call.getArgument(0)); writes.add(call.getArgument(1)); return null;
        }).when(listener).send(any(ClientboundBlockUpdatePacket.class), any(ChannelFutureListener.class));
        delivery = new MinecraftAuthoritativePositionCorrectionDelivery(f.runtime());
        service = new MinecraftCorrectionService(f.runtime(), new ServicePolicy((time, work) -> time, 4, 1), delivery);
        latch(FIRST);
    }

    @Test void freshProtectedStateCommitsBeforeOutputWithoutBaseline() throws Exception {
        assertFalse(f.residency().baselineComplete());
        var disclosure = f.residency().protectedState().orElseThrow().disclosureLifecycle();
        step();
        assertEquals(ReplacementResult.keepVisible(), disclosure.approve(binding.subject(), hidden()));
        assertSame(state, packets.getFirst().getBlockState());
        assertEquals(FIRST, packets.getFirst().getPos());
        assertEquals(POSITIONS, f.residency().correctionObligation().scope());
        finish(0, true);
        assertEquals(NONE, f.residency().correctionObligation().scope());
        verifyNoInteractions(f.inventory());
        verify(f.level(), never()).getBlockState(any());
        assertFalse(f.residency().baselineComplete());
    }

    @Test void samePositionRelatchDuringHandoffSurvivesOldSuccess() throws Exception {
        doAnswer(call -> {
            packets.add(call.getArgument(0)); writes.add(call.getArgument(1));
            latch(FIRST);
            writes.getFirst().operationComplete(future(true));
            assertEquals(POSITIONS, f.residency().correctionObligation().scope());
            return null;
        }).when(listener).send(any(ClientboundBlockUpdatePacket.class), any(ChannelFutureListener.class));
        step(); runTasks();
        assertEquals(Set.of(FIRST), f.residency().correctionObligation().positions());
        assertFalse(f.residency().correctionSummary().activeAttempt());
    }

    @Test void successRequiresEveryWriteInClaim() throws Exception {
        bind(FIRST.above()); latch(FIRST.above());
        step();
        assertEquals(2, writes.size());
        finish(0, true);
        assertTrue(f.residency().correctionSummary().activeAttempt());
        finish(1, true);
        assertEquals(NONE, f.residency().correctionObligation().scope());
    }

    @Test void partialFailureRestoresWholeClaimAndRetryStaysVisible() throws Exception {
        bind(FIRST.above()); latch(FIRST.above());
        step(); finish(0, true); finish(1, false);
        assertEquals(Set.of(FIRST, FIRST.above()), f.residency().correctionObligation().positions());
        var disclosure = f.residency().protectedState().orElseThrow().disclosureLifecycle();
        assertEquals(ReplacementResult.keepVisible(), disclosure.approve(binding.subject(), hidden()));
        step(); finish(2, true); finish(3, true);
        assertEquals(NONE, f.residency().correctionObligation().scope());
    }

    @ParameterizedTest @ValueSource(booleans = {false, true})
    void immediateWriteCallbackWaitsForNormalHandoffReturn(boolean success) throws Exception {
        doAnswer(call -> {
            ((ChannelFutureListener) call.getArgument(1)).operationComplete(future(success));
            assertTrue(f.residency().correctionSummary().activeAttempt());
            assertTrue(tasks.isEmpty());
            return null;
        }).when(listener).send(any(ClientboundBlockUpdatePacket.class), any(ChannelFutureListener.class));
        doAnswer(call -> { ((Runnable) call.getArgument(0)).run(); return null; }).when(f.server()).executeIfPossible(any());
        step();
        assertEquals(success ? NONE : POSITIONS, f.residency().correctionObligation().scope());
    }

    @ParameterizedTest @ValueSource(booleans = {false, true})
    void throwingSendAfterReportedSuccessNeverClearsClaim(boolean fatal) throws Exception {
        Throwable failure = fatal ? new AssertionError("send") : new IllegalStateException("send");
        doAnswer(call -> {
            writes.add(call.getArgument(1));
            writes.getFirst().operationComplete(future(true));
            throw failure;
        }).when(listener).send(any(ClientboundBlockUpdatePacket.class), any(ChannelFutureListener.class));
        assertSame(failure, fatal ? assertThrows(AssertionError.class, this::step) : assertThrows(RuntimeException.class, this::step));
        writes.getFirst().operationComplete(future(true)); runTasks();
        assertEquals(POSITIONS, f.residency().correctionObligation().scope());
        assertEquals(ReplacementResult.keepVisible(), f.residency().protectedState().orElseThrow()
                .disclosureLifecycle().approve(binding.subject(), hidden()));
    }

    @Test void lateCallbackAfterExitAndReentryCannotAffectNewResidency() throws Exception {
        step();
        f.runtime().endResidency(f.player(), CHUNK);
        var next = f.runtime().beginResidency(f.player(), CHUNK);
        f.runtime().requireCorrection(f.player(), next, FIRST);
        finish(0, true);
        assertEquals(ENDED, f.residency().correctionObligation().scope());
        assertEquals(Set.of(FIRST), next.correctionObligation().positions());
    }

    @Test void oldDuplicateCallbackCannotCompleteLaterAttempt() throws Exception {
        step(); finish(0, false);
        step(); finish(0, true);
        assertTrue(f.residency().correctionSummary().activeAttempt());
        finish(1, true);
        assertEquals(NONE, f.residency().correctionObligation().scope());
    }

    @Test void newWholeDebtSurvivesOldPositionSuccess() throws Exception {
        step(); f.runtime().requireWholeChunkCorrection(f.player(), f.residency());
        finish(0, true);
        assertEquals(WHOLE_CHUNK, f.residency().correctionObligation().scope());
        step(); assertEquals(1, writes.size());
        assertFalse(f.residency().correctionSummary().activeAttempt());
    }

    @Test void terminalReadNeedsNoOccurrenceOrProtectedComponents() throws Exception {
        var attempt = f.runtime().claimCorrection(f.player(), f.residency(), 1).orElseThrow();
        f.runtime().invalidateAndPoisonChunk(CHUNK);
        assertTrue(f.residency().protectedState().isEmpty());
        clearInvocations(f.tracker());
        assertEquals(StartResult.ACCEPTED, delivery.begin(new AttemptView(f.player(), f.residency(), attempt), outcome -> {
            f.runtime().completeCorrection(f.player(), f.residency(), attempt, outcome);
            return CompletionResult.APPLIED;
        }));
        finish(0, true);
        verifyNoInteractions(f.tracker());
        assertEquals(MinecraftRepresentationResidency.State.VISIBLE_ONLY, f.residency().state());
        assertEquals(WHOLE_CHUNK, f.residency().correctionObligation().scope());
    }

    @Test void terminalUnavailableThenRegainUsesFreshStateWithoutNewLatch() throws Exception {
        var attempt = f.runtime().claimCorrection(f.player(), f.residency(), 1).orElseThrow();
        f.runtime().invalidateAndPoisonChunk(CHUNK);
        var work = new AttemptView(f.player(), f.residency(), attempt);
        var completion = mock(Completion.class);
        when(f.cache().getChunkNow(CHUNK.x(), CHUNK.z())).thenReturn(null);
        assertEquals(StartResult.NOT_READY, delivery.begin(work, completion));
        state = Blocks.GOLD_ORE.defaultBlockState();
        when(f.cache().getChunkNow(CHUNK.x(), CHUNK.z())).thenReturn(f.chunk());
        assertEquals(StartResult.ACCEPTED, delivery.begin(work, completion));
        assertSame(state, packets.getFirst().getBlockState());
        assertTrue(f.residency().protectedState().isEmpty());
    }

    @ParameterizedTest @ValueSource(booleans = {false, true})
    void tokenlessAirAndStoneIgnoreOldBinding(boolean air) throws Exception {
        transition(air ? Blocks.AIR.defaultBlockState() : Blocks.STONE.defaultBlockState());
        step(); finish(0, true);
        assertSame(state, packets.getFirst().getBlockState());
        assertEquals(hidden(), f.residency().protectedState().orElseThrow().disclosureLifecycle().approve(binding.subject(), hidden()));
    }

    @Test void newOccurrenceWithOldBindingDefersWithoutAcquisition() {
        transition(Blocks.AIR.defaultBlockState()); transition(Blocks.DIAMOND_ORE.defaultBlockState());
        clearInvocations(f.tracker());
        step();
        assertTrue(packets.isEmpty());
        assertEquals(POSITIONS, f.residency().correctionObligation().scope());
        verify(f.tracker(), never()).acquire(any(), any());
    }

    @Test void changedProtectedIdentityDefersOldSubject() {
        transition(Blocks.GOLD_ORE.defaultBlockState()); step();
        assertTrue(packets.isEmpty());
        assertEquals(hidden(), f.residency().protectedState().orElseThrow().disclosureLifecycle().approve(binding.subject(), hidden()));
    }

    @Test void missingBindingWithOtherRecipientWatchDefers() {
        BlockPos other = FIRST.above();
        f.tracker().acquire(other, BlockIdentityMapper.map(state));
        f.runtime().completeCorrection(f.player(), f.residency(), f.runtime().claimCorrection(f.player(), f.residency(), 1).orElseThrow(), SUCCESS);
        latch(other); step();
        assertTrue(packets.isEmpty());
        assertEquals(Set.of(other), f.residency().correctionObligation().positions());
    }

    @Test void unwatchedProtectedPositionDefers() {
        f.runtime().completeCorrection(f.player(), f.residency(), f.runtime().claimCorrection(f.player(), f.residency(), 1).orElseThrow(), SUCCESS);
        latch(FIRST.above()); step();
        assertTrue(packets.isEmpty());
        assertEquals(POSITIONS, f.residency().correctionObligation().scope());
    }

    @Test void blockEntityStateIsExplicitlyUnsupported() {
        transition(Blocks.CHEST.defaultBlockState()); step();
        assertTrue(packets.isEmpty());
        assertEquals(POSITIONS, f.residency().correctionObligation().scope());
    }

    @Test void unavailableThenReadyUsesFreshCurrentState() throws Exception {
        when(f.cache().getChunkNow(CHUNK.x(), CHUNK.z())).thenReturn(null); step();
        assertTrue(packets.isEmpty());
        transition(Blocks.AIR.defaultBlockState());
        when(f.cache().getChunkNow(CHUNK.x(), CHUNK.z())).thenReturn(f.chunk());
        step(); finish(0, true);
        assertSame(Blocks.AIR.defaultBlockState(), packets.getFirst().getBlockState());
        assertTrue(mockingDetails(f.cache()).getInvocations().stream().allMatch(i -> i.getMethod().getName().equals("getChunkNow")));
    }

    @Test void invalidatedOccurrenceUsesExistingContainment() {
        f.tracker().invalidateChunk(CHUNK);
        assertThrows(IllegalStateException.class, this::step);
        assertEquals(MinecraftRepresentationResidency.State.VISIBLE_ONLY, f.residency().state());
        assertEquals(WHOLE_CHUNK, f.residency().correctionObligation().scope());
        assertTrue(packets.isEmpty());
    }

    @Test void staleAttemptCannotOutput() {
        var old = f.runtime().claimCorrection(f.player(), f.residency(), 1).orElseThrow();
        f.runtime().completeCorrection(f.player(), f.residency(), old, FAILURE);
        var next = f.runtime().claimCorrection(f.player(), f.residency(), 1).orElseThrow();
        assertEquals(StartResult.PREPARATION_REJECTED, delivery.begin(new AttemptView(f.player(), f.residency(), old), mock(Completion.class)));
        assertTrue(f.runtime().isCurrentCorrectionAttempt(f.player(), f.residency(), next));
        assertTrue(packets.isEmpty());
    }

    @Test void wrongThreadRejectedBeforeOutput() {
        var attempt = f.runtime().claimCorrection(f.player(), f.residency(), 1).orElseThrow();
        when(f.server().isSameThread()).thenReturn(false);
        assertThrows(IllegalStateException.class, () -> delivery.begin(new AttemptView(f.player(), f.residency(), attempt), mock(Completion.class)));
        assertTrue(packets.isEmpty());
    }

    @Test void callbackOnlyQueuesUntilServerThreadRuns() throws Exception {
        step();
        when(f.server().isSameThread()).thenReturn(false);
        writes.getFirst().operationComplete(future(true));
        assertTrue(f.residency().correctionSummary().activeAttempt());
        when(f.server().isSameThread()).thenReturn(true); runTasks();
        assertEquals(NONE, f.residency().correctionObligation().scope());
    }

    @Test void fullLossAfterWriteDoesNotErasePromotedTerminalDebt() throws Exception {
        step(); f.runtime().invalidateAndPoisonChunk(CHUNK); finish(0, true);
        assertEquals(WHOLE_CHUNK, f.residency().correctionObligation().scope());
        assertTrue(f.residency().protectedState().isEmpty());
    }

    @Test void queuedSuccessCannotBypassOwnerFailure() throws Exception {
        step(); writes.getFirst().operationComplete(future(true));
        f.attachment().fail();
        assertThrows(IllegalStateException.class, this::runTasks);
        assertNotEquals(NONE, f.residency().correctionObligation().scope());
    }

    @Test void existingBindingLookupPreservesExactSubjectTokenAndCopiesPosition() {
        var binder = f.residency().protectedState().orElseThrow().subjectBinder();
        var mutable = FIRST.mutable();
        var found = binder.existingBinding(mutable).orElseThrow();
        mutable.setY(0);
        assertEquals(FIRST, found.authoritativePosition());
        assertSame(binding.subject(), found.subject());
        assertSame(binding.occurrenceToken(), found.occurrenceToken());
        assertTrue(binder.isCurrentBinding(found));
        assertTrue(binder.existingBinding(FIRST.above()).isEmpty());
        assertThrows(IllegalArgumentException.class, () -> binder.existingBinding(FIRST.offset(16, 0, 0)));
    }

    @Test void existingLookupDoesNotRepairStaleOccurrenceOrAcquire() {
        var binder = f.residency().protectedState().orElseThrow().subjectBinder();
        transition(Blocks.GOLD_ORE.defaultBlockState());
        clearInvocations(f.tracker());
        var found = binder.existingBinding(FIRST).orElseThrow();
        assertSame(binding.subject(), found.subject());
        assertSame(binding.occurrenceToken(), found.occurrenceToken());
        verifyNoInteractions(f.tracker());
        assertFalse(binder.isCurrentBinding(found));
        f.runtime().invalidateAndPoisonChunk(CHUNK);
        assertTrue(binder.existingBinding(FIRST).isEmpty());
    }

    @Test void sameOccurrencePropertyChangeUsesFreshConcreteState() throws Exception {
        transition(Blocks.REDSTONE_ORE.defaultBlockState());
        var redstone = bind(FIRST);
        transition(Blocks.REDSTONE_ORE.defaultBlockState().setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.LIT, true));
        step(); finish(0, true);
        assertSame(state, packets.getFirst().getBlockState());
        assertSame(redstone.occurrenceToken(), f.residency().protectedState().orElseThrow().subjectBinder()
                .existingBinding(FIRST).orElseThrow().occurrenceToken());
    }

    @Test void anotherRecipientSubjectAndDebtRemainIndependent() throws Exception {
        var otherPlayer = mock(net.minecraft.server.level.ServerPlayer.class);
        when(otherPlayer.level()).thenReturn(f.level());
        var other = f.runtime().beginResidency(otherPlayer, CHUNK);
        var otherBinding = ((BindingSuccess) other.protectedState().orElseThrow().subjectBinder()
                .bindCompleteInventory(-4, List.of(DIAMOND))).candidates().getFirst();
        f.runtime().requireCorrection(otherPlayer, other, FIRST);
        // Only drive the first recipient's exact claim, without scheduling the other listener.
        var attempt = f.runtime().claimCorrection(f.player(), f.residency(), 1).orElseThrow();
        delivery.begin(new AttemptView(f.player(), f.residency(), attempt), outcome -> {
            f.runtime().completeCorrection(f.player(), f.residency(), attempt, outcome);
            return CompletionResult.APPLIED;
        });
        finish(0, true);
        assertEquals(POSITIONS, other.correctionObligation().scope());
        assertEquals(hidden(), other.protectedState().orElseThrow().disclosureLifecycle().approve(otherBinding.subject(), hidden()));
    }

    @Test void disconnectedConnectionDefersWithoutPacket() {
        when(listener.isAcceptingMessages()).thenReturn(false);
        step();
        assertTrue(packets.isEmpty());
        assertEquals(POSITIONS, f.residency().correctionObligation().scope());
    }

    @Test void wrongPlayerCannotBorrowClaim() {
        var attempt = f.runtime().claimCorrection(f.player(), f.residency(), 1).orElseThrow();
        var other = mock(net.minecraft.server.level.ServerPlayer.class);
        when(other.level()).thenReturn(f.level());
        assertThrows(IllegalStateException.class, () -> delivery.begin(new AttemptView(other, f.residency(), attempt), mock(Completion.class)));
        assertTrue(packets.isEmpty());
    }

    @Test void wrongLevelFailsWithoutOutput() {
        var attempt = f.runtime().claimCorrection(f.player(), f.residency(), 1).orElseThrow();
        when(f.player().level()).thenReturn(mock(net.minecraft.server.level.ServerLevel.class));
        assertThrows(IllegalStateException.class, () -> delivery.begin(new AttemptView(f.player(), f.residency(), attempt), mock(Completion.class)));
        assertTrue(packets.isEmpty());
    }

    @Test void foreignAttemptCannotAuthorizeCurrentResidency() {
        var old = f.runtime().claimCorrection(f.player(), f.residency(), 1).orElseThrow();
        f.runtime().endResidency(f.player(), CHUNK);
        var next = f.runtime().beginResidency(f.player(), CHUNK);
        f.runtime().requireCorrection(f.player(), next, FIRST);
        var fresh = f.runtime().claimCorrection(f.player(), next, 1).orElseThrow();
        assertEquals(StartResult.PREPARATION_REJECTED, delivery.begin(new AttemptView(f.player(), next, old), mock(Completion.class)));
        assertTrue(f.runtime().isCurrentCorrectionAttempt(f.player(), next, fresh));
    }

    @Test void terminalConcreteChangeDuringReadRejects() {
        var attempt = f.runtime().claimCorrection(f.player(), f.residency(), 1).orElseThrow();
        f.runtime().invalidateAndPoisonChunk(CHUNK);
        when(f.chunk().getBlockState(any())).thenReturn(state, Blocks.AIR.defaultBlockState());
        assertEquals(StartResult.PREPARATION_REJECTED, delivery.begin(new AttemptView(f.player(), f.residency(), attempt), mock(Completion.class)));
        assertTrue(packets.isEmpty());
    }

    @Test void terminalForeignSectionIsStructuralFailure() {
        var attempt = f.runtime().claimCorrection(f.player(), f.residency(), 1).orElseThrow();
        f.runtime().invalidateAndPoisonChunk(CHUNK);
        when(f.chunk().getSection(anyInt())).thenReturn(mock(net.minecraft.world.level.chunk.LevelChunkSection.class));
        assertThrows(IllegalStateException.class, () -> delivery.begin(new AttemptView(f.player(), f.residency(), attempt), mock(Completion.class)));
        assertTrue(packets.isEmpty());
    }

    @Test void terminalExitDuringReadRejectsWithoutOutput() {
        var attempt = f.runtime().claimCorrection(f.player(), f.residency(), 1).orElseThrow();
        f.runtime().invalidateAndPoisonChunk(CHUNK);
        when(f.chunk().getBlockState(any())).thenAnswer(call -> {
            f.runtime().endResidency(f.player(), CHUNK); return state;
        });
        assertEquals(StartResult.PREPARATION_REJECTED, delivery.begin(new AttemptView(f.player(), f.residency(), attempt), mock(Completion.class)));
        assertTrue(packets.isEmpty());
    }

    @ParameterizedTest @ValueSource(booleans = {false, true})
    void preparationExceptionPreservesDebtAndPropagates(boolean fatal) {
        Throwable problem = fatal ? new AssertionError("read") : new IllegalStateException("read");
        when(f.chunk().getBlockState(any())).thenAnswer(call -> { throw problem; });
        assertSame(problem, fatal ? assertThrows(AssertionError.class, this::step) : assertThrows(IllegalStateException.class, this::step));
        assertEquals(POSITIONS, f.residency().correctionObligation().scope());
        assertTrue(packets.isEmpty());
    }

    @Test void packetConstructionFailureDoesNotRollBackCommitment() {
        try (var ignored = mockConstruction(ClientboundBlockUpdatePacket.class, (packet, context) -> {
            throw new IllegalStateException("construction");
        })) {
            assertThrows(RuntimeException.class, this::step);
        }
        assertTrue(packets.isEmpty());
        assertEquals(POSITIONS, f.residency().correctionObligation().scope());
        assertEquals(ReplacementResult.keepVisible(), f.residency().protectedState().orElseThrow()
                .disclosureLifecycle().approve(binding.subject(), hidden()));
    }

    @Test void listenerReplacementAfterCommitmentFailsOwnership() {
        var disclosure = f.residency().protectedState().orElseThrow().disclosureLifecycle();
        when(listener.isAcceptingMessages()).thenAnswer(call -> {
            if (disclosure.approve(binding.subject(), hidden()).equals(ReplacementResult.keepVisible())) {
                f.player().connection = mock(ServerGamePacketListenerImpl.class);
            }
            return true;
        });
        assertThrows(IllegalStateException.class, this::step);
        assertTrue(packets.isEmpty());
        assertEquals(MinecraftRepresentationRuntimeAttachment.State.FAILED, f.attachment().snapshot().state());
    }

    @Test void protectedComponentReplacementAfterCommitmentFailsOwnership() throws Exception {
        var disclosure = f.residency().protectedState().orElseThrow().disclosureLifecycle();
        var field = MinecraftRepresentationResidency.class.getDeclaredField("disclosureLifecycle");
        field.setAccessible(true);
        when(listener.isAcceptingMessages()).thenAnswer(call -> {
            if (disclosure.approve(binding.subject(), hidden()).equals(ReplacementResult.keepVisible())) {
                field.set(f.residency(), new com.amadeu.mundozantixray.application.representation.RepresentationDisclosureLifecycle());
            }
            return true;
        });
        assertThrows(IllegalStateException.class, this::step);
        assertTrue(packets.isEmpty());
        assertEquals(MinecraftRepresentationRuntimeAttachment.State.FAILED, f.attachment().snapshot().state());
    }

    @Test void terminalTransitionAfterCommitmentDefersOldMaterial() {
        var disclosure = f.residency().protectedState().orElseThrow().disclosureLifecycle();
        var once = new java.util.concurrent.atomic.AtomicBoolean();
        when(listener.isAcceptingMessages()).thenAnswer(call -> {
            if (!once.get() && disclosure.approve(binding.subject(), hidden()).equals(ReplacementResult.keepVisible())) {
                once.set(true); f.runtime().invalidateAndPoisonChunk(CHUNK);
            }
            return true;
        });
        step();
        assertTrue(packets.isEmpty());
        assertEquals(WHOLE_CHUNK, f.residency().correctionObligation().scope());
        assertEquals(MinecraftRepresentationResidency.State.VISIBLE_ONLY, f.residency().state());
    }

    @Test void missingOwnedWatchUsesBroaderFailure() {
        f.tracker().release(FIRST);
        assertThrows(IllegalStateException.class, this::step);
        assertTrue(packets.isEmpty());
        assertEquals(MinecraftRepresentationRuntimeAttachment.State.FAILED, f.attachment().snapshot().state());
    }

    @Test void rejectedCompletionDispatchCannotFabricateSuccess() throws Exception {
        step();
        var rejection = new java.util.concurrent.RejectedExecutionException("stopped");
        doThrow(rejection).when(f.server()).executeIfPossible(any());
        assertSame(rejection, assertThrows(java.util.concurrent.RejectedExecutionException.class,
                () -> writes.getFirst().operationComplete(future(true))));
        assertTrue(f.residency().correctionSummary().activeAttempt());
        assertEquals(POSITIONS, f.residency().correctionObligation().scope());
    }

    @Test void secondPositionIsFreshAfterReentrantSendOfFirst() throws Exception {
        bind(FIRST.above()); latch(FIRST.above());
        doAnswer(call -> {
            packets.add(call.getArgument(0)); writes.add(call.getArgument(1));
            if (packets.size() == 1) {
                var before = state; state = Blocks.AIR.defaultBlockState();
                f.runtime().activeMutationObserver().orElseThrow().observeTransition(f.chunk(), FIRST.above(), before, state);
            }
            return null;
        }).when(listener).send(any(ClientboundBlockUpdatePacket.class), any(ChannelFutureListener.class));
        step();
        assertSame(Blocks.DIAMOND_ORE.defaultBlockState(), packets.getFirst().getBlockState());
        assertSame(Blocks.AIR.defaultBlockState(), packets.getLast().getBlockState());
        finish(0, true); finish(1, true);
        assertEquals(NONE, f.residency().correctionObligation().scope());
    }

    private BoundCandidate bind(BlockPos position) {
        return ((BindingSuccess) f.residency().protectedState().orElseThrow().subjectBinder().bindCompleteInventory(
                position.getY() >> 4, List.of(new MinecraftProtectedSectionCandidate(new MinecraftSectionBlockPosition(
                        position.getX() & 15, position.getY() & 15, position.getZ() & 15), BlockIdentityMapper.map(state).orElseThrow())))).candidates().getFirst();
    }
    private void transition(BlockState next) {
        BlockState previous = state; state = next;
        f.runtime().activeMutationObserver().orElseThrow().observeTransition(f.chunk(), FIRST, previous, next);
    }
    private void latch(BlockPos position) { f.runtime().requireCorrection(f.player(), f.residency(), position); }
    private void step() { service.step(++now, budget); }
    private void finish(int index, boolean success) throws Exception { writes.get(index).operationComplete(future(success)); runTasks(); }
    private void runTasks() { var copy = List.copyOf(tasks); tasks.clear(); copy.forEach(Runnable::run); }
    private static ReplacementResult hidden() { return ReplacementResult.replaceWith(ReplacementRepresentation.STONE); }
}
