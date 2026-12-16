package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment;

import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.mutation.MinecraftPistonMutationContext;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.revelation.MinecraftStatelessRevelationRuntime;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import java.util.function.Supplier;

/** Preserve the native storage operation; admit fresh work without historical observation. */
public final class MinecraftRepresentationMutationCoordinator {
    public BlockState observeOperationalSectionWrite(LevelChunk candidate, BlockPos position,
            BlockState requestedState, Supplier<BlockState> original) {
        if (!(candidate.getLevel() instanceof ServerLevel level)
                || !(level.getServer() instanceof MinecraftRepresentationRuntimeAccess access)
                || !access.mundozAntiXray$isV2RepresentationAuthority()) return original.get();
        // Consume even a matching no-op before callbacks can reuse the marker or mutable position.
        boolean piston = MinecraftPistonMutationContext.consume(level, position);
        BlockPos captured = position.immutable();
        BlockState previous = original.get(); // Native failure propagates; no fabricated transition.
        // This boundary contains admission RuntimeExceptions and preserves the completed native result.
        MinecraftStatelessRevelationRuntime.admitCurrent(candidate, captured, previous, requestedState, piston);
        return previous;
    }
}
