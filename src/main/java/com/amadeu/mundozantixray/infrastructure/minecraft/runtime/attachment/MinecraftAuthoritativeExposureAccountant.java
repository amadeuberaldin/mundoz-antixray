package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment;

import com.amadeu.mundozantixray.infrastructure.minecraft.adapter.BlockIdentityMapper;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftAuthoritativeBlockUpdateCaptureCoordinator.AuthoritativeBlockUpdateCapture;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.binding.MinecraftResidencySubjectBinder;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.binding.MinecraftResidencySubjectBinder.BoundCandidate;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.mutation.MinecraftServerLevelAuthoritativeMutationObserver;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftRepresentationResidency;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftRepresentationResidency.ProtectedState;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftServerLevelRepresentationRuntime;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftServerRepresentationRuntime;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.util.Objects;
import java.util.Optional;

import static com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftRepresentationRuntimeFailure.failOwnership;

/**
 * Disconnected recipient-local accounting for selected authoritative exposure.
 * Capture and accounting must share one uninterrupted server-thread operation:
 * no mutation, callbacks, yielding, task pumping, loading, scheduling, or delayed
 * reuse. Queries detect observed drift, not arbitrary reentrancy. No result is
 * durable output authority or evidence of correction handoff/client receipt.
 */
public final class MinecraftAuthoritativeExposureAccountant {
    public AccountingResult accountAuthoritativeExposure(
            AuthoritativeBlockUpdateCapture capture, ServerPlayer player,
            MinecraftRepresentationResidency expectedResidency, Optional<BoundCandidate> binding
    ) {
        Objects.requireNonNull(capture, "capture");
        Objects.requireNonNull(player, "player");
        Objects.requireNonNull(expectedResidency, "expectedResidency");
        Objects.requireNonNull(binding, "binding");
        var runtime = capture.origin();
        ServerLevel level = runtime.level();
        MinecraftServer server = Objects.requireNonNull(level.getServer(), "level.server");
        if (!server.isSameThread()) throw new IllegalStateException("Accounting requires the server thread");
        if (!(server instanceof MinecraftRepresentationRuntimeAccess access)) {
            throw new IllegalStateException("MinecraftServer runtime accessor is unavailable");
        }
        var attachment = Objects.requireNonNull(access.mundozAntiXray$representationRuntimeAttachment(), "attachment");
        var snapshot = attachment.snapshot();
        var root = snapshot.diagnosticRoot().orElse(null);
        if (root != null && root.server() != server) {
            throw new IllegalStateException("Accounting accessor supplied foreign server ownership");
        }
        if (root == null || snapshot.operationalRoot().orElse(null) != root) {
            throw ownershipFailure(attachment, root, "Capture accounting ownership is not operational");
        }
        var observer = runtime.activeMutationObserver().orElse(null);
        var ownership = new Ownership(attachment, root, runtime, observer, level, player, expectedResidency, capture);
        ownership.healthy();
        if (!expectedResidency.chunkPosition().contains(capture.position())) {
            throw new IllegalArgumentException("Capture is outside the expected residency chunk");
        }
        AccountingResult unavailable = ownership.recipient(null);
        if (unavailable != null) return unavailable;
        if (!capture.hasCurrentCandidate()) return Rejected.CANDIDATE_UNAVAILABLE;

        // The successful capture already proves tokenless means unprotected/air.
        // Never touch an old supplied subject or acquire one for this path.
        if (capture.occurrenceToken().isEmpty()) {
            ownership.requireCandidate();
            unavailable = ownership.recipient(null);
            if (unavailable != null) return unavailable;
            return Accounted.UNPROTECTED_NO_COMMITMENT;
        }

        ProtectedState components = ownership.components(null);
        if (binding.isEmpty()) {
            ownership.continuity(components);
            unavailable = ownership.recipient(components);
            return unavailable != null ? unavailable : Rejected.MISSING_BINDING;
        }
        BoundCandidate supplied = binding.orElseThrow();
        if (!capture.position().equals(supplied.authoritativePosition())
                || (capture.position().getX() & 15) != supplied.candidate().position().x()
                || (capture.position().getY() & 15) != supplied.candidate().position().y()
                || (capture.position().getZ() & 15) != supplied.candidate().position().z()) {
            throw new IllegalArgumentException("Binding does not describe the captured position");
        }
        unavailable = ownership.current(components, supplied);
        if (unavailable != null) return unavailable;
        ownership.agrees(supplied);

        // Revalidate after queries; retained components cannot bypass revocation.
        unavailable = ownership.current(components, supplied);
        if (unavailable != null) return unavailable;
        ownership.agrees(supplied);
        ownership.requireCandidate();
        unavailable = ownership.recipient(components);
        if (unavailable != null) return unavailable;
        components.disclosureLifecycle().commitVisibility(supplied.subject());
        return Accounted.PROTECTED_VISIBILITY_COMMITTED;
    }

    public sealed interface AccountingResult permits Accounted, Rejected {
    }

    /** Operation-local outcomes only; no output or correction completion is claimed. */
    public enum Accounted implements AccountingResult {
        PROTECTED_VISIBILITY_COMMITTED,
        UNPROTECTED_NO_COMMITMENT,
        /** Continuing terminal residency; independent authoritative correction remains outstanding work. */
        TERMINAL_VISIBLE_ONLY
    }

