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
import com.amadeu.mundozantixray.infrastructure.minecraft.adapter.MinecraftSectionBlockPosition;
import com.amadeu.mundozantixray.infrastructure.minecraft.adapter.MinecraftSectionReplacementCandidateSource;
import com.amadeu.mundozantixray.infrastructure.minecraft.adapter.MinecraftSectionRepresentationWriter;
import com.amadeu.mundozantixray.infrastructure.minecraft.adapter.ReplacementContextMapper;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftCurrentBindingRepresentationPreparer.PreparedRepresentation;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftResidencyBaselineCoordinatorTest.Fixture;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.binding.MinecraftResidencySubjectBinder;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.binding.MinecraftResidencySubjectBinder.BindingSuccess;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.binding.MinecraftResidencySubjectBinder.BoundCandidate;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftRepresentationResidency;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftServerRepresentationRuntime;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.server.level.ServerLevel;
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
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;

import static com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftResidencyBaselineCoordinatorTest.CHUNK;
import static com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftResidencyBaselineCoordinatorTest.DIAMOND;
import static com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftResidencyBaselineCoordinatorTest.FIRST;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class MinecraftCurrentBindingRepresentationPreparerTest {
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
    private final MinecraftCurrentBindingRepresentationPreparer preparer = new MinecraftCurrentBindingRepresentationPreparer(
            collector, observation, terrain, new ReplacementContextMapper(), reveal, resolver);
    private final MinecraftResidencySubjectBinder binder;
    private final RepresentationDisclosureLifecycle lifecycle;
    private BoundCandidate binding;

    MinecraftCurrentBindingRepresentationPreparerTest() throws Exception {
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
        f.player().connection = mock(ServerGamePacketListenerImpl.class);
        clearInvocations(binder, lifecycle, f.tracker(), f.inventory(), f.player(), f.chunk(), f.sections()[0]);
    }

    @Test
    void visibleCurrentRepresentationUsesRealPathCollectionAndNegativeSectionY() {
        var result = prepare().orElseThrow();
        assertSame(Blocks.DIAMOND_ORE.defaultBlockState(), result.representationState());
        assertTrue(result.exposesAuthoritativeState());
        verify(collector).collect(f.level(), f.player(), FIRST);
        verify(terrain).candidatesFrom(f.sections()[0]);
        verify(resolver).resolve(eq(f.chunk()), eq(BlockPositionMapper.toDomain(FIRST)),
                eq(BlockIdentity.DIAMOND_ORE), eq(ReplacementResult.keepVisible()));
    }

    @Test
    void hiddenCurrentRepresentationUsesExistingTerrainPolicy() {
        hidden();
        var result = prepare().orElseThrow();
        assertSame(Blocks.STONE.defaultBlockState(), result.representationState());
        assertFalse(result.exposesAuthoritativeState());
        verify(lifecycle).approve(eq(binding.subject()), eq(ReplacementResult.replaceWith(ReplacementRepresentation.STONE)));
    }

    @Test
    void visiblePreparationDoesNotCommitAndLaterHiddenPreparationIsAllowed() {
        assertSame(Blocks.DIAMOND_ORE.defaultBlockState(), prepare().orElseThrow().representationState());
        hidden();
        assertSame(Blocks.STONE.defaultBlockState(), prepare().orElseThrow().representationState());
        verify(lifecycle, never()).commitVisibility(any());
    }

    @Test
    void committedSubjectCannotPrepareHiddenAgain() {
        lifecycle.commitVisibility(binding.subject());
        clearInvocations(lifecycle);
        hidden();
        var result = prepare().orElseThrow();
        assertSame(Blocks.DIAMOND_ORE.defaultBlockState(), result.representationState());
        assertTrue(result.exposesAuthoritativeState());
        verify(lifecycle, never()).commitVisibility(any());
    }

    @Test
    void replacementResolvingToAuthoritativeConcreteStateReportsExposureWithoutCommitment() {
        hidden();
        // Deliberately inject a concrete alias: current terrain replacements are distinct from ores.
        doReturn(Optional.of(Blocks.DIAMOND_ORE.defaultBlockState()))
                .when(resolver).resolve(any(), any(), any(), any());
        var result = prepare().orElseThrow();
        assertSame(Blocks.DIAMOND_ORE.defaultBlockState(), result.representationState());
        assertTrue(result.exposesAuthoritativeState());
        verify(resolver).resolve(eq(f.chunk()), eq(BlockPositionMapper.toDomain(FIRST)),
                eq(BlockIdentity.DIAMOND_ORE), eq(ReplacementResult.replaceWith(ReplacementRepresentation.STONE)));
        verify(lifecycle, never()).commitVisibility(any());
        verifyNoInteractions(f.player().connection);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void sameProtectedIdentityWithDifferentConcretePropertiesIsNotExactExposure(boolean authoritativeLit) {
        BlockState authoritative = Blocks.REDSTONE_ORE.defaultBlockState()
                .setValue(BlockStateProperties.LIT, authoritativeLit);
        BlockState different = authoritative.setValue(BlockStateProperties.LIT, !authoritativeLit);
        assertNotSame(authoritative, different);
        assertEquals(BlockIdentityMapper.map(authoritative), BlockIdentityMapper.map(different));
        transition(authoritative);
        binding = bind(binder, new MinecraftProtectedSectionCandidate(DIAMOND.position(), BlockIdentity.REDSTONE_ORE));
        hidden();
        // Exercise classification independently of the fixed terrain mapper without changing policy.
        doReturn(Optional.of(different)).when(resolver).resolve(any(), any(), any(), any());
        var result = prepare().orElseThrow();
        assertSame(different, result.representationState());
        assertFalse(result.exposesAuthoritativeState());
        assertTrue(binder.isCurrentBinding(binding));
        verify(lifecycle, never()).commitVisibility(any());
    }

    @Test
    void emptyConcreteResolutionStillChecksFinalBindingAndConcreteState() {
        hidden();
        doReturn(Optional.empty()).when(resolver).resolve(any(), any(), any(), any());
        assertTrue(prepare().isEmpty());
        var order = inOrder(resolver, binder, f.chunk());
        order.verify(resolver).resolve(any(), any(), any(), any());
        order.verify(f.chunk()).getBlockState(FIRST);
        order.verify(binder).isCurrentBinding(binding);
        order.verify(f.chunk()).getBlockState(FIRST);
        verify(lifecycle, never()).commitVisibility(any());
        assertHealthy();
    }

    @ParameterizedTest
    @ValueSource(strings = {"attachment", "watch", "section"})
    void emptyConcreteResolutionCannotBypassFinalStructuralFailure(String failure) {
        doAnswer(call -> {
            switch (failure) {
                case "attachment" -> f.attachment().fail();
                case "watch" -> f.tracker().release(FIRST);
                case "section" -> f.sections()[0] = mock(LevelChunkSection.class);
            }
            return Optional.empty();
        }).when(resolver).resolve(any(), any(), any(), any());
        assertThrows(IllegalStateException.class, this::prepare);
        verify(lifecycle, never()).commitVisibility(any());
        verifyNoInteractions(f.player().connection);
    }

    @ParameterizedTest
    @ValueSource(strings = {"replacement", "air", "return", "otherSubject"})
    void staleBindingIsRejectedBeforeObservationWithoutPoisoningHealthyContinuity(String change) {
        switch (change) {
            case "replacement" -> transition(Blocks.GOLD_ORE.defaultBlockState());
            case "air" -> transition(Blocks.AIR.defaultBlockState());
            case "return" -> {
                transition(Blocks.AIR.defaultBlockState());
                transition(Blocks.DIAMOND_ORE.defaultBlockState());
            }
            case "otherSubject" -> binding = new BoundCandidate(binding.candidate(), FIRST, binding.occurrenceToken(),
                    com.amadeu.mundozantixray.domain.model.AuthoritativeInformationSubject.create());
        }
        assertTrue(prepare().isEmpty());
        verifyNoInteractions(collector, terrain, reveal, resolver, lifecycle);
        assertHealthy();
        assertEquals(MinecraftRepresentationResidency.State.OPEN_PROTECTED, f.residency().state());
    }

    @Test
    void incompleteBaselineDoesNotAcquireOrEvaluate() throws Exception {
        set(f.residency(), "baselineComplete", false);
        assertTrue(prepare().isEmpty());
        verifyNoInteractions(collector, terrain, reveal, resolver, f.inventory());
        verify(binder, never()).bindCompleteInventory(anyInt(), anyList());
        verify(f.tracker(), never()).acquire(any(), any());
    }

    @Test
    void fullLossVisibleOnlyAndRestorationNeverReopenPreparation() {
        new MinecraftRepresentationAvailabilityCoordinator().onFullStatusTransition(
                f.level(), CHUNK, FullChunkStatus.FULL, FullChunkStatus.INACCESSIBLE);
        assertTrue(prepare().isEmpty());
        new MinecraftRepresentationAvailabilityCoordinator().onFullStatusTransition(
                f.level(), CHUNK, FullChunkStatus.INACCESSIBLE, FullChunkStatus.FULL);
        assertTrue(prepare().isEmpty());
        verifyNoInteractions(collector, terrain, reveal, resolver);
    }

    @ParameterizedTest
    @ValueSource(strings = {"absent", "replacement", "notFull"})
    void candidateNotLiveAtAdmissionDoesNotPoisonOrEvaluate(String condition) {
        switch (condition) {
            case "absent" -> when(f.cache().getChunkNow(CHUNK.x(), CHUNK.z())).thenReturn(null);
            case "replacement" -> when(f.cache().getChunkNow(CHUNK.x(), CHUNK.z())).thenReturn(mock(LevelChunk.class));
            case "notFull" -> when(f.chunk().getFullStatus()).thenReturn(FullChunkStatus.INACCESSIBLE);
        }
        assertTrue(prepare().isEmpty());
        verifyNoInteractions(collector, terrain, reveal, resolver);
        assertHealthy();
        assertEquals(MinecraftRepresentationResidency.State.OPEN_PROTECTED, f.residency().state());
    }

    @Test
    void sameIdentityPropertyMutationUsesCurrentConcreteStateAndPreservesDisclosure() {
        transition(Blocks.REDSTONE_ORE.defaultBlockState());
        binding = bind(binder, new MinecraftProtectedSectionCandidate(DIAMOND.position(), BlockIdentity.REDSTONE_ORE));
        lifecycle.commitVisibility(binding.subject());
        var token = binding.occurrenceToken();
        var subject = binding.subject();
        BlockState lit = Blocks.REDSTONE_ORE.defaultBlockState().setValue(BlockStateProperties.LIT, true);
        transition(lit);
        hidden();
        assertTrue(binder.isCurrentBinding(binding));
        var result = prepare().orElseThrow();
        assertSame(lit, result.representationState());
        assertTrue(result.exposesAuthoritativeState());
        assertSame(token, binding.occurrenceToken());
        assertSame(subject, binding.subject());
    }

    @Test
    void playersShareOccurrenceButNotObservationSubjectOrDisclosure() {
        var otherPlayer = mock(ServerPlayer.class);
        when(otherPlayer.level()).thenReturn(f.level());
        camera(otherPlayer, new Vec3(FIRST.getX() + 0.5, FIRST.getY() + 0.5, FIRST.getZ() + 0.5));
        var other = f.runtime().beginResidency(otherPlayer, CHUNK);
        assertEquals(MinecraftResidencyBaselineCoordinator.Result.COMPLETE,
                f.coordinator().ensureBaseline(f.level(), otherPlayer, other, f.chunk()));
        var otherBinding = bind(other.protectedState().orElseThrow().subjectBinder(), DIAMOND);
        assertSame(binding.occurrenceToken(), otherBinding.occurrenceToken());
        assertNotSame(binding.subject(), otherBinding.subject());
        when(f.chunk().getBlockState(new BlockPos(FIRST.getX() - 1, FIRST.getY(), FIRST.getZ())))
                .thenReturn(Blocks.STONE.defaultBlockState());
        assertSame(Blocks.STONE.defaultBlockState(), prepare().orElseThrow().representationState());
        assertSame(Blocks.DIAMOND_ORE.defaultBlockState(),
                preparer.prepare(f.level(), otherPlayer, other, f.chunk(), otherBinding).orElseThrow().representationState());
        other.protectedState().orElseThrow().disclosureLifecycle().commitVisibility(otherBinding.subject());
        assertSame(Blocks.STONE.defaultBlockState(), prepare().orElseThrow().representationState());
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void repeatedPreparationDoesNotRetainResultsOrPerformOutputOrAcquireState(boolean hidden) {
        if (hidden) hidden();
        try (var writer = mockConstruction(MinecraftSectionRepresentationWriter.class);
             var baseline = mockConstruction(MinecraftResidencyBaselineCoordinator.class)) {
            assertSame(prepare().orElseThrow().representationState(), prepare().orElseThrow().representationState());
            assertTrue(writer.constructed().isEmpty());
            assertTrue(baseline.constructed().isEmpty());
        }
        verify(binder, never()).bindCompleteInventory(anyInt(), anyList());
        verify(f.tracker(), never()).acquire(any(), any());
        verify(f.tracker(), never()).release(any());
        verify(lifecycle, never()).commitVisibility(any());
        verifyNoInteractions(f.inventory(), f.player().connection);
        for (var section : f.sections()) {
            assertTrue(mockingDetails(section).getInvocations().stream().noneMatch(call ->
                    List.of("copy", "setBlockState", "write", "recalcBlockCounts", "getStates").contains(call.getMethod().getName())));
        }
        assertTrue(mockingDetails(f.chunk()).getInvocations().stream().noneMatch(call ->
                call.getMethod().getName().equals("setBlockState")));
        for (Field field : MinecraftCurrentBindingRepresentationPreparer.class.getDeclaredFields()) {
            assertTrue(Modifier.isFinal(field.getModifiers()));
            assertFalse(List.of(BlockState.class, BoundCandidate.class, Optional.class, PreparedRepresentation.class).contains(field.getType()));
        }
    }

    @Test
    void wrongThreadFailsBeforeOwnershipLookup() {
        when(f.server().isSameThread()).thenReturn(false);
        clearInvocations(f.server());
        assertThrows(IllegalStateException.class, this::prepare);
        verify((MinecraftRepresentationRuntimeAccess) f.server(), never()).mundozAntiXray$representationRuntimeAttachment();
        verifyNoInteractions(collector);
    }

    @Test
    void foreignServerOwnershipIsRejectedWithoutFailingForeignRoot() {
        var foreignServer = mock(MinecraftServer.class);
        when(foreignServer.isSameThread()).thenReturn(true);
        var foreignAttachment = new MinecraftRepresentationRuntimeAttachment(foreignServer);
        var foreignRoot = new MinecraftServerRepresentationRuntime(foreignServer);
        foreignAttachment.beginStarting(foreignRoot);
        foreignAttachment.activate();
        when(((MinecraftRepresentationRuntimeAccess) f.server()).mundozAntiXray$representationRuntimeAttachment())
                .thenReturn(foreignAttachment);
        assertThrows(IllegalStateException.class, this::prepare);
        assertEquals(MinecraftServerRepresentationRuntime.State.ACTIVE, foreignRoot.state());
    }

    @ParameterizedTest
    @ValueSource(strings = {"player", "candidateLevel", "missingResidency", "failedRoot", "failedAttachment", "observer"})
    void structuralOwnershipFailureIsNeverEmpty(String problem) {
        switch (problem) {
            case "player" -> when(f.player().level()).thenReturn(mock(ServerLevel.class));
            case "candidateLevel" -> when(f.chunk().getLevel()).thenReturn(mock(ServerLevel.class));
            case "missingResidency" -> when(f.root().findLevel(f.level())).thenReturn(Optional.empty());
            case "failedRoot" -> f.root().fail();
            case "failedAttachment" -> f.attachment().fail();
            case "observer" -> f.runtime().activeMutationObserver().orElseThrow().close();
        }
        assertThrows(RuntimeException.class, this::prepare);
        verifyNoInteractions(collector);
    }

    @Test
    void genuinelyEndedResidencyCannotUseReentryState() {
        f.runtime().endResidency(f.player(), CHUNK);
        var reentry = f.runtime().beginResidency(f.player(), CHUNK);
        assertTrue(prepare().isEmpty());
        assertFalse(reentry.baselineComplete());
        verifyNoInteractions(collector);
        assertHealthy();
    }

    @ParameterizedTest
    @ValueSource(strings = {"x", "y", "z", "chunk"})
    void forgedLocalAbsoluteAssociationIsRejected(String axis) {
        var local = switch (axis) {
            case "x" -> new MinecraftSectionBlockPosition(2, 2, 3);
            case "y" -> new MinecraftSectionBlockPosition(1, 3, 3);
            default -> new MinecraftSectionBlockPosition(1, 2, 4);
        };
        binding = new BoundCandidate(new MinecraftProtectedSectionCandidate(local, BlockIdentity.DIAMOND_ORE),
                axis.equals("chunk") ? FIRST.offset(16, 0, 0) : FIRST, binding.occurrenceToken(), binding.subject());
        assertThrows(IllegalArgumentException.class, this::prepare);
        verifyNoInteractions(collector);
    }

    @Test
    void sectionSlotMismatchIsStructural() {
        when(f.chunk().getSection(0)).thenReturn(mock(LevelChunkSection.class));
        assertThrows(IllegalStateException.class, this::prepare);
        verifyNoInteractions(collector);
    }

    @Test
    void unavailableObservationUsesExistingUnknownPolicy() {
        // Camera lies in an unloaded neighboring chunk; the target remains live.
        camera(f.player(), new Vec3(31.5, FIRST.getY() + 0.5, FIRST.getZ() + 0.5));
        assertSame(Blocks.DIAMOND_ORE.defaultBlockState(), prepare().orElseThrow().representationState());
        verify(collector).collect(f.level(), f.player(), FIRST);
    }

    @Test
    void noAcceptedTerrainKeepsCurrentAuthoritativeState() {
        hidden();
        doReturn(false).when(f.sections()[0]).maybeHas(any());
        assertSame(Blocks.DIAMOND_ORE.defaultBlockState(), prepare().orElseThrow().representationState());
    }

    @Test
    void policyDependencyRuntimeFailureRetainsExistingConservativeResult() {
        hidden();
        doThrow(new IllegalStateException("policy failure")).when(protection).evaluate(any());
        assertSame(Blocks.DIAMOND_ORE.defaultBlockState(), prepare().orElseThrow().representationState());
        verify(lifecycle).approve(binding.subject(), ReplacementResult.keepVisible());
        assertHealthy();
    }

    @ParameterizedTest
    @ValueSource(strings = {"collector", "terrain", "resolver", "tracker"})
    void nonPolicyRuntimeFailurePropagatesUnchanged(String stage) {
        var failure = new IllegalStateException("injected " + stage);
        switch (stage) {
            case "collector" -> doThrow(failure).when(collector).collect(any(), any(), any());
            case "terrain" -> doThrow(failure).when(terrain).candidatesFrom(any());
            case "resolver" -> doThrow(failure).when(resolver).resolve(any(), any(), any(), any());
            case "tracker" -> doThrow(failure).when(f.tracker()).query(any());
        }
        assertSame(failure, assertThrows(IllegalStateException.class, this::prepare));
    }

    @ParameterizedTest
    @ValueSource(strings = {"collector", "policy", "resolver", "tracker"})
    void fatalErrorEscapes(String stage) {
        var fatal = new AssertionError("injected " + stage);
        switch (stage) {
            case "collector" -> doThrow(fatal).when(collector).collect(any(), any(), any());
            case "policy" -> doThrow(fatal).when(protection).evaluate(any());
            case "resolver" -> doThrow(fatal).when(resolver).resolve(any(), any(), any(), any());
            case "tracker" -> doThrow(fatal).when(f.tracker()).query(any());
        }
        assertSame(fatal, assertThrows(AssertionError.class, this::prepare));
    }

    @Test
    void missingOwnedWatchEscalatesInsteadOfBecomingStale() {
        f.tracker().release(FIRST);
        assertThrows(IllegalStateException.class, this::prepare);
        assertEquals(MinecraftRepresentationRuntimeAttachment.State.FAILED, f.attachment().snapshot().state());
        verifyNoInteractions(collector);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void invalidationOrUnobservedIdentityMismatchPoisonsChunk(boolean invalidated) {
        if (invalidated) f.tracker().invalidateChunk(CHUNK);
        else when(f.sections()[0].getBlockState(1, 2, 3)).thenReturn(Blocks.GOLD_ORE.defaultBlockState());
        assertThrows(IllegalStateException.class, this::prepare);
        assertEquals(MinecraftRepresentationResidency.State.VISIBLE_ONLY, f.residency().state());
        assertHealthy();
        verifyNoInteractions(collector);
    }

    @ParameterizedTest
    @ValueSource(strings = {"identity", "airReturn", "sameIdentity", "ended", "fullCallback"})
    void finalOrdinaryDriftReturnsEmpty(String drift) {
        if (drift.equals("sameIdentity")) {
            transition(Blocks.REDSTONE_ORE.defaultBlockState());
            binding = bind(binder, new MinecraftProtectedSectionCandidate(DIAMOND.position(), BlockIdentity.REDSTONE_ORE));
        }
        doAnswer(call -> {
            Object result = call.callRealMethod();
            switch (drift) {
                case "identity" -> transition(Blocks.GOLD_ORE.defaultBlockState());
                case "airReturn" -> {
                    transition(Blocks.AIR.defaultBlockState());
                    transition(Blocks.DIAMOND_ORE.defaultBlockState());
                }
                case "sameIdentity" -> transition(Blocks.REDSTONE_ORE.defaultBlockState().setValue(BlockStateProperties.LIT, true));
                case "ended" -> f.runtime().endResidency(f.player(), CHUNK);
                case "fullCallback" -> new MinecraftRepresentationAvailabilityCoordinator().onFullStatusTransition(
                        f.level(), CHUNK, FullChunkStatus.FULL, FullChunkStatus.INACCESSIBLE);
            }
            return result;
        }).when(resolver).resolve(any(), any(), any(), any());
        assertTrue(prepare().isEmpty());
        assertHealthy();
    }

    @ParameterizedTest
    @ValueSource(strings = {"section", "chunk", "full", "attachment", "accessor", "components", "baseline", "identityMismatch", "watch"})
    void finalStructuralDriftDoesNotBecomeEmpty(String drift) {
        doAnswer(call -> {
            Object result = call.callRealMethod();
            switch (drift) {
                case "section" -> f.sections()[0] = mock(LevelChunkSection.class);
                case "chunk" -> when(f.cache().getChunkNow(CHUNK.x(), CHUNK.z())).thenReturn(mock(LevelChunk.class));
                case "full" -> when(f.chunk().getFullStatus()).thenReturn(FullChunkStatus.INACCESSIBLE);
                case "attachment" -> f.attachment().fail();
                case "accessor" -> when(((MinecraftRepresentationRuntimeAccess) f.server())
                        .mundozAntiXray$representationRuntimeAttachment())
                        .thenReturn(new MinecraftRepresentationRuntimeAttachment(f.server()));
                case "components" -> set(f.residency(), "disclosureLifecycle", new RepresentationDisclosureLifecycle());
                case "baseline" -> set(f.residency(), "baselineComplete", false);
                case "identityMismatch" -> when(f.sections()[0].getBlockState(1, 2, 3)).thenReturn(Blocks.GOLD_ORE.defaultBlockState());
                case "watch" -> f.tracker().release(FIRST);
            }
            return result;
        }).when(resolver).resolve(any(), any(), any(), any());
        assertThrows(IllegalStateException.class, this::prepare);
    }

    @Test
    void finalFreshnessQueryCannotReturnThroughRevokedOwnership() {
        AtomicInteger queries = new AtomicInteger();
        doAnswer(call -> {
            Object result = call.callRealMethod();
            if (queries.incrementAndGet() == 2) f.attachment().fail();
            return result;
        }).when(binder).isCurrentBinding(any());
        assertThrows(IllegalStateException.class, this::prepare);
        assertEquals(MinecraftRepresentationRuntimeAttachment.State.FAILED, f.attachment().snapshot().state());
    }

    @Test
    void endedOldLevelResidencyDoesNotFailOwnershipAfterPlayerDeparture() {
        f.runtime().endResidency(f.player(), CHUNK);
        when(f.player().level()).thenReturn(mock(ServerLevel.class));
        assertTrue(prepare().isEmpty());
        assertHealthy();
    }

    @Test
    void bindingFromAnotherPlayerIsStaleWithoutTransferringDisclosure() {
        var otherPlayer = mock(ServerPlayer.class);
        when(otherPlayer.level()).thenReturn(f.level());
        var other = f.runtime().beginResidency(otherPlayer, CHUNK);
        binding = bind(other.protectedState().orElseThrow().subjectBinder(), DIAMOND);
        assertTrue(prepare().isEmpty());
        verifyNoInteractions(collector, lifecycle);
        assertHealthy();
    }

    @Test
    void chunkContainmentFailureEscalatesAndPreservesCleanupDiagnostic() {
        when(f.sections()[0].getBlockState(1, 2, 3)).thenReturn(Blocks.GOLD_ORE.defaultBlockState());
        doThrow(new IllegalStateException("release failed")).when(f.tracker()).release(FIRST);
        assertThrows(IllegalStateException.class, this::prepare);
        assertEquals(MinecraftRepresentationRuntimeAttachment.State.FAILED, f.attachment().snapshot().state());
        assertEquals(MinecraftRepresentationResidency.State.CLEANUP_FAILED, f.residency().state());
        verify(f.tracker(), times(1)).release(FIRST);
    }

    @Test
    void fatalChunkContainmentErrorIsNotConverted() {
        when(f.sections()[0].getBlockState(1, 2, 3)).thenReturn(Blocks.GOLD_ORE.defaultBlockState());
        var fatal = new AssertionError("fatal release");
        doThrow(fatal).when(f.tracker()).release(FIRST);
        assertSame(fatal, assertThrows(AssertionError.class, this::prepare));
    }

    @Test
    void defaultConstructionRunsTheSameDisconnectedPipeline() {
        assertSame(Blocks.DIAMOND_ORE.defaultBlockState(), new MinecraftCurrentBindingRepresentationPreparer()
                .prepare(f.level(), f.player(), f.residency(), f.chunk(), binding).orElseThrow().representationState());
    }

    @Test
    void sectionSeamPreservesApprovedDecisionWithoutRepeatingPolicyOrCommitting() {
        hidden();
        var result = preparer.prepareSectionRepresentation(f.level(), f.player(), f.residency(), f.chunk(), binding)
                .orElseThrow();
        assertEquals(1, result.x());
        assertEquals(2, result.y());
        assertEquals(3, result.z());
        assertEquals(BlockIdentity.DIAMOND_ORE, result.expectedIdentity());
        assertEquals(ReplacementResult.replaceWith(ReplacementRepresentation.STONE), result.approvedRepresentation());
        verify(collector, times(1)).collect(f.level(), f.player(), FIRST);
        verify(reveal, times(1)).evaluate(any(), any(), any());
        verify(lifecycle, times(1)).approve(eq(binding.subject()), any());
        verify(lifecycle, never()).commitVisibility(any());
    }

    @Test
    void sectionSeamPreservesMonotonicApproval() {
        lifecycle.commitVisibility(binding.subject());
        hidden();
        assertEquals(ReplacementResult.keepVisible(), preparer.prepareSectionRepresentation(
                f.level(), f.player(), f.residency(), f.chunk(), binding).orElseThrow().approvedRepresentation());
    }

    private Optional<PreparedRepresentation> prepare() {
        return preparer.prepare(f.level(), f.player(), f.residency(), f.chunk(), binding);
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
