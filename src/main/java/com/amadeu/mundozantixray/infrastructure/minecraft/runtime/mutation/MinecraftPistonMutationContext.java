package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.mutation;

import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftRepresentationRuntimeAccess;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;

/** One direct piston mutation call, never a whole piston event or retained provenance. */
public final class MinecraftPistonMutationContext {
    private static final ThreadLocal<MinecraftPistonMutationContext> CURRENT = new ThreadLocal<>();
    private final MinecraftPistonMutationContext previous;
    private final ServerLevel level;
    private final int x, y, z;
    private boolean consumed;

    private MinecraftPistonMutationContext(ServerLevel level, BlockPos position) {
        this.level = level;
        x = position.getX(); y = position.getY(); z = position.getZ();
        previous = CURRENT.get();
        CURRENT.set(this);
    }

    /** Null means native bypass: no position capture, thread-local access or context allocation. */
    public static MinecraftPistonMutationContext begin(Level candidate, BlockPos position) {
        if (!(candidate instanceof ServerLevel level)
                || !(level.getServer() instanceof MinecraftRepresentationRuntimeAccess access)
                || !access.mundozAntiXray$isV2RepresentationAuthority()) return null;
        if (!level.getServer().isSameThread()) throw new IllegalStateException("Piston mutation requires server thread");
        return new MinecraftPistonMutationContext(level, position);
    }

    /**
     * Called only after the storage hook's authority guard, before the original write.
     * A matching no-op or failing write consumes too. Never search an outer marker.
     * The boolean is for future revelation admission only, not continuity bookkeeping.
     */
    public static boolean consume(Level level, BlockPos position) {
        var current = CURRENT.get();
        if (current == null || current.consumed || current.level != level
                || current.x != position.getX() || current.y != position.getY()
                || current.z != position.getZ()) return false;
        current.consumed = true;
        return true;
    }

    /** Always called in finally, including when no matching storage write occurred. */
    public void close() {
        if (CURRENT.get() != this) throw new IllegalStateException("Piston contexts must close in nesting order");
        if (previous == null) CURRENT.remove(); else CURRENT.set(previous);
    }
}
