package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment;

import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftServerRepresentationRuntime;
import net.minecraft.server.MinecraftServer;

import java.util.Objects;
import java.util.Optional;

/** Nonpersistent representation-runtime attachment for one exact MinecraftServer. */
public final class MinecraftRepresentationRuntimeAttachment {
    private final MinecraftServer server;
    private State state = State.INACTIVE;
    private MinecraftServerRepresentationRuntime root;

    public MinecraftRepresentationRuntimeAttachment(MinecraftServer server) {
        this.server = Objects.requireNonNull(server, "server");
    }

    public AttachmentSnapshot snapshot() {
        requireServerThread();
        return new AttachmentSnapshot(state, Optional.ofNullable(root));
    }

    void beginStarting(MinecraftServerRepresentationRuntime attachedRoot) {
        requireServerThread();
        requireState(State.INACTIVE);
        MinecraftServerRepresentationRuntime requiredRoot = Objects.requireNonNull(
                attachedRoot,
                "attachedRoot"
        );
        if (requiredRoot.server() != server) {
            throw new IllegalArgumentException("Representation root belongs to another server");
        }
        root = requiredRoot;
        state = State.STARTING;
    }

    void activate() {
        requireServerThread();
        requireState(State.STARTING);
        state = State.ACTIVE;
    }

    void beginStopping() {
        requireServerThread();
        requireState(State.ACTIVE);
        state = State.STOPPING;
    }

    void fail() {
        requireServerThread();
        if (state != State.STARTING && state != State.ACTIVE && state != State.STOPPING) {
            throw new IllegalStateException("Attachment cannot fail from state: " + state);
        }
        state = State.FAILED;
    }

    void stop() {
        requireServerThread();
        if (state != State.STOPPING && state != State.FAILED) {
            throw new IllegalStateException("Attachment cannot stop from state: " + state);
        }
        root = null;
        state = State.STOPPED;
    }

    private void requireState(State requiredState) {
        if (state != requiredState) {
            throw new IllegalStateException(
                    "Expected attachment state " + requiredState + " but was " + state
            );
        }
    }

    private void requireServerThread() {
        if (!server.isSameThread()) {
            throw new IllegalStateException("Attachment must run on the server thread");
        }
    }

    public enum State {
        INACTIVE,
        STARTING,
        ACTIVE,
        STOPPING,
        FAILED,
        STOPPED
    }

    public record AttachmentSnapshot(
            State state,
            Optional<MinecraftServerRepresentationRuntime> diagnosticRoot
    ) {
        public AttachmentSnapshot {
            Objects.requireNonNull(state, "state");
            diagnosticRoot = Objects.requireNonNull(diagnosticRoot, "diagnosticRoot");
            if (state == State.INACTIVE || state == State.STOPPED) {
                if (diagnosticRoot.isPresent()) {
                    throw new IllegalArgumentException(state + " cannot retain a root");
                }
            } else if (diagnosticRoot.isEmpty()) {
                throw new IllegalArgumentException(state + " requires a diagnostic root");
            }
        }

        public Optional<MinecraftServerRepresentationRuntime> operationalRoot() {
            return state == State.ACTIVE ? diagnosticRoot : Optional.empty();
        }
    }
}
