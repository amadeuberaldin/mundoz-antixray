package com.amadeu.mundozantixray.infrastructure.minecraft.adapter;

import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Objects;
import java.util.Set;

/** Explicit ADR 0012 neighbor classification; no world access or fluid inference. */
public final class MinecraftExposureBlockClassifier {
    private static final Set<Block> EXPOSING_BLOCKS = Set.of(
            Blocks.AIR,
            Blocks.CAVE_AIR,
            Blocks.VOID_AIR,
            Blocks.WATER,
            Blocks.GLASS,
            Blocks.GLASS_PANE,
            Blocks.TINTED_GLASS,
            Blocks.STAINED_GLASS.white(),
            Blocks.STAINED_GLASS.orange(),
            Blocks.STAINED_GLASS.magenta(),
            Blocks.STAINED_GLASS.lightBlue(),
            Blocks.STAINED_GLASS.yellow(),
            Blocks.STAINED_GLASS.lime(),
            Blocks.STAINED_GLASS.pink(),
            Blocks.STAINED_GLASS.gray(),
            Blocks.STAINED_GLASS.lightGray(),
            Blocks.STAINED_GLASS.cyan(),
            Blocks.STAINED_GLASS.purple(),
            Blocks.STAINED_GLASS.blue(),
            Blocks.STAINED_GLASS.brown(),
            Blocks.STAINED_GLASS.green(),
            Blocks.STAINED_GLASS.red(),
            Blocks.STAINED_GLASS.black(),
            Blocks.STAINED_GLASS_PANE.white(),
            Blocks.STAINED_GLASS_PANE.orange(),
            Blocks.STAINED_GLASS_PANE.magenta(),
            Blocks.STAINED_GLASS_PANE.lightBlue(),
            Blocks.STAINED_GLASS_PANE.yellow(),
            Blocks.STAINED_GLASS_PANE.lime(),
            Blocks.STAINED_GLASS_PANE.pink(),
            Blocks.STAINED_GLASS_PANE.gray(),
            Blocks.STAINED_GLASS_PANE.lightGray(),
            Blocks.STAINED_GLASS_PANE.cyan(),
            Blocks.STAINED_GLASS_PANE.purple(),
            Blocks.STAINED_GLASS_PANE.blue(),
            Blocks.STAINED_GLASS_PANE.brown(),
            Blocks.STAINED_GLASS_PANE.green(),
            Blocks.STAINED_GLASS_PANE.red(),
            Blocks.STAINED_GLASS_PANE.black()
    );

    /** Neighbor revelation only; changed-position notification remains Minecraft's responsibility. */
    public boolean createsExposure(BlockState oldState, BlockState newState) {
        Objects.requireNonNull(oldState, "oldState");
        Objects.requireNonNull(newState, "newState");
        if (oldState == newState) return false;
        if (oldState.getBlock() == newState.getBlock()) return false;
        if (!exposes(newState)) return false;
        return !exposes(oldState);
    }

    /** Requires an actual available state; null is not an exposure/fallback category. */
    public boolean exposes(BlockState state) {
        return EXPOSING_BLOCKS.contains(Objects.requireNonNull(state, "state").getBlock());
    }
}
