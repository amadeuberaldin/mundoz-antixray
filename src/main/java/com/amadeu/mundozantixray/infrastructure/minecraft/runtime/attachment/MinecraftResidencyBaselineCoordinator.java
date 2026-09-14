package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment;

import com.amadeu.mundozantixray.application.protection.ProtectionEvaluationService;
import com.amadeu.mundozantixray.domain.protection.DefaultBlockProtectionRule;
import com.amadeu.mundozantixray.domain.protection.DefaultProtectionPolicy;
import com.amadeu.mundozantixray.infrastructure.minecraft.adapter.MinecraftProtectedSectionCandidateInventory;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.binding.MinecraftResidencySubjectBinder;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.binding.MinecraftResidencySubjectBinder.BindingFailure;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.binding.MinecraftResidencySubjectBinder.BindingFailureReason;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.binding.MinecraftResidencySubjectBinder.BindingSuccess;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.binding.MinecraftResidencySubjectBinder.BoundCandidate;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.mutation.MinecraftServerLevelAuthoritativeMutationObserver;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftRepresentationResidency;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftRepresentationResidency.ProtectedState;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftServerLevelRepresentationRuntime;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftServerRepresentationRuntime;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import static com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftRepresentationRuntimeFailure.failOwnership;

/**
 * Synchronous, read-only baseline acquisition for existing residencies at pre-send.
 * Baseline completion grants no output authority. Inventory/protection collaborators must not mutate the
 * world, yield, pump tasks, or invoke callbacks. Final checks reject observed drift;
 * they do not make arbitrary reentrant world mutation safe.
 */
public final class MinecraftResidencyBaselineCoordinator {
    private final MinecraftProtectedSectionCandidateInventory inventory;

    public MinecraftResidencyBaselineCoordinator() {
        this(new MinecraftProtectedSectionCandidateInventory(new ProtectionEvaluationService(
                new DefaultProtectionPolicy(new DefaultBlockProtectionRule()))));
    }

    public MinecraftResidencyBaselineCoordinator(MinecraftProtectedSectionCandidateInventory inventory) {
        this.inventory = Objects.requireNonNull(inventory, "inventory");
    }

    public Result ensureBaseline(ServerLevel level, ServerPlayer player,
                                 MinecraftRepresentationResidency expected, LevelChunk candidate) {
        Objects.requireNonNull(expected, "expected");
        return ensureExistingBaseline(level, player, expected, candidate);
    }

    /** Resolves only existing ownership, using the same guarded admission and acquisition path. */
    public Result ensureBaseline(ServerLevel level, ServerPlayer player, LevelChunk candidate) {
        return ensureExistingBaseline(level, player, null, candidate);
    }

