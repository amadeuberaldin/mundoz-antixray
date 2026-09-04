package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/** Hook-free representation ownership root for one exact MinecraftServer. */
public final class MinecraftServerRepresentationRuntime implements AutoCloseable {
    private final MinecraftServer server;
    private final Map<ServerLevel, MinecraftServerLevelRepresentationRuntime>
            levelRuntimes = new IdentityHashMap<>();
    private State state = State.ACTIVE;

    public MinecraftServerRepresentationRuntime(MinecraftServer server) {
        this.server = Objects.requireNonNull(server, "server");
    }

    public MinecraftServerLevelRepresentationRuntime registerLevel(ServerLevel level) {
        requireActive();
        requireServerThread();
        ServerLevel requiredLevel = Objects.requireNonNull(level, "level");
        if (requiredLevel.getServer() != server) {
            throw new IllegalArgumentException("ServerLevel belongs to another server");
        }
        if (levelRuntimes.containsKey(requiredLevel)) {
            throw new IllegalStateException("ServerLevel is already registered");
        }

        MinecraftServerLevelRepresentationRuntime runtime =
                new MinecraftServerLevelRepresentationRuntime(server, requiredLevel);
        levelRuntimes.put(requiredLevel, runtime);
        return runtime;
    }

    public Optional<MinecraftServerLevelRepresentationRuntime> findLevel(
            ServerLevel level
    ) {
        requireServerThread();
        return Optional.ofNullable(levelRuntimes.get(
                Objects.requireNonNull(level, "level")
        ));
    }

    public Optional<MinecraftServerLevelRepresentationRuntime> findActiveLevel(
            ServerLevel level
    ) {
        Optional<MinecraftServerLevelRepresentationRuntime> runtime = findLevel(level);
        if (state != State.ACTIVE) {
            return Optional.empty();
        }
        return runtime.filter(
                candidate -> candidate.state()
                        == MinecraftServerLevelRepresentationRuntime.State.ACTIVE
        );
    }

    public void removeLevel(ServerLevel level) {
        requireServerThread();
        MinecraftServerLevelRepresentationRuntime runtime = levelRuntimes.remove(
                Objects.requireNonNull(level, "level")
        );
        if (runtime == null) {
            throw new IllegalStateException("ServerLevel is not registered");
        }
        runtime.close();
    }

    /** Defensive cleanup across exact levels for one player object. */
    public void closeAllForPlayerIncarnation(ServerPlayer player) {
        requireServerThread();
        ServerPlayer requiredPlayer = Objects.requireNonNull(player, "player");
        for (MinecraftServerLevelRepresentationRuntime runtime
                : levelRuntimes.values()) {
            runtime.closeAllForPlayerIncarnation(requiredPlayer);
        }
    }

    public State state() {
        return state;
    }

    public void fail() {
        requireServerThread();
        if (state != State.ACTIVE) {
            return;
        }
        state = State.FAILED;
        levelRuntimes.values().forEach(MinecraftServerLevelRepresentationRuntime::fail);
    }

    @Override
    public void close() {
        requireServerThread();
        if (state == State.CLOSED) {
            return;
        }

        boolean cleanupComplete = true;
        for (MinecraftServerLevelRepresentationRuntime runtime
                : levelRuntimes.values()) {
            runtime.close();
            cleanupComplete &= runtime.state()
                    == MinecraftServerLevelRepresentationRuntime.State.CLOSED;
        }
        levelRuntimes.clear();
        state = cleanupComplete ? State.CLOSED : State.FAILED;
    }

    private void requireActive() {
        if (state != State.ACTIVE) {
            throw new IllegalStateException("Server runtime is not active: " + state);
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
