package com.amadeu.mundozantixray.mixin;

import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftRepresentationMutationCoordinator;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.BlockPos;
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
        return mundozAntiXray$mutationCoordinator.observeSectionWrite(
                (LevelChunk) (Object) this, position, requestedState,
                () -> original.call(section, x, y, z, requestedState));
    }
}