    private Result ensureExistingBaseline(ServerLevel level, ServerPlayer player,
                                          MinecraftRepresentationResidency expected, LevelChunk candidate) {
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(player, "player");
        Objects.requireNonNull(candidate, "candidate");
        MinecraftServer server = Objects.requireNonNull(level.getServer(), "level.server");
        if (!server.isSameThread()) throw new IllegalStateException("Baseline requires the server thread");
        if (!(server instanceof MinecraftRepresentationRuntimeAccess access)) {
            throw new IllegalStateException("MinecraftServer runtime accessor is unavailable");
        }
        var attachment = Objects.requireNonNull(access.mundozAntiXray$representationRuntimeAttachment(),
                "attachment");
        var snapshot = attachment.snapshot();
        var root = snapshot.diagnosticRoot().orElse(null);
        if (root != null && root.server() != server) {
            throw new IllegalStateException("Baseline accessor supplied foreign server ownership");
        }
        try {
            if (snapshot.state() == MinecraftRepresentationRuntimeAttachment.State.INACTIVE) return Result.INACTIVE;
            if (snapshot.state() == MinecraftRepresentationRuntimeAttachment.State.STOPPED) return Result.OWNERSHIP_REVOKED;
            if (snapshot.state() == MinecraftRepresentationRuntimeAttachment.State.FAILED
                    || snapshot.state() == MinecraftRepresentationRuntimeAttachment.State.STOPPING) {
                if (snapshot.state() == MinecraftRepresentationRuntimeAttachment.State.FAILED
                        && root != null && root.state() == MinecraftServerRepresentationRuntime.State.ACTIVE) {
                    failOwnership(attachment, root, "Baseline found failed attachment ownership", null);
                }
                return Result.OWNERSHIP_REVOKED;
            }
            if (root == null) throw new IllegalStateException("Baseline root is absent");
            var runtime = root.findLevel(level)
                    .orElseThrow(() -> new IllegalStateException("Exact baseline level is absent"));
            requireHealthy(attachment, root, runtime, level);
            requirePlayer(player, level, server);
            ChunkPos chunk = expected == null ? candidate.getPos() : expected.chunkPosition();
            var residency = runtime.findResidency(player, chunk)
                    .orElseThrow(() -> new IllegalStateException("Existing baseline residency is absent"));
            if (expected != null && residency != expected) {
                throw new IllegalStateException("Expected baseline residency is not exactly owned");
            }
            if (residency.state() == MinecraftRepresentationResidency.State.VISIBLE_ONLY) return Result.VISIBLE_ONLY;
            ProtectedState protectedState = residency.protectedState()
                    .orElseThrow(() -> new IllegalStateException("Baseline protected state is unavailable"));
            var binder = protectedState.subjectBinder();
            if (binder.state() != MinecraftResidencySubjectBinder.State.OPEN) {
                throw new IllegalStateException("Baseline binder is unusable");
            }
            if (candidate.getLevel() != level || !chunk.equals(candidate.getPos())) {
                throw new IllegalArgumentException("Baseline candidate belongs to another level/chunk");
            }
            if (!live(level, chunk, candidate)) return Result.NOT_READY;
            if (residency.baselineComplete()) return Result.ALREADY_COMPLETE;
            if (!runtime.beginBaseline(player, residency, protectedState)) return Result.IN_PROGRESS;
            try {
                return acquire(attachment, root, runtime, level, player, residency, protectedState, candidate);
            } finally {
                runtime.endBaseline(player, residency);
            }
        } catch (RuntimeException failure) {
            failOwnership(attachment, root, "Representation baseline ownership failed", failure);
            return Result.OWNERSHIP_REVOKED;
        }
    }

    private Result acquire(MinecraftRepresentationRuntimeAttachment attachment,
                           MinecraftServerRepresentationRuntime root,
                           MinecraftServerLevelRepresentationRuntime runtime,
                           ServerLevel level, ServerPlayer player, MinecraftRepresentationResidency residency,
                           ProtectedState protectedState, LevelChunk candidate) {
        ChunkPos chunk = residency.chunkPosition();
        Layout layout;
        try {
            layout = layout(level, candidate);
        } catch (RuntimeException malformedLayout) {
            return poison(attachment, root, runtime, level, chunk);
        }
        List<BoundCandidate> acquired = new ArrayList<>();
        var binder = protectedState.subjectBinder();
        for (int index = 0; index < layout.sections.length; index++) {
            try {
                var candidates = inventory.inventory(layout.sections[index]);
                Result interrupted = validateAttempt(attachment, root, runtime, level, player,
                        residency, protectedState, candidate, layout);
                if (interrupted != null) return interrupted;
                var result = binder.bindCompleteInventory(layout.minSectionY + index, candidates);
                if (result instanceof BindingFailure failure) {
                    return containBindingFailure(failure.reason(), attachment, root, runtime, level, chunk);
                }
                acquired.addAll(((BindingSuccess) result).candidates());
            } catch (RuntimeException setupFailure) {
                // Locality is proven only after rechecking ownership, live layout,
                // shared watch continuity/accounting, and all earlier snapshots.
                Result interrupted = validateAttempt(attachment, root, runtime, level, player,
                        residency, protectedState, candidate, layout);
                if (interrupted != null) return interrupted;
                var continuityFailure = binder.continuityFailure();
                if (continuityFailure.isPresent()) {
                    return containBindingFailure(continuityFailure.orElseThrow(),
                            attachment, root, runtime, level, chunk);
                }
                if (!current(binder, acquired)) return poison(attachment, root, runtime, level, chunk);
                runtime.containBaselineSetupFailure(player, residency);
                requireHealthy(attachment, root, runtime, level);
                return Result.VISIBLE_ONLY;
            }
        }
        Result interrupted = validateAttempt(attachment, root, runtime, level, player,
                residency, protectedState, candidate, layout);
        if (interrupted != null) return interrupted;
        var continuityFailure = binder.continuityFailure();
        if (continuityFailure.isPresent()) {
            return containBindingFailure(continuityFailure.orElseThrow(), attachment, root, runtime, level, chunk);
        }
        if (!current(binder, acquired)) return poison(attachment, root, runtime, level, chunk);
        // A query collaborator may itself have revoked ownership. Never publish
        // merely because a stale local ProtectedState still exists.
        interrupted = validateAttempt(attachment, root, runtime, level, player,
                residency, protectedState, candidate, layout);
        if (interrupted != null) return interrupted;
        runtime.publishBaseline(player, residency, protectedState);
        return Result.COMPLETE;
    }

