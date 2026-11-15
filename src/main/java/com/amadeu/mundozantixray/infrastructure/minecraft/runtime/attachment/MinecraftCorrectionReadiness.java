package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment;

import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.binding.MinecraftResidencySubjectBinder;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.mutation.MinecraftServerLevelAuthoritativeMutationObserver;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftRepresentationResidency;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftServerLevelRepresentationRuntime;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftServerRepresentationRuntime;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.level.chunk.LevelChunk;

import java.util.Objects;

import static com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftRepresentationRuntimeFailure.failOwnership;

/** Non-loading correction admission. No result authorizes protected or terminal output. */
final class MinecraftCorrectionReadiness {
    private final MinecraftServerLevelRepresentationRuntime runtime;

    MinecraftCorrectionReadiness(MinecraftServerLevelRepresentationRuntime runtime) {
        this.runtime = Objects.requireNonNull(runtime, "runtime");
    }

    void healthy() {
        ownership();
    }

    boolean current(ServerPlayer player, MinecraftRepresentationResidency expected) {
        Ownership owner = ownership();
        return current(owner, player, expected);
    }

    boolean currentAttempt(ServerPlayer player, MinecraftRepresentationResidency expected,
                           MinecraftRepresentationResidency.CorrectionAttempt attempt) {
        return current(player, expected) && runtime.isCurrentCorrectionAttempt(player, expected, attempt);
    }

    Result check(ServerPlayer player, MinecraftRepresentationResidency expected) {
        Ownership owner = ownership();
        if (!current(owner, player, expected)) return Result.ENDED;
        var components = protectedComponents(owner, expected);
        if (expected.state() == MinecraftRepresentationResidency.State.OPEN_PROTECTED
                && (components == null || components.subjectBinder().state() != MinecraftResidencySubjectBinder.State.OPEN)) {
            throw owner.failure("Correction OPEN ownership is unusable");
        }
        var listener = player.connection;
        if (player.hasDisconnected()) return finish(owner, player, expected, components, listener, Result.CONNECTION_UNAVAILABLE);
        if (listener == null || listener.player != player) throw owner.failure("Correction listener association is invalid");
        if (!listener.isAcceptingMessages()) return finish(owner, player, expected, components, listener, Result.CONNECTION_UNAVAILABLE);
        var level = runtime.level();
        var position = expected.chunkPosition();
        var candidate = level.getChunkSource().getChunkNow(position.x(), position.z());
        if (candidate == null) return finish(owner, player, expected, components, listener, Result.CHUNK_UNAVAILABLE);
        if (candidate.getLevel() != level || !position.equals(candidate.getPos())) {
            throw owner.failure("Correction lookup supplied foreign chunk association");
        }
        boolean live = candidate.getFullStatus().isOrAfter(FullChunkStatus.FULL)
                && level.getChunkSource().getChunkNow(position.x(), position.z()) == candidate
                && candidate.getFullStatus().isOrAfter(FullChunkStatus.FULL);
        Result result = player.hasDisconnected() || !listener.isAcceptingMessages() ? Result.CONNECTION_UNAVAILABLE
                : live ? Result.READY : Result.CHUNK_UNAVAILABLE;
        return finish(owner, player, expected, components, listener, result);
    }

    MinecraftRepresentationResidency.ProtectedState components(MinecraftRepresentationResidency residency) {
        return protectedComponents(ownership(), residency);
    }

    void requireComponents(MinecraftRepresentationResidency residency,
                           MinecraftRepresentationResidency.ProtectedState expected) {
        var owner = ownership();
        var actual = protectedComponents(owner, residency);
        if (actual == null || expected == null || actual.subjectBinder() != expected.subjectBinder()
                || actual.disclosureLifecycle() != expected.disclosureLifecycle()) {
            throw owner.failure("Correction protected components changed before output");
        }
    }

    void requireContinuity(MinecraftRepresentationResidency residency,
                           MinecraftRepresentationResidency.ProtectedState components) {
        var owner = ownership();
        var problem = components.subjectBinder().continuityFailure();
        owner.verify();
        if (problem.isEmpty()) return;
        if (problem.orElseThrow() != MinecraftResidencySubjectBinder.BindingFailureReason.TRACKER_INVALIDATED) {
            throw owner.failure("Correction owned occurrence evidence is untrustworthy: " + problem.orElseThrow());
        }
        // Same chunk-containment contract as exposure accounting. A missing owned watch
        // must be detected even when capture would otherwise return UNWATCHED_PROTECTED.
        try {
            runtime.invalidateAndPoisonChunk(residency.chunkPosition());
        } catch (RuntimeException failure) {
            failOwnership(owner.attachment, owner.root, "Correction continuity containment failed", failure);
            throw failure;
        }
        owner.verify();
        throw new IllegalStateException("Correction found invalidated occurrence continuity");
    }

    void requireListener(ServerPlayer player, ServerGamePacketListenerImpl expected) {
        var owner = ownership();
        if (player.connection != expected || expected == null || expected.player != player) {
            throw owner.failure("Correction listener was replaced");
        }
    }

