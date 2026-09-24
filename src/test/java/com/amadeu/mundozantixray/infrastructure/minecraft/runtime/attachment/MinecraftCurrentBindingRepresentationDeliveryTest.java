package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment;

import com.amadeu.mundozantixray.application.observation.ObservationPathEvaluationService;
import com.amadeu.mundozantixray.application.protection.ProtectionEvaluationService;
import com.amadeu.mundozantixray.application.replacement.ReplacementEvaluationService;
import com.amadeu.mundozantixray.application.representation.RepresentationDisclosureLifecycle;
import com.amadeu.mundozantixray.application.reveal.RevealCoordinationService;
import com.amadeu.mundozantixray.domain.model.BlockIdentity;
import com.amadeu.mundozantixray.domain.model.ObservationContext;
import com.amadeu.mundozantixray.domain.model.ObservationPathBehavior;
import com.amadeu.mundozantixray.domain.model.ReplacementRepresentation;
import com.amadeu.mundozantixray.domain.model.ReplacementResult;
import com.amadeu.mundozantixray.domain.policy.DefaultObservationPolicy;
import com.amadeu.mundozantixray.domain.protection.DefaultBlockProtectionRule;
import com.amadeu.mundozantixray.domain.protection.DefaultProtectionPolicy;
import com.amadeu.mundozantixray.domain.replacement.DefaultReplacementPolicy;
import com.amadeu.mundozantixray.domain.reveal.DefaultRevealPolicy;
import com.amadeu.mundozantixray.domain.service.ObservationEvaluationService;
import com.amadeu.mundozantixray.infrastructure.minecraft.adapter.BlockIdentityMapper;
import com.amadeu.mundozantixray.infrastructure.minecraft.adapter.BlockPositionMapper;
import com.amadeu.mundozantixray.infrastructure.minecraft.adapter.MinecraftBlockRepresentationResolver;
import com.amadeu.mundozantixray.infrastructure.minecraft.adapter.MinecraftDesiredBlockStateMapper;
import com.amadeu.mundozantixray.infrastructure.minecraft.adapter.MinecraftObservationPathClassifier;
import com.amadeu.mundozantixray.infrastructure.minecraft.adapter.MinecraftObservationPathCollector;
import com.amadeu.mundozantixray.infrastructure.minecraft.adapter.MinecraftObservationTargetSampler;
import com.amadeu.mundozantixray.infrastructure.minecraft.adapter.MinecraftProtectedSectionCandidate;
import com.amadeu.mundozantixray.infrastructure.minecraft.adapter.MinecraftSectionReplacementCandidateSource;
import com.amadeu.mundozantixray.infrastructure.minecraft.adapter.ReplacementContextMapper;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftCurrentBindingRepresentationPreparer.PreparedRepresentation;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftResidencyBaselineCoordinatorTest.Fixture;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.binding.MinecraftResidencySubjectBinder;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.binding.MinecraftResidencySubjectBinder.BindingSuccess;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.binding.MinecraftResidencySubjectBinder.BoundCandidate;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftServerRepresentationRuntime;
import net.minecraft.CrashReport;
import net.minecraft.ReportedException;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;

