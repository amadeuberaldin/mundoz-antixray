package com.amadeu.mundozantixray.mixin;

import com.amadeu.mundozantixray.AntiXrayContext;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftChunkOutputCoordinator;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.network.protocol.Packet;
import org.spongepowered.asm.mixin.Unique;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "net.minecraft.server.network.PlayerChunkSender")
public class PlayerChunkSenderMixin {
    @Unique private static final MinecraftChunkOutputCoordinator mundozAntiXray$chunkOutput = new MinecraftChunkOutputCoordinator();

    @WrapMethod(method = "sendChunk(Lnet/minecraft/server/network/ServerGamePacketListenerImpl;Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/level/chunk/LevelChunk;)V", require = 1, allow = 1)
    private static void mundozAntiXray$scopeChunkOutput(ServerGamePacketListenerImpl connection, ServerLevel level,
            LevelChunk chunk, Operation<Void> original) {
        mundozAntiXray$chunkOutput.sendChunk(connection, level, chunk, () -> original.call(connection, level, chunk));
    }

    @WrapOperation(method = "sendChunk(Lnet/minecraft/server/network/ServerGamePacketListenerImpl;Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/level/chunk/LevelChunk;)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/server/network/ServerGamePacketListenerImpl;send(Lnet/minecraft/network/protocol/Packet;)V"), require = 1, allow = 1)
    private static void mundozAntiXray$handoffChunk(ServerGamePacketListenerImpl target, Packet<?> packet,
            Operation<Void> original, ServerGamePacketListenerImpl connection, ServerLevel level, LevelChunk chunk) {
        if (target != connection) throw new IllegalStateException("Foreign chunk handoff connection");
        MinecraftChunkOutputCoordinator.handoff(connection, level, chunk, packet, () -> original.call(target, packet));
    }


    @Inject(method = "sendChunk", at = @At("HEAD"))
    private static void mundozAntiXray$setContext(
            ServerGamePacketListenerImpl connection,
            ServerLevel level,
            LevelChunk chunk,
            CallbackInfo ci
    ) {
        if (MinecraftChunkOutputCoordinator.isV2(level)) return;
        ServerPlayer player = connection.player;
        AntiXrayContext.set(player, level, chunk);
    }

    @Inject(method = "sendChunk", at = @At("RETURN"))
    private static void mundozAntiXray$clearContext(
            ServerGamePacketListenerImpl connection,
            ServerLevel level,
            LevelChunk chunk,
            CallbackInfo ci
    ) {
        if (MinecraftChunkOutputCoordinator.isV2(level)) return;
        AntiXrayContext.clear();
    }
}
