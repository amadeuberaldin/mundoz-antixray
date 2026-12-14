package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment;

import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.mutation.MinecraftPistonMutationContext;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftServerRepresentationRuntime;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.revelation.MinecraftStatelessRevelationRuntime;
import io.netty.channel.ChannelFuture;
import io.netty.channel.ChannelFutureListener;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.*;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class MinecraftOperationalRevelationIntegrationTest {
    static { SharedConstants.tryDetectVersion(); Bootstrap.bootStrap(); }
    private final MinecraftServer server = mock(MinecraftServer.class,
            withSettings().extraInterfaces(MinecraftRepresentationRuntimeAccess.class));
    private final MinecraftRepresentationRuntimeAttachment attachment = new MinecraftRepresentationRuntimeAttachment(server);
    private final MinecraftServerRepresentationRuntime root = new MinecraftServerRepresentationRuntime(server);
    private final MinecraftRepresentationMutationCoordinator mutations = new MinecraftRepresentationMutationCoordinator();
    private final MinecraftServerRepresentationLifecycleCoordinator lifecycle = new MinecraftServerRepresentationLifecycleCoordinator();
    private final ArrayList<Sent> sends = new ArrayList<>();
    private int tick;

    MinecraftOperationalRevelationIntegrationTest() {
        when(server.isSameThread()).thenReturn(true);
        when(server.getTickCount()).thenAnswer(c -> tick);
        var access = (MinecraftRepresentationRuntimeAccess) server;
        when(access.mundozAntiXray$isV2RepresentationAuthority()).thenReturn(true);
        when(access.mundozAntiXray$representationRuntimeAttachment()).thenReturn(attachment);
        doAnswer(c -> { ((Runnable)c.getArgument(0)).run(); return null; }).when(server).executeIfPossible(any());
        attachment.beginStarting(root); attachment.activate();
    }

    @AfterEach void release() { framework().clearInlineMocks(); }
    private record Sent(ClientboundBlockUpdatePacket packet, ChannelFutureListener callback) { }
    private void callback(int i, boolean success) throws Exception {
        var future = mock(ChannelFuture.class); when(future.isSuccess()).thenReturn(success);
        sends.get(i).callback.operationComplete(future);
    }
    private void tick() { tick++; lifecycle.onEndServerTick(server); }
    private MinecraftStatelessRevelationRuntime runtime() { return root.existingRevelation(); }

    private final class World {
        final ServerLevel level = mock(ServerLevel.class);
        final ServerChunkCache cache = mock(ServerChunkCache.class);
        final ChunkMap tracking = mock(ChunkMap.class);
        final Map<Long, LevelChunk> chunks = new HashMap<>();
        final Map<BlockPos, BlockState> states = new HashMap<>();
        final List<ServerPlayer> players = new ArrayList<>();
        int reads;
        World(ResourceKey<Level> dimension) throws Exception {
            when(level.getServer()).thenReturn(server);
            when(level.dimension()).thenReturn(dimension);
            when(server.getLevel(dimension)).thenReturn(level);
            when(level.getMinY()).thenReturn(0); when(level.getHeight()).thenReturn(32);
            when(level.isOutsideBuildHeight(anyInt())).thenAnswer(c -> (int)c.getArgument(0) < 0 || (int)c.getArgument(0) >= 32);
            when(level.isOutsideBuildHeight(any(BlockPos.class))).thenAnswer(c -> {
                int y=((BlockPos)c.getArgument(0)).getY(); return y < 0 || y >= 32;
            });
            when(level.getChunkSource()).thenReturn(cache);
            when(cache.getChunkNow(anyInt(), anyInt())).thenAnswer(c -> chunks.get(ChunkPos.pack(c.getArgument(0), c.getArgument(1))));
            var field = ServerChunkCache.class.getDeclaredField("chunkMap"); field.setAccessible(true); field.set(cache, tracking);
            when(tracking.getPlayers(any(ChunkPos.class), eq(false))).thenAnswer(c -> List.copyOf(players));
            when(tracking.isChunkTracked(any(), anyInt(), anyInt())).thenReturn(true);
            root.registerLevel(level);
            chunk(0, 0);
        }
        LevelChunk chunk(int x, int z) {
            var chunk = mock(LevelChunk.class);
            when(chunk.getLevel()).thenReturn(level); when(chunk.getPos()).thenReturn(new ChunkPos(x,z));
            when(chunk.getMinY()).thenReturn(0); when(chunk.getHeight()).thenReturn(32);
            when(chunk.getFullStatus()).thenReturn(FullChunkStatus.FULL);
            var sections = new LevelChunkSection[2];
            for(int i=0;i<2;i++) {
                int y=i*16; sections[i]=mock(LevelChunkSection.class);
                when(sections[i].getBlockState(anyInt(),anyInt(),anyInt())).thenAnswer(c -> {
                    reads++;
                    return state(new BlockPos(x*16+(int)c.getArgument(0),y+(int)c.getArgument(1),z*16+(int)c.getArgument(2)));
                });
            }
            when(chunk.getSections()).thenReturn(sections);
            when(chunk.getBlockState(any(BlockPos.class))).thenAnswer(c -> state(c.getArgument(0)));
            chunks.put(ChunkPos.pack(x,z),chunk); return chunk;
        }
        BlockState state(BlockPos pos) { return states.getOrDefault(pos,Blocks.STONE.defaultBlockState()); }
        ServerPlayer player(double x,double y,double z) {
            var player=mock(ServerPlayer.class); var listener=mock(ServerGamePacketListenerImpl.class);
            when(player.level()).thenReturn(level); player.connection=listener; listener.player=player;
            when(listener.isAcceptingMessages()).thenReturn(true);
            when(player.getX()).thenReturn(x); when(player.getY()).thenReturn(y); when(player.getZ()).thenReturn(z);
            doAnswer(c -> { sends.add(new Sent(c.getArgument(0),c.getArgument(1))); return null; }).when(listener)
                    .send(any(ClientboundBlockUpdatePacket.class),any(ChannelFutureListener.class));
            players.add(player); return player;
        }
        void mine(BlockPos p) {
            states.put(p,Blocks.STONE.defaultBlockState());
            var source=chunks.get(ChunkPos.pack(p.getX()>>4,p.getZ()>>4));
            assertSame(Blocks.STONE.defaultBlockState(), mutations.observeOperationalSectionWrite(source,p,
                    Blocks.AIR.defaultBlockState(),() -> states.put(p,Blocks.AIR.defaultBlockState())));
        }
        void ore(BlockPos pos) { states.put(pos,Blocks.DIAMOND_ORE.defaultBlockState()); }
    }

    @Test void dormantAndIrrelevantWritesAllocateNoOperationalOwner() throws Exception {
        var w=new World(Level.OVERWORLD);
        when(((MinecraftRepresentationRuntimeAccess)server).mundozAntiXray$isV2RepresentationAuthority()).thenReturn(false);
        w.mine(new BlockPos(8,8,8)); tick(); assertNull(runtime()); assertEquals(0,w.reads);
        when(((MinecraftRepresentationRuntimeAccess)server).mundozAntiXray$isV2RepresentationAuthority()).thenReturn(true);
        var p=new BlockPos(8,8,8); var chunk=w.chunks.get(0L);
        mutations.observeOperationalSectionWrite(chunk,p,Blocks.STONE.defaultBlockState(),()->Blocks.STONE.defaultBlockState());
        assertNull(runtime());
        var context=MinecraftPistonMutationContext.begin(w.level,p);
        try { w.mine(p); } finally { context.close(); }
        assertNull(runtime());
    }

    @Test void protectedOnlySixReadsCrossChunkAndSectionNoLoading() throws Exception {
        var w=new World(Level.OVERWORLD); w.chunk(1,0);
        var p=new BlockPos(15,15,8); w.ore(p.east()); w.ore(p.above());
        w.states.put(p.west(),Blocks.COAL_ORE.defaultBlockState());
        w.mine(p);
        assertEquals(6,w.reads); assertEquals(2,runtime().counters().retained()); assertTrue(sends.isEmpty());
        verify(w.level,never()).getBlockState(any());
        verify(w.cache,never()).getChunk(anyInt(),anyInt(),any(),anyBoolean());
    }

    @Test void distantWorkPersistsAndMovementEnablesAllTrackingRecipients() throws Exception {
        var w=new World(Level.OVERWORLD); var p=new BlockPos(8,8,8); w.ore(p.east());
        var far=w.player(100,8,8); w.mine(p);
        for(int i=0;i<45;i++) tick();
        assertEquals(1,runtime().counters().retained()); assertTrue(sends.isEmpty());
        w.player(8,8,8); tick(); assertEquals(2,sends.size());
        callback(0,true); callback(1,true); tick();
        assertEquals(0,runtime().counters().retained());
        assertFalse(far.hasDisconnected());
    }

    @Test void freshStateCompletesEnclosedAndRemovedTargetsWithoutSending() throws Exception {
        var w=new World(Level.OVERWORLD); var p=new BlockPos(8,8,8); w.player(8,8,8);
        w.ore(p.east()); w.ore(p.west()); w.mine(p);
        w.states.put(p,Blocks.STONE.defaultBlockState()); w.states.put(p.west(),Blocks.STONE.defaultBlockState());
        tick(); assertTrue(sends.isEmpty()); assertEquals(0,runtime().counters().retained());
    }

    @Test void missingCallbacksExpireTwiceAndLateCallbacksCannotCompleteNewerArrivals() throws Exception {
        var w=new World(Level.OVERWORLD); var p=new BlockPos(8,8,8); w.ore(p.east()); w.player(8,8,8); w.mine(p);
        tick(); assertEquals(1,sends.size());
        for(int i=0;i<39;i++) tick(); assertEquals(1,sends.size());
        tick(); assertEquals(2,sends.size()); assertEquals(1,runtime().counters().timeouts());
        for(int i=0;i<40;i++) tick();
        assertEquals(0,runtime().counters().retained()); assertEquals(2,runtime().counters().timeouts());
        w.mine(p); tick(); assertEquals(3,sends.size());
        callback(0,true); callback(1,true); tick(); assertEquals(1,runtime().counters().retained());
        callback(2,true); tick(); assertEquals(0,runtime().counters().retained());
    }

    @Test void partialDeliveryRetriesFreshAndExhaustsWithoutWholeChunkRecovery() throws Exception {
        var w=new World(Level.OVERWORLD); var p=new BlockPos(8,8,8); w.ore(p.east()); w.player(8,8,8); w.player(100,8,8); w.mine(p);
        tick(); callback(0,true); callback(1,false); tick(); assertEquals(4,sends.size());
        callback(2,false); callback(3,true); tick();
        assertEquals(0,runtime().counters().retained()); assertEquals(2,runtime().counters().failedAttempts());
    }

    @Test void stalledClaimDoesNotBlockNewerOrUnrelatedWorkAndOldSuccessSettlesOnlyOld() throws Exception {
        var w=new World(Level.OVERWORLD); var p=new BlockPos(8,8,8); w.ore(p.east()); w.player(8,8,8); w.mine(p);
        tick(); w.mine(p); var other=new BlockPos(4,8,8); w.ore(other.east()); w.mine(other);
        tick(); assertEquals(3,sends.size()); assertEquals(3,runtime().counters().retained());
        callback(0,true); tick(); assertEquals(2,runtime().counters().retained());
        callback(1,true); callback(2,true); tick(); assertEquals(0,runtime().counters().retained());
    }

    @Test void exactUnloadReplacementLevelRemovalAndShutdownCancelAttempts() throws Exception {
        var w=new World(Level.OVERWORLD); var p=new BlockPos(8,8,8); w.ore(p.east()); w.player(8,8,8); w.mine(p); tick();
        var old=w.chunks.get(0L); var replacement=w.chunk(0,0);
        w.mine(p); assertEquals(1,runtime().counters().retained());
        lifecycle.onChunkUnavailable(w.level,old); assertEquals(1,runtime().counters().retained());
        callback(0,true); tick(); assertEquals(2,sends.size());
        lifecycle.onChunkUnavailable(w.level,replacement); assertEquals(0,runtime().counters().retained());
        callback(1,true); tick(); assertEquals(0,runtime().counters().retained());
        w.mine(p); tick(); root.removeLevel(w.level); assertEquals(0,runtime().counters().retained());
        root.close(); assertEquals(0,runtime().counters().retained());
    }

    @Test void fairLevelsAndServerWideBudgetsIncludeRejectedCandidates() throws Exception {
        var a=new World(Level.OVERWORLD); var b=new World(Level.NETHER); a.player(8,8,8); b.player(8,8,8);
        for(var w:List.of(a,b)) for(int x=1;x<15;x+=2) for(int z=1;z<15;z+=2) {
            var p=new BlockPos(x,8,z); w.ore(p.above()); w.ore(p.below()); w.mine(p);
        }
        assertEquals(196,runtime().counters().retained());
        for(int i=0;i<8;i++) {
            tick(); var c=runtime().counters();
            assertTrue(c.examinations()<=256); assertTrue(c.evaluations()<=64); assertTrue(c.statusChecks()<=256);
            int count=sends.size(); lifecycle.onEndServerTick(server); assertEquals(count,sends.size());
        }
        assertEquals(196,sends.size());
        assertTrue(sends.stream().anyMatch(s->s.packet.getPos().getY()==9));
    }
    @Test void insufficientEvidenceRetainsWorkAndFreshKnownExposureEventuallyDelivers() throws Exception {
        var w=new World(Level.OVERWORLD); var p=new BlockPos(14,8,8); w.ore(p.east()); w.player(8,8,8); w.mine(p);
        w.states.put(p,Blocks.STONE.defaultBlockState());
        tick(); assertEquals(1,runtime().counters().retained()); assertTrue(sends.isEmpty());
        assertEquals(1,runtime().counters().evaluations()); // unresolved candidate not reevaluated repeatedly in one tick
        w.chunk(1,0); w.states.put(new BlockPos(16,8,8),Blocks.AIR.defaultBlockState());
        tick(); assertEquals(1,sends.size()); callback(0,true); tick(); assertEquals(0,runtime().counters().retained());
    }

    @Test void recipientsDisappearingBeforeHandoffDoNotConsumeRetryAllowance() throws Exception {
        var w=new World(Level.OVERWORLD); var p=new BlockPos(8,8,8); w.ore(p.east()); var player=w.player(8,8,8); w.mine(p);
        when(w.tracking.getPlayers(any(),eq(false))).thenReturn(List.of(player),List.of());
        tick(); assertTrue(sends.isEmpty()); assertEquals(1,runtime().counters().retained());
        assertEquals(0,runtime().counters().failedAttempts());
        when(w.tracking.getPlayers(any(),eq(false))).thenReturn(List.of(player));
        tick(); callback(0,false); tick(); assertEquals(2,sends.size());
        callback(1,true); tick(); assertEquals(0,runtime().counters().retained());
    }

    @Test void mixedBatchSettlesConclusiveResultsWithoutDroppingUnresolvedCandidates() throws Exception {
        var w=new World(Level.OVERWORLD); w.player(8,8,8);
        var p=new BlockPos(8,8,8); w.ore(p.east()); w.ore(p.west()); w.mine(p);
        w.states.put(p.west(),Blocks.STONE.defaultBlockState());
        tick(); assertEquals(1,sends.size());
        callback(0,true); tick(); assertEquals(0,runtime().counters().retained());
    }

    @Test void deadlineEnforcementDoesNotWaitForTheStatusPollingRotation() throws Exception {
        var w=new World(Level.OVERWORLD);
        for(int x=-1;x<=1;x++) for(int z=-1;z<=1;z++) if(x!=0 || z!=0) w.chunk(x,z);
        w.player(8,8,8);
        var origins=new ArrayList<BlockPos>();
        for(int x:new int[]{-2,8,16}) for(int z:new int[]{-1,8,16}) {
            var p=new BlockPos(x,8,z); origins.add(p); w.ore(p.east());
        }
        for(int turn=0;turn<40;turn++) { for(var p:origins) w.mine(p); tick(); }
        assertEquals(360,sends.size()); assertEquals(360,runtime().counters().retained());
        assertEquals(0,runtime().counters().timeouts());
        tick();
        assertEquals(9,runtime().counters().timeouts()); assertEquals(9,runtime().counters().expirations());
        assertEquals(256,runtime().counters().statusChecks());
        assertTrue(runtime().counters().evaluations()<=64);
        root.close(); assertEquals(0,runtime().counters().retained());
    }

    @Test void callbackBurstFinalizesOnlyWithinSharedStatusBudgetWithoutDispatchingTasks() throws Exception {
        var w=new World(Level.OVERWORLD);
        for(int x=-1;x<=1;x++) for(int z=-1;z<=1;z++) if(x!=0 || z!=0) w.chunk(x,z);
        w.player(8,8,8);
        var origins=new ArrayList<BlockPos>();
        for(int x:new int[]{-2,8,16}) for(int z:new int[]{-1,8,16}) {
            var p=new BlockPos(x,8,z); origins.add(p); w.ore(p.east());
        }
        for(int turn=0;turn<32;turn++) { for(var p:origins) w.mine(p); tick(); }
        assertEquals(288,sends.size());
        clearInvocations(server);
        for(int i=0;i<sends.size();i++) callback(i,true);
        verify(server,never()).executeIfPossible(any());
        assertEquals(288,runtime().counters().retained());
        tick(); assertEquals(256,runtime().counters().statusChecks());
        assertEquals(32,runtime().counters().retained());
        tick(); assertEquals(0,runtime().counters().retained());
    }

}
