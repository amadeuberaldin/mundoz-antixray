package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment;

import com.amadeu.mundozantixray.application.observation.ObservationPathEvaluationService;
import com.amadeu.mundozantixray.application.protection.ProtectionEvaluationService;
import com.amadeu.mundozantixray.application.replacement.ReplacementEvaluationService;
import com.amadeu.mundozantixray.application.representation.RepresentationDisclosureLifecycle;
import com.amadeu.mundozantixray.application.reveal.RevealCoordinationService;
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
import com.amadeu.mundozantixray.infrastructure.minecraft.adapter.BlockPositionMapper;
import com.amadeu.mundozantixray.infrastructure.minecraft.adapter.MinecraftBlockRepresentationResolver;
import com.amadeu.mundozantixray.infrastructure.minecraft.adapter.MinecraftDesiredBlockStateMapper;
import com.amadeu.mundozantixray.infrastructure.minecraft.adapter.MinecraftObservationPathCollector;
import com.amadeu.mundozantixray.infrastructure.minecraft.adapter.MinecraftProtectedSectionCandidateInventory;
import com.amadeu.mundozantixray.infrastructure.minecraft.adapter.MinecraftSectionReplacementCandidateSource;
import com.amadeu.mundozantixray.infrastructure.minecraft.adapter.MinecraftSectionRepresentationWriter;
import com.amadeu.mundozantixray.infrastructure.minecraft.adapter.PreparedMinecraftSectionRepresentation;
import com.amadeu.mundozantixray.infrastructure.minecraft.adapter.ReplacementContextMapper;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.binding.MinecraftResidencySubjectBinder;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.binding.MinecraftResidencySubjectBinder.BoundCandidate;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftRepresentationResidency;
import io.netty.buffer.ByteBufUtil;
import io.netty.buffer.Unpooled;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.IdMapper;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.Strategy;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.lang.reflect.Field;
import java.util.List;
import java.util.Optional;

