package com.amadeu.mundozantixray.mixin;

import com.amadeu.mundozantixray.AntiXrayObfuscator;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftChunkOutputCoordinator;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.game.ClientboundLevelChunkPacketData;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(ClientboundLevelChunkPacketData.class)
public class ClientboundLevelChunkPacketDataMixin {

    @Redirect(
            method = "extractChunkData(Lnet/minecraft/network/FriendlyByteBuf;Lnet/minecraft/world/level/chunk/LevelChunk;)V",
            require = 1, allow = 1,
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/level/chunk/LevelChunkSection;write(Lnet/minecraft/network/FriendlyByteBuf;)V"
            )
    )
    private static void mundozAntiXray$writeObfuscatedSection(
            LevelChunkSection section,
            FriendlyByteBuf buf, FriendlyByteBuf destination, LevelChunk chunk
    ) {
        if (chunk.getLevel() instanceof ServerLevel level && MinecraftChunkOutputCoordinator.isV2(level)) {
            if (buf != destination) throw new IllegalStateException("Foreign section destination");
            MinecraftChunkOutputCoordinator.writeSection(chunk, section, buf);
        } else {
            AntiXrayObfuscator.writeSection(section, buf);
        }
    }
}
