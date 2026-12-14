package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership;

import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.revelation.MinecraftStatelessRevelationRuntime;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftRepresentationRuntimeAccess;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/** Hook-free representation ownership root for one exact MinecraftServer. */
public final class MinecraftServerRepresentationRuntime implements AutoCloseable {
    private final MinecraftServer server;
    private final Map<ServerLevel, MinecraftServerLevelRepresentationRuntime>
            levelRuntimes = new IdentityHashMap<>();
    private final List<MinecraftServerLevelRepresentationRuntime> failedLevelRuntimes =
            new ArrayList<>();
    private State state = State.ACTIVE;
    private MinecraftStatelessRevelationRuntime revelation;

    public MinecraftServerRepresentationRuntime(MinecraftServer server) {
        this.server = Objects.requireNonNull(server, "server");
    }

    public MinecraftStatelessRevelationRuntime existingRevelation() { requireServerThread(); return revelation; }

    public MinecraftStatelessRevelationRuntime revelation() {
        requireServerThread();
        requireActive();
        if (!(server instanceof MinecraftRepresentationRuntimeAccess access)
                || !access.mundozAntiXray$isV2RepresentationAuthority()
                || access.mundozAntiXray$representationRuntimeAttachment().snapshot().operationalRoot().orElse(null) != this) {
            throw new IllegalStateException("Stateless revelation requires exact V2 authority");
        }
        if (revelation == null) revelation = new MinecraftStatelessRevelationRuntime(this);
        return revelation;
    }

    public MinecraftServer server() {
        return server;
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

    public List<ServerLevel> registeredLevels() {
        requireServerThread();
        return List.copyOf(levelRuntimes.keySet());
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
        if (revelation != null) revelation.removeLevel(level);
        runtime.close();
        retainFailedLevel(runtime);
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

    public List<MinecraftServerLevelRepresentationRuntime> failedLevelRuntimes() {
        requireServerThread();
        return List.copyOf(failedLevelRuntimes);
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
        if (revelation != null) revelation.close();
        for (MinecraftServerLevelRepresentationRuntime runtime : levelRuntimes.values()) {
            runtime.fail();
            retainFailedLevel(runtime);
        }
    }

    @Override
    public void close() {
        requireServerThread();
        if (state == State.CLOSED) {
            return;
        }

        if (revelation != null) revelation.close();
        boolean cleanupComplete = failedLevelRuntimes.isEmpty();
        for (MinecraftServerLevelRepresentationRuntime runtime
                : levelRuntimes.values()) {
            runtime.close();
            retainFailedLevel(runtime);
            cleanupComplete &= runtime.state()
                    == MinecraftServerLevelRepresentationRuntime.State.CLOSED;
        }
        levelRuntimes.clear();
        state = cleanupComplete ? State.CLOSED : State.FAILED;
    }

    private void retainFailedLevel(MinecraftServerLevelRepresentationRuntime runtime) {
        if (runtime.state() != MinecraftServerLevelRepresentationRuntime.State.FAILED) {
            return;
        }
        for (MinecraftServerLevelRepresentationRuntime retained : failedLevelRuntimes) {
            if (retained == runtime) {
                return;
            }
        }
        failedLevelRuntimes.add(runtime);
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
