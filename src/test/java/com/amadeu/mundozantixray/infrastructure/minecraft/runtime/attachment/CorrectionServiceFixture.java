package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment;

import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftRepresentationResidency;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftServerLevelRepresentationRuntime;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftServerRepresentationRuntime;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;

import static org.mockito.Mockito.*;

/** Exact real runtime ownership with mocked Minecraft endpoints; never invokes output. */
final class CorrectionServiceFixture {
    static { SharedConstants.tryDetectVersion(); Bootstrap.bootStrap(); }
    static final ChunkPos CHUNK = new ChunkPos(2, -3);
    static final BlockPos A = new BlockPos(33, 66, -45), B = A.above();
    final MinecraftServer server = mock(MinecraftServer.class, withSettings().extraInterfaces(MinecraftRepresentationRuntimeAccess.class));
    final ServerLevel level = mock(ServerLevel.class);
    final ServerChunkCache cache = mock(ServerChunkCache.class);
    final MinecraftRepresentationRuntimeAttachment attachment = new MinecraftRepresentationRuntimeAttachment(server);
    final MinecraftServerRepresentationRuntime root;
    final MinecraftServerLevelRepresentationRuntime runtime;
    final ServerPlayer player;
    final MinecraftRepresentationResidency residency;
    final LevelChunk chunk;

    CorrectionServiceFixture() {
        when(server.isSameThread()).thenReturn(true);
        when(level.getServer()).thenReturn(server);
        when(level.getChunkSource()).thenReturn(cache);
        when(((MinecraftRepresentationRuntimeAccess) server).mundozAntiXray$representationRuntimeAttachment()).thenReturn(attachment);
        root = new MinecraftServerRepresentationRuntime(server);
        runtime = root.registerLevel(level);
        attachment.beginStarting(root);
        attachment.activate();
        player = player();
        residency = runtime.beginResidency(player, CHUNK);
        chunk = available(CHUNK);
    }

    ServerPlayer player() {
        var result = mock(ServerPlayer.class);
        when(result.level()).thenReturn(level);
        var listener = mock(ServerGamePacketListenerImpl.class);
        result.connection = listener;
        listener.player = result;
        when(listener.isAcceptingMessages()).thenReturn(true);
        return result;
    }

    LevelChunk available(ChunkPos position) {
        var result = mock(LevelChunk.class);
        when(result.getLevel()).thenReturn(level);
        when(result.getPos()).thenReturn(position);
        when(result.getFullStatus()).thenReturn(FullChunkStatus.FULL);
        when(cache.getChunkNow(position.x(), position.z())).thenReturn(result);
        return result;
    }

    void latch() { runtime.requireCorrection(player, residency, A); }
}
