package com.amadeu.mundozantixray.mixin;

import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftRepresentationTrackingAdapter;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ServerLevel.class)
public abstract class ServerLevelPlayerRemovalMixin {
    @Unique
    private final MinecraftRepresentationTrackingAdapter mundozAntiXray$trackingAdapter =
            new MinecraftRepresentationTrackingAdapter();

    @WrapOperation(
            method = "removePlayerImmediately(Lnet/minecraft/server/level/ServerPlayer;Lnet/minecraft/world/entity/Entity$RemovalReason;)V",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/server/level/ServerPlayer;remove(Lnet/minecraft/world/entity/Entity$RemovalReason;)V"),
            require = 1,
            allow = 1
    )
    private void mundozAntiXray$removePlayer(
            ServerPlayer player, Entity.RemovalReason reason, Operation<Void> original
    ) {
        mundozAntiXray$trackingAdapter.removePlayerWithCleanup(
                (ServerLevel) (Object) this, player, () -> original.call(player, reason));
    }
}