import static com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftResidencyBaselineCoordinatorTest.*;
import static com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftSectionRepresentationComposer.Mode.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class MinecraftSectionRepresentationComposerTest {
    static {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static final BlockPos SECOND = FIRST.offset(1, 0, 0);
    private final Fixture f = fixture();
    private final MinecraftDesiredBlockStateMapper mapper = spy(new MinecraftDesiredBlockStateMapper());
    private final MinecraftSectionRepresentationWriter writer = spy(new MinecraftSectionRepresentationWriter(mapper));
    private final MinecraftObservationPathCollector collector = mock(MinecraftObservationPathCollector.class);
    private final MinecraftCurrentBindingRepresentationPreparer preparer;
    private final MinecraftProtectedSectionCandidateInventory inventory = new MinecraftProtectedSectionCandidateInventory(
            new ProtectionEvaluationService(new DefaultProtectionPolicy(new DefaultBlockProtectionRule())));
    private final MinecraftSectionRepresentationComposer composer;
    private final MinecraftResidencySubjectBinder binder;
    private final RepresentationDisclosureLifecycle disclosure;
    private final BoundCandidate first;
    private final BoundCandidate second;
    private final FriendlyByteBuf destination = new FriendlyByteBuf(Unpooled.buffer());

    MinecraftSectionRepresentationComposerTest() throws Exception {
        for (int i = 0; i < f.sections().length; i++) f.sections()[i] = section();
        f.sections()[0].setBlockState(1, 2, 3, Blocks.DIAMOND_ORE.defaultBlockState(), false);
        f.sections()[0].setBlockState(2, 2, 3, Blocks.GOLD_ORE.defaultBlockState(), false);
        f.sections()[0].setBlockState(3, 2, 3, Blocks.WATER.defaultBlockState(), false);
        f.sections()[0].recalcBlockCounts();
        when(f.chunk().getBlockState(any(BlockPos.class))).thenAnswer(call -> {
            BlockPos pos = call.getArgument(0);
            return f.sections()[f.chunk().getSectionIndex(pos.getY())].getBlockState(pos.getX() & 15,
                    pos.getY() & 15, pos.getZ() & 15);
        });
        assertEquals(MinecraftResidencyBaselineCoordinator.Result.COMPLETE,
                f.coordinator().ensureBaseline(f.level(), f.player(), f.residency(), f.chunk()));
        binder = spy(f.residency().protectedState().orElseThrow().subjectBinder());
        disclosure = spy(f.residency().protectedState().orElseThrow().disclosureLifecycle());
        set(f.residency(), "subjectBinder", binder);
        set(f.residency(), "disclosureLifecycle", disclosure);
        first = binder.existingBinding(FIRST).orElseThrow();
        second = binder.existingBinding(SECOND).orElseThrow();
        when(collector.collect(any(), any(), any())).thenAnswer(call -> {
            var pos = BlockPositionMapper.toDomain(call.getArgument(2));
            return List.of(new ObservationContext(pos, pos, List.of(ObservationPathBehavior.OCCLUDING)));
        });
        preparer = spy(new MinecraftCurrentBindingRepresentationPreparer(collector,
                new ObservationPathEvaluationService(new ObservationEvaluationService(new DefaultObservationPolicy())),
                new MinecraftSectionReplacementCandidateSource(), new ReplacementContextMapper(),
                new RevealCoordinationService(new ProtectionEvaluationService(new DefaultProtectionPolicy(
                        new DefaultBlockProtectionRule())), new DefaultRevealPolicy(),
                        new ReplacementEvaluationService(new DefaultReplacementPolicy())),
                new MinecraftBlockRepresentationResolver(new MinecraftDesiredBlockStateMapper())));
        composer = new MinecraftSectionRepresentationComposer(inventory, preparer, writer);
        clearInvocations(binder, disclosure, f.tracker());
    }

    @AfterEach void release() { destination.release(); }

    @Test void transformedRoundTripPreservesWorldCountsBiomesAndCommitsOnlyActualExposure() {
        disclosure.commitVisibility(second.subject());
        clearInvocations(disclosure);
        byte[] before = serialize(f.sections()[0]);
        assertEquals(PreparedMinecraftSectionRepresentation.Outcome.TRANSFORMED, compose(EVALUATED).orElseThrow());
        var decoded = decode(destination, f.sections()[0]);
        assertSame(Blocks.STONE.defaultBlockState(), decoded.getBlockState(1, 2, 3));
        assertSame(Blocks.GOLD_ORE.defaultBlockState(), decoded.getBlockState(2, 2, 3));
        assertSame(Blocks.WATER.defaultBlockState(), decoded.getBlockState(3, 2, 3));
        assertSame(f.sections()[0].getNoiseBiome(0, 0, 0), decoded.getNoiseBiome(0, 0, 0));
        assertEquals(4096, destination.getUnsignedShort(0));
        assertEquals(1, destination.getUnsignedShort(2));
        assertArrayEquals(before, serialize(f.sections()[0]));
        assertEquals(before.length, destination.writerIndex());
        verify(disclosure, never()).commitVisibility(first.subject());
        var order = inOrder(disclosure, writer);
        order.verify(disclosure).commitVisibility(second.subject());
        order.verify(writer).append(any(), same(destination));
        verify(collector, times(2)).collect(any(), any(), any());
    }

    @Test void explicitAuthoritativeRoundTripCommitsCompleteInventoryBeforeAppendWithoutPolicy() {
        assertEquals(PreparedMinecraftSectionRepresentation.Outcome.AUTHORITATIVE, compose(AUTHORITATIVE).orElseThrow());
        assertArrayEquals(serialize(f.sections()[0]), bytes(destination));
        var decoded = decode(destination, f.sections()[0]);
        assertSame(Blocks.DIAMOND_ORE.defaultBlockState(), decoded.getBlockState(1, 2, 3));
        assertSame(Blocks.GOLD_ORE.defaultBlockState(), decoded.getBlockState(2, 2, 3));
        var order = inOrder(disclosure, writer);
        order.verify(disclosure).commitVisibility(first.subject());
        order.verify(disclosure).commitVisibility(second.subject());
        order.verify(writer).append(any(), same(destination));
        verifyNoInteractions(preparer, collector);
    }

    @Test void transformedFailureSelectsAuthoritativeAndCommitsBothHiddenSubjects() {
        doThrow(new IllegalStateException("rejected transformation")).when(mapper).map(any(), any());
        assertEquals(PreparedMinecraftSectionRepresentation.Outcome.AUTHORITATIVE, compose(EVALUATED).orElseThrow());
        assertArrayEquals(serialize(f.sections()[0]), bytes(destination));
        assertVisible(first);
        assertVisible(second);
    }

    @Test void concreteNoOpReplacementIsCountedAsExposure() {
        doAnswer(call -> call.getArgument(0)).when(mapper).map(eq(Blocks.DIAMOND_ORE.defaultBlockState()), any());
        assertEquals(PreparedMinecraftSectionRepresentation.Outcome.TRANSFORMED, compose(EVALUATED).orElseThrow());
        assertVisible(first);
        assertHidden(second);
        assertSame(Blocks.DIAMOND_ORE.defaultBlockState(), decode(destination, f.sections()[0]).getBlockState(1, 2, 3));
    }

    @Test void authoritativeCommitmentKeepsResendVisible() {
        compose(AUTHORITATIVE).orElseThrow();
        destination.clear();
        assertEquals(PreparedMinecraftSectionRepresentation.Outcome.AUTHORITATIVE, compose(EVALUATED).orElseThrow());
        assertArrayEquals(serialize(f.sections()[0]), bytes(destination));
    }

    @Test void recipientsShareOccurrencesButNotDisclosure() {
        var other = mock(ServerPlayer.class);
        when(other.level()).thenReturn(f.level());
        var residency = f.runtime().beginResidency(other, CHUNK);
        assertEquals(MinecraftResidencyBaselineCoordinator.Result.COMPLETE,
                f.coordinator().ensureBaseline(f.level(), other, residency, f.chunk()));
        var state = residency.protectedState().orElseThrow();
        var binding = state.subjectBinder().existingBinding(FIRST).orElseThrow();
        assertSame(first.occurrenceToken(), binding.occurrenceToken());
        assertNotSame(first.subject(), binding.subject());
        compose(AUTHORITATIVE).orElseThrow();
        assertEquals(ReplacementResult.replaceWith(ReplacementRepresentation.STONE),
                state.disclosureLifecycle().approve(binding.subject(), ReplacementResult.replaceWith(ReplacementRepresentation.STONE)));
        destination.clear();
        assertEquals(PreparedMinecraftSectionRepresentation.Outcome.TRANSFORMED,
                composer.composeAndAppend(f.level(), other, residency, f.chunk(), 0, EVALUATED, destination).orElseThrow());
        assertSame(Blocks.STONE.defaultBlockState(), decode(destination, f.sections()[0]).getBlockState(1, 2, 3));
    }

    @Test void staleOccurrenceIsRejectedEvenAfterReturningToSameConcreteState() {
        transition(FIRST, Blocks.AIR.defaultBlockState());
        transition(FIRST, Blocks.DIAMOND_ORE.defaultBlockState());
        assertTrue(compose(AUTHORITATIVE).isEmpty());
        untouched();
        assertHidden(first);
    }

    @Test void staleBindingIsRejected() {
        doReturn(false).when(binder).isCurrentBinding(first);
        assertTrue(compose(AUTHORITATIVE).isEmpty());
        untouched();
    }

    @Test void missingCurrentBindingCannotUseAuthoritativeFallback() {
        f.sections()[0].setBlockState(4, 2, 3, Blocks.EMERALD_ORE.defaultBlockState(), false);
        assertTrue(compose(AUTHORITATIVE).isEmpty());
        untouched();
        verify(binder, never()).bindCompleteInventory(anyInt(), any());
        verify(f.tracker(), never()).acquire(any(), any());
    }

    @Test void staleEarlyBindingDuringLaterPreparationRejectsWholeBatch() {
        doAnswer(call -> {
            var result = call.callRealMethod();
            transition(FIRST, Blocks.AIR.defaultBlockState());
            transition(FIRST, Blocks.DIAMOND_ORE.defaultBlockState());
            return result;
        }).when(preparer).prepareSectionRepresentation(any(), any(), any(), any(), eq(second));
        assertTrue(compose(EVALUATED).isEmpty());
        untouched();
    }

    @ParameterizedTest
    @ValueSource(strings = {"newProtected", "property", "full", "exit", "section", "chunk", "terminal"})
    void driftDuringPrivatePreparationCannotAppend(String change) {
        if (change.equals("property")) f.sections()[0].setBlockState(4, 2, 3, Blocks.OAK_LOG.defaultBlockState(), false);
        doAnswer(call -> {
            var result = call.callRealMethod();
            switch (change) {
                case "newProtected" -> f.sections()[0].setBlockState(4, 2, 3, Blocks.EMERALD_ORE.defaultBlockState(), false);
                case "property" -> f.sections()[0].setBlockState(4, 2, 3, Blocks.OAK_LOG.defaultBlockState()
                        .setValue(BlockStateProperties.AXIS, net.minecraft.core.Direction.Axis.X), false);
                case "full" -> when(f.chunk().getFullStatus()).thenReturn(FullChunkStatus.INACCESSIBLE);
                case "exit" -> f.runtime().endResidency(f.player(), CHUNK);
                case "section" -> f.sections()[0] = f.sections()[0].copy();
                case "chunk" -> when(f.cache().getChunkNow(CHUNK.x(), CHUNK.z())).thenReturn(null);
                case "terminal" -> f.runtime().invalidateAndPoisonChunk(CHUNK);
            }
            return result;
        }).when(writer).prepare(any(), any());
        assertTrue(compose(AUTHORITATIVE).isEmpty());
        untouched();
    }

    @ParameterizedTest
    @ValueSource(strings = {"exit", "full", "baseline"})
    void unavailableAdmissionDoesNotPrepareOrAppend(String change) throws Exception {
        switch (change) {
            case "exit" -> f.runtime().endResidency(f.player(), CHUNK);
            case "full" -> when(f.chunk().getFullStatus()).thenReturn(FullChunkStatus.INACCESSIBLE);
            case "baseline" -> set(f.residency(), "baselineComplete", false);
        }
        assertTrue(compose(EVALUATED).isEmpty());
        verifyNoInteractions(writer);
        untouched();
    }

    @ParameterizedTest
    @ValueSource(strings = {"attachment", "observer", "binder", "player"})
    void unusableOwnershipThrowsWithoutAppend(String change) {
        switch (change) {
            case "attachment" -> f.attachment().fail();
            case "observer" -> f.runtime().activeMutationObserver().orElseThrow().close();
            case "binder" -> binder.close();
            case "player" -> when(f.player().level()).thenReturn(mock(net.minecraft.server.level.ServerLevel.class));
        }
        assertThrows(IllegalStateException.class, () -> compose(AUTHORITATIVE));
        untouched();
    }

    @Test void authoritativeDoesNotRequireHidingBaseline() throws Exception {
        set(f.residency(), "baselineComplete", false);
        assertEquals(PreparedMinecraftSectionRepresentation.Outcome.AUTHORITATIVE, compose(AUTHORITATIVE).orElseThrow());
        assertVisible(first);
        assertVisible(second);
    }

    @Test void restoredTerminalResidencyUsesAuthoritativeBytesWithoutReconstructingSubjects() {
        var availability = new MinecraftRepresentationAvailabilityCoordinator();
        availability.onFullStatusTransition(f.level(), CHUNK, FullChunkStatus.FULL, FullChunkStatus.INACCESSIBLE);
        assertEquals(MinecraftRepresentationResidency.State.VISIBLE_ONLY, f.residency().state());
        availability.onFullStatusTransition(f.level(), CHUNK, FullChunkStatus.INACCESSIBLE, FullChunkStatus.FULL);
        var debt = f.residency().correctionObligation();
        clearInvocations(binder, disclosure, f.tracker());
        assertTrue(compose(EVALUATED).isEmpty());
        assertEquals(PreparedMinecraftSectionRepresentation.Outcome.AUTHORITATIVE, compose(AUTHORITATIVE).orElseThrow());
        assertArrayEquals(serialize(f.sections()[0]), bytes(destination));
        assertEquals(debt, f.residency().correctionObligation());
        assertTrue(f.residency().protectedState().isEmpty());
        verifyNoInteractions(binder, disclosure, preparer);
        verify(f.tracker(), never()).acquire(any(), any());
    }

    @Test void commitmentFailureLeavesDestinationAndRetainsEarlierCommitments() {
        var failure = new IllegalStateException("commit failed");
        doThrow(failure).when(disclosure).commitVisibility(second.subject());
        assertSame(failure, assertThrows(IllegalStateException.class, () -> compose(AUTHORITATIVE)));
        assertVisible(first);
        assertHidden(second);
        assertEquals(0, destination.writerIndex());
        verify(writer, never()).append(any(), any());
    }

    @Test void appendFailureNeverRollsBackOrRetries() {
        var failure = new IllegalStateException("append failed");
        doAnswer(call -> {
            destination.writeByte(7);
            throw failure;
        }).when(writer).append(any(), same(destination));
        assertSame(failure, assertThrows(IllegalStateException.class, () -> compose(AUTHORITATIVE)));
        assertVisible(first);
        assertVisible(second);
        assertEquals(1, destination.writerIndex());
        verify(writer, times(1)).append(any(), same(destination));
    }

    @Test void privatePreparationFailurePreservesExistingDestinationBytes() {
        destination.writeInt(123);
        byte[] before = bytes(destination);
        doThrow(new IllegalStateException("serialization failed")).when(writer).prepare(any(), any());
        assertThrows(IllegalStateException.class, () -> compose(AUTHORITATIVE));
        assertArrayEquals(before, bytes(destination));
        verify(disclosure, never()).commitVisibility(any());
        verify(writer, never()).append(any(), any());
    }

    @Test void fixedChunkBufferAcceptsAllCompleteSectionsExactly() {
        int size = java.util.Arrays.stream(f.sections()).mapToInt(LevelChunkSection::getSerializedSize).sum();
        var fixed = new FriendlyByteBuf(Unpooled.wrappedBuffer(new byte[size]));
        fixed.writerIndex(0);
        try {
            for (int i = 0; i < f.sections().length; i++) {
                assertTrue(composer.composeAndAppend(f.level(), f.player(), f.residency(), f.chunk(), i,
                        EVALUATED, fixed).isPresent());
            }
            assertEquals(fixed.capacity(), fixed.writerIndex());
            for (var section : f.sections()) section.copy().read(fixed);
            assertEquals(0, fixed.readableBytes());
        } finally { fixed.release(); }
    }

    @Test void paletteSizeRejectionCommitsCompleteAuthoritativeFallback() {
        // AIR is absent from the source palette; adding it changes the encoded size.
        doReturn(Blocks.AIR.defaultBlockState()).when(mapper).map(any(), any());
        assertEquals(PreparedMinecraftSectionRepresentation.Outcome.AUTHORITATIVE, compose(EVALUATED).orElseThrow());
        assertArrayEquals(serialize(f.sections()[0]), bytes(destination));
        assertVisible(first);
        assertVisible(second);
    }

    @Test void unobservedIdentityMismatchAgainstCurrentBindingPoisonsInsteadOfAccounting() {
        f.sections()[0].setBlockState(1, 2, 3, Blocks.EMERALD_ORE.defaultBlockState(), false);
        assertThrows(IllegalStateException.class, () -> compose(AUTHORITATIVE));
        assertEquals(MinecraftRepresentationResidency.State.VISIBLE_ONLY, f.residency().state());
        untouched();
    }

    @Test void missingOwnedWatchRevokesOwnership() {
        f.tracker().release(FIRST);
        assertThrows(IllegalStateException.class, () -> compose(AUTHORITATIVE));
        assertEquals(MinecraftRepresentationRuntimeAttachment.State.FAILED, f.attachment().snapshot().state());
        untouched();
    }

    @Test void firstCommitmentFailurePreventsAllOutput() {
        doThrow(new IllegalStateException("first commitment failed")).when(disclosure).commitVisibility(first.subject());
        assertThrows(IllegalStateException.class, () -> compose(AUTHORITATIVE));
        assertEquals(0, destination.writerIndex());
        verify(writer, never()).append(any(), any());
        assertHidden(first);
        assertHidden(second);
    }

    @Test void fatalPreparationFailureEscapesWithoutCommitmentOrAppend() {
        var fatal = new AssertionError("fatal preparation failure");
        doThrow(fatal).when(writer).prepare(any(), any());
        assertSame(fatal, assertThrows(AssertionError.class, () -> compose(AUTHORITATIVE)));
        untouched();
    }

    @Test void authoritativePreparationFailureLeavesSourceAndDestinationIntact() {
        var captured = spy(f.sections()[0].copy());
        var source = spy(f.sections()[0]);
        f.sections()[0] = source;
        doReturn(captured).when(source).copy();
        doThrow(new IllegalStateException("authoritative serialization failed")).when(captured).write(any());
        byte[] before = serialize(source);
        assertThrows(IllegalStateException.class, () -> compose(AUTHORITATIVE));
        untouched();
        assertArrayEquals(before, serialize(source));
    }

    @Test void defaultConstructionUsesTheSameAuthoritativeComposition() {
        assertEquals(PreparedMinecraftSectionRepresentation.Outcome.AUTHORITATIVE,
                new MinecraftSectionRepresentationComposer().composeAndAppend(f.level(), f.player(), f.residency(),
                        f.chunk(), 0, AUTHORITATIVE, destination).orElseThrow());
        assertVisible(first);
        assertVisible(second);
    }

    private Optional<PreparedMinecraftSectionRepresentation.Outcome> compose(MinecraftSectionRepresentationComposer.Mode mode) {
        return composer.composeAndAppend(f.level(), f.player(), f.residency(), f.chunk(), 0, mode, destination);
    }

    private void untouched() {
        assertEquals(0, destination.writerIndex());
        verify(writer, never()).append(any(), any());
        verify(disclosure, never()).commitVisibility(any());
    }

    private void assertVisible(BoundCandidate binding) {
        assertEquals(ReplacementResult.keepVisible(), disclosure.approve(binding.subject(),
                ReplacementResult.replaceWith(ReplacementRepresentation.STONE)));
    }

    private void assertHidden(BoundCandidate binding) {
        assertEquals(ReplacementResult.replaceWith(ReplacementRepresentation.STONE), disclosure.approve(binding.subject(),
                ReplacementResult.replaceWith(ReplacementRepresentation.STONE)));
    }

    private void transition(BlockPos position, BlockState next) {
        BlockState previous = f.chunk().getBlockState(position);
        f.sections()[0].setBlockState(position.getX() & 15, position.getY() & 15, position.getZ() & 15, next, false);
        new MinecraftRepresentationMutationCoordinator().onAuthoritativeBlockTransition(f.level(), f.chunk(), position, previous, next);
    }

    private static void set(Object target, String name, Object value) throws Exception {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    private static byte[] serialize(LevelChunkSection section) {
        var buffer = new FriendlyByteBuf(Unpooled.buffer());
        try { section.write(buffer); return bytes(buffer); } finally { buffer.release(); }
    }

    private static byte[] bytes(FriendlyByteBuf buffer) { return ByteBufUtil.getBytes(buffer, 0, buffer.writerIndex()); }

    private static LevelChunkSection decode(FriendlyByteBuf buffer, LevelChunkSection template) {
        var decoded = template.copy();
        var input = new FriendlyByteBuf(Unpooled.wrappedBuffer(bytes(buffer)));
        try { decoded.read(input); assertEquals(0, input.readableBytes()); return decoded; } finally { input.release(); }
    }

    private static LevelChunkSection section() {
        var states = new PalettedContainer<BlockState>(Blocks.STONE.defaultBlockState(),
                Strategy.createForBlockStates(Block.BLOCK_STATE_REGISTRY));
        IdMapper<Holder<Biome>> ids = new IdMapper<>();
        Holder<Biome> biome = Holder.direct(mock(Biome.class));
        ids.add(biome);
        return new LevelChunkSection(states, new PalettedContainer<>(biome, Strategy.createForBiomes(ids)));
    }
}
