package com.amadeu.mundozantixray.mixin;

import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftRepresentationRuntimeAccess;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftRepresentationAvailabilityCoordinator;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ChunkMap.class)
public abstract class ChunkMapAvailabilityMixin {
    @Shadow @Final
    private ServerLevel level;

    @Unique
    private final MinecraftRepresentationAvailabilityCoordinator mundozAntiXray$availabilityCoordinator =
            new MinecraftRepresentationAvailabilityCoordinator();

    @WrapOperation(
            method = "updateChunkScheduling(JILnet/minecraft/server/level/ChunkHolder;I)Lnet/minecraft/server/level/ChunkHolder;",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/server/level/ChunkHolder;setTicketLevel(I)V"),
            require = 2,
            allow = 2
    )
    private void mundozAntiXray$updateAvailability(
            ChunkHolder holder, int ticketLevel, Operation<Void> original
    ) {
        // Foundation ownership alone does not authorize operational V2 work.
        if (!(level.getServer() instanceof MinecraftRepresentationRuntimeAccess access)
                || !access.mundozAntiXray$isV2RepresentationAuthority()) {
            original.call(holder, ticketLevel);
            return;
        }
        FullChunkStatus oldStatus = holder.getFullStatus();
        original.call(holder, ticketLevel);
        FullChunkStatus newStatus = holder.getFullStatus();
        mundozAntiXray$availabilityCoordinator.onFullStatusTransition(
                level, holder.getPos(), oldStatus, newStatus);
    }
}
