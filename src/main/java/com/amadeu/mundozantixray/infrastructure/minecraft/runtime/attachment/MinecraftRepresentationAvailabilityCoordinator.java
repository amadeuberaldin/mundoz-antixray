package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment;

import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftRepresentationRuntimeAttachment.State;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.mutation.MinecraftServerLevelAuthoritativeMutationObserver;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftServerLevelRepresentationRuntime;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftServerRepresentationRuntime;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;

import java.util.Objects;

import static com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftRepresentationRuntimeFailure.failOwnership;

/** Infrastructure-only availability input; no production lifecycle hook or output authority. */
public final class MinecraftRepresentationAvailabilityCoordinator {
    /**
     * Coordinates an already-established FULL accessibility transition. Membership
     * is independent: loss permanently revokes protected capability from existing
     * residencies without ending or recreating them. Promotions never repair them.
     *
     * <p>Requires the server thread even for non-loss transitions. No loading,
     * world lookup, baseline acquisition, or output occurs. Contract failures
     * propagate; recoverable containment failures revoke ownership. Errors escape.</p>
     */
    public Result onFullStatusTransition(
            ServerLevel level, ChunkPos chunk,
            FullChunkStatus oldStatus, FullChunkStatus newStatus
    ) {
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(chunk, "chunk");
        Objects.requireNonNull(oldStatus, "oldStatus");
        Objects.requireNonNull(newStatus, "newStatus");
        if (!chunk.isValid()) throw new IllegalArgumentException("Invalid availability chunk");
        ChunkPos chunkPosition = new ChunkPos(chunk.x(), chunk.z());
        MinecraftServer server = Objects.requireNonNull(level.getServer(), "level.server");
        if (!server.isSameThread()) {
            throw new IllegalStateException("Availability coordination must run on the server thread");
        }
        if (!oldStatus.isOrAfter(FullChunkStatus.FULL)
                || newStatus.isOrAfter(FullChunkStatus.FULL)) {
            return Result.NO_AVAILABILITY_LOSS;
        }
        if (!(server instanceof MinecraftRepresentationRuntimeAccess access)) {
            throw new IllegalStateException("MinecraftServer runtime accessor is unavailable");
        }
        MinecraftRepresentationRuntimeAttachment attachment = Objects.requireNonNull(
                access.mundozAntiXray$representationRuntimeAttachment(), "attachment");
        var snapshot = attachment.snapshot();
        MinecraftServerRepresentationRuntime root = snapshot.diagnosticRoot().orElse(null);
        if (root != null && root.server() != server) {
            throw new IllegalStateException("Availability accessor supplied another server's ownership");
        }

        try {
            if (snapshot.state() == State.INACTIVE) return Result.INACTIVE;
            if (snapshot.state() == State.STOPPED) return Result.OWNERSHIP_REVOKED;
            if (snapshot.state() == State.FAILED || snapshot.state() == State.STOPPING) {
                if ((snapshot.state() == State.FAILED && root != null
                        && root.state() == MinecraftServerRepresentationRuntime.State.ACTIVE)
                        || (snapshot.state() == State.STOPPING && root != null
                        && root.state() == MinecraftServerRepresentationRuntime.State.FAILED)) {
                    failOwnership(attachment, root, "Availability found failed representation ownership", null);
                }
                return Result.OWNERSHIP_REVOKED;
            }
            if (snapshot.state() != State.ACTIVE || root == null
                    || root.state() != MinecraftServerRepresentationRuntime.State.ACTIVE) {
                throw new IllegalStateException("Availability ownership is not ACTIVE");
            }
            MinecraftServerLevelRepresentationRuntime runtime = root.findLevel(level)
                    .orElseThrow(() -> new IllegalStateException("Exact availability level is absent"));
            MinecraftServerLevelAuthoritativeMutationObserver observer = runtime.activeMutationObserver()
                    .orElseThrow(() -> new IllegalStateException("Availability observer is unavailable"));
            requireHealthy(attachment, root, runtime, level, observer);

            runtime.invalidateAndPoisonChunk(chunkPosition);
            requireHealthy(attachment, root, runtime, level, observer);
            return Result.CHUNK_POISONED;
        } catch (RuntimeException failure) {
            failOwnership(attachment, root, "Representation availability containment failed", failure);
            return Result.OWNERSHIP_REVOKED;
        }
    }

    private static void requireHealthy(
            MinecraftRepresentationRuntimeAttachment attachment,
            MinecraftServerRepresentationRuntime root,
            MinecraftServerLevelRepresentationRuntime runtime,
            ServerLevel level,
            MinecraftServerLevelAuthoritativeMutationObserver observer
    ) {
        if (attachment.snapshot().operationalRoot().orElse(null) != root
                || root.state() != MinecraftServerRepresentationRuntime.State.ACTIVE
                || root.findLevel(level).orElse(null) != runtime
                || runtime.level() != level
                || runtime.state() != MinecraftServerLevelRepresentationRuntime.State.ACTIVE
                || runtime.activeMutationObserver().orElse(null) != observer
                || observer.state() != MinecraftServerLevelAuthoritativeMutationObserver.State.ACTIVE) {
            throw new IllegalStateException("Exact availability ownership is not healthy");
        }
    }

    /** Coordination outcomes only; none authorizes representation output. */
    public enum Result {
        NO_AVAILABILITY_LOSS,
        CHUNK_POISONED,
        INACTIVE,
        OWNERSHIP_REVOKED
    }
}