import static com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftResidencyBaselineCoordinatorTest.CHUNK;
import static com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftResidencyBaselineCoordinatorTest.DIAMOND;
import static com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftResidencyBaselineCoordinatorTest.FIRST;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class MinecraftCurrentBindingRepresentationDeliveryTest {
    private final Fixture f = MinecraftResidencyBaselineCoordinatorTest.fixture();
    private final MinecraftObservationPathCollector collector = spy(new MinecraftObservationPathCollector(
            new MinecraftObservationTargetSampler(), new MinecraftObservationPathClassifier()));
    private final ObservationPathEvaluationService observation = new ObservationPathEvaluationService(
            new ObservationEvaluationService(new DefaultObservationPolicy()));
    private final MinecraftSectionReplacementCandidateSource terrain = spy(new MinecraftSectionReplacementCandidateSource());
    private final ProtectionEvaluationService protection = spy(new ProtectionEvaluationService(
            new DefaultProtectionPolicy(new DefaultBlockProtectionRule())));
    private final RevealCoordinationService reveal = spy(new RevealCoordinationService(protection,
            new DefaultRevealPolicy(), new ReplacementEvaluationService(new DefaultReplacementPolicy())));
    private final MinecraftBlockRepresentationResolver resolver = spy(new MinecraftBlockRepresentationResolver(
            new MinecraftDesiredBlockStateMapper()));
    private final MinecraftCurrentBindingRepresentationPreparer preparer = spy(new MinecraftCurrentBindingRepresentationPreparer(
            collector, observation, terrain, new ReplacementContextMapper(), reveal, resolver));
    private final MinecraftCurrentBindingRepresentationDelivery delivery = new MinecraftCurrentBindingRepresentationDelivery(preparer);
    private final ServerGamePacketListenerImpl listener = mock(ServerGamePacketListenerImpl.class);
    private final MinecraftResidencySubjectBinder binder;
    private final RepresentationDisclosureLifecycle lifecycle;
    private BoundCandidate binding;

    MinecraftCurrentBindingRepresentationDeliveryTest() throws Exception {
        // Baseline inventory coverage has its own tests. Establish real ownership
        // and publication here without recording 12,288 Mockito reads per case.
        doReturn(List.of(DIAMOND)).when(f.inventory()).inventory(f.sections()[0]);
        doReturn(List.of()).when(f.inventory()).inventory(f.sections()[1]);
        doReturn(List.of()).when(f.inventory()).inventory(f.sections()[2]);
        assertEquals(MinecraftResidencyBaselineCoordinator.Result.COMPLETE,
                f.coordinator().ensureBaseline(f.level(), f.player(), f.residency(), f.chunk()));
        binder = spy(f.residency().protectedState().orElseThrow().subjectBinder());
        lifecycle = spy(f.residency().protectedState().orElseThrow().disclosureLifecycle());
        set(f.residency(), "subjectBinder", binder);
        set(f.residency(), "disclosureLifecycle", lifecycle);
        binding = bind(binder, DIAMOND);
        when(f.chunk().getBlockState(any(BlockPos.class))).thenAnswer(call -> {
            BlockPos position = call.getArgument(0);
            return position.equals(FIRST) ? f.sections()[0].getBlockState(1, 2, 3) : Blocks.AIR.defaultBlockState();
        });
        when(f.sections()[0].maybeHas(any())).thenAnswer(call ->
                call.<Predicate<BlockState>>getArgument(0).test(Blocks.STONE.defaultBlockState()));
        camera(f.player(), new Vec3(FIRST.getX() - 0.75, FIRST.getY() + 0.5, FIRST.getZ() + 0.5));
        f.player().connection = listener;
        listener.player = f.player();
        when(listener.isAcceptingMessages()).thenReturn(true);
        clearInvocations(binder, lifecycle, f.tracker(), f.inventory(), f.player(), f.chunk(), f.sections()[0]);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void exactFreshPacketAndDisclosureAreProvenAtSendEntry(boolean hidden) {
        if (hidden) hidden();
        var evidence = new AtomicReference<PreparedRepresentation>();
        doAnswer(call -> {
            @SuppressWarnings("unchecked")
            var result = (Optional<PreparedRepresentation>) call.callRealMethod();
            var prepared = spy(result.orElseThrow());
            evidence.set(prepared);
            // Delivery must not read mutable Minecraft state after the final proof.
            clearInvocations(f.level(), f.chunk(), f.cache());
            for (var section : f.sections()) clearInvocations(section);
            return Optional.of(prepared);
        }).when(preparer).prepare(f.level(), f.player(), f.residency(), f.chunk(), binding);
        doAnswer(call -> {
            var packet = assertInstanceOf(ClientboundBlockUpdatePacket.class, call.getArgument(0));
            assertSame(binding.authoritativePosition(), packet.getPos());
            assertFalse(packet.getPos() instanceof BlockPos.MutableBlockPos);
            assertSame(hidden ? Blocks.STONE.defaultBlockState() : Blocks.DIAMOND_ORE.defaultBlockState(),
                    packet.getBlockState());
            verify(evidence.get()).representationState();
            verify(evidence.get()).exposesAuthoritativeState();
            assertSame(evidence.get().representationState(), packet.getBlockState());
            assertCommitted(lifecycle, binding, !hidden);
            verifyNoInteractions(f.level(), f.chunk(), f.cache());
            for (var section : f.sections()) verifyNoInteractions(section);
            return null;
        }).when(listener).send(any(Packet.class));

        assertTrue(deliver());
        verify(preparer).prepare(f.level(), f.player(), f.residency(), f.chunk(), binding);
        var order = inOrder(preparer, lifecycle, listener);
        order.verify(preparer).prepare(f.level(), f.player(), f.residency(), f.chunk(), binding);
        if (!hidden) order.verify(lifecycle).commitVisibility(binding.subject());
        order.verify(listener).send(any(ClientboundBlockUpdatePacket.class));
        verify(lifecycle, times(hidden ? 0 : 1)).commitVisibility(any());
    }

    @Test
    void alreadyCommittedSubjectRemainsAuthoritativeAtHandoff() {
        lifecycle.commitVisibility(binding.subject());
        clearInvocations(lifecycle);
        hidden();
        expectPacket(Blocks.DIAMOND_ORE.defaultBlockState(), true);
        assertTrue(deliver());
        verify(lifecycle).commitVisibility(binding.subject());
    }

    @Test
    void preparationAloneStillDoesNotCommitOrSend() {
        var result = preparer.prepare(f.level(), f.player(), f.residency(), f.chunk(), binding).orElseThrow();
        assertTrue(result.exposesAuthoritativeState());
        assertCommitted(lifecycle, binding, false);
        verify(lifecycle, never()).commitVisibility(any());
        verify(listener, never()).send(any(Packet.class));
    }

    @Test
    void replacementConcretelyEqualToAuthoritativeStateCommitsBeforeSend() {
        hidden();
        // Exercise concrete aliasing without changing the production terrain policy.
        doReturn(Optional.of(Blocks.DIAMOND_ORE.defaultBlockState()))
                .when(resolver).resolve(any(), any(), any(), any());
        expectPacket(Blocks.DIAMOND_ORE.defaultBlockState(), true);
        assertTrue(deliver());
        verify(resolver).resolve(eq(f.chunk()), eq(BlockPositionMapper.toDomain(FIRST)),
                eq(BlockIdentity.DIAMOND_ORE), eq(replacementRequest()));
    }

    @Test
    void differentPropertiesOfSameProtectedIdentityUsePreparedNonExposureEvidence() {
        BlockState authoritative = Blocks.REDSTONE_ORE.defaultBlockState();
        BlockState different = authoritative.setValue(BlockStateProperties.LIT, true);
        assertEquals(BlockIdentityMapper.map(authoritative), BlockIdentityMapper.map(different));
        transition(authoritative);
        binding = bind(binder, new MinecraftProtectedSectionCandidate(DIAMOND.position(), BlockIdentity.REDSTONE_ORE));
        hidden();
        doReturn(Optional.of(different)).when(resolver).resolve(any(), any(), any(), any());
        expectPacket(different, false);
        assertTrue(deliver());
        verify(lifecycle, never()).commitVisibility(any());
    }

    @Test
    void propertyMutationBeforeAttemptUsesCurrentStateAndPreservesBinding() {
        transition(Blocks.REDSTONE_ORE.defaultBlockState());
        binding = bind(binder, new MinecraftProtectedSectionCandidate(DIAMOND.position(), BlockIdentity.REDSTONE_ORE));
        var token = binding.occurrenceToken();
        var subject = binding.subject();
        BlockState lit = Blocks.REDSTONE_ORE.defaultBlockState().setValue(BlockStateProperties.LIT, true);
        transition(lit);
        assertTrue(binder.isCurrentBinding(binding));
        expectPacket(lit, true);
        assertTrue(deliver());
        assertSame(token, binding.occurrenceToken());
        assertSame(subject, binding.subject());
    }

    @Test
    void sameIdentityConcreteDriftDuringPreparationRejectsHandoff() {
        transition(Blocks.REDSTONE_ORE.defaultBlockState());
        binding = bind(binder, new MinecraftProtectedSectionCandidate(DIAMOND.position(), BlockIdentity.REDSTONE_ORE));
        doAnswer(call -> {
            var result = call.callRealMethod();
            transition(Blocks.REDSTONE_ORE.defaultBlockState().setValue(BlockStateProperties.LIT, true));
            return result;
        }).when(resolver).resolve(any(), any(), any(), any());
        assertFalse(deliver());
        assertTrue(binder.isCurrentBinding(binding));
        assertNoHandoffOrCommit();
    }

    @Test
    void emptyConcreteResolutionReturnsFalseWithoutHandoff() {
        doReturn(Optional.empty()).when(resolver).resolve(any(), any(), any(), any());
        assertFalse(deliver());
        verify(preparer).prepare(f.level(), f.player(), f.residency(), f.chunk(), binding);
        assertNoHandoffOrCommit();
    }

    @ParameterizedTest
    @ValueSource(strings = {"otherSubject", "identity", "airReturn", "full", "residency", "chunk", "notFull", "baseline"})
    void staleOrUnavailableExactInputsReturnFalse(String change) throws Exception {
        switch (change) {
            case "otherSubject" -> binding = new BoundCandidate(binding.candidate(), FIRST, binding.occurrenceToken(),
                    com.amadeu.mundozantixray.domain.model.AuthoritativeInformationSubject.create());
            case "identity" -> transition(Blocks.GOLD_ORE.defaultBlockState());
            case "airReturn" -> {
                transition(Blocks.AIR.defaultBlockState());
                transition(Blocks.DIAMOND_ORE.defaultBlockState());
            }
            case "full" -> new MinecraftRepresentationAvailabilityCoordinator().onFullStatusTransition(
                    f.level(), CHUNK, FullChunkStatus.FULL, FullChunkStatus.INACCESSIBLE);
            case "residency" -> {
                f.runtime().endResidency(f.player(), CHUNK);
                f.runtime().beginResidency(f.player(), CHUNK);
            }
            case "chunk" -> when(f.cache().getChunkNow(CHUNK.x(), CHUNK.z())).thenReturn(mock(LevelChunk.class));
            case "notFull" -> when(f.chunk().getFullStatus()).thenReturn(FullChunkStatus.INACCESSIBLE);
            case "baseline" -> set(f.residency(), "baselineComplete", false);
        }
        assertFalse(deliver());
        assertNoHandoffOrCommit();
        assertHealthy();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void disconnectedOrNotAcceptingBeforePreparationIsOrdinaryRejection(boolean disconnected) {
        if (disconnected) when(f.player().hasDisconnected()).thenReturn(true);
        else when(listener.isAcceptingMessages()).thenReturn(false);
        assertFalse(deliver());
        verifyNoInteractions(preparer);
        assertNoHandoffOrCommit();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void disconnectOrAdmissionLossAtSecondCheckDoesNotCommit(boolean disconnected) {
        if (disconnected) when(f.player().hasDisconnected()).thenReturn(false, true);
        else when(listener.isAcceptingMessages()).thenReturn(true, false);
        assertFalse(deliver());
        verify(preparer).prepare(f.level(), f.player(), f.residency(), f.chunk(), binding);
        assertNoHandoffOrCommit();
    }

    @ParameterizedTest
    @ValueSource(strings = {"missing", "foreign"})
    void invalidInitialListenerAssociationIsStructural(String problem) {
        if (problem.equals("missing")) f.player().connection = null;
        else listener.player = mock(ServerPlayer.class);
        assertThrows(IllegalStateException.class, this::deliver);
        verifyNoInteractions(preparer);
        assertNoHandoffOrCommit();
    }

    @ParameterizedTest
    @ValueSource(strings = {"missing", "foreign", "replaced"})
    void changedListenerAssociationAfterPreparationIsStructural(String problem) {
        var replacementListener = mock(ServerGamePacketListenerImpl.class);
        replacementListener.player = f.player();
        doAnswer(call -> {
            var result = call.callRealMethod();
            switch (problem) {
                case "missing" -> f.player().connection = null;
                case "foreign" -> listener.player = mock(ServerPlayer.class);
                case "replaced" -> f.player().connection = replacementListener;
            }
            return result;
        }).when(preparer).prepare(any(), any(), any(), any(), any());
        assertThrows(IllegalStateException.class, this::deliver);
        assertNoHandoffOrCommit();
        verifyNoInteractions(replacementListener);
    }

    @Test
    void unexpectedProtectedComponentAbsenceAfterPreparationIsStructural() {
        // Deliberately violate the non-reentrant collaborator contract to test the structural guard.
        doAnswer(call -> {
            var result = call.callRealMethod();
            f.runtime().endResidency(f.player(), CHUNK);
            return result;
        }).when(preparer).prepare(any(), any(), any(), any(), any());
        assertThrows(IllegalStateException.class, this::deliver);
        assertNoHandoffOrCommit();
    }

    @ParameterizedTest
    @ValueSource(strings = {"watch", "ownership", "identityMismatch", "finalSection"})
    void preparationStructuralFailuresAreNeverFalse(String problem) {
        switch (problem) {
            case "watch" -> f.tracker().release(FIRST);
            case "ownership" -> f.attachment().fail();
            case "identityMismatch" -> when(f.sections()[0].getBlockState(1, 2, 3))
                    .thenReturn(Blocks.GOLD_ORE.defaultBlockState());
            case "finalSection" -> doAnswer(call -> {
                var result = call.callRealMethod();
                f.sections()[0] = mock(LevelChunkSection.class);
                return result;
            }).when(resolver).resolve(any(), any(), any(), any());
        }
        assertThrows(IllegalStateException.class, this::deliver);
        assertNoHandoffOrCommit();
    }

    @Test
    void commitmentFailurePreventsSend() {
        var failure = new IllegalStateException("commit failed");
        doThrow(failure).when(lifecycle).commitVisibility(binding.subject());
        assertSame(failure, assertThrows(IllegalStateException.class, this::deliver));
        verify(listener, never()).send(any(Packet.class));
        assertCommitted(lifecycle, binding, false);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void sendFailurePreservesPriorCommitmentIncludingEnqueueUncertainty(boolean enqueue) {
        var queued = new ArrayList<Packet<?>>();
        var failure = new IllegalStateException("send failed");
        doAnswer(call -> {
            assertCommitted(lifecycle, binding, true);
            if (enqueue) queued.add(call.getArgument(0));
            throw failure;
        }).when(listener).send(any(Packet.class));
        assertSame(failure, assertThrows(IllegalStateException.class, this::deliver));
        assertEquals(enqueue ? 1 : 0, queued.size());
        assertCommitted(lifecycle, binding, true);
        verify(lifecycle).commitVisibility(binding.subject());
        verify(listener).send(any(ClientboundBlockUpdatePacket.class));
    }

    @Test
    void hiddenSendFailureDoesNotCommit() {
        hidden();
        var failure = new IllegalStateException("hidden send failed");
        doAnswer(call -> {
            assertCommitted(lifecycle, binding, false);
            throw failure;
        }).when(listener).send(any(Packet.class));
        assertSame(failure, assertThrows(IllegalStateException.class, this::deliver));
        assertCommitted(lifecycle, binding, false);
        verify(lifecycle, never()).commitVisibility(any());
    }

    @Test
    void vanillaReportedExceptionEscapesUnchanged() {
        var failure = new ReportedException(CrashReport.forThrowable(new IllegalStateException("encoding"), "Sending packet"));
        doThrow(failure).when(listener).send(any(Packet.class));
        assertSame(failure, assertThrows(ReportedException.class, this::deliver));
        assertCommitted(lifecycle, binding, true);
    }

    @ParameterizedTest
    @ValueSource(strings = {"preparation", "commitment", "send"})
    void fatalErrorIsNotConverted(String stage) {
        var fatal = new AssertionError("fatal " + stage);
        switch (stage) {
            case "preparation" -> doThrow(fatal).when(resolver).resolve(any(), any(), any(), any());
            case "commitment" -> doThrow(fatal).when(lifecycle).commitVisibility(binding.subject());
            case "send" -> doAnswer(call -> {
                assertCommitted(lifecycle, binding, true);
                throw fatal;
            }).when(listener).send(any(Packet.class));
        }
        assertSame(fatal, assertThrows(AssertionError.class, this::deliver));
        assertCommitted(lifecycle, binding, stage.equals("send"));
        if (!stage.equals("send")) verify(listener, never()).send(any(Packet.class));
    }

    @Test
    void disconnectDuringHandoffCannotUndoCommitment() {
        doAnswer(call -> {
            assertCommitted(lifecycle, binding, true);
            when(f.player().hasDisconnected()).thenReturn(true);
            return null;
        }).when(listener).send(any(Packet.class));
        assertTrue(deliver()); // Only normal synchronous return, despite disconnect.
        assertCommitted(lifecycle, binding, true);
    }

    @Test
    void multiplePlayersReceiveOnlyTheirOwnRepresentationAndDisclosure() {
        var other = mock(ServerPlayer.class);
        when(other.level()).thenReturn(f.level());
        camera(other, new Vec3(FIRST.getX() - 0.75, FIRST.getY() + 0.5, FIRST.getZ() + 0.5));
        var otherResidency = f.runtime().beginResidency(other, CHUNK);
        assertEquals(MinecraftResidencyBaselineCoordinator.Result.COMPLETE,
                f.coordinator().ensureBaseline(f.level(), other, otherResidency, f.chunk()));
        var otherComponents = otherResidency.protectedState().orElseThrow();
        var otherBinding = bind(otherComponents.subjectBinder(), DIAMOND);
        var otherListener = mock(ServerGamePacketListenerImpl.class);
        other.connection = otherListener;
        otherListener.player = other;
        when(otherListener.isAcceptingMessages()).thenReturn(true);
        assertSame(binding.occurrenceToken(), otherBinding.occurrenceToken());
        assertNotSame(binding.subject(), otherBinding.subject());
        hidden();
        var position = BlockPositionMapper.toDomain(FIRST);
        doReturn(List.of(new ObservationContext(position, position, List.of())))
                .when(collector).collect(f.level(), other, FIRST);
        expectPacket(Blocks.STONE.defaultBlockState(), false);
        assertTrue(deliver());
        verifyNoInteractions(otherListener);
        doAnswer(call -> {
            var packet = assertInstanceOf(ClientboundBlockUpdatePacket.class, call.getArgument(0));
            assertSame(Blocks.DIAMOND_ORE.defaultBlockState(), packet.getBlockState());
            assertSame(otherBinding.authoritativePosition(), packet.getPos());
            assertCommitted(otherComponents.disclosureLifecycle(), otherBinding, true);
            assertCommitted(lifecycle, binding, false);
            return null;
        }).when(otherListener).send(any(Packet.class));
        assertTrue(delivery.deliver(f.level(), other, otherResidency, f.chunk(), otherBinding));
        verify(listener, times(1)).send(any(Packet.class));
        verify(otherListener, times(1)).send(any(Packet.class));
        verify(lifecycle, never()).commitVisibility(any());
    }

    @Test
    void wrongThreadFailsBeforeAdmissionOrPreparation() {
        when(f.server().isSameThread()).thenReturn(false);
        clearInvocations(f.player(), listener);
        assertThrows(IllegalStateException.class, this::deliver);
        verifyNoInteractions(f.player(), listener, preparer);
    }

    @ParameterizedTest
    @ValueSource(strings = {"level", "player", "residency", "chunk", "binding"})
    void nullInputsAreContractFailuresBeforePreparation(String input) {
        assertThrows(NullPointerException.class, () -> delivery.deliver(
                input.equals("level") ? null : f.level(), input.equals("player") ? null : f.player(),
                input.equals("residency") ? null : f.residency(), input.equals("chunk") ? null : f.chunk(),
                input.equals("binding") ? null : binding));
        verifyNoInteractions(preparer, listener);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void eachAttemptRepreparesWithoutAcquisitionMutationOrOtherOutput(boolean hidden) {
        if (hidden) hidden();
        assertTrue(deliver());
        assertTrue(deliver());
        verify(preparer, times(2)).prepare(f.level(), f.player(), f.residency(), f.chunk(), binding);
        verify(listener, times(2)).send(any(ClientboundBlockUpdatePacket.class));
        verify(binder, never()).bindCompleteInventory(anyInt(), anyList());
        verify(f.tracker(), never()).acquire(any(), any());
        verify(f.tracker(), never()).release(any());
        verifyNoInteractions(f.inventory());
        for (var section : f.sections()) {
            assertTrue(mockingDetails(section).getInvocations().stream().noneMatch(call ->
                    List.of("copy", "setBlockState", "write", "recalcBlockCounts", "getStates").contains(call.getMethod().getName())));
        }
        assertTrue(mockingDetails(f.chunk()).getInvocations().stream().noneMatch(call ->
                call.getMethod().getName().equals("setBlockState")));
        assertTrue(mockingDetails(f.cache()).getInvocations().stream().allMatch(call ->
                call.getMethod().getName().equals("getChunkNow")));
        assertEquals(1, MinecraftCurrentBindingRepresentationDelivery.class.getDeclaredFields().length);
        for (Field field : MinecraftCurrentBindingRepresentationDelivery.class.getDeclaredFields()) {
            assertTrue(Modifier.isPrivate(field.getModifiers()));
            assertTrue(Modifier.isFinal(field.getModifiers()));
            assertEquals(MinecraftCurrentBindingRepresentationPreparer.class, field.getType());
        }
    }

    @Test
    void defaultConstructionUsesTheRealDisconnectedPreparer() {
        expectPacket(Blocks.DIAMOND_ORE.defaultBlockState(), true);
        assertTrue(new MinecraftCurrentBindingRepresentationDelivery()
                .deliver(f.level(), f.player(), f.residency(), f.chunk(), binding));
    }

    private boolean deliver() {
        return delivery.deliver(f.level(), f.player(), f.residency(), f.chunk(), binding);
    }

    private void expectPacket(BlockState state, boolean committed) {
        doAnswer(call -> {
            var packet = assertInstanceOf(ClientboundBlockUpdatePacket.class, call.getArgument(0));
            assertSame(binding.authoritativePosition(), packet.getPos());
            assertSame(state, packet.getBlockState());
            assertCommitted(lifecycle, binding, committed);
            return null;
        }).when(listener).send(any(Packet.class));
    }

    private static ReplacementResult replacementRequest() {
        return ReplacementResult.replaceWith(ReplacementRepresentation.STONE);
    }

    private static void assertCommitted(RepresentationDisclosureLifecycle disclosure, BoundCandidate subject, boolean committed) {
        assertEquals(committed ? ReplacementResult.keepVisible() : replacementRequest(),
                disclosure.approve(subject.subject(), replacementRequest()));
    }

    private void assertNoHandoffOrCommit() {
        verify(listener, never()).send(any(Packet.class));
        verify(lifecycle, never()).commitVisibility(any());
    }

    private void hidden() {
        var position = BlockPositionMapper.toDomain(FIRST);
        doReturn(List.of(new ObservationContext(position, position, List.of(ObservationPathBehavior.OCCLUDING))))
                .when(collector).collect(any(), any(), any());
    }

    private void transition(BlockState state) {
        var previous = f.sections()[0].getBlockState(1, 2, 3);
        when(f.sections()[0].getBlockState(1, 2, 3)).thenReturn(state);
        new MinecraftRepresentationMutationCoordinator().onAuthoritativeBlockTransition(
                f.level(), f.chunk(), FIRST, previous, state);
    }

    private static BoundCandidate bind(MinecraftResidencySubjectBinder binder, MinecraftProtectedSectionCandidate candidate) {
        return ((BindingSuccess) binder.bindCompleteInventory(-4, List.of(candidate))).candidates().getFirst();
    }

    private static void camera(ServerPlayer player, Vec3 eye) {
        when(player.getCamera()).thenReturn(player);
        when(player.getEyePosition()).thenReturn(eye);
    }

    private void assertHealthy() {
        assertEquals(MinecraftRepresentationRuntimeAttachment.State.ACTIVE, f.attachment().snapshot().state());
        assertEquals(MinecraftServerRepresentationRuntime.State.ACTIVE, f.root().state());
    }

    private static void set(Object target, String name, Object value) throws Exception {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }
}
