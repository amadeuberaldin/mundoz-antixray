package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment;

import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftRepresentationRuntimeAttachment.State;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.mutation.MinecraftServerLevelAuthoritativeMutationObserver;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.mutation.MinecraftServerLevelAuthoritativeMutationObserver.ObservationResult;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftServerLevelRepresentationRuntime;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftServerRepresentationRuntime;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Objects;

import static com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftRepresentationRuntimeFailure.failOwnership;

/** Infrastructure coordination only; no Minecraft mutation hook or output authority. */
public final class MinecraftRepresentationMutationCoordinator {
    private static final Logger LOGGER = LoggerFactory.getLogger("mundoz_antixray");

    /**
     * Coordinates an already-completed authoritative transition on the server thread.
     * The caller must prove that chunk is the exact live authoritative chunk; matching
     * its level alone does not establish eligibility. No loading lookup, world reread,
     * mutation, residency creation, or eager rebinding occurs here.
     *
     * <p>Nulls, wrong-thread calls, absent attachment access, and foreign-server
     * ownership are contract failures. Recoverable processing failures poison the
     * exact chunk if containment is trustworthy, otherwise revoke ownership.
     * Errors propagate. Failed/tearing-down ownership is never reopened.</p>
     */
    public Result onAuthoritativeBlockTransition(
            ServerLevel level, LevelChunk chunk, BlockPos position,
            BlockState previousState, BlockState newState
    ) {
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(chunk, "chunk");
        BlockPos immutablePosition = Objects.requireNonNull(position, "position").immutable();
        Objects.requireNonNull(previousState, "previousState");
        Objects.requireNonNull(newState, "newState");
        MinecraftServer server = Objects.requireNonNull(level.getServer(), "level.server");
        if (!server.isSameThread()) {
            throw new IllegalStateException("Mutation coordination must run on the server thread");
        }
        if (!(server instanceof MinecraftRepresentationRuntimeAccess access)) {
            throw new IllegalStateException("MinecraftServer runtime accessor is unavailable");
        }
        MinecraftRepresentationRuntimeAttachment attachment = Objects.requireNonNull(
                access.mundozAntiXray$representationRuntimeAttachment(), "attachment");
        var snapshot = attachment.snapshot();
        MinecraftServerRepresentationRuntime root = snapshot.diagnosticRoot().orElse(null);
        if (root != null && root.server() != server) {
            throw new IllegalStateException("Mutation accessor supplied another server's ownership");
        }

        try {
            if (snapshot.state() == State.INACTIVE) return Result.INACTIVE;
            if (snapshot.state() == State.STOPPED) return Result.OWNERSHIP_REVOKED;
            if (snapshot.state() == State.FAILED || snapshot.state() == State.STOPPING) {
                if ((snapshot.state() == State.FAILED && root != null
                        && root.state() == MinecraftServerRepresentationRuntime.State.ACTIVE)
                        || (snapshot.state() == State.STOPPING && root != null
                        && root.state() == MinecraftServerRepresentationRuntime.State.FAILED)) {
                    failOwnership(attachment, root, "Mutation found failed representation ownership", null);
                }
                return Result.OWNERSHIP_REVOKED;
            }
            if (snapshot.state() != State.ACTIVE || root == null
                    || root.state() != MinecraftServerRepresentationRuntime.State.ACTIVE) {
                throw new IllegalStateException("Mutation ownership is not ACTIVE");
            }
            if (chunk.getLevel() != level) {
                throw new IllegalArgumentException("Mutation chunk belongs to another exact level");
            }
            ChunkPos chunkPosition = Objects.requireNonNull(chunk.getPos(), "chunk.position");
            if (!chunkPosition.isValid()) throw new IllegalArgumentException("Invalid mutation chunk");
            MinecraftServerLevelRepresentationRuntime runtime = root.findLevel(level)
                    .orElseThrow(() -> new IllegalStateException("Exact mutation level is absent"));
            MinecraftServerLevelAuthoritativeMutationObserver observer = runtime.activeMutationObserver()
                    .orElseThrow(() -> new IllegalStateException("Mutation observer is unavailable"));
            requireHealthy(attachment, root, runtime, level, observer);

            Result result = observe(runtime, observer, chunk, chunkPosition,
                    immutablePosition, previousState, newState);
            requireHealthy(attachment, root, runtime, level, observer);
            return result;
        } catch (RuntimeException failure) {
            failOwnership(attachment, root, "Representation mutation containment failed", failure);
            return Result.OWNERSHIP_REVOKED;
        }
    }

    private static Result observe(
            MinecraftServerLevelRepresentationRuntime runtime,
            MinecraftServerLevelAuthoritativeMutationObserver observer,
            LevelChunk chunk, ChunkPos chunkPosition, BlockPos position,
            BlockState previousState, BlockState newState
    ) {
        ObservationResult outcome;
        try {
            outcome = observer.observeTransition(chunk, position, previousState, newState);
        } catch (RuntimeException processingFailure) {
            try {
                runtime.invalidateAndPoisonChunk(chunkPosition);
            } catch (RuntimeException containmentFailure) {
                if (containmentFailure != processingFailure) {
                    processingFailure.addSuppressed(containmentFailure);
                }
                throw processingFailure;
            }
            LOGGER.warn("Mutation processing failed; containing chunk {}", chunkPosition, processingFailure);
            return Result.CHUNK_POISONED;
        }
        return switch (outcome) {
            case NO_STATE_CHANGE -> Result.NO_STATE_CHANGE;
            case UNWATCHED -> Result.UNWATCHED;
            case OBSERVED -> Result.OBSERVED;
            case INVALIDATED_AFTER_FAILURE, ALREADY_INVALIDATED, CHUNK_INVALIDATED -> {
                // Some outcomes invalidate only a position. Establish whole-chunk
                // containment before claiming every continuing residency is safe.
                runtime.invalidateAndPoisonChunk(chunkPosition);
                yield Result.CHUNK_POISONED;
            }
            case OBSERVER_UNUSABLE -> throw new IllegalStateException("Mutation observer is unusable");
        };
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
            throw new IllegalStateException("Exact mutation ownership is not healthy");
        }
    }

    /** Coordination outcomes only; none authorizes representation output. */
    public enum Result {
        NO_STATE_CHANGE,
        UNWATCHED,
        OBSERVED,
        CHUNK_POISONED,
        INACTIVE,
        OWNERSHIP_REVOKED
    }
}
