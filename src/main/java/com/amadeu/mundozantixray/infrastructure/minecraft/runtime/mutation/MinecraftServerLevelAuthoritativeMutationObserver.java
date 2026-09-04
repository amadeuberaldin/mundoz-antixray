package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.mutation;

import com.amadeu.mundozantixray.infrastructure.minecraft.adapter.BlockIdentityMapper;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.occurrence.MinecraftAuthoritativeOccurrenceTracker;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.occurrence.MinecraftAuthoritativeOccurrenceTracker.WatchSnapshot;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.occurrence.MinecraftAuthoritativeOccurrenceTracker.WatchValidity;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;

import java.util.Objects;
import java.util.Optional;

/**
 * Synchronizes one {@link ServerLevel}'s watched occurrence state with
 * already-proven authoritative block-state transitions.
 *
 * <p>A future hook must call {@link #observeTransition(LevelChunk, BlockPos,
 * BlockState, BlockState)} immediately after the internal
 * {@code LevelChunkSection.setBlockState(...)} invocation has returned from
 * {@code LevelChunk.setBlockState(...)}, before Minecraft invokes removal,
 * placement, or neighbor callbacks. This observer never mutates or rereads
 * the authoritative world.</p>
 *
 * <p>The observer and its tracker are externally owned, conceptually one pair
 * per {@code ServerLevel}. Every operation must execute on that level's
 * authoritative server thread.</p>
 */
public final class MinecraftServerLevelAuthoritativeMutationObserver
        implements AutoCloseable {
    private final ServerLevel level;
    private final MinecraftAuthoritativeOccurrenceTracker occurrenceTracker;
    private State state = State.ACTIVE;

    public MinecraftServerLevelAuthoritativeMutationObserver(
            ServerLevel level,
            MinecraftAuthoritativeOccurrenceTracker occurrenceTracker
    ) {
        this.level = Objects.requireNonNull(level, "level");
        this.occurrenceTracker = Objects.requireNonNull(
                occurrenceTracker,
                "occurrenceTracker"
        );
    }

    /**
     * Observes one concrete section write that has already happened.
     * Canonical reference equality means Minecraft performed no state change.
     */
    public ObservationResult observeTransition(
            LevelChunk chunk,
            BlockPos position,
            BlockState previousState,
            BlockState requestedState
    ) {
        requireUsable();
        requireServerThread();
        LevelChunk authoritativeChunk = Objects.requireNonNull(chunk, "chunk");
        BlockPos immutablePosition = Objects.requireNonNull(
                position,
                "position"
        ).immutable();
        BlockState previous = Objects.requireNonNull(previousState, "previousState");
        BlockState requested = Objects.requireNonNull(requestedState, "requestedState");

        if (authoritativeChunk.getLevel() != level) {
            throw new IllegalArgumentException(
                    "Chunk does not belong to this observer's ServerLevel"
            );
        }

        ChunkPos chunkPosition = Objects.requireNonNull(
                authoritativeChunk.getPos(),
                "chunk.getPos()"
        );
        if (!chunkPosition.contains(immutablePosition)) {
            return invalidateAfterFailure(chunkPosition);
        }
        if (previous == requested) {
            return ObservationResult.NO_STATE_CHANGE;
        }

        Optional<WatchSnapshot> watched = occurrenceTracker.query(immutablePosition);
        if (watched.isEmpty()) {
            return ObservationResult.UNWATCHED;
        }
        if (watched.orElseThrow().validity() == WatchValidity.INVALIDATED) {
            return ObservationResult.ALREADY_INVALIDATED;
        }

        try {
            occurrenceTracker.observeTransition(
                    immutablePosition,
                    BlockIdentityMapper.map(previous),
                    BlockIdentityMapper.map(requested)
            );
            WatchSnapshot resultingWatch = occurrenceTracker.query(immutablePosition)
                    .orElseThrow(() -> new IllegalStateException(
                            "Observed watch disappeared during transition"
                    ));
            if (resultingWatch.validity() == WatchValidity.INVALIDATED) {
                return ObservationResult.INVALIDATED_AFTER_FAILURE;
            }
            return ObservationResult.OBSERVED;
        } catch (RuntimeException failure) {
            return invalidateAfterFailure(chunkPosition);
        }
    }

    /** Invalidates continuity when chunk lifecycle code cannot prove it. */
    public ObservationResult invalidateChunk(ChunkPos chunkPosition) {
        requireUsable();
        requireServerThread();
        ChunkPos requiredChunkPosition = Objects.requireNonNull(
                chunkPosition,
                "chunkPosition"
        );
        try {
            occurrenceTracker.invalidateChunk(requiredChunkPosition);
            return ObservationResult.CHUNK_INVALIDATED;
        } catch (RuntimeException failure) {
            state = State.FAILED;
            return ObservationResult.OBSERVER_UNUSABLE;
        }
    }

    public State state() {
        return state;
    }

    /**
     * Ends service ownership only. Residency binders must release every
     * tracker interest before their future owner closes this observer.
     */
    @Override
    public void close() {
        if (state != State.ACTIVE) {
            return;
        }
        requireServerThread();
        state = State.CLOSED;
    }

    private ObservationResult invalidateAfterFailure(ChunkPos chunkPosition) {
        try {
            occurrenceTracker.invalidateChunk(chunkPosition);
            return ObservationResult.INVALIDATED_AFTER_FAILURE;
        } catch (RuntimeException invalidationFailure) {
            state = State.FAILED;
            return ObservationResult.OBSERVER_UNUSABLE;
        }
    }

    private void requireUsable() {
        if (state != State.ACTIVE) {
            throw new IllegalStateException("Observer is not active: " + state);
        }
    }

    private void requireServerThread() {
        if (!level.getServer().isSameThread()) {
            throw new IllegalStateException(
                    "Observer must run on the authoritative server thread"
            );
        }
    }

    public enum ObservationResult {
        UNWATCHED,
        NO_STATE_CHANGE,
        OBSERVED,
        ALREADY_INVALIDATED,
        INVALIDATED_AFTER_FAILURE,
        CHUNK_INVALIDATED,
        OBSERVER_UNUSABLE
    }

    public enum State {
        ACTIVE,
        FAILED,
        CLOSED
    }
}
