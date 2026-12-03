package com.amadeu.mundozantixray.mixin;

import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftRepresentationRuntimeAccess;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftResidencyBaselineCoordinator;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.PlayerChunkSender;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/** Client-invisible baseline opportunity; vanilla/V1 remains the output authority. */
@Mixin(PlayerChunkSender.class)
public class PlayerChunkSenderBaselineMixin {
    @Unique
    private final MinecraftResidencyBaselineCoordinator mundozAntiXray$baselineCoordinator =
            new MinecraftResidencyBaselineCoordinator();

    @WrapOperation(
            method = "sendNextChunks(Lnet/minecraft/server/level/ServerPlayer;)V",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/server/network/PlayerChunkSender;sendChunk(Lnet/minecraft/server/network/ServerGamePacketListenerImpl;Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/level/chunk/LevelChunk;)V"),
            require = 1,
            allow = 1
    )
    private void mundozAntiXray$establishBaselineBeforeSend(
            ServerGamePacketListenerImpl connection, ServerLevel level, LevelChunk chunk,
            Operation<Void> original, ServerPlayer player
    ) {
        // Foundation ownership alone does not authorize operational V2 work.
        if (!(level.getServer() instanceof MinecraftRepresentationRuntimeAccess access)
                || !access.mundozAntiXray$isV2RepresentationAuthority()) {
            original.call(connection, level, chunk);
            return;
        }
        mundozAntiXray$baselineCoordinator.ensureBaseline(level, player, chunk);
        original.call(connection, level, chunk);
    }
}
