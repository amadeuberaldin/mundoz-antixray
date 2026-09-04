package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership;

import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.mutation.MinecraftServerLevelAuthoritativeMutationObserver;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.mutation.MinecraftServerLevelAuthoritativeMutationObserver.ObservationResult;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.occurrence.MinecraftAuthoritativeOccurrenceTracker;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;

import java.util.HashMap;
import java.util.IdentityHashMap;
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
            failInternal();
        }
    }

    /** Defensive player cleanup; safe after any exact exits already processed. */
    public void closeAllForPlayerIncarnation(ServerPlayer player) {
        requireServerThread();
        ServerPlayer requiredPlayer = Objects.requireNonNull(player, "player");
        Map<ChunkPos, MinecraftRepresentationResidency> residencies =
                playerResidencies.remove(requiredPlayer);
        if (residencies != null && !closeResidencies(residencies)) {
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
        for (Map<ChunkPos, MinecraftRepresentationResidency> residencies
                : playerResidencies.values()) {
            MinecraftRepresentationResidency residency = residencies.get(chunk);
            if (residency != null
                    && residency.state()
                    == MinecraftRepresentationResidency.State.OPEN_PROTECTED
                    && residency.makeVisibleOnly()
                    == MinecraftRepresentationResidency.CleanupResult.FAILED) {
                cleanupComplete = false;
            }
        }
        if (!cleanupComplete) {
            failInternal();
        }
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
            playerResidencies.clear();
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
        for (Map<ChunkPos, MinecraftRepresentationResidency> residencies
                : playerResidencies.values()) {
            for (MinecraftRepresentationResidency residency : residencies.values()) {
                if (residency.state()
                        == MinecraftRepresentationResidency.State.OPEN_PROTECTED) {
                    residency.makeVisibleOnly();
                }
            }
        }
        mutationObserver.close();
    }

    private boolean closeAllResidencies() {
        boolean complete = true;
        for (Map<ChunkPos, MinecraftRepresentationResidency> residencies
                : playerResidencies.values()) {
            complete &= closeResidencies(residencies);
        }
        playerResidencies.clear();
        return complete;
    }

    private static boolean closeResidencies(
            Map<ChunkPos, MinecraftRepresentationResidency> residencies
    ) {
        boolean complete = true;
        for (MinecraftRepresentationResidency residency : residencies.values()) {
            complete &= residency.close()
                    == MinecraftRepresentationResidency.CleanupResult.COMPLETE;
        }
        residencies.clear();
        return complete;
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

    public enum State {
        ACTIVE,
        FAILED,
        CLOSED
    }
}
