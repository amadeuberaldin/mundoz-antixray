package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment;

import com.amadeu.mundozantixray.domain.model.BlockIdentity;
import com.amadeu.mundozantixray.infrastructure.minecraft.adapter.BlockIdentityMapper;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.mutation.MinecraftServerLevelAuthoritativeMutationObserver;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.occurrence.MinecraftAuthoritativeOccurrenceTracker.AuthoritativeOccurrenceToken;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.occurrence.MinecraftAuthoritativeOccurrenceTracker.WatchSnapshot;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.occurrence.MinecraftAuthoritativeOccurrenceTracker.WatchValidity;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftServerLevelRepresentationRuntime;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftServerRepresentationRuntime;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;

import java.util.Objects;
import java.util.Optional;

import static com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftRepresentationRuntimeFailure.failOwnership;

/**
 * Disconnected, recipient-independent capture of one synchronous authoritative update.
 * Reads must be non-reentrant: no callbacks, mutation, loading, yielding, task pumping,
 * or scheduling. Repeated checks reject observed drift, not arbitrary reentrancy.
 * Structural failures use existing containment; ordinary outcomes grant no authority.
 */
public final class MinecraftAuthoritativeBlockUpdateCaptureCoordinator {
    public CaptureResult capture(ServerLevel level, LevelChunk candidate, BlockPos position) {
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(candidate, "candidate");
        Objects.requireNonNull(position, "position");
        MinecraftServer server = Objects.requireNonNull(level.getServer(), "level.server");
        if (!server.isSameThread()) throw new IllegalStateException("Capture requires the server thread");
        if (!(server instanceof MinecraftRepresentationRuntimeAccess access)) {
            throw new IllegalStateException("MinecraftServer runtime accessor is unavailable");
        }
        var attachment = Objects.requireNonNull(access.mundozAntiXray$representationRuntimeAttachment(), "attachment");
        var snapshot = attachment.snapshot();
        var root = snapshot.diagnosticRoot().orElse(null);
        if (root != null && root.server() != server) {
            throw new IllegalStateException("Capture accessor supplied foreign server ownership");
        }
        if (snapshot.state() == MinecraftRepresentationRuntimeAttachment.State.INACTIVE) return Unavailable.INACTIVE;
        if (snapshot.state() == MinecraftRepresentationRuntimeAttachment.State.STOPPED) return Unavailable.STOPPED;
        if (root == null || snapshot.operationalRoot().orElse(null) != root) {
            throw ownershipFailure(attachment, root, "Capture ownership is not operational");
        }
        var runtime = root.findLevel(level).orElse(null);
        if (runtime == null) throw ownershipFailure(attachment, root, "Exact capture level is absent");
        var observer = runtime.activeMutationObserver().orElse(null);
        var ownership = new Ownership(attachment, root, runtime, observer, level);
        ownership.healthy();
        BlockPos absolute = position.immutable();
        if (candidate.getLevel() != level || !candidate.getPos().isValid()
                || !candidate.getPos().contains(absolute)) {
            throw new IllegalArgumentException("Capture candidate belongs to another level/position");
        }
        if (!live(level, candidate)) return Unavailable.CANDIDATE_UNAVAILABLE;
        LevelChunkSection section = associatedSection(level, candidate, absolute);
        var before = runtime.queryExistingOccurrence(absolute);
        ownership.valid(before, candidate);
        BlockState captured = Objects.requireNonNull(candidate.getBlockState(absolute), "authoritativeState");
        var identity = BlockIdentityMapper.map(captured);
        var after = runtime.queryExistingOccurrence(absolute);
        ownership.valid(after, candidate);
        ownership.requireRetained(before, after, candidate);
        boolean changed = !before.equals(after);
        if (!changed) ownership.agrees(after, identity, candidate);

        ownership.healthy();
        if (!live(level, candidate) || associatedSection(level, candidate, absolute) != section) {
            throw ownership.poison(candidate, "Authoritative chunk/FULL/section continuity changed during capture");
        }
        BlockState finalState = Objects.requireNonNull(candidate.getBlockState(absolute), "finalAuthoritativeState");
        var finalWatch = runtime.queryExistingOccurrence(absolute);
        ownership.valid(finalWatch, candidate);
        ownership.requireRetained(after, finalWatch, candidate);
        if (after.equals(finalWatch)) {
            ownership.agrees(finalWatch, BlockIdentityMapper.map(finalState), candidate);
        }
        changed |= captured != finalState || !after.equals(finalWatch);
        ownership.healthy();
        if (changed) return Unavailable.OBSERVED_CHANGE;
        if (identity.isPresent() && finalWatch.isEmpty()) return Unavailable.UNWATCHED_PROTECTED;
        Optional<AuthoritativeOccurrenceToken> token = finalWatch.isEmpty()
                ? Optional.empty() : finalWatch.orElseThrow().currentOccurrenceToken();
        return new AuthoritativeBlockUpdateCapture(absolute, captured, token, runtime, candidate);
    }

    public sealed interface CaptureResult permits AuthoritativeBlockUpdateCapture, Unavailable {
    }

    /** Ordinary unsuccessful results only; no result is an output authorization. */
    public enum Unavailable implements CaptureResult {
        INACTIVE, STOPPED, CANDIDATE_UNAVAILABLE, UNWATCHED_PROTECTED, OBSERVED_CHANGE
    }

    /**
     * Operation-local evidence, not durable freshness or authorization. Future integration
     * must consume position/state directly within an audited uninterrupted synchronous
     * capture -> packet construction -> accounting -> handoff operation. No delayed reuse.
     */
    public static final class AuthoritativeBlockUpdateCapture implements CaptureResult {
        private final BlockPos position;
        private final BlockState state;
        private final Optional<AuthoritativeOccurrenceToken> occurrenceToken;
        private final MinecraftServerLevelRepresentationRuntime origin;
        private final LevelChunk candidate;

