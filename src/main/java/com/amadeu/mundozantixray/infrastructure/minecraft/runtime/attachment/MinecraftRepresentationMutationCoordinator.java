package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment;

import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftRepresentationRuntimeAttachment.State;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.mutation.MinecraftServerLevelAuthoritativeMutationObserver;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.mutation.MinecraftServerLevelAuthoritativeMutationObserver.ObservationResult;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftServerLevelRepresentationRuntime;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftServerRepresentationRuntime;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.mutation.MinecraftPistonMutationContext;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.revelation.MinecraftMutationRevelationAdmission;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.revelation.MinecraftStatelessRevelationRuntime;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Objects;
import java.util.function.Supplier;

import static com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftRepresentationRuntimeFailure.failOwnership;

/** Coordinates authoritative section writes and continuity; no output authority. */
public final class MinecraftRepresentationMutationCoordinator {
    private static final Logger LOGGER = LoggerFactory.getLogger("mundoz_antixray");

    /**
     * Executes the exact supplied section operation once. Context is captured before
     * vanilla can reuse a mutable position. Coordination completes before returning
     * to LevelChunk's callbacks, including callbacks that perform nested mutations.
     * The operation must contain only the wrapped section invocation.
     */
    public BlockState observeSectionWrite(
            LevelChunk candidate, BlockPos position, BlockState requestedState,
            Supplier<BlockState> original
    ) {
        return observeSectionWrite(candidate, position, requestedState, original, null);
    }

    /**
     * Explicit opt-in only: no production caller or installed pending-work owner.
     * Admission failures describe a completed write, never a failed vanilla operation.
     * The caller must not consume the piston marker before invoking this entry point.
     */
    public AdmittedWrite observeSectionWriteAndAdmit(
            LevelChunk candidate, BlockPos position, BlockState requestedState,
            Supplier<BlockState> original, MinecraftMutationRevelationAdmission admission
    ) {
        Objects.requireNonNull(candidate, "candidate");
        Objects.requireNonNull(original, "original");
        if (!(candidate.getLevel() instanceof ServerLevel level)
                || !(level.getServer() instanceof MinecraftRepresentationRuntimeAccess access)
                || !access.mundozAntiXray$isV2RepresentationAuthority()) {
            return new AdmittedWrite(original.get(), MinecraftMutationRevelationAdmission.Result.DISABLED);
        }
        Objects.requireNonNull(admission, "admission");
        boolean piston = MinecraftPistonMutationContext.consume(level, position);
        var attempt = new AdmissionAttempt(admission, piston);
        BlockState previous = observeSectionWrite(candidate, position, requestedState, original, attempt);
        return new AdmittedWrite(previous, attempt.result);
    }

    /** Production entry: same native operation/bookkeeping; ownership is created only for relevant admission. */
    public BlockState observeOperationalSectionWrite(LevelChunk candidate, BlockPos position,
            BlockState requestedState, Supplier<BlockState> original) {
        if (!(candidate.getLevel() instanceof ServerLevel level)
                || !(level.getServer() instanceof MinecraftRepresentationRuntimeAccess access)
                || !access.mundozAntiXray$isV2RepresentationAuthority()) return original.get();
        boolean piston = MinecraftPistonMutationContext.consume(level, position);
        return observeSectionWrite(candidate, position, requestedState, original, new AdmissionAttempt(null, piston));
    }

    public record AdmittedWrite(BlockState previousState, MinecraftMutationRevelationAdmission.Result admission) { }

    private static final class AdmissionAttempt {
        final MinecraftMutationRevelationAdmission admission;
        final boolean piston;
        MinecraftMutationRevelationAdmission.Result result = MinecraftMutationRevelationAdmission.Result.UNOBSERVED;

        AdmissionAttempt(MinecraftMutationRevelationAdmission admission, boolean piston) {
            this.admission = admission;
            this.piston = piston;
        }
    }

