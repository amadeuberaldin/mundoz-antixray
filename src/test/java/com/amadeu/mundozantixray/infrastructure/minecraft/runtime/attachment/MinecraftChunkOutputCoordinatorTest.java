package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment;

import com.amadeu.mundozantixray.application.observation.ObservationPathEvaluationService;
import com.amadeu.mundozantixray.application.protection.ProtectionEvaluationService;
import com.amadeu.mundozantixray.application.replacement.ReplacementEvaluationService;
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
import com.amadeu.mundozantixray.infrastructure.minecraft.adapter.MinecraftAdjacencySectionPreparer;
import com.amadeu.mundozantixray.infrastructure.minecraft.adapter.MinecraftBlockRepresentationResolver;
import com.amadeu.mundozantixray.infrastructure.minecraft.adapter.MinecraftDesiredBlockStateMapper;
import com.amadeu.mundozantixray.infrastructure.minecraft.adapter.MinecraftObservationPathCollector;
import com.amadeu.mundozantixray.infrastructure.minecraft.adapter.MinecraftSectionReplacementCandidateSource;
import com.amadeu.mundozantixray.infrastructure.minecraft.adapter.MinecraftSectionRepresentationWriter;
import com.amadeu.mundozantixray.infrastructure.minecraft.adapter.ReplacementContextMapper;
import io.netty.buffer.ByteBufUtil;
import io.netty.channel.ChannelFuture;
import io.netty.channel.ChannelFutureListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.server.network.PlayerChunkSender;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.minecraft.world.level.lighting.LayerLightEventListener;
import net.minecraft.world.level.chunk.DataLayer;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.nbt.CompoundTag;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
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