        private AuthoritativeBlockUpdateCapture(BlockPos position, BlockState state,
                Optional<AuthoritativeOccurrenceToken> occurrenceToken,
                MinecraftServerLevelRepresentationRuntime origin, LevelChunk candidate) {
            this.position = position;
            this.state = state;
            this.occurrenceToken = occurrenceToken;
            this.origin = origin;
            this.candidate = candidate;
        }

        public BlockPos position() { return position; }
        public BlockState state() { return state; }
        public Optional<AuthoritativeOccurrenceToken> occurrenceToken() { return occurrenceToken; }

        // Only the adjacent accountant consumes provenance; no public ownership capability.
        MinecraftServerLevelRepresentationRuntime origin() { return origin; }

        boolean hasCurrentCandidate() {
            return candidate.getPos().contains(position) && live(origin.level(), candidate);
        }
    }

    private static boolean live(ServerLevel level, LevelChunk candidate) {
        var chunk = candidate.getPos();
        return candidate.getLevel() == level
                && level.getChunkSource().getChunkNow(chunk.x(), chunk.z()) == candidate
                && candidate.getFullStatus().isOrAfter(FullChunkStatus.FULL);
    }

    private static LevelChunkSection associatedSection(ServerLevel level, LevelChunk chunk, BlockPos position) {
        int y = position.getY();
        int sectionY = y >> 4;
        int index = chunk.getSectionIndex(y);
        var sections = Objects.requireNonNull(chunk.getSections(), "sections");
        if (!chunk.getPos().contains(position) || level.isOutsideBuildHeight(y) || chunk.isOutsideBuildHeight(y)
                || chunk.getMinY() != level.getMinY() || chunk.getHeight() != level.getHeight()
                || index < 0 || index >= sections.length || sections.length != chunk.getSectionsCount()
                || chunk.getSectionsCount() != level.getSectionsCount() || level.getSectionIndex(y) != index
                || level.getSectionYFromSectionIndex(index) != sectionY
                || chunk.getSectionYFromSectionIndex(index) != sectionY
                || level.getSectionIndexFromSectionY(sectionY) != index
                || chunk.getSectionIndexFromSectionY(sectionY) != index
                || sections[index] == null || chunk.getSection(index) != sections[index]) {
            throw new IllegalStateException("Capture authoritative section association is invalid");
        }
        return sections[index];
    }

    private static IllegalStateException ownershipFailure(MinecraftRepresentationRuntimeAttachment attachment,
            MinecraftServerRepresentationRuntime root, String message) {
        var failure = new IllegalStateException(message);
        failOwnership(attachment, root, message, failure);
        return failure;
    }

    private record Ownership(MinecraftRepresentationRuntimeAttachment attachment,
            MinecraftServerRepresentationRuntime root, MinecraftServerLevelRepresentationRuntime runtime,
            MinecraftServerLevelAuthoritativeMutationObserver observer, ServerLevel level) {
        void healthy() {
            if (((MinecraftRepresentationRuntimeAccess) root.server()).mundozAntiXray$representationRuntimeAttachment()
                    != attachment || attachment.snapshot().operationalRoot().orElse(null) != root
                    || root.server() != level.getServer() || root.state() != MinecraftServerRepresentationRuntime.State.ACTIVE
                    || root.findLevel(level).orElse(null) != runtime || runtime.level() != level
                    || runtime.state() != MinecraftServerLevelRepresentationRuntime.State.ACTIVE
                    || observer == null || runtime.activeMutationObserver().orElse(null) != observer
                    || observer.state() != MinecraftServerLevelAuthoritativeMutationObserver.State.ACTIVE) {
                throw ownershipFailure(attachment, root, "Exact capture ownership is not healthy");
            }
        }

        void valid(Optional<WatchSnapshot> watch, LevelChunk candidate) {
            healthy();
            if (watch.isPresent()) {
                var snapshot = watch.orElseThrow();
                if (snapshot.validity() != WatchValidity.CURRENT
                        || snapshot.currentIdentity().isPresent() != snapshot.currentOccurrenceToken().isPresent()) {
                    throw poison(candidate, "Capture found invalidated/inconsistent occurrence continuity");
                }
            }
        }

        void requireRetained(Optional<WatchSnapshot> before, Optional<WatchSnapshot> after, LevelChunk candidate) {
            if (before.isPresent() && after.isEmpty()) {
                throw ownershipFailure(attachment, root, "Capture watch disappeared during validation");
            }
            if (before.isPresent() && after.isPresent()) {
                var previous = before.orElseThrow();
                var current = after.orElseThrow();
                if (previous.currentOccurrenceToken().isPresent()
                        && previous.currentOccurrenceToken().equals(current.currentOccurrenceToken())
                        && !previous.currentIdentity().equals(current.currentIdentity())) {
                    throw poison(candidate, "One capture occurrence token acquired inconsistent identities");
                }
            }
        }

        void agrees(Optional<WatchSnapshot> watch, Optional<BlockIdentity> identity, LevelChunk candidate) {
            if (watch.isPresent() && !watch.orElseThrow().currentIdentity().equals(identity)) {
                throw poison(candidate, "Stable capture watch disagrees with authoritative state");
            }
        }

        IllegalStateException poison(LevelChunk candidate, String message) {
            healthy();
            try {
                runtime.invalidateAndPoisonChunk(candidate.getPos());
            } catch (RuntimeException containmentFailure) {
                failOwnership(attachment, root, message, containmentFailure);
                throw containmentFailure;
            }
            healthy();
            return new IllegalStateException(message);
        }
    }
}