    private static boolean current(MinecraftResidencySubjectBinder binder, List<BoundCandidate> snapshots) {
        for (BoundCandidate snapshot : snapshots) {
            if (!binder.isCurrentBinding(snapshot)) return false;
        }
        return true;
    }

    private static Result validateAttempt(MinecraftRepresentationRuntimeAttachment attachment,
                                          MinecraftServerRepresentationRuntime root,
                                          MinecraftServerLevelRepresentationRuntime runtime,
                                          ServerLevel level, ServerPlayer player,
                                          MinecraftRepresentationResidency residency,
                                          ProtectedState expected, LevelChunk candidate, Layout captured) {
        requireHealthy(attachment, root, runtime, level);
        requirePlayer(player, level, root.server());
        if (runtime.findResidency(player, residency.chunkPosition()).orElse(null) != residency) {
            if (residency.state() == MinecraftRepresentationResidency.State.CLOSED) return Result.RESIDENCY_ENDED;
            throw new IllegalStateException("Baseline residency ownership changed");
        }
        if (residency.state() == MinecraftRepresentationResidency.State.VISIBLE_ONLY) return Result.VISIBLE_ONLY;
        var actual = residency.protectedState().orElseThrow();
        if (actual.subjectBinder() != expected.subjectBinder()
                || actual.disclosureLifecycle() != expected.disclosureLifecycle()) {
            throw new IllegalStateException("Baseline protected components changed");
        }
        if (expected.subjectBinder().state() != MinecraftResidencySubjectBinder.State.OPEN) {
            var failure = expected.subjectBinder().continuityFailure().orElse(BindingFailureReason.BINDER_UNUSABLE);
            return containBindingFailure(failure, attachment, root, runtime, level, residency.chunkPosition());
        }
        boolean associated;
        try {
            associated = live(level, residency.chunkPosition(), candidate) && captured.matches(layout(level, candidate));
        } catch (RuntimeException invalidLayout) {
            associated = false;
        }
        if (!associated) return poison(attachment, root, runtime, level, residency.chunkPosition());
        requireHealthy(attachment, root, runtime, level);
        return null;
    }

    private static Result containBindingFailure(BindingFailureReason reason,
                                                MinecraftRepresentationRuntimeAttachment attachment,
                                                MinecraftServerRepresentationRuntime root,
                                                MinecraftServerLevelRepresentationRuntime runtime,
                                                ServerLevel level, ChunkPos chunk) {
        return switch (reason) {
            case STALE_CANDIDATE, TRACKER_INVALIDATED -> poison(attachment, root, runtime, level, chunk);
            case BINDER_UNUSABLE, OWNED_WATCH_MISSING, ROLLBACK_FAILED ->
                    throw new IllegalStateException("Baseline acquisition accounting is untrustworthy: " + reason);
        };
    }

    private static Result poison(MinecraftRepresentationRuntimeAttachment attachment,
                                 MinecraftServerRepresentationRuntime root,
                                 MinecraftServerLevelRepresentationRuntime runtime, ServerLevel level, ChunkPos chunk) {
        requireHealthy(attachment, root, runtime, level);
        runtime.invalidateAndPoisonChunk(chunk);
        requireHealthy(attachment, root, runtime, level);
        return Result.CHUNK_POISONED;
    }