    void requireCandidateAssociation(LevelChunk candidate,
                                     MinecraftRepresentationResidency residency) {
        var owner = ownership();
        if (candidate.getLevel() != runtime.level() || !candidate.getPos().equals(residency.chunkPosition())) {
            throw owner.failure("Correction candidate association changed");
        }
    }

    private Result finish(Ownership owner, ServerPlayer player, MinecraftRepresentationResidency expected,
                          MinecraftRepresentationResidency.ProtectedState components,
                          ServerGamePacketListenerImpl listener, Result result) {
        if (!current(owner, player, expected)) return Result.ENDED;
        var actual = protectedComponents(owner, expected);
        if (expected.state() == MinecraftRepresentationResidency.State.OPEN_PROTECTED
                && (components == null || actual == null || actual.subjectBinder() != components.subjectBinder()
                || actual.disclosureLifecycle() != components.disclosureLifecycle()
                || actual.subjectBinder().state() != MinecraftResidencySubjectBinder.State.OPEN)) {
            throw owner.failure("Correction protected components changed");
        }
        if (player.connection != listener || (listener != null && listener.player != player)) {
            throw owner.failure("Correction listener was replaced");
        }
        owner.verify();
        return result;
    }

    private MinecraftRepresentationResidency.ProtectedState protectedComponents(
            Ownership owner, MinecraftRepresentationResidency expected) {
        try {
            return expected.protectedState().orElse(null);
        } catch (NullPointerException missingComponent) {
            failOwnership(owner.attachment, owner.root, "Correction protected component is missing", missingComponent);
            throw missingComponent;
        }
    }

    private boolean current(Ownership owner, ServerPlayer player, MinecraftRepresentationResidency expected) {
        Objects.requireNonNull(player, "player");
        Objects.requireNonNull(expected, "expected");
        owner.verify();
        if (expected.correctionSummary().scope() == MinecraftRepresentationResidency.CorrectionObligation.Scope.ENDED) {
            return false;
        }
        if (runtime.findResidency(player, expected.chunkPosition()).orElse(null) != expected) {
            throw owner.failure("Correction residency ownership was replaced or disappeared");
        }
        if (player.level() != runtime.level()) throw owner.failure("Correction player belongs to another level");
        if (expected.state() != MinecraftRepresentationResidency.State.OPEN_PROTECTED
                && expected.state() != MinecraftRepresentationResidency.State.VISIBLE_ONLY) {
            throw owner.failure("Correction residency is unusable");
        }
        return true;
    }

    private Ownership ownership() {
        runtime.requireCorrectionServerThread();
        var level = runtime.level();
        var server = Objects.requireNonNull(level.getServer(), "level.server");
        if (!(server instanceof MinecraftRepresentationRuntimeAccess access)) {
            throw new IllegalStateException("MinecraftServer runtime accessor is unavailable");
        }
        var attachment = Objects.requireNonNull(access.mundozAntiXray$representationRuntimeAttachment(), "attachment");
        var snapshot = attachment.snapshot();
        var root = snapshot.diagnosticRoot().orElse(null);
        if (root != null && root.server() != server) throw new IllegalStateException("Foreign correction server ownership");
        var observer = runtime.activeMutationObserver().orElse(null);
        var owner = new Ownership(attachment, root, observer);
        owner.verify();
        return owner;
    }

    private final class Ownership {
        private final MinecraftRepresentationRuntimeAttachment attachment;
        private final MinecraftServerRepresentationRuntime root;
        private final MinecraftServerLevelAuthoritativeMutationObserver observer;

        private Ownership(MinecraftRepresentationRuntimeAttachment attachment, MinecraftServerRepresentationRuntime root,
                          MinecraftServerLevelAuthoritativeMutationObserver observer) {
            this.attachment = attachment;
            this.root = root;
            this.observer = observer;
        }

        private void verify() {
            if (root == null || attachment.snapshot().operationalRoot().orElse(null) != root
                    || !(root.server() instanceof MinecraftRepresentationRuntimeAccess access)
                    || access.mundozAntiXray$representationRuntimeAttachment() != attachment
                    || root.server() != runtime.level().getServer()
                    || root.state() != MinecraftServerRepresentationRuntime.State.ACTIVE
                    || root.findLevel(runtime.level()).orElse(null) != runtime
                    || runtime.state() != MinecraftServerLevelRepresentationRuntime.State.ACTIVE
                    || observer == null || runtime.activeMutationObserver().orElse(null) != observer
                    || observer.state() != MinecraftServerLevelAuthoritativeMutationObserver.State.ACTIVE) {
                throw failure("Exact correction ownership is not healthy");
            }
        }

        private IllegalStateException failure(String message) {
            var failure = new IllegalStateException(message);
            failOwnership(attachment, root, message, failure);
            return failure;
        }
    }

    enum Result { READY, ENDED, CONNECTION_UNAVAILABLE, CHUNK_UNAVAILABLE }
}
