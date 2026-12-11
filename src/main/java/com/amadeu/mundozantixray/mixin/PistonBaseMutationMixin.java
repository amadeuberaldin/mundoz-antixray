package com.amadeu.mundozantixray.mixin;

import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.mutation.MinecraftPistonMutationContext;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.piston.PistonBaseBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Direct call-site scopes only; neighbor notifications and entity movement are not scoped. */
@Mixin(PistonBaseBlock.class)
public abstract class PistonBaseMutationMixin {

    @WrapOperation(method = "triggerEvent",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;I)Z"), require = 3, allow = 3)
    private boolean mundozAntiXray$pistonEventWrite(Level level, BlockPos position, BlockState state, int flags, Operation<Boolean> original) {
        var context = MinecraftPistonMutationContext.begin(level, position);
        if (context == null) { return original.call(level, position, state, flags); }
        try { return original.call(level, position, state, flags); }
        finally { context.close(); }
    }

    @WrapOperation(method = "moveBlocks",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;I)Z"), require = 5, allow = 5)
    private boolean mundozAntiXray$pistonMoveWrite(Level level, BlockPos position, BlockState state, int flags, Operation<Boolean> original) {
        var context = MinecraftPistonMutationContext.begin(level, position);
        if (context == null) { return original.call(level, position, state, flags); }
        try { return original.call(level, position, state, flags); }
        finally { context.close(); }
    }

    @WrapOperation(method = "triggerEvent",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;removeBlock(Lnet/minecraft/core/BlockPos;Z)Z"), require = 2, allow = 2)
    private boolean mundozAntiXray$pistonHeadRemoval(Level level, BlockPos position, boolean moving, Operation<Boolean> original) {
        var context = MinecraftPistonMutationContext.begin(level, position);
        if (context == null) { return original.call(level, position, moving); }
        try { return original.call(level, position, moving); }
        finally { context.close(); }
    }
}