    /** Ordinary unsuccessful work only. Structural failures throw. */
    public enum Rejected implements AccountingResult {
        RESIDENCY_ENDED, MISSING_BINDING, STALE_BINDING, CANDIDATE_UNAVAILABLE
    }

    private static IllegalStateException ownershipFailure(MinecraftRepresentationRuntimeAttachment attachment,
            MinecraftServerRepresentationRuntime root, String message) {
        var failure = new IllegalStateException(message);
        failOwnership(attachment, root, message, failure);
        return failure;
    }

    private record Ownership(MinecraftRepresentationRuntimeAttachment attachment,
            MinecraftServerRepresentationRuntime root, MinecraftServerLevelRepresentationRuntime runtime,
            MinecraftServerLevelAuthoritativeMutationObserver observer, ServerLevel level, ServerPlayer player,
            MinecraftRepresentationResidency residency, AuthoritativeBlockUpdateCapture capture) {
        void healthy() {
            if (((MinecraftRepresentationRuntimeAccess) root.server()).mundozAntiXray$representationRuntimeAttachment()
                    != attachment || attachment.snapshot().operationalRoot().orElse(null) != root
                    || root.server() != level.getServer() || root.state() != MinecraftServerRepresentationRuntime.State.ACTIVE
                    || root.findLevel(level).orElse(null) != runtime || runtime.level() != level
                    || runtime.state() != MinecraftServerLevelRepresentationRuntime.State.ACTIVE
                    || observer == null || runtime.activeMutationObserver().orElse(null) != observer
                    || observer.state() != MinecraftServerLevelAuthoritativeMutationObserver.State.ACTIVE) {
                throw failure("Exact capture accounting ownership is not healthy");
            }
        }

        AccountingResult recipient(ProtectedState expected) {
            healthy();
            if (runtime.findResidency(player, residency.chunkPosition()).orElse(null) != residency) {
                if (residency.state() == MinecraftRepresentationResidency.State.CLOSED) return Rejected.RESIDENCY_ENDED;
                throw failure("Exact accounting residency is not owned");
            }
            if (player.level() != level) throw failure("Accounting player belongs to another exact level");
            if (residency.state() == MinecraftRepresentationResidency.State.VISIBLE_ONLY) {
                return Accounted.TERMINAL_VISIBLE_ONLY;
            }
            if (residency.state() != MinecraftRepresentationResidency.State.OPEN_PROTECTED) {
                throw failure("Accounting residency is unusable");
            }
            if (expected != null) components(expected);
            return null;
        }

        ProtectedState components(ProtectedState expected) {
            ProtectedState actual;
            try {
                actual = residency.protectedState().orElseThrow(() -> failure("Accounting protected state is absent"));
            } catch (NullPointerException missingComponent) {
                // ProtectedState rejects null owned components. This narrow invariant
                // failure revokes ownership; collaborator/query failures are not caught.
                failOwnership(attachment, root, "Accounting protected component is missing", missingComponent);
                throw missingComponent;
            }
            if (expected != null && (actual.subjectBinder() != expected.subjectBinder()
                    || actual.disclosureLifecycle() != expected.disclosureLifecycle())) {
                throw failure("Accounting protected components changed");
            }
            if (actual.subjectBinder().state() != MinecraftResidencySubjectBinder.State.OPEN) {
                throw failure("Accounting binder is unusable");
            }
            return actual;
        }

        void continuity(ProtectedState expected) {
            var problem = expected.subjectBinder().continuityFailure();
            if (problem.isPresent()) {
                if (problem.orElseThrow() == MinecraftResidencySubjectBinder.BindingFailureReason.TRACKER_INVALIDATED) {
                    throw poison("Accounting found invalidated occurrence continuity");
                }
                throw failure("Accounting owned occurrence evidence is untrustworthy: " + problem.orElseThrow());
            }
        }

        AccountingResult current(ProtectedState expected, BoundCandidate binding) {
            var unavailable = recipient(expected);
            if (unavailable != null) return unavailable;
            continuity(expected);
            unavailable = recipient(expected);
            if (unavailable != null) return unavailable;
            boolean current = expected.subjectBinder().isCurrentBinding(binding);
            unavailable = recipient(expected);
            if (unavailable != null) return unavailable;
            continuity(expected);
            unavailable = recipient(expected);
            if (unavailable != null) return unavailable;
            return current ? null : Rejected.STALE_BINDING;
        }

        void agrees(BoundCandidate binding) {
            if (binding.occurrenceToken() != capture.occurrenceToken().orElseThrow()
                    || binding.candidate().blockIdentity() != BlockIdentityMapper.map(capture.state()).orElse(null)) {
                throw poison("Current binding contradicts authoritative capture occurrence/identity");
            }
        }

        void requireCandidate() {
            if (!capture.hasCurrentCandidate()) throw poison("Authoritative capture candidate continuity changed during accounting");
        }

        IllegalStateException failure(String message) {
            return ownershipFailure(attachment, root, message);
        }

        IllegalStateException poison(String message) {
            healthy();
            try {
                runtime.invalidateAndPoisonChunk(residency.chunkPosition());
            } catch (RuntimeException containmentFailure) {
                failOwnership(attachment, root, message, containmentFailure);
                throw containmentFailure;
            }
            healthy();
            return new IllegalStateException(message);
        }
    }
}
