package com.amadeu.mundozantixray.mixin;

import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.mutation.MinecraftPistonMutationContext;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.piston.PistonMovingBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Direct call-site scopes only; neighbor notifications and entity movement are not scoped. */
@Mixin(PistonMovingBlockEntity.class)
public abstract class PistonFinalizationMutationMixin {

    @WrapOperation(method = "tick",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;I)Z"), require = 2, allow = 2)
    private static boolean mundozAntiXray$pistonTickWrite(Level level, BlockPos position, BlockState state, int flags, Operation<Boolean> original) {
        var context = MinecraftPistonMutationContext.begin(level, position);
        if (context == null) { return original.call(level, position, state, flags); }
        try { return original.call(level, position, state, flags); }
        finally { context.close(); }
    }

    @WrapOperation(method = "finalTick",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;I)Z"), require = 1, allow = 1)
    private boolean mundozAntiXray$pistonFinalWrite(Level level, BlockPos position, BlockState state, int flags, Operation<Boolean> original) {
        var context = MinecraftPistonMutationContext.begin(level, position);
        if (context == null) { return original.call(level, position, state, flags); }
        try { return original.call(level, position, state, flags); }
        finally { context.close(); }
    }

    @WrapOperation(method = "tick",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/block/Block;updateOrDestroy(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/LevelAccessor;Lnet/minecraft/core/BlockPos;I)V"), require = 1, allow = 1)
    private static void mundozAntiXray$pistonFinalDestroy(BlockState oldState, BlockState newState, LevelAccessor accessor, BlockPos position, int flags, Operation<Void> original) {
        var context = MinecraftPistonMutationContext.begin(accessor instanceof Level level ? level : null, position);
        if (context == null) { original.call(oldState, newState, accessor, position, flags); return; }
        try { original.call(oldState, newState, accessor, position, flags); }
        finally { context.close(); }
    }
}
