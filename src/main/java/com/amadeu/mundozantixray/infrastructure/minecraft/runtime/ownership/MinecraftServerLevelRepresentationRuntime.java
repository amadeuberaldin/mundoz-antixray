package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership;

import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.mutation.MinecraftServerLevelAuthoritativeMutationObserver;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.mutation.MinecraftServerLevelAuthoritativeMutationObserver.ObservationResult;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.occurrence.MinecraftAuthoritativeOccurrenceTracker;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.occurrence.MinecraftAuthoritativeOccurrenceTracker.WatchSnapshot;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/** Hook-free ownership state for one exact authoritative ServerLevel. */
public final class MinecraftServerLevelRepresentationRuntime
        implements AutoCloseable {
    private final MinecraftServer server;
    private final ServerLevel level;
    private final MinecraftAuthoritativeOccurrenceTracker occurrenceTracker;
    private final MinecraftServerLevelAuthoritativeMutationObserver mutationObserver;
    private final Map<ServerPlayer, Map<ChunkPos, MinecraftRepresentationResidency>>
            playerResidencies = new IdentityHashMap<>();
    private final List<FailedResidencyCleanup> failedResidencyCleanups =
            new ArrayList<>();
    private State state = State.ACTIVE;

    MinecraftServerLevelRepresentationRuntime(
            MinecraftServer server,
            ServerLevel level
    ) {
        this.server = Objects.requireNonNull(server, "server");
        this.level = Objects.requireNonNull(level, "level");
        if (level.getServer() != server) {
            throw new IllegalArgumentException("ServerLevel belongs to another server");
        }
        this.occurrenceTracker = new MinecraftAuthoritativeOccurrenceTracker();
        this.mutationObserver =
                new MinecraftServerLevelAuthoritativeMutationObserver(
                        level,
                        occurrenceTracker
                );
    }

    public ServerLevel level() {
        return level;
    }

    public State state() {
        return state;
    }

    public Optional<MinecraftServerLevelAuthoritativeMutationObserver>
            activeMutationObserver() {
        requireServerThread();
        return state == State.ACTIVE
                ? Optional.of(mutationObserver)
                : Optional.empty();
    }

    /**
     * Reads existing evidence only. Empty means no watch, never unprotected state.
     * Invalidated evidence remains explicit for the caller's continuity failure handling.
     * No interest, watch, binding, repair, or tracker mutation capability is acquired.
     */
    public Optional<WatchSnapshot> queryExistingOccurrence(BlockPos position) {
        Objects.requireNonNull(position, "position");
        requireServerThread();
        requireActive();
        if (level.getServer() != server
                || mutationObserver.state()
                != MinecraftServerLevelAuthoritativeMutationObserver.State.ACTIVE) {
            throw new IllegalStateException("Occurrence query ownership is not usable");
        }
        return occurrenceTracker.query(position);
    }

    public MinecraftRepresentationResidency beginResidency(
            ServerPlayer player,
            ChunkPos chunkPosition
    ) {
        requireActive();
        requireServerThread();
        ServerPlayer requiredPlayer = requirePlayerInLevel(player);
        ChunkPos chunk = immutableValidChunk(chunkPosition);
        Map<ChunkPos, MinecraftRepresentationResidency> residencies =
                playerResidencies.computeIfAbsent(requiredPlayer, ignored -> new HashMap<>());
        if (residencies.containsKey(chunk)) {
            throw new IllegalStateException(
                    "Representation residency already exists: " + chunk
            );
        }

        MinecraftRepresentationResidency residency =
                new MinecraftRepresentationResidency(chunk, occurrenceTracker);
        residencies.put(chunk, residency);
        return residency;
    }

    public Optional<MinecraftRepresentationResidency> findResidency(
            ServerPlayer player,
            ChunkPos chunkPosition
    ) {
        requireServerThread();
        ServerPlayer requiredPlayer = Objects.requireNonNull(player, "player");
        ChunkPos chunk = immutableValidChunk(chunkPosition);
        Map<ChunkPos, MinecraftRepresentationResidency> residencies =
                playerResidencies.get(requiredPlayer);
        return residencies == null
                ? Optional.empty()
                : Optional.ofNullable(residencies.get(chunk));
    }

    /** Latches scope only. No observation, binding acquisition, scheduling or output. */
    public void requireCorrection(
            ServerPlayer player, MinecraftRepresentationResidency expected, BlockPos position
    ) {
        requireExactResidency(player, expected);
        expected.requireCorrection(position);
    }

    /** Conservatively expands required scope without changing protected capability. */
    public void requireWholeChunkCorrection(
            ServerPlayer player, MinecraftRepresentationResidency expected
    ) {
        requireExactResidency(player, expected);
        expected.requireWholeChunkCorrection();
    }

    /** Reserves only synchronous baseline work; does not create membership. */
    public boolean beginBaseline(
            ServerPlayer player, MinecraftRepresentationResidency expected,
            MinecraftRepresentationResidency.ProtectedState protectedState
    ) {
        requireExactResidency(player, expected);
        return expected.beginBaseline(protectedState);
    }

    /** Releases only an owned guard; teardown already clears removed residencies. */
    public void endBaseline(ServerPlayer player, MinecraftRepresentationResidency expected) {
        requireServerThread();
        Objects.requireNonNull(expected, "expected");
        if (findResidency(player, expected.chunkPosition()).orElse(null) == expected) {
            expected.endBaseline();
        }
    }

    /** Coordinator must independently prove complete acquisition and final live eligibility. */
    public void publishBaseline(
            ServerPlayer player, MinecraftRepresentationResidency expected,
            MinecraftRepresentationResidency.ProtectedState protectedState
    ) {
        requireExactResidency(player, expected);
        expected.publishBaseline(protectedState);
    }

    /**
     * Contains proven residency-local setup failure. Caller must first prove shared
     * continuity/accounting trustworthy. Cleanup failure permanently fails this owner.
     */
    public void containBaselineSetupFailure(
            ServerPlayer player, MinecraftRepresentationResidency expected
    ) {
        requireExactResidency(player, expected);
        if (expected.makeVisibleOnly() == MinecraftRepresentationResidency.CleanupResult.FAILED) {
            recordCleanupFailure(player, expected.chunkPosition(), expected);
            failInternal();
        }
    }

    private void requireExactResidency(ServerPlayer player, MinecraftRepresentationResidency expected) {
        requireServerThread();
        requireActive();
        requirePlayerInLevel(player);
        Objects.requireNonNull(expected, "expected");
        if (level.getServer() != server
                || findResidency(player, expected.chunkPosition()).orElse(null) != expected) {
            throw new IllegalStateException("Exact residency is no longer owned");
        }
    }

    /** Exact tracking-exit boundary. Missing residency is an ordering error. */
    public void endResidency(ServerPlayer player, ChunkPos chunkPosition) {
        requireServerThread();
        ServerPlayer requiredPlayer = Objects.requireNonNull(player, "player");
        ChunkPos chunk = immutableValidChunk(chunkPosition);
        Map<ChunkPos, MinecraftRepresentationResidency> residencies =
                playerResidencies.get(requiredPlayer);
        MinecraftRepresentationResidency residency = residencies == null
                ? null
                : residencies.remove(chunk);
        if (residency == null) {
            throw new IllegalStateException("Representation residency is absent: " + chunk);
        }
        if (residencies.isEmpty()) {
            playerResidencies.remove(requiredPlayer);
        }

        if (residency.close() == MinecraftRepresentationResidency.CleanupResult.FAILED) {
            recordCleanupFailure(requiredPlayer, chunk, residency);
            failInternal();
        }
    }

    /** Defensive player cleanup; safe after any exact exits already processed. */
    public void closeAllForPlayerIncarnation(ServerPlayer player) {
        requireServerThread();
        ServerPlayer requiredPlayer = Objects.requireNonNull(player, "player");
        Map<ChunkPos, MinecraftRepresentationResidency> residencies =
                playerResidencies.remove(requiredPlayer);
        if (residencies != null && !closeResidencies(requiredPlayer, residencies)) {
            failInternal();
        }
    }

    /** Initiates tracker invalidation and poisons every continuing residency. */
    public void invalidateAndPoisonChunk(ChunkPos chunkPosition) {
        requireActive();
        requireServerThread();
        ChunkPos chunk = immutableValidChunk(chunkPosition);
        ObservationResult result = mutationObserver.invalidateChunk(chunk);
        if (result == ObservationResult.OBSERVER_UNUSABLE) {
            failInternal();
            return;
        }
        poisonAlreadyInvalidatedChunk(chunk);
    }

    /** Poisons residencies after the mutation observer already invalidated them. */
    public void poisonAlreadyInvalidatedChunk(ChunkPos chunkPosition) {
        requireActive();
        requireServerThread();
        ChunkPos chunk = immutableValidChunk(chunkPosition);
        boolean cleanupComplete = true;
        for (Map.Entry<ServerPlayer, Map<ChunkPos, MinecraftRepresentationResidency>> entry
                : playerResidencies.entrySet()) {
            MinecraftRepresentationResidency residency = entry.getValue().get(chunk);
            if (residency != null
                    && residency.state()
                    == MinecraftRepresentationResidency.State.OPEN_PROTECTED
                    && residency.makeVisibleOnly()
                    == MinecraftRepresentationResidency.CleanupResult.FAILED) {
                recordCleanupFailure(entry.getKey(), chunk, residency);
                cleanupComplete = false;
            }
        }
        if (!cleanupComplete) {
            failInternal();
        }
    }

    public List<FailedResidencyCleanup> failedResidencyCleanups() {
        requireServerThread();
        return List.copyOf(failedResidencyCleanups);
    }

    /** Permanently disables protected work for this level runtime. */
    public void fail() {
        requireServerThread();
        failInternal();
    }

    @Override
    public void close() {
        requireServerThread();
        if (state == State.CLOSED) {
            return;
        }
        if (state == State.FAILED) {
            closeAllResidencies();
            mutationObserver.close();
            return;
        }

        state = State.CLOSED;
        boolean cleanupComplete = closeAllResidencies();
        mutationObserver.close();
        if (!cleanupComplete) {
            state = State.FAILED;
        }
    }

    private void failInternal() {
        if (state == State.FAILED || state == State.CLOSED) {
            return;
        }
        state = State.FAILED;
        for (Map.Entry<ServerPlayer, Map<ChunkPos, MinecraftRepresentationResidency>> entry
                : playerResidencies.entrySet()) {
            for (MinecraftRepresentationResidency residency : entry.getValue().values()) {
                if (residency.state()
                        == MinecraftRepresentationResidency.State.OPEN_PROTECTED) {
                    if (residency.makeVisibleOnly()
                            == MinecraftRepresentationResidency.CleanupResult.FAILED) {
                        recordCleanupFailure(
                                entry.getKey(),
                                residency.chunkPosition(),
                                residency
                        );
                    }
                }
            }
        }
        mutationObserver.close();
    }

    private boolean closeAllResidencies() {
        boolean complete = true;
        for (Map.Entry<ServerPlayer, Map<ChunkPos, MinecraftRepresentationResidency>> entry
                : playerResidencies.entrySet()) {
            complete &= closeResidencies(entry.getKey(), entry.getValue());
        }
        playerResidencies.clear();
        return complete;
    }

    private boolean closeResidencies(
            ServerPlayer player,
            Map<ChunkPos, MinecraftRepresentationResidency> residencies
    ) {
        boolean complete = true;
        for (Map.Entry<ChunkPos, MinecraftRepresentationResidency> entry
                : residencies.entrySet()) {
            MinecraftRepresentationResidency residency = entry.getValue();
            if (residency.close()
                    == MinecraftRepresentationResidency.CleanupResult.FAILED) {
                recordCleanupFailure(player, entry.getKey(), residency);
                complete = false;
            }
        }
        residencies.clear();
        return complete;
    }

    private void recordCleanupFailure(
            ServerPlayer player,
            ChunkPos chunkPosition,
            MinecraftRepresentationResidency residency
    ) {
        for (FailedResidencyCleanup failure : failedResidencyCleanups) {
            if (failure.residency() == residency) {
                return;
            }
        }
        failedResidencyCleanups.add(new FailedResidencyCleanup(
                player,
                new ChunkPos(chunkPosition.x(), chunkPosition.z()),
                residency
        ));
    }

    private ServerPlayer requirePlayerInLevel(ServerPlayer player) {
        ServerPlayer requiredPlayer = Objects.requireNonNull(player, "player");
        if (requiredPlayer.level() != level) {
            throw new IllegalArgumentException("ServerPlayer belongs to another level");
        }
        return requiredPlayer;
    }

    private static ChunkPos immutableValidChunk(ChunkPos chunkPosition) {
        ChunkPos requiredChunk = Objects.requireNonNull(chunkPosition, "chunkPosition");
        if (!requiredChunk.isValid()) {
            throw new IllegalArgumentException("Invalid chunk: " + requiredChunk);
        }
        return new ChunkPos(requiredChunk.x(), requiredChunk.z());
    }

    private void requireActive() {
        if (state != State.ACTIVE) {
            throw new IllegalStateException("Level runtime is not active: " + state);
        }
    }

    private void requireServerThread() {
        if (!server.isSameThread()) {
            throw new IllegalStateException("Runtime must run on the server thread");
        }
    }

    public record FailedResidencyCleanup(
            ServerPlayer player,
            ChunkPos chunkPosition,
            MinecraftRepresentationResidency residency
    ) {
        public FailedResidencyCleanup {
            Objects.requireNonNull(player, "player");
            Objects.requireNonNull(chunkPosition, "chunkPosition");
            Objects.requireNonNull(residency, "residency");
            if (residency.state() != MinecraftRepresentationResidency.State.CLEANUP_FAILED) {
                throw new IllegalArgumentException("Residency cleanup did not fail");
            }
        }
    }

    public enum State {
        ACTIVE,
        FAILED,
        CLOSED
    }
}
