package com.amadeu.mundozantixray.mixin;

import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftRepresentationRuntimeAccess;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftRepresentationTrackingAdapter;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ChunkTrackingView;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

import java.util.function.Consumer;

@Mixin(ChunkMap.class)
public abstract class ChunkMapTrackingMixin {
    @Shadow @Final
    private ServerLevel level;

    @Unique
    private final MinecraftRepresentationTrackingAdapter mundozAntiXray$trackingAdapter =
            new MinecraftRepresentationTrackingAdapter();

    @WrapOperation(
            method = "applyChunkTrackingView(Lnet/minecraft/server/level/ServerPlayer;Lnet/minecraft/server/level/ChunkTrackingView;)V",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/server/level/ChunkTrackingView;difference(Lnet/minecraft/server/level/ChunkTrackingView;Lnet/minecraft/server/level/ChunkTrackingView;Ljava/util/function/Consumer;Ljava/util/function/Consumer;)V"
            ),
            require = 1,
            allow = 1
    )
    private void mundozAntiXray$trackMembershipDifference(
            ChunkTrackingView oldView,
            ChunkTrackingView newView,
            Consumer<ChunkPos> originalAdded,
            Consumer<ChunkPos> originalRemoved,
            Operation<Void> original,
            ServerPlayer player
    ) {
        // Foundation ownership alone does not authorize operational V2 work.
        if (!(level.getServer() instanceof MinecraftRepresentationRuntimeAccess access)
                || !access.mundozAntiXray$isV2RepresentationAuthority()) {
            original.call(oldView, newView, originalAdded, originalRemoved);
            return;
        }
        Consumer<ChunkPos> added = chunk -> {
            mundozAntiXray$trackingAdapter.onTrackingAdded(level, player, chunk);
            try {
                originalAdded.accept(chunk);
            } catch (RuntimeException consumerFailure) {
                mundozAntiXray$reportConsumerFailure(consumerFailure);
                throw consumerFailure;
            }
        };
        Consumer<ChunkPos> removed = chunk -> {
            mundozAntiXray$trackingAdapter.onTrackingRemoved(level, player, chunk);
            try {
                originalRemoved.accept(chunk);
            } catch (RuntimeException consumerFailure) {
                mundozAntiXray$reportConsumerFailure(consumerFailure);
                throw consumerFailure;
            }
        };
        original.call(oldView, newView, added, removed);
    }

    @Unique
    private void mundozAntiXray$reportConsumerFailure(RuntimeException originalFailure) {
        try {
            mundozAntiXray$trackingAdapter.onMinecraftTrackingConsumerFailure(level, originalFailure);
        } catch (RuntimeException reportingFailure) {
            if (reportingFailure != originalFailure) {
                originalFailure.addSuppressed(reportingFailure);
            }
        }
    }
}
