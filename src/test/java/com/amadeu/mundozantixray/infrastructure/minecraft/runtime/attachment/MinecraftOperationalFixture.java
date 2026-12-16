package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment;

import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.*;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.*;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

/** Minimal exact native/operational ownership; no historical representation setup. */
final class MinecraftOperationalFixture {
    static { SharedConstants.tryDetectVersion(); Bootstrap.bootStrap(); }
    static final ChunkPos CHUNK = new ChunkPos(2,-3);
    static final BlockPos FIRST = new BlockPos(33,-62,-45);
    static Fixture fixture() {
        var server=mock(MinecraftServer.class,withSettings().extraInterfaces(MinecraftRepresentationRuntimeAccess.class));
        when(server.isSameThread()).thenReturn(true);
        var level=mock(ServerLevel.class); when(level.getServer()).thenReturn(server);
        var cache=mock(ServerChunkCache.class); when(level.getChunkSource()).thenReturn(cache);
        var attachment=new MinecraftRepresentationRuntimeAttachment(server);
        when(((MinecraftRepresentationRuntimeAccess)server).mundozAntiXray$representationRuntimeAttachment()).thenReturn(attachment);
        var root=new MinecraftServerRepresentationRuntime(server); var runtime=root.registerLevel(level);
        attachment.beginStarting(root); attachment.activate();
        var player=mock(ServerPlayer.class); when(player.level()).thenReturn(level);
        var view=mock(ChunkTrackingView.class); when(player.getChunkTrackingView()).thenReturn(view);
        when(view.contains(CHUNK.x(),CHUNK.z())).thenReturn(true);
        var sections=new LevelChunkSection[3];
        for(int i=0;i<sections.length;i++) {
            sections[i]=mock(LevelChunkSection.class);
            when(sections[i].getBlockState(anyInt(),anyInt(),anyInt())).thenReturn(Blocks.AIR.defaultBlockState());
        }
        var chunk=mock(LevelChunk.class); when(chunk.getLevel()).thenReturn(level); when(chunk.getPos()).thenReturn(CHUNK);
        when(chunk.getSections()).thenReturn(sections);
        when(chunk.getSection(anyInt())).thenAnswer(c->sections[c.getArgument(0,Integer.class)]);
        when(chunk.getFullStatus()).thenReturn(FullChunkStatus.FULL);
        when(cache.getChunkNow(CHUNK.x(),CHUNK.z())).thenReturn(chunk);
        height(level); height(chunk);
        return new Fixture(server,level,player,cache,chunk,sections,attachment,root,runtime);
    }
    private static void height(LevelHeightAccessor h) {
        when(h.getMinY()).thenReturn(-64); when(h.getHeight()).thenReturn(48);
        when(h.getMaxY()).thenCallRealMethod(); when(h.getMinSectionY()).thenCallRealMethod();
        when(h.getMaxSectionY()).thenCallRealMethod(); when(h.getSectionsCount()).thenCallRealMethod();
        when(h.getSectionYFromSectionIndex(anyInt())).thenCallRealMethod();
        when(h.getSectionIndexFromSectionY(anyInt())).thenCallRealMethod();
        when(h.getSectionIndex(anyInt())).thenCallRealMethod(); when(h.isOutsideBuildHeight(anyInt())).thenCallRealMethod();
    }
    record Fixture(MinecraftServer server,ServerLevel level,ServerPlayer player,ServerChunkCache cache,
            LevelChunk chunk,LevelChunkSection[] sections,MinecraftRepresentationRuntimeAttachment attachment,
            MinecraftServerRepresentationRuntime root,MinecraftServerLevelRepresentationRuntime runtime) {}
}
