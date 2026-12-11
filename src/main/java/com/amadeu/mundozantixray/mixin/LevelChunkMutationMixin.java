package com.amadeu.mundozantixray.mixin;

import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftRepresentationRuntimeAccess;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.mutation.MinecraftPistonMutationContext;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftRepresentationMutationCoordinator;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(LevelChunk.class)
public abstract class LevelChunkMutationMixin {
    @Unique
    private static final MinecraftRepresentationMutationCoordinator mundozAntiXray$mutationCoordinator =
            new MinecraftRepresentationMutationCoordinator();

    @WrapOperation(
            method = "setBlockState(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;I)Lnet/minecraft/world/level/block/state/BlockState;",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/world/level/chunk/LevelChunkSection;setBlockState(IIILnet/minecraft/world/level/block/state/BlockState;)Lnet/minecraft/world/level/block/state/BlockState;"),
            require = 1,
            allow = 1
    )
    private BlockState mundozAntiXray$observeSectionWrite(
            LevelChunkSection section, int x, int y, int z, BlockState requestedState,
            Operation<BlockState> original, BlockPos position
    ) {
        // Foundation ownership alone does not authorize operational V2 work.
        if (!(((LevelChunk) (Object) this).getLevel() instanceof ServerLevel level)
                || !(level.getServer() instanceof MinecraftRepresentationRuntimeAccess access)
                || !access.mundozAntiXray$isV2RepresentationAuthority()) {
            return original.call(section, x, y, z, requestedState);
        }
        // Consume even for matching no-op writes, before any enclosing callbacks.
        // Future revelation admission can use this result; continuity always runs unchanged.
        MinecraftPistonMutationContext.consume(level, position);
        return mundozAntiXray$mutationCoordinator.observeSectionWrite(
                (LevelChunk) (Object) this, position, requestedState,
                () -> original.call(section, x, y, z, requestedState));
    }
}
