package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment;

import com.amadeu.mundozantixray.application.protection.ProtectionEvaluationService;
import com.amadeu.mundozantixray.application.representation.RepresentationDisclosureLifecycle;
import com.amadeu.mundozantixray.domain.model.ReplacementRepresentation;
import com.amadeu.mundozantixray.domain.model.ReplacementResult;
import com.amadeu.mundozantixray.domain.protection.DefaultBlockProtectionRule;
import com.amadeu.mundozantixray.domain.protection.DefaultProtectionPolicy;
import com.amadeu.mundozantixray.infrastructure.minecraft.adapter.MinecraftBlockUpdatePacketAdapter;
import com.amadeu.mundozantixray.infrastructure.minecraft.adapter.MinecraftProtectedSectionCandidateInventory;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.binding.MinecraftResidencySubjectBinder;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftRepresentationResidency;
import io.netty.channel.ChannelFuture;
import io.netty.channel.ChannelFutureListener;
import it.unimi.dsi.fastutil.shorts.ShortArraySet;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.IdMapper;
import net.minecraft.core.SectionPos;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
import net.minecraft.network.protocol.game.ClientboundSectionBlocksUpdatePacket;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.Strategy;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.lang.reflect.Field;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftResidencyBaselineCoordinatorTest.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class MinecraftOrdinaryBlockUpdateCoordinatorTest {
    static { SharedConstants.tryDetectVersion(); Bootstrap.bootStrap(); }
    private static final BlockPos SECOND = FIRST.offset(1, 0, 0);
    private final Fixture f = fixture();
    private final MinecraftBlockUpdatePacketAdapter packets = spy(new MinecraftBlockUpdatePacketAdapter());
    private final MinecraftProtectedSectionCandidateInventory inventory = spy(new MinecraftProtectedSectionCandidateInventory(
            new ProtectionEvaluationService(new DefaultProtectionPolicy(new DefaultBlockProtectionRule()))));
    private final MinecraftAuthoritativeBlockUpdateCaptureCoordinator captures = spy(new MinecraftAuthoritativeBlockUpdateCaptureCoordinator());
    private final MinecraftAuthoritativeExposureAccountant accountant = spy(new MinecraftAuthoritativeExposureAccountant());
    private final MinecraftOrdinaryBlockUpdateCoordinator coordinator = new MinecraftOrdinaryBlockUpdateCoordinator(
            packets, inventory, captures, accountant);
    private final MinecraftOrdinaryBlockUpdateCoordinator.Handoff handoff = mock(MinecraftOrdinaryBlockUpdateCoordinator.Handoff.class);
    private final ChannelFutureListener callback = mock(ChannelFutureListener.class);
    private final ServerGamePacketListenerImpl listener;
    private final MinecraftResidencySubjectBinder binder;
    private final RepresentationDisclosureLifecycle disclosure;

    MinecraftOrdinaryBlockUpdateCoordinatorTest() throws Exception {
        when(((MinecraftRepresentationRuntimeAccess) f.server()).mundozAntiXray$isV2RepresentationAuthority()).thenReturn(true);
        for (int i = 0; i < f.sections().length; i++) f.sections()[i] = section();
        f.sections()[0].setBlockState(1, 2, 3, Blocks.DIAMOND_ORE.defaultBlockState(), false);
        f.sections()[0].setBlockState(2, 2, 3, Blocks.GOLD_ORE.defaultBlockState(), false);
        when(f.chunk().getBlockState(any(BlockPos.class))).thenAnswer(call -> {
            BlockPos pos = call.getArgument(0);
            return f.sections()[f.chunk().getSectionIndex(pos.getY())].getBlockState(pos.getX() & 15, pos.getY() & 15, pos.getZ() & 15);
        });
        assertEquals(MinecraftResidencyBaselineCoordinator.Result.COMPLETE,
                f.coordinator().ensureBaseline(f.level(), f.player(), f.residency(), f.chunk()));
        listener = listener(f.player());
        binder = spy(f.residency().protectedState().orElseThrow().subjectBinder());
        disclosure = spy(f.residency().protectedState().orElseThrow().disclosureLifecycle());
        set(f.residency(), "subjectBinder", binder);
        set(f.residency(), "disclosureLifecycle", disclosure);
        clearInvocations(f.server(), f.level(), f.chunk(), f.player(), f.tracker(), binder, disclosure, listener);
    }

    @Test void singleIsFreshAuthoritativeAndCommittedBeforeExactlyOneHandoff() {
        var incoming = single(FIRST, Blocks.STONE.defaultBlockState());
        var subject = binder.existingBinding(FIRST).orElseThrow().subject();
        doAnswer(call -> {
            var output = assertInstanceOf(ClientboundBlockUpdatePacket.class, call.getArgument(0));
            assertNotSame(incoming, output);
            assertSame(Blocks.DIAMOND_ORE.defaultBlockState(), output.getBlockState());
            assertVisible(disclosure, subject);
            assertInstanceOf(ChannelFutureListener.class, call.getArgument(1));
            assertEquals(false, call.getArgument(2));
            return null;
        }).when(handoff).send(any(), any(), anyBoolean());
        send(incoming);
        verify(handoff, times(1)).send(any(), any(ChannelFutureListener.class), eq(false));
        verify(disclosure).commitVisibility(subject);
        verifyNoInteractions(inventory);
        verify(binder, never()).bindCompleteInventory(anyInt(), any());
        verify(f.tracker(), never()).acquire(any(), any());
        verify(listener, never()).send(any());
        verify(listener, never()).send(any(), any());
    }

    @Test void sectionUsesAllFreshStatesAndDoesNotMutateWorldOrSharedPacket() {
        var incoming = sectionPacket();
        transition(SECOND, Blocks.EMERALD_ORE.defaultBlockState());
        var before = f.sections()[0].copy();
        send(incoming);
        var output = assertInstanceOf(ClientboundSectionBlocksUpdatePacket.class, output());
        Map<BlockPos, BlockState> states = states(output);
        assertEquals(2, states.size());
        assertSame(Blocks.EMERALD_ORE.defaultBlockState(), states.get(SECOND));
        assertSame(Blocks.GOLD_ORE.defaultBlockState(), states(incoming).get(SECOND));
        for (int y=0;y<16;y++) for(int z=0;z<16;z++) for(int x=0;x<16;x++) {
            assertSame(before.getBlockState(x,y,z),f.sections()[0].getBlockState(x,y,z));
        }
        verify(inventory, times(1)).inventory(f.sections()[0]);
        for (var pos : List.of(FIRST, SECOND)) assertVisible(disclosure, binder.existingBinding(pos).orElseThrow().subject());
    }

    @Test void normalSectionDoesNotAcquireOrInventoryAndHasTwoCapturesPerPosition() {
        send(sectionPacket());
        verifyNoInteractions(inventory);
        verify(binder, never()).bindCompleteInventory(anyInt(), any());
        verify(captures, times(2)).capture(f.level(), f.chunk(), FIRST);
        verify(captures, times(2)).capture(f.level(), f.chunk(), SECOND);
        verify(accountant, times(2)).accountAuthoritativeExposure(any(), eq(f.player()), eq(f.residency()), any());
    }

    @Test void newProtectedOccurrenceAcquiresCompleteInventoryButCommitsOnlyEmittedPosition() {
        BlockPos added = FIRST.offset(3,0,0);
        transition(added, Blocks.REDSTONE_ORE.defaultBlockState());
        var oldSubject = binder.existingBinding(FIRST).orElseThrow().subject();
        send(single(added, Blocks.STONE.defaultBlockState()));
        verify(inventory, times(1)).inventory(f.sections()[0]);
        var acquired = org.mockito.ArgumentCaptor.forClass(List.class);
        verify(binder).bindCompleteInventory(eq(-4), acquired.capture());
        assertEquals(3, acquired.getValue().size());
        assertSame(oldSubject, binder.existingBinding(FIRST).orElseThrow().subject());
        verify(disclosure, never()).commitVisibility(oldSubject);
        assertVisible(disclosure, binder.existingBinding(added).orElseThrow().subject());
    }

    @Test void aAirAUsesNewSubjectAndFreshOutputEvenWhenOldPacketStateMatches() {
        var old = binder.existingBinding(FIRST).orElseThrow();
        disclosure.commitVisibility(old.subject());
        var oldPacket = single(FIRST, Blocks.DIAMOND_ORE.defaultBlockState());
        transition(FIRST, Blocks.AIR.defaultBlockState());
        transition(FIRST, Blocks.DIAMOND_ORE.defaultBlockState());
        send(oldPacket);
        var fresh = binder.existingBinding(FIRST).orElseThrow();
        assertNotSame(old.occurrenceToken(),fresh.occurrenceToken());
        assertNotSame(old.subject(),fresh.subject());
        verify(disclosure).commitVisibility(fresh.subject());
        assertNotSame(oldPacket,output());
    }

    @Test void staleProtectedPacketCannotResurrectRemovedOre() {
        var old = binder.existingBinding(FIRST).orElseThrow();
        var incoming = single(FIRST, Blocks.DIAMOND_ORE.defaultBlockState());
        transition(FIRST,Blocks.AIR.defaultBlockState());
        send(incoming);
        assertSame(Blocks.AIR.defaultBlockState(),assertInstanceOf(ClientboundBlockUpdatePacket.class,output()).getBlockState());
        verify(disclosure,never()).commitVisibility(old.subject());
        verifyNoInteractions(inventory);
    }

    @Test void sharedPacketDoesNotDiscloseAnotherRecipient() {
        var other = mock(ServerPlayer.class);
        when(other.level()).thenReturn(f.level());
        var otherListener=listener(other);
        var residency=f.runtime().beginResidency(other,CHUNK);
        f.coordinator().ensureBaseline(f.level(),other,residency,f.chunk());
        var components=residency.protectedState().orElseThrow();
        var binding=components.subjectBinder().existingBinding(FIRST).orElseThrow();
        var incoming=single(FIRST,Blocks.DIAMOND_ORE.defaultBlockState());
        send(incoming);
        assertEquals(hidden(),components.disclosureLifecycle().approve(binding.subject(),hidden()));
        var firstOutput=output();
        coordinator.send(f.server(),otherListener,incoming,callback,true,handoff);
        assertVisible(components.disclosureLifecycle(),binding.subject());
        var outputs=org.mockito.ArgumentCaptor.forClass(Packet.class);
        verify(handoff,times(2)).send(outputs.capture(),any(ChannelFutureListener.class),anyBoolean());
        assertNotSame(firstOutput,outputs.getAllValues().getLast());
    }

    @Test void flatBlockBundleCommitsCompleteBatchBeforeSingleOriginalHandoff() {
        var incoming=new ClientboundBundlePacket(List.of(single(FIRST,Blocks.STONE.defaultBlockState()),sectionPacket()));
        doAnswer(call -> {
            for(var pos:List.of(FIRST,SECOND)) assertVisible(disclosure,binder.existingBinding(pos).orElseThrow().subject());
            return null;
        }).when(handoff).send(any(),any(),anyBoolean());
        send(incoming);
        var output=assertInstanceOf(ClientboundBundlePacket.class,output());
        int count=0;
        for(var child:output.subPackets()) { assertNotSame(incoming,child);count++; }
        assertEquals(2,count);
        verify(accountant,times(2)).accountAuthoritativeExposure(any(),any(),any(),any());
        verify(handoff,times(1)).send(any(),any(ChannelFutureListener.class),eq(false));
    }

    @Test void mixedAndNestedBundlesAbortInsteadOfBypassingAccounting() {
        var unrelated=mock(Packet.class);
        var mixed=new ClientboundBundlePacket(List.of(single(FIRST,Blocks.STONE.defaultBlockState()),unrelated));
        assertThrows(IllegalArgumentException.class,()->send(mixed));
        var nested=new ClientboundBundlePacket(List.of(new ClientboundBundlePacket(List.of(single(FIRST,Blocks.STONE.defaultBlockState())))));
        assertThrows(IllegalArgumentException.class,()->send(nested));
        verifyNoInteractions(handoff,accountant);
    }

    @Test void unrelatedBundlePassesByIdentityWithoutWorldAccess() {
        var incoming=new ClientboundBundlePacket(List.of(mock(Packet.class)));
        send(incoming);
        verify(handoff).send(same(incoming),same(callback),eq(false));
        verifyNoInteractions(f.level(),f.chunk(),accountant,inventory);
    }

    @ParameterizedTest @ValueSource(booleans={false,true})
    void v1FastPathPreservesAllArgumentsWithoutAnyPacketOrWorldInspection(boolean flush) {
        when(((MinecraftRepresentationRuntimeAccess)f.server()).mundozAntiXray$isV2RepresentationAuthority()).thenReturn(false);
        clearInvocations(f.server());
        var packet=mock(Packet.class);
        coordinator.send(f.server(),listener,packet,callback,flush,handoff);
        verify(handoff).send(same(packet),same(callback),eq(flush));
        verifyNoInteractions(packet,packets,captures,accountant,inventory,f.level(),f.chunk(),f.player(),listener);
        verify((MinecraftRepresentationRuntimeAccess)f.server()).mundozAntiXray$isV2RepresentationAuthority();
        verifyNoMoreInteractions(f.server());
    }

    @Test void defaultAuthorityQueryIsAlwaysV1WithoutReadingAttachment() {
        MinecraftRepresentationRuntimeAccess access=()->{throw new AssertionError("attachment read");};
        assertFalse(access.mundozAntiXray$isV2RepresentationAuthority());
    }

    @ParameterizedTest @ValueSource(strings={"occurrence","state","exit","full","section","ownership","listener"})
    void completeBatchDriftRejectsBeforeAnyCommitOrHandoff(String change) {
        doAnswer(call -> {
            var result=call.callRealMethod();
            switch(change) {
                case "occurrence" -> {transition(FIRST,Blocks.AIR.defaultBlockState());transition(FIRST,Blocks.DIAMOND_ORE.defaultBlockState());}
                case "state" -> transition(SECOND,Blocks.AIR.defaultBlockState());
                case "exit" -> f.runtime().endResidency(f.player(),CHUNK);
                case "full" -> when(f.chunk().getFullStatus()).thenReturn(FullChunkStatus.INACCESSIBLE);
                case "section" -> f.sections()[0]=f.sections()[0].copy();
                case "ownership" -> f.attachment().fail();
                case "listener" -> f.player().connection=mock(ServerGamePacketListenerImpl.class);
            }
            return result;
        }).when(packets).prepare(any(),any(),any());
        assertThrows(IllegalStateException.class,()->send(sectionPacket()));
        verifyNoInteractions(handoff);
        verify(disclosure,never()).commitVisibility(any());
    }

    @Test void fullLossRejectsUntilReadyThenTerminalAuthoritativeWithoutBindingRecreation() {
        var availability=new MinecraftRepresentationAvailabilityCoordinator();
        availability.onFullStatusTransition(f.level(),CHUNK,FullChunkStatus.FULL,FullChunkStatus.INACCESSIBLE);
        when(f.chunk().getFullStatus()).thenReturn(FullChunkStatus.INACCESSIBLE);
        assertThrows(IllegalStateException.class,()->send(single(FIRST,Blocks.STONE.defaultBlockState())));
        verifyNoInteractions(handoff);
        availability.onFullStatusTransition(f.level(),CHUNK,FullChunkStatus.INACCESSIBLE,FullChunkStatus.FULL);
        when(f.chunk().getFullStatus()).thenReturn(FullChunkStatus.FULL);
        clearInvocations(binder,disclosure);
        send(single(FIRST,Blocks.STONE.defaultBlockState()));
        assertSame(Blocks.DIAMOND_ORE.defaultBlockState(),assertInstanceOf(ClientboundBlockUpdatePacket.class,output()).getBlockState());
        verifyNoInteractions(binder,disclosure,inventory,captures,accountant);
        assertEquals(MinecraftRepresentationResidency.CorrectionObligation.Scope.WHOLE_CHUNK,f.residency().correctionObligation().scope());
    }

    @Test void residencyExitNeverRecreatesOwnership() {
        f.runtime().endResidency(f.player(),CHUNK);
        assertThrows(IllegalStateException.class,()->send(single(FIRST,Blocks.STONE.defaultBlockState())));
        assertTrue(f.runtime().findResidency(f.player(),CHUNK).isEmpty());
        verifyNoInteractions(handoff);
    }

    @Test void secondCommitmentFailurePreventsEntireBatchButKeepsFirstCommitment() {
        var first=binder.existingBinding(FIRST).orElseThrow().subject();
        var second=binder.existingBinding(SECOND).orElseThrow().subject();
        doThrow(new IllegalStateException("commit")).when(disclosure).commitVisibility(second);
        assertThrows(IllegalStateException.class,()->send(sectionPacket()));
        verifyNoInteractions(handoff);
        assertVisible(disclosure,first);
        assertEquals(hidden(),disclosure.approve(second,hidden()));
    }

    @Test void synchronousWriteFailureRetainsDisclosureAndCorrectionWork() {
        doThrow(new IllegalStateException("write")).when(handoff).send(any(),any(),anyBoolean());
        assertThrows(IllegalStateException.class,()->send(single(FIRST,Blocks.STONE.defaultBlockState())));
        assertVisible(disclosure,binder.existingBinding(FIRST).orElseThrow().subject());
        assertTrue(f.residency().correctionObligation().positions().contains(FIRST));
        verify(handoff,times(1)).send(any(),any(ChannelFutureListener.class),eq(false));
    }

    @Test void asynchronousFailurePreservesOriginalCallbackAndDebtWithoutOffThreadWorldWork() throws Exception {
        send(single(FIRST,Blocks.STONE.defaultBlockState()));
        var forwarded=org.mockito.ArgumentCaptor.forClass(ChannelFutureListener.class);
        verify(handoff).send(any(),forwarded.capture(),eq(false));
        assertNotSame(callback,forwarded.getValue());
        Thread serverThread = Thread.currentThread();
        when(f.server().isSameThread()).thenAnswer(call -> Thread.currentThread() == serverThread);
        var queued = new java.util.concurrent.atomic.AtomicReference<Runnable>();
        doAnswer(call -> { queued.set(call.getArgument(0)); return null; }).when(f.server()).executeIfPossible(any());
        var future=mock(ChannelFuture.class);
        when(future.isSuccess()).thenReturn(false);
        clearInvocations(f.level(),f.chunk(),f.tracker(),disclosure);
        Thread thread=new Thread(()->{try {forwarded.getValue().operationComplete(future);} catch(Exception e){throw new AssertionError(e);}});
        thread.start();thread.join();
        verify(callback).operationComplete(future);
        verifyNoInteractions(f.level(),f.chunk(),f.tracker(),disclosure);
        assertNotNull(queued.get());
        // Another correction can finish while failure dispatch waits. The queued
        // failure must still restore required work for this exact live residency.
        f.runtime().requireCorrection(f.player(), f.residency(), FIRST);
        var attempt = f.runtime().claimCorrection(f.player(), f.residency(), 1).orElseThrow();
        assertTrue(f.runtime().completeCorrection(f.player(), f.residency(), attempt,
                MinecraftRepresentationResidency.CorrectionOutcome.SUCCESS));
        assertEquals(MinecraftRepresentationResidency.CorrectionObligation.Scope.NONE,
                f.residency().correctionObligation().scope());
        queued.get().run();
        assertTrue(f.residency().correctionObligation().positions().contains(FIRST));
        assertVisible(disclosure,binder.existingBinding(FIRST).orElseThrow().subject());
    }

    @Test void nullCallbackAndTrueFlushArePreserved() {
        coordinator.send(f.server(),listener,single(FIRST,Blocks.STONE.defaultBlockState()),null,true,handoff);
        verify(handoff).send(any(),any(ChannelFutureListener.class),eq(true));
    }

    @Test void offThreadAccountingCannotReadWorldOrSend() {
        when(f.server().isSameThread()).thenReturn(false);
        assertThrows(IllegalStateException.class,()->send(single(FIRST,Blocks.STONE.defaultBlockState())));
        verifyNoInteractions(f.level(),f.chunk(),accountant,handoff);
    }

    @Test void invalidHeightDoesNotCreateImpossibleCorrectionWork() {
        assertThrows(IllegalStateException.class, () -> send(single(new BlockPos(FIRST.getX(), 4096, FIRST.getZ()),
                Blocks.STONE.defaultBlockState())));
        verifyNoInteractions(handoff, captures, accountant);
        assertEquals(MinecraftRepresentationResidency.CorrectionObligation.Scope.NONE, f.residency().correctionObligation().scope());
    }

    @Test void bothPacketShapesRoundTripThroughMinecraftCodecs() {
        send(single(FIRST, Blocks.STONE.defaultBlockState()));
        var single = assertInstanceOf(ClientboundBlockUpdatePacket.class, output());
        var buffer = new net.minecraft.network.RegistryFriendlyByteBuf(io.netty.buffer.Unpooled.buffer(),
                net.minecraft.core.RegistryAccess.EMPTY);
        try {
            ClientboundBlockUpdatePacket.STREAM_CODEC.encode(buffer, single);
            var decoded = ClientboundBlockUpdatePacket.STREAM_CODEC.decode(buffer);
            assertEquals(FIRST, decoded.getPos());
            assertSame(Blocks.DIAMOND_ORE.defaultBlockState(), decoded.getBlockState());
            assertEquals(0, buffer.readableBytes());
            clearInvocations(handoff);
            send(sectionPacket());
            var section = assertInstanceOf(ClientboundSectionBlocksUpdatePacket.class, output());
            buffer.clear();
            ClientboundSectionBlocksUpdatePacket.STREAM_CODEC.encode(buffer, section);
            assertEquals(states(section), states(ClientboundSectionBlocksUpdatePacket.STREAM_CODEC.decode(buffer)));
            assertEquals(0, buffer.readableBytes());
        } finally { buffer.release(); }
    }

    @Test void twoNewPositionsInOneSectionAcquireInventoryOnlyOnce() {
        BlockPos a = FIRST.offset(3, 0, 0), b = FIRST.offset(4, 0, 0);
        transition(a, Blocks.EMERALD_ORE.defaultBlockState());
        transition(b, Blocks.IRON_ORE.defaultBlockState());
        send(new ClientboundBundlePacket(List.of(single(a, Blocks.STONE.defaultBlockState()),
                single(b, Blocks.STONE.defaultBlockState()))));
        verify(inventory, times(1)).inventory(f.sections()[0]);
        verify(binder, times(1)).bindCompleteInventory(eq(-4), any());
        for (var pos : List.of(a, b)) assertVisible(disclosure, binder.existingBinding(pos).orElseThrow().subject());
    }

    @Test void accountingDoesNotRequireHidingBaseline() throws Exception {
        set(f.residency(), "baselineComplete", false);
        send(single(FIRST, Blocks.STONE.defaultBlockState()));
        verifyNoInteractions(inventory);
        assertVisible(disclosure, binder.existingBinding(FIRST).orElseThrow().subject());
    }

    @Test void missingOwnedWatchAbortsAndRevokesUntrustworthyOwnership() {
        f.tracker().release(FIRST);
        assertThrows(IllegalStateException.class, () -> send(single(FIRST, Blocks.STONE.defaultBlockState())));
        verifyNoInteractions(handoff);
        assertEquals(MinecraftRepresentationRuntimeAttachment.State.FAILED, f.attachment().snapshot().state());
    }

    @Test void failedPrivatePreparationRetainsDebtAndDoesNotCommitOrForwardOldPacket() {
        doThrow(new IllegalStateException("private packet failed")).when(packets).prepare(any(), any(), any());
        assertThrows(IllegalStateException.class, () -> send(sectionPacket()));
        verifyNoInteractions(handoff);
        verify(disclosure, never()).commitVisibility(any());
        assertTrue(f.residency().correctionObligation().positions().containsAll(List.of(FIRST, SECOND)));
    }

    @Test void repeatedUpdateRetainsSubjectAndNeverReacquiresOrRollsBackDisclosure() {
        var before = binder.existingBinding(FIRST).orElseThrow();
        send(single(FIRST, Blocks.STONE.defaultBlockState()));
        send(single(FIRST, Blocks.STONE.defaultBlockState()));
        assertSame(before.subject(), binder.existingBinding(FIRST).orElseThrow().subject());
        verify(disclosure, times(2)).commitVisibility(before.subject());
        verifyNoInteractions(inventory);
    }

    @Test void successfulWriteDoesNotRelatchExistingCorrectionAttempt() throws Exception {
        f.runtime().requireCorrection(f.player(), f.residency(), FIRST);
        var attempt = f.runtime().claimCorrection(f.player(), f.residency(), 1).orElseThrow();
        var before = f.residency().correctionObligation();
        send(single(FIRST, Blocks.STONE.defaultBlockState()));
        var completion = org.mockito.ArgumentCaptor.forClass(ChannelFutureListener.class);
        verify(handoff).send(any(), completion.capture(), anyBoolean());
        var success = mock(ChannelFuture.class);
        when(success.isSuccess()).thenReturn(true);
        completion.getValue().operationComplete(success);
        verify(callback).operationComplete(success);
        assertSame(before, f.residency().correctionObligation());
        assertTrue(f.runtime().completeCorrection(f.player(), f.residency(), attempt,
                MinecraftRepresentationResidency.CorrectionOutcome.SUCCESS));
        assertEquals(MinecraftRepresentationResidency.CorrectionObligation.Scope.NONE, f.residency().correctionObligation().scope());
    }

    @Test void lateWriteFailureAfterResidencyExitDoesNotRecreateWork() throws Exception {
        send(single(FIRST, Blocks.STONE.defaultBlockState()));
        var completion = org.mockito.ArgumentCaptor.forClass(ChannelFutureListener.class);
        verify(handoff).send(any(), completion.capture(), anyBoolean());
        f.runtime().endResidency(f.player(), CHUNK);
        var fresh = f.runtime().beginResidency(f.player(), CHUNK);
        var failure = mock(ChannelFuture.class);
        completion.getValue().operationComplete(failure);
        assertEquals(MinecraftRepresentationResidency.CorrectionObligation.Scope.NONE, fresh.correctionObligation().scope());
        verify(callback).operationComplete(failure);
    }

    @Test void callbackFailureStillForwardsOriginalCompletionWhenShutdownRejectsDispatch() throws Exception {
        send(single(FIRST, Blocks.STONE.defaultBlockState()));
        var completion = org.mockito.ArgumentCaptor.forClass(ChannelFutureListener.class);
        verify(handoff).send(any(), completion.capture(), anyBoolean());
        when(f.server().isSameThread()).thenReturn(false);
        doThrow(new java.util.concurrent.RejectedExecutionException("server stopped"))
                .when(f.server()).executeIfPossible(any());
        var failure = mock(ChannelFuture.class);
        assertThrows(java.util.concurrent.RejectedExecutionException.class, () -> completion.getValue().operationComplete(failure));
        verify(callback).operationComplete(failure);
    }

    @Test void successCallbackThenThrowStillRetainsFailureWork() throws Exception {
        var success = mock(ChannelFuture.class);
        when(success.isSuccess()).thenReturn(true);
        doAnswer(call -> {
            call.<ChannelFutureListener>getArgument(1).operationComplete(success);
            throw new IllegalStateException("throw after callback");
        }).when(handoff).send(any(), any(), anyBoolean());
        assertThrows(IllegalStateException.class, () -> send(single(FIRST, Blocks.STONE.defaultBlockState())));
        verify(callback).operationComplete(success);
        assertTrue(f.residency().correctionObligation().positions().contains(FIRST));
        assertVisible(disclosure, binder.existingBinding(FIRST).orElseThrow().subject());
    }

    /** Executed inside Fabric's real transformed classloader, never a server/world launch. */
    public static void verifyTransformedWrapper() throws Exception {
        var f = new MinecraftOrdinaryBlockUpdateCoordinatorTest();
        var common = net.minecraft.server.network.ServerCommonPacketListenerImpl.class;
        var wrapper = java.util.Arrays.stream(common.getDeclaredMethods())
                .filter(m -> m.getName().contains("mundozAntiXray$accountOrdinaryUpdate"))
                .filter(m -> java.util.Arrays.equals(m.getParameterTypes(), new Class<?>[]{
                        net.minecraft.network.Connection.class, Packet.class, ChannelFutureListener.class,
                        boolean.class, com.llamalad7.mixinextras.injector.wrapoperation.Operation.class}))
                .findFirst().orElseThrow();
        wrapper.setAccessible(true);
        var serverField = common.getDeclaredField("server");
        serverField.setAccessible(true);
        serverField.set(f.listener, f.f.server());
        var coordinatorField = java.util.Arrays.stream(common.getDeclaredFields())
                .filter(field -> field.getName().contains("mundozAntiXray$ordinaryUpdates")).findFirst().orElseThrow();
        coordinatorField.setAccessible(true);
        coordinatorField.set(f.listener, f.coordinator);
        var connection = mock(net.minecraft.network.Connection.class);
        var packet = single(FIRST, Blocks.STONE.defaultBlockState());
        AtomicInteger sends = new AtomicInteger();
        com.llamalad7.mixinextras.injector.wrapoperation.Operation<Void> original = args -> {
            assertEquals(4, args.length);
            assertSame(connection, args[0]);
            var completion = assertInstanceOf(ChannelFutureListener.class, args[2]);
            var success = mock(ChannelFuture.class);
            when(success.isSuccess()).thenReturn(true);
            try { completion.operationComplete(success); } catch (Exception failure) { throw new AssertionError(failure); }
            try { verify(f.callback).operationComplete(success); } catch (Exception failure) { throw new AssertionError(failure); }
            assertEquals(false, args[3]);
            var selected = assertInstanceOf(ClientboundBlockUpdatePacket.class, args[1]);
            assertSame(Blocks.DIAMOND_ORE.defaultBlockState(), selected.getBlockState());
            assertVisible(f.disclosure, f.binder.existingBinding(FIRST).orElseThrow().subject());
            sends.incrementAndGet();
            return null;
        };
        wrapper.invoke(f.listener, connection, packet, f.callback, false, original);
        assertEquals(1, sends.get());
        when(((MinecraftRepresentationRuntimeAccess) f.f.server()).mundozAntiXray$isV2RepresentationAuthority()).thenReturn(false);
        com.llamalad7.mixinextras.injector.wrapoperation.Operation<Void> v1 = args -> {
            assertArrayEquals(new Object[]{connection, packet, f.callback, true}, args);
            sends.incrementAndGet();
            return null;
        };
        clearInvocations(f.packets, f.captures, f.accountant, f.f.level(), f.f.player());
        wrapper.invoke(f.listener, connection, packet, f.callback, true, v1);
        assertEquals(2, sends.get());
        verifyNoInteractions(f.packets, f.captures, f.accountant, f.f.level(), f.f.player());
        System.out.println("TRANSFORMED_ORDINARY_UPDATE_WRAPPER_EXECUTED_OK");
    }

    private void send(Packet<?> packet) {coordinator.send(f.server(),listener,packet,callback,false,handoff);}
    private Packet<?> output() {var c=org.mockito.ArgumentCaptor.forClass(Packet.class);verify(handoff).send(c.capture(),any(),anyBoolean());return c.getValue();}
    private static ClientboundBlockUpdatePacket single(BlockPos pos,BlockState state) {return new ClientboundBlockUpdatePacket(pos.immutable(),state);}
    private ClientboundSectionBlocksUpdatePacket sectionPacket() {
        var positions=new ShortArraySet();positions.add(SectionPos.sectionRelativePos(FIRST));positions.add(SectionPos.sectionRelativePos(SECOND));
        return new ClientboundSectionBlocksUpdatePacket(SectionPos.of(FIRST),positions,f.sections()[0]);
    }
    private static Map<BlockPos,BlockState> states(ClientboundSectionBlocksUpdatePacket packet) {
        Map<BlockPos,BlockState> states=new HashMap<>();packet.runUpdates((p,s)->states.put(p.immutable(),s));return states;
    }
    private static ReplacementResult hidden(){return ReplacementResult.replaceWith(ReplacementRepresentation.STONE);}
    private static void assertVisible(RepresentationDisclosureLifecycle lifecycle,com.amadeu.mundozantixray.domain.model.AuthoritativeInformationSubject subject) {
        assertEquals(ReplacementResult.keepVisible(),lifecycle.approve(subject,hidden()));
    }
    private static ServerGamePacketListenerImpl listener(ServerPlayer player) {
        var listener=mock(ServerGamePacketListenerImpl.class);listener.player=player;player.connection=listener;
        when(listener.isAcceptingMessages()).thenReturn(true);return listener;
    }
    private void transition(BlockPos position,BlockState state) {
        var before=f.chunk().getBlockState(position);
        f.sections()[0].setBlockState(position.getX()&15,position.getY()&15,position.getZ()&15,state,false);
        new MinecraftRepresentationMutationCoordinator().onAuthoritativeBlockTransition(f.level(),f.chunk(),position,before,state);
    }
    private static void set(Object target,String name,Object value)throws Exception{Field field=target.getClass().getDeclaredField(name);field.setAccessible(true);field.set(target,value);}
    private static LevelChunkSection section() {
        var states=new PalettedContainer<BlockState>(Blocks.STONE.defaultBlockState(),Strategy.createForBlockStates(Block.BLOCK_STATE_REGISTRY));
        IdMapper<Holder<Biome>> ids=new IdMapper<>();Holder<Biome> biome=Holder.direct(mock(Biome.class));ids.add(biome);
        return new LevelChunkSection(states,new PalettedContainer<>(biome,Strategy.createForBiomes(ids)));
    }
}
