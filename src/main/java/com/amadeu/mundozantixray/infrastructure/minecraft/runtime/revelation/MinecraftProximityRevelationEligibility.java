package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.revelation;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Current-position eligibility, never exposure evidence or recipient selection. */
public final class MinecraftProximityRevelationEligibility {
    private static final double RADIUS_SQUARED = MinecraftRevelationLimits.RADIUS_SQUARED;

    /**
     * One servicing turn; no registration, terrain reads or new candidate admission.
     * Budgets count pending groups and candidate examinations, including rejections.
     * Native tracker enumeration and distance checks still depend on player count.
     */
    public Optional<MinecraftPendingRevelationWork.Claim> select(
            MinecraftPendingRevelationWork pending, int groupBudget, int candidateBudget) {
        return Objects.requireNonNull(pending, "pending").claimEligible(this, groupBudget, candidateBudget);
    }

    List<ServerPlayer> trackers(ServerLevel level, ChunkPos chunk) {
        // Native isChunkTracked excludes pending initial transmissions. No private player index.
        return level.getChunkSource().chunkMap.getPlayers(chunk, false);
    }

    boolean nearSection(ServerLevel level, List<ServerPlayer> players, ChunkPos chunk, int sectionY) {
        // Bounds of block centers, not block edges. Only a conservative group rejection.
        double minX = (double) chunk.x() * 16 + 0.5;
        double minY = (double) sectionY * 16 + 0.5;
        double minZ = (double) chunk.z() * 16 + 0.5;
        for (var player : players) {
            if (!eligiblePlayer(level, player)) continue;
            double dx = distanceToInterval(player.getX(), minX, minX + 15);
            double dy = distanceToInterval(player.getY(), minY, minY + 15);
            double dz = distanceToInterval(player.getZ(), minZ, minZ + 15);
            if (dx * dx + dy * dy + dz * dz <= RADIUS_SQUARED) return true;
        }
        return false;
    }

    boolean nearCandidate(ServerLevel level, List<ServerPlayer> players, long position) {
        double x = BlockPos.getX(position) + 0.5;
        double y = BlockPos.getY(position) + 0.5;
        double z = BlockPos.getZ(position) + 0.5;
        for (var player : players) {
            if (!eligiblePlayer(level, player)) continue;
            double dx = player.getX() - x, dy = player.getY() - y, dz = player.getZ() - z;
            if (dx * dx + dy * dy + dz * dz <= RADIUS_SQUARED) return true;
        }
        return false;
    }

    private static boolean eligiblePlayer(ServerLevel level, ServerPlayer player) {
        var connection = player.connection;
        return player.level() == level && connection != null && connection.player == player
                && !player.isRemoved() && !player.hasDisconnected() && connection.isAcceptingMessages();
    }

    private static double distanceToInterval(double coordinate, double min, double max) {
        return Math.max(min - coordinate, Math.max(0, coordinate - max));
    }
}
