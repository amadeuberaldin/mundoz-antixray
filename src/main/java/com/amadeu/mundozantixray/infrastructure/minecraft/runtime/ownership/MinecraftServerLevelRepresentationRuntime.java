package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import java.util.Objects;

/** Exact level lifetime only; no player, chunk, occurrence or discovery registry. */
public final class MinecraftServerLevelRepresentationRuntime implements AutoCloseable {
    private final MinecraftServer server;
    private final ServerLevel level;
    private State state = State.ACTIVE;

    MinecraftServerLevelRepresentationRuntime(MinecraftServer server, ServerLevel level) {
        this.server = Objects.requireNonNull(server);
        this.level = Objects.requireNonNull(level);
        if (level.getServer() != server) throw new IllegalArgumentException("Foreign level");
    }
    public ServerLevel level() { return level; }
    public State state() { return state; }
    void fail() { requireThread(); if (state == State.ACTIVE) state = State.FAILED; }
    @Override public void close() { requireThread(); if (state != State.FAILED) state = State.CLOSED; }
    private void requireThread() {
        if (!server.isSameThread()) throw new IllegalStateException("Level lifetime requires server thread");
    }
    public enum State { ACTIVE, FAILED, CLOSED }
}