    private BlockState observeSectionWrite(
            LevelChunk candidate, BlockPos position, BlockState requestedState,
            Supplier<BlockState> original, AdmissionAttempt attempt
    ) {
        Objects.requireNonNull(candidate, "candidate");
        BlockPos immutablePosition = Objects.requireNonNull(position, "position").immutable();
        Level candidateLevel = candidate.getLevel();
        Objects.requireNonNull(requestedState, "requestedState");
        Objects.requireNonNull(original, "original");
        BlockState previousState;
        try {
            previousState = original.get();
        } catch (RuntimeException vanillaFailure) {
            // Storage may already have changed. Never invent a completed transition.
            try {
                ServerLevel level = eligibleLevel(candidateLevel, candidate, immutablePosition);
                if (level != null) {
                    coordinate(level, candidate, immutablePosition, null, null, vanillaFailure);
                }
            } catch (RuntimeException containmentFailure) {
                if (containmentFailure != vanillaFailure) {
                    vanillaFailure.addSuppressed(containmentFailure);
                }
            }
            throw vanillaFailure;
        }
        ServerLevel level = eligibleLevel(candidateLevel, candidate, immutablePosition);
        if (level != null) {
            Result observed = onAuthoritativeBlockTransition(level, candidate, immutablePosition, previousState, requestedState);
            if (attempt != null && (observed == Result.NO_STATE_CHANGE
                    || observed == Result.UNWATCHED || observed == Result.OBSERVED)) {
                attempt.result = attempt.admission == null
                        ? MinecraftStatelessRevelationRuntime.admitCurrent(candidate, immutablePosition,
                                previousState, requestedState, attempt.piston)
                        : attempt.admission.admit(candidate, immutablePosition,
                                previousState, requestedState, attempt.piston);
            }
        }
        return previousState;
    }

    /** Same non-loading admission for completed transitions and uncertain writes. */
    private static ServerLevel eligibleLevel(Level capturedLevel, LevelChunk candidate, BlockPos position) {
        if (!(capturedLevel instanceof ServerLevel level)) return null;
        MinecraftServer server = Objects.requireNonNull(level.getServer(), "level.server");
        if (!server.isSameThread()) {
            throw new IllegalStateException("Mutation observation must run on the server thread");
        }
        ChunkPos chunk = Objects.requireNonNull(candidate.getPos(), "candidate.position");
        if (candidate.getLevel() != level || !chunk.isValid() || !chunk.contains(position)) return null;
        if (level.getChunkSource().getChunkNow(chunk.x(), chunk.z()) != candidate) return null;
        return candidate.getFullStatus().isOrAfter(FullChunkStatus.FULL) ? level : null;
    }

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
        Objects.requireNonNull(previousState, "previousState");
        Objects.requireNonNull(newState, "newState");
        return coordinate(level, chunk, position, previousState, newState, null);
    }

    // A non-null uncertainty contains the original vanilla failure; no old/new
    // states exist in that case. Both inputs use the same ownership/failure policy.
    private Result coordinate(
            ServerLevel level, LevelChunk chunk, BlockPos position,
            BlockState previousState, BlockState newState, RuntimeException uncertainty
    ) {
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(chunk, "chunk");
        BlockPos immutablePosition = Objects.requireNonNull(position, "position").immutable();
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

            Result result;
            if (uncertainty != null) {
                runtime.invalidateAndPoisonChunk(chunkPosition);
                LOGGER.warn("Uncertain Minecraft section write; containing chunk {}", chunkPosition, uncertainty);
                result = Result.CHUNK_POISONED;
            } else {
                result = observe(runtime, observer, chunk, chunkPosition,
                        immutablePosition, previousState, newState);
            }
            requireHealthy(attachment, root, runtime, level, observer);
            return result;
        } catch (RuntimeException failure) {
            if (uncertainty != null && uncertainty != failure) uncertainty.addSuppressed(failure);
            failOwnership(attachment, root, "Representation mutation containment failed",
                    uncertainty != null ? uncertainty : failure);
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