import static com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftOperationalFixture.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class MinecraftChunkOutputCoordinatorTest {
    static {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static final BlockPos SECOND = FIRST.offset(1, 0, 0);
    private final Fixture f = fixture();
    private final MinecraftSectionRepresentationWriter writer = spy(new MinecraftSectionRepresentationWriter());
    private final MinecraftAdjacencySectionPreparer adjacency = spy(new MinecraftAdjacencySectionPreparer(writer));
    private final ServerGamePacketListenerImpl connection = mock(ServerGamePacketListenerImpl.class);
    private final LevelLightEngine light = mock(LevelLightEngine.class);
    private final MinecraftChunkOutputCoordinator coordinator;
    private boolean transformed;
    private final java.util.List<FriendlyByteBuf> staging = new java.util.ArrayList<>();
    @AfterEach void releaseStaging() {
        try { staging.forEach(FriendlyByteBuf::release); }
        finally {
            staging.clear();
            // Full-section mocks retain many invocations and fixture-capturing
            // answers. Release inline-mock state after assertions, not only buffers.
            org.mockito.Mockito.framework().clearInlineMocks();
        }
    }

    @Test void pendingInitialTransmissionUsesNativeViewWithoutHistoricalResidency() throws Exception {
        var sender = mock(PlayerChunkSender.class);
        when(sender.isPending(CHUNK.pack())).thenReturn(true);
        var field = ServerGamePacketListenerImpl.class.getDeclaredField("chunkSender");
        field.setAccessible(true); field.set(connection, sender);
        run(() -> handoff(packet()));
        verify(connection).send(any(Packet.class));
        verifyNoInteractions(sender); // Initial output must not use revelation's pending-send exclusion.
        assertNull(f.root().existingRevelation());
    }

    MinecraftChunkOutputCoordinatorTest() throws Exception {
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
        coordinator = spy(new MinecraftChunkOutputCoordinator(adjacency, writer));
        connection.player = f.player();
        f.player().connection = connection;
        when(connection.isAcceptingMessages()).thenReturn(true);
        when(((MinecraftRepresentationRuntimeAccess) f.server()).mundozAntiXray$isV2RepresentationAuthority()).thenReturn(true);
        when(f.level().getLightEngine()).thenReturn(light);
        var layer = mock(LayerLightEventListener.class);
        when(light.getLightSectionCount()).thenReturn(1);
        when(light.getMinLightSection()).thenReturn(-5);
        when(light.getLayerListener(any())).thenReturn(layer);
        when(layer.getDataLayerData(any())).thenReturn(new DataLayer(7));
        var height = mock(Heightmap.class);
        when(height.getRawData()).thenReturn(new long[]{3L, 5L});
        when(f.chunk().getHeightmaps()).thenReturn(List.of(Map.entry(Heightmap.Types.WORLD_SURFACE, height)));
        when(f.level().registryAccess()).thenReturn(net.minecraft.core.RegistryAccess.EMPTY);
        var entity = mock(BlockEntity.class);
        when(entity.getLevel()).thenReturn(f.level());
        when(entity.getBlockPos()).thenReturn(FIRST.offset(4, 0, 0));
        doReturn(net.minecraft.world.level.block.entity.BlockEntityTypes.CHEST).when(entity).getType();
        var tag = new CompoundTag(); tag.putString("fixture", "preserved");
        when(entity.getUpdateTag(any())).thenReturn(tag);
        when(f.chunk().getBlockEntities()).thenReturn(Map.of(FIRST.offset(4,0,0), entity));
    }

    private void run(Runnable work) { coordinator.sendChunk(connection, f.level(), f.chunk(), work); }

    private ClientboundLevelChunkWithLightPacket packet() {
        var packet = new ClientboundLevelChunkWithLightPacket(f.chunk(), light, null, null);
        if (!transformed) {
            // Plain JUnit has no Mixins: exercise the exact redirect calls against
            // the packet's actual fixed backing array. The Fabric audit below
            // exercises the real constructor/loop without this test-only bridge.
            var destination = packet.getChunkData().getReadBuffer();
            try {
                destination.writerIndex(0);
                for (var section : f.sections()) MinecraftChunkOutputCoordinator.writeSection(f.chunk(), section, destination);
                assertEquals(destination.capacity(), destination.writerIndex());
            } finally { staging.add(destination); }
        }
        return packet;
    }

    private void handoff(ClientboundLevelChunkWithLightPacket packet) {
        MinecraftChunkOutputCoordinator.handoff(connection, f.level(), f.chunk(), packet,
                () -> connection.send(packet));
    }

    @Test void completeTransformedPacketPreservesMetadataAndWorld() {
        var before = java.util.Arrays.stream(f.sections()).map(MinecraftChunkOutputCoordinatorTest::serialize).toList();

        run(() -> {
            var packet = packet();
            var input = packet.getChunkData().getReadBuffer();
            try {
                for (int i = 0; i < f.sections().length; i++) {
                    var section = f.sections()[i].copy(); section.read(input);
                    assertSame(f.sections()[i].getNoiseBiome(0, 0, 0), section.getNoiseBiome(0, 0, 0));
                    if (i == 0) {
                        assertSame(Blocks.STONE.defaultBlockState(), section.getBlockState(1, 2, 3));
                        assertSame(Blocks.GOLD_ORE.defaultBlockState(), section.getBlockState(2, 2, 3));
                    }
                }
                assertEquals(0, input.readableBytes());
            } finally { input.release(); }
            assertArrayEquals(new long[]{3L,5L}, packet.getChunkData().getHeightmaps().get(Heightmap.Types.WORLD_SURFACE));
            assertEquals(1, packet.getLightData().getSkyUpdates().size());
            assertArrayEquals(new DataLayer(7).getData(), packet.getLightData().getSkyUpdates().getFirst());
            var tags = new java.util.ArrayList<CompoundTag>();
            packet.getChunkData().getBlockEntitiesTagsConsumer(CHUNK.x(), CHUNK.z()).accept((pos, type, tag) -> {
                assertEquals(FIRST.offset(4,0,0), pos); assertSame(net.minecraft.world.level.block.entity.BlockEntityTypes.CHEST,type); tags.add(tag);
            });
            assertEquals(1,tags.size()); assertEquals("preserved",tags.getFirst().getString("fixture").orElseThrow());

            handoff(packet);
        });
        for (int i=0;i<before.size();i++) assertArrayEquals(before.get(i),serialize(f.sections()[i]));
        verify(connection,times(1)).send(any(Packet.class));
        verify(adjacency,times(3)).prepare(same(f.level()),same(f.chunk()),anyInt());

    }

    @Test void authoritativeSectionFallbackDoesNotDisableProtectionOnResend() {
        doReturn(writer.prepareAuthoritative(f.sections()[0])).when(adjacency).prepare(f.level(),f.chunk(),0);
        run(() -> { var output=packet(); assertOre(output,1,Blocks.DIAMOND_ORE.defaultBlockState()); handoff(output); });

        reset(adjacency);
        // A new send recalculates adjacency.
        run(() -> { var output=packet(); assertOre(output,1,Blocks.STONE.defaultBlockState()); handoff(output); });


    }

    private void assertOre(ClientboundLevelChunkWithLightPacket packet, int x, BlockState expected) {
        var input=packet.getChunkData().getReadBuffer();
        try { var decoded=f.sections()[0].copy(); decoded.read(input); assertSame(expected,decoded.getBlockState(x,2,3)); }
        finally { input.release(); }
    }

    @Test void v1RunsOriginalWithoutComposerOwnershipOrContext() {
        when(((MinecraftRepresentationRuntimeAccess)f.server()).mundozAntiXray$isV2RepresentationAuthority()).thenReturn(false);
        clearInvocations(f.chunk(),adjacency);
        var original=mock(Runnable.class); run(original);
        verify(original).run(); verifyNoInteractions(f.chunk(),adjacency);
        var packet=mock(Packet.class);
        MinecraftChunkOutputCoordinator.handoff(connection,f.level(),f.chunk(),packet,original);
        verify(original,times(2)).run(); verifyNoInteractions(connection);
    }

    @Test void missingScopeAndNestedConstructionRejectAndCleanup() {
        var destination=new FriendlyByteBuf(Unpooled.buffer());
        try {
            assertThrows(IllegalStateException.class,()->MinecraftChunkOutputCoordinator.writeSection(f.chunk(),f.sections()[0],destination));
            assertThrows(IllegalStateException.class,()->run(()->run(()->fail("nested"))));
            run(()->handoff(packet()));
        } finally { destination.release(); }
    }

    @Test void outOfOrderSectionAndIncompleteConstructionReject() {
        var destination=new FriendlyByteBuf(Unpooled.buffer(totalSize(),totalSize()));
        try {
            assertThrows(IllegalStateException.class,()->run(()->MinecraftChunkOutputCoordinator.writeSection(f.chunk(),f.sections()[1],destination)));
            assertThrows(IllegalStateException.class,()->run(()->{}));
        } finally { destination.release(); }
        verify(connection,never()).send(any(Packet.class));
    }

    @Test void laterConstructionFailurePropagatesAndResendRemainsProtected() {

        assertThrows(IllegalStateException.class,()->run(()->{packet();throw new IllegalStateException("light/entity construction");}));
          verify(connection,never()).send(any(Packet.class));
        run(()->{var output=packet(); assertOre(output,1,Blocks.STONE.defaultBlockState()); handoff(output);});

    }

    @Test void laterSectionFailureAbandonsPartialPacket() {

        doThrow(new IllegalStateException("section preparation failed")).when(adjacency).prepare(any(),any(),eq(1));
        assertThrows(IllegalStateException.class,()->run(this::packet));
          verify(connection,never()).send(any(Packet.class));
    }

    @Test void freshStateConcealsCurrentEnclosedOre() {
        transition(FIRST,Blocks.AIR.defaultBlockState()); transition(FIRST,Blocks.DIAMOND_ORE.defaultBlockState());
        run(() -> { var output=packet(); assertOre(output,1,Blocks.STONE.defaultBlockState()); handoff(output); });

    }

    @Test void newlyProtectedPositionIsConcealed() {
        transition(FIRST.offset(4,0,0),Blocks.EMERALD_ORE.defaultBlockState());
        run(() -> { var output=packet(); assertOre(output,5,Blocks.STONE.defaultBlockState()); handoff(output); });

    }

    @Test void fullLossRejectsThenRestorationUsesStatelessOutput() {
        when(f.chunk().getFullStatus()).thenReturn(FullChunkStatus.INACCESSIBLE);

        assertThrows(IllegalStateException.class,()->run(this::packet));
        when(f.chunk().getFullStatus()).thenReturn(FullChunkStatus.FULL);
        run(()->{var output=packet(); assertOre(output,1,Blocks.STONE.defaultBlockState()); handoff(output);});

        verify(adjacency,times(3)).prepare(any(),any(),anyInt());

    }

    @Test void trackingExitDuringConstructionAborts() {
        assertThrows(IllegalStateException.class,()->run(()->{var packet=packet();when(f.player().getChunkTrackingView().contains(CHUNK.x(),CHUNK.z())).thenReturn(false);handoff(packet);}));
        assertFalse(f.player().getChunkTrackingView().contains(CHUNK.x(),CHUNK.z())); verify(connection,never()).send(any(Packet.class));
    }

    @Test void synchronousNativeFailurePropagatesWithoutDebt() {
        doThrow(new IllegalStateException("write")).when(connection).send(any(Packet.class));

        assertThrows(IllegalStateException.class,()->run(()->handoff(packet())));

    }

    @Test void duplicateAndForeignPacketHandoffsReject() {
        assertThrows(IllegalStateException.class,()->run(()->{var packet=packet();handoff(packet);handoff(packet);}));
        verify(connection,times(1)).send(any(Packet.class));
        clearInvocations(connection);
        assertThrows(IllegalStateException.class,()->run(()->{packet();handoff(new ClientboundLevelChunkWithLightPacket(f.chunk(),light,null,null));}));
        verify(connection,never()).send(any(Packet.class));
    }

    @Test void completePacketCodecRoundTrip() {
        run(() -> {
            var packet = packet();
            var bytes = new net.minecraft.network.RegistryFriendlyByteBuf(Unpooled.buffer(), net.minecraft.core.RegistryAccess.fromRegistryOfRegistries(net.minecraft.core.registries.BuiltInRegistries.REGISTRY));
            try {
                ClientboundLevelChunkWithLightPacket.STREAM_CODEC.encode(bytes,packet);
                var decoded = ClientboundLevelChunkWithLightPacket.STREAM_CODEC.decode(bytes);
                assertEquals(0,bytes.readableBytes());
                assertEquals(packet.getX(),decoded.getX()); assertEquals(packet.getZ(),decoded.getZ());
                assertEquals(packet.getLightData().getSkyYMask(),decoded.getLightData().getSkyYMask());
                assertArrayEquals(packet.getLightData().getBlockUpdates().getFirst(),decoded.getLightData().getBlockUpdates().getFirst());
                var a=packet.getChunkData().getReadBuffer();var b=decoded.getChunkData().getReadBuffer();
                try { assertEquals(a,b); } finally { a.release();b.release(); }
            } finally { bytes.release(); }
            handoff(packet);
        });
    }

    @Test void foreignListenerAndWrongThreadRejectWithoutRecreatingOwnership() {
        var other=mock(ServerGamePacketListenerImpl.class); other.player=f.player();
        assertThrows(IllegalStateException.class,()->coordinator.sendChunk(other,f.level(),f.chunk(),()->fail("foreign")));
        when(f.server().isSameThread()).thenReturn(false);
        assertThrows(IllegalStateException.class,()->run(()->fail("off thread")));
    }

    @ParameterizedTest @ValueSource(strings={"section","connection","authority"})
    void admissionChangeAfterCompositionAbortsEntirePacket(String change) {
        assertThrows(IllegalStateException.class,()->run(()->{
            var packet=packet();
            switch(change) {
                case "section" -> f.sections()[0]=section();
                case "connection" -> f.player().connection=mock(ServerGamePacketListenerImpl.class);
                case "authority" -> when(((MinecraftRepresentationRuntimeAccess)f.server()).mundozAntiXray$isV2RepresentationAuthority()).thenReturn(false);
            }
            handoff(packet);
        }));
        verify(connection,never()).send(any(Packet.class));
    }

    @Test void finalFreshnessRejectsEarlierSectionDriftEvenWithUnchangedCapability() {
        assertThrows(IllegalStateException.class,()->run(()->{
            var packet=packet();
            transition(FIRST,Blocks.GOLD_ORE.defaultBlockState());
            handoff(packet);
        }));
        verify(connection,never()).send(any(Packet.class));
    }

    @Test void laterSectionCannotChangeAfterEarlierObservation() {
        doAnswer(call -> {
            Object result=call.callRealMethod();
            f.sections()[2].setBlockState(1,2,3,Blocks.AIR.defaultBlockState(),false);
            return result;
        }).when(adjacency).prepare(any(),any(),eq(0));
        assertThrows(IllegalStateException.class,()->run(this::packet));
        verify(connection,never()).send(any(Packet.class));
    }

    @Test void initialOutputIgnoresPlayerPositionAndPreservesNonprotectedBlocks() {
        when(f.player().getX()).thenReturn(100000.0);
        when(f.player().getY()).thenReturn(-100000.0);
        when(f.player().getZ()).thenReturn(100000.0);
        transition(FIRST.offset(4,0,0),Blocks.COAL_ORE.defaultBlockState());
        run(() -> {
            var output=packet(); assertOre(output,1,Blocks.STONE.defaultBlockState());
            assertOre(output,2,Blocks.GOLD_ORE.defaultBlockState());
            assertOre(output,3,Blocks.WATER.defaultBlockState());
            assertOre(output,5,Blocks.COAL_ORE.defaultBlockState()); handoff(output);
        });
        verify(f.player(),never()).getX(); verify(f.player(),never()).getY(); verify(f.player(),never()).getZ();

    }

    @ParameterizedTest @ValueSource(strings={"chunk","level","removed","root"})
    void exactOwnershipChangeBeforeHandoffRejects(String change) {
        assertThrows(IllegalStateException.class,()->run(()->{
            var output=packet();
            switch(change) {
                case "chunk" -> when(f.level().getChunkSource().getChunkNow(CHUNK.x(),CHUNK.z()))
                        .thenReturn(mock(net.minecraft.world.level.chunk.LevelChunk.class));
                case "level" -> when(f.chunk().getLevel()).thenReturn(mock(net.minecraft.server.level.ServerLevel.class));
                case "removed" -> when(f.player().isRemoved()).thenReturn(true);
                case "root" -> ((MinecraftRepresentationRuntimeAccess)f.server()).mundozAntiXray$representationRuntimeAttachment()
                        .snapshot().operationalRoot().orElseThrow().fail();
            }
            handoff(output);
        }));
        verify(connection,never()).send(any(Packet.class));
    }

    @Test void biomeDriftStillRejectsBeforeHandoff() {
        f.sections()[0]=spy(f.sections()[0]);
        assertThrows(IllegalStateException.class,()->run(()->{
            var output=packet();
            when(f.sections()[0].getNoiseBiome(0,0,0)).thenReturn(Holder.direct(mock(Biome.class)));
            handoff(output);
        }));
        verify(connection,never()).send(any(Packet.class));
    }

    private int totalSize(){return java.util.Arrays.stream(f.sections()).mapToInt(LevelChunkSection::getSerializedSize).sum();}

    @Test void historicalAbaDoesNotInvalidateCurrentSnapshot() {
        run(() -> { var output=packet();
            // WATER is already in this palette: isolate historical ABA from size drift.
            transition(FIRST,Blocks.WATER.defaultBlockState());
            transition(FIRST,Blocks.DIAMOND_ORE.defaultBlockState());
            handoff(output);
        });
        verify(connection).send(any(Packet.class));

    }

    @Test void nativeHandoffRunsOnceAndPropagatesExactFailure() {
        var failure = new IllegalArgumentException("native handoff");
        var calls = new java.util.concurrent.atomic.AtomicInteger();
        assertSame(failure, assertThrows(IllegalArgumentException.class, () -> run(() -> {
            var output=packet();
            MinecraftChunkOutputCoordinator.handoff(connection,f.level(),f.chunk(),output,()->{
                calls.incrementAndGet(); throw failure;
            });
        })));
        assertEquals(1,calls.get());
        run(()->{var output=packet();assertOre(output,1,Blocks.STONE.defaultBlockState());handoff(output);});
    }

    /** Called from the audit in Fabric's transformed classloader. */
    public static void verifyTransformedChunkOutput() throws Exception {
        var test=new MinecraftChunkOutputCoordinatorTest();test.transformed=true;
        test.completeTransformedPacketPreservesMetadataAndWorld();
        var roundTrip=new MinecraftChunkOutputCoordinatorTest();roundTrip.transformed=true;roundTrip.completePacketCodecRoundTrip();
        var failedConstruction=new MinecraftChunkOutputCoordinatorTest();failedConstruction.transformed=true;

        when(failedConstruction.f.chunk().getBlockEntities()).thenThrow(new IllegalStateException("entity construction failed"));
        assertThrows(IllegalStateException.class,()->failedConstruction.run(failedConstruction::packet));

        verify(failedConstruction.connection,never()).send(any(Packet.class));
        // The next independent transformed scope proves the failed constructor cleaned up.
        var sender=Class.forName("net.minecraft.server.network.PlayerChunkSender");
        var send=sender.getDeclaredMethod("sendChunk",ServerGamePacketListenerImpl.class,net.minecraft.server.level.ServerLevel.class,net.minecraft.world.level.chunk.LevelChunk.class);
        send.setAccessible(true);
        var terminal=new MinecraftChunkOutputCoordinatorTest();terminal.transformed=true;

        when(terminal.f.level().debugSynchronizers()).thenReturn(mock(net.minecraft.util.debug.LevelDebugSynchronizers.class));
        send.invoke(null,terminal.connection,terminal.f.level(),terminal.f.chunk());
        verify(terminal.connection,times(1)).send(any(Packet.class));
        assertNull(com.amadeu.mundozantixray.AntiXrayContext.get());
        var legacy=new MinecraftChunkOutputCoordinatorTest();
        when(((MinecraftRepresentationRuntimeAccess)legacy.f.server()).mundozAntiXray$isV2RepresentationAuthority()).thenReturn(false);
        when(legacy.f.level().debugSynchronizers()).thenReturn(mock(net.minecraft.util.debug.LevelDebugSynchronizers.class));
        when(legacy.f.level().getBlockState(any(BlockPos.class))).thenAnswer(call -> legacy.f.chunk().getBlockState(call.<BlockPos>getArgument(0)));
        var expectedV1 = new FriendlyByteBuf(Unpooled.buffer());
        com.amadeu.mundozantixray.AntiXrayContext.set(legacy.f.player(),legacy.f.level(),legacy.f.chunk());
        try {
            for(var section:legacy.f.sections()) com.amadeu.mundozantixray.AntiXrayObfuscator.writeSection(section,expectedV1);
        } finally { com.amadeu.mundozantixray.AntiXrayContext.clear(); }
        send.invoke(null,legacy.connection,legacy.f.level(),legacy.f.chunk());
        var sent=org.mockito.ArgumentCaptor.forClass(Packet.class);verify(legacy.connection).send(sent.capture());
        var actualV1=((ClientboundLevelChunkWithLightPacket)sent.getValue()).getChunkData().getReadBuffer();
        try { assertEquals(expectedV1,actualV1); } finally { expectedV1.release();actualV1.release(); }
        verify(legacy.connection,times(1)).send(any(Packet.class));
        verify(legacy.connection,never()).send(any(),any());
        assertNull(com.amadeu.mundozantixray.AntiXrayContext.get());
        System.out.println("TRANSFORMED_CHUNK_OUTPUT_EXECUTED_OK");
    }

    private void transition(BlockPos position, BlockState next) {
        f.sections()[0].setBlockState(position.getX() & 15, position.getY() & 15, position.getZ() & 15, next, false);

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
