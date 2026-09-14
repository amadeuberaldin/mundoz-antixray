package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.occurrence;

import com.amadeu.mundozantixray.domain.model.BlockIdentity;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Tracks authoritative information continuity at watched world positions.
 *
 * <p>A future runtime owner must call this state machine only from the
 * authoritative server thread. It must establish acquisition baselines from
 * an authoritative read immediately around acquisition and feed only actual
 * canonical state transitions proven by the future
 * {@code LevelChunk.setBlockState} observer.</p>
 */
public final class MinecraftAuthoritativeOccurrenceTracker {
    private final Map<BlockPos, WatchedPosition> watchedPositions = new HashMap<>();

    /**
     * Acquires one interest. A mismatched additional baseline invalidates the
     * existing watch and does not acquire another interest.
     */
    public WatchSnapshot acquire(
            BlockPos position,
            Optional<BlockIdentity> currentIdentity
    ) {
        BlockPos immutablePosition = immutable(position);
        Optional<BlockIdentity> identity = requireIdentity(currentIdentity);
        WatchedPosition watched = watchedPositions.get(immutablePosition);

        if (watched == null) {
            watched = new WatchedPosition(identity);
            WatchSnapshot acquired = watched.snapshot();
            watchedPositions.put(immutablePosition, watched);
            return acquired;
        }
        if (!watched.current) {
            return watched.snapshot();
        }
        if (!watched.currentIdentity.equals(identity)) {
            watched.invalidate();
            return watched.snapshot();
        }

        WatchSnapshot acquired = watched.snapshot();
        watched.interests++;
        return acquired;
    }

    public Optional<WatchSnapshot> query(BlockPos position) {
        WatchedPosition watched = watchedPositions.get(immutable(position));
        return watched == null ? Optional.empty() : Optional.of(watched.snapshot());
    }

    /** Observes one already-proven actual authoritative transition. */
    public void observeTransition(
            BlockPos position,
            Optional<BlockIdentity> previousIdentity,
            Optional<BlockIdentity> currentIdentity
    ) {
        WatchedPosition watched = watchedPositions.get(immutable(position));
        Optional<BlockIdentity> previous = requireIdentity(previousIdentity);
        Optional<BlockIdentity> current = requireIdentity(currentIdentity);

        if (watched == null || !watched.current) {
            return;
        }
        if (!watched.currentIdentity.equals(previous)) {
            watched.invalidate();
            return;
        }
        if (previous.isPresent() && previous.equals(current)) {
            return;
        }

        watched.currentIdentity = current;
        watched.occurrenceToken = current.isPresent()
                ? Optional.of(new AuthoritativeOccurrenceToken())
                : Optional.empty();
    }

    public void release(BlockPos position) {
        BlockPos immutablePosition = immutable(position);
        WatchedPosition watched = watchedPositions.get(immutablePosition);
        if (watched == null) {
            throw new IllegalStateException("Position is not watched: " + position);
        }

        watched.interests--;
        if (watched.interests == 0) {
            watchedPositions.remove(immutablePosition);
        }
    }

    /** Invalidates continuity knowledge without discarding active interests. */
    public void invalidateChunk(ChunkPos chunkPosition) {
        Objects.requireNonNull(chunkPosition, "chunkPosition");
        watchedPositions.forEach((position, watched) -> {
            if (chunkPosition.contains(position)) {
                watched.invalidate();
            }
        });
    }

    private static BlockPos immutable(BlockPos position) {
        return Objects.requireNonNull(position, "position").immutable();
    }

    private static Optional<BlockIdentity> requireIdentity(
            Optional<BlockIdentity> identity
    ) {
        return Objects.requireNonNull(identity, "identity");
    }

    public enum WatchValidity {
        CURRENT,
        INVALIDATED
    }

    /**
     * Immutable watch facts. A current occurrence token is present if and only
     * if a current mapped protected identity is present.
     */
    public record WatchSnapshot(
            WatchValidity validity,
            Optional<BlockIdentity> currentIdentity,
            Optional<AuthoritativeOccurrenceToken> currentOccurrenceToken
    ) {
        public WatchSnapshot {
            Objects.requireNonNull(validity, "validity");
            Objects.requireNonNull(currentIdentity, "currentIdentity");
            Objects.requireNonNull(currentOccurrenceToken, "currentOccurrenceToken");
            if (validity == WatchValidity.INVALIDATED
                    && (currentIdentity.isPresent()
                    || currentOccurrenceToken.isPresent())) {
                throw new IllegalArgumentException(
                        "Invalidated watch cannot expose occurrence facts"
                );
            }
            if (validity == WatchValidity.CURRENT
                    && currentIdentity.isPresent()
                    != currentOccurrenceToken.isPresent()) {
                throw new IllegalArgumentException(
                        "Current identity and occurrence token must coexist"
                );
            }
        }
    }

    /** Opaque identity for one tracker-local authoritative occurrence. */
    public static final class AuthoritativeOccurrenceToken {
        private AuthoritativeOccurrenceToken() {
        }
    }

    private static final class WatchedPosition {
        private int interests = 1;
        private boolean current = true;
        private Optional<BlockIdentity> currentIdentity;
        private Optional<AuthoritativeOccurrenceToken> occurrenceToken;

        private WatchedPosition(Optional<BlockIdentity> currentIdentity) {
            this.currentIdentity = currentIdentity;
            this.occurrenceToken = currentIdentity.isPresent()
                    ? Optional.of(new AuthoritativeOccurrenceToken())
                    : Optional.empty();
        }

        private void invalidate() {
            current = false;
            currentIdentity = Optional.empty();
            occurrenceToken = Optional.empty();
        }

        private WatchSnapshot snapshot() {
            return new WatchSnapshot(
                    current ? WatchValidity.CURRENT : WatchValidity.INVALIDATED,
                    currentIdentity,
                    occurrenceToken
            );
        }
    }
}