    private static void requirePlayer(ServerPlayer player, ServerLevel level, MinecraftServer server) {
        if (player.level() != level || player.level().getServer() != server) {
            throw new IllegalArgumentException("Baseline player belongs to another exact server/level");
        }
    }

    private static void requireHealthy(MinecraftRepresentationRuntimeAttachment attachment,
                                       MinecraftServerRepresentationRuntime root,
                                       MinecraftServerLevelRepresentationRuntime runtime, ServerLevel level) {
        if (attachment.snapshot().operationalRoot().orElse(null) != root
                || root.server() != level.getServer()
                || root.state() != MinecraftServerRepresentationRuntime.State.ACTIVE
                || root.findLevel(level).orElse(null) != runtime || runtime.level() != level
                || runtime.state() != MinecraftServerLevelRepresentationRuntime.State.ACTIVE
                || runtime.activeMutationObserver().orElseThrow().state()
                != MinecraftServerLevelAuthoritativeMutationObserver.State.ACTIVE) {
            throw new IllegalStateException("Exact baseline ownership is not healthy");
        }
    }

    private static boolean live(ServerLevel level, ChunkPos chunk, LevelChunk candidate) {
        return candidate.getLevel() == level && chunk.equals(candidate.getPos())
                && level.getChunkSource().getChunkNow(chunk.x(), chunk.z()) == candidate
                && candidate.getFullStatus().isOrAfter(FullChunkStatus.FULL);
    }

    private static Layout layout(ServerLevel level, LevelChunk chunk) {
        int minY = level.getMinY();
        int height = level.getHeight();
        long endY = (long) minY + height;
        int count = level.getSectionsCount();
        if (height <= 0 || (minY & 15) != 0 || (height & 15) != 0
                || endY > Integer.MAX_VALUE || count != height / 16
                || chunk.getMinY() != minY || chunk.getHeight() != height
                || chunk.getSectionsCount() != count) {
            throw new IllegalArgumentException("Inconsistent authoritative vertical layout");
        }
        LevelChunkSection[] sections = Objects.requireNonNull(chunk.getSections(), "sections").clone();
        if (sections.length != count) throw new IllegalArgumentException("Incomplete section array");
        int minSectionY = minY >> 4;
        if (level.getMinSectionY() != minSectionY || chunk.getMinSectionY() != minSectionY
                || level.getMaxSectionY() != minSectionY + count - 1
                || chunk.getMaxSectionY() != minSectionY + count - 1
                || level.getMaxY() != endY - 1 || chunk.getMaxY() != endY - 1) {
            throw new IllegalArgumentException("Inconsistent vertical boundaries");
        }
        for (int index = 0; index < count; index++) {
            Objects.requireNonNull(sections[index], "section");
            int sectionY = minSectionY + index;
            validateSection(level, index, sectionY);
            validateSection(chunk, index, sectionY);
            if (chunk.getSection(index) != sections[index]) {
                throw new IllegalArgumentException("Inconsistent section slot association");
            }
        }
        return new Layout(minSectionY, sections);
    }

    private static void validateSection(LevelHeightAccessor layout, int index, int sectionY) {
        int firstY = sectionY * 16;
        if (layout.getSectionYFromSectionIndex(index) != sectionY
                || layout.getSectionIndexFromSectionY(sectionY) != index
                || layout.getSectionIndex(firstY) != index || layout.getSectionIndex(firstY + 15) != index
                || layout.isOutsideBuildHeight(firstY) || layout.isOutsideBuildHeight(firstY + 15)) {
            throw new IllegalArgumentException("Invalid absolute section mapping");
        }
    }

    private record Layout(int minSectionY, LevelChunkSection[] sections) {
        boolean matches(Layout other) {
            if (minSectionY != other.minSectionY || sections.length != other.sections.length) return false;
            for (int index = 0; index < sections.length; index++) {
                if (sections[index] != other.sections[index]) return false;
            }
            return true;
        }
    }

    /** Internal outcomes only. COMPLETE is historical coverage, never output approval. */
    public enum Result {
        COMPLETE, ALREADY_COMPLETE, NOT_READY, IN_PROGRESS, INACTIVE,
        VISIBLE_ONLY, RESIDENCY_ENDED, CHUNK_POISONED, OWNERSHIP_REVOKED
    }
}
