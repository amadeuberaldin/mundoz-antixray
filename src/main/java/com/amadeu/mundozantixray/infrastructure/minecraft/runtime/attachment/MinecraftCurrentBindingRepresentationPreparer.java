package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment;

import com.amadeu.mundozantixray.application.observation.ObservationPathEvaluationService;
import com.amadeu.mundozantixray.application.protection.ProtectionEvaluationService;
import com.amadeu.mundozantixray.application.replacement.ReplacementEvaluationService;
import com.amadeu.mundozantixray.application.reveal.RevealCoordinationService;
import com.amadeu.mundozantixray.domain.policy.DefaultObservationPolicy;
import com.amadeu.mundozantixray.domain.protection.DefaultBlockProtectionRule;
import com.amadeu.mundozantixray.domain.protection.DefaultProtectionPolicy;
import com.amadeu.mundozantixray.domain.replacement.DefaultReplacementPolicy;
import com.amadeu.mundozantixray.domain.reveal.DefaultRevealPolicy;
import com.amadeu.mundozantixray.domain.service.ObservationEvaluationService;
import com.amadeu.mundozantixray.infrastructure.minecraft.adapter.BlockIdentityMapper;
import com.amadeu.mundozantixray.infrastructure.minecraft.adapter.BlockPositionMapper;
import com.amadeu.mundozantixray.infrastructure.minecraft.adapter.MinecraftBlockRepresentationResolver;
import com.amadeu.mundozantixray.infrastructure.minecraft.adapter.MinecraftDesiredBlockStateMapper;
import com.amadeu.mundozantixray.infrastructure.minecraft.adapter.MinecraftObservationPathClassifier;
import com.amadeu.mundozantixray.infrastructure.minecraft.adapter.MinecraftObservationPathCollector;
import com.amadeu.mundozantixray.infrastructure.minecraft.adapter.MinecraftObservationTargetSampler;
import com.amadeu.mundozantixray.infrastructure.minecraft.adapter.MinecraftSectionReplacementCandidateSource;
import com.amadeu.mundozantixray.infrastructure.minecraft.adapter.MinecraftSectionBlockRepresentation;
import com.amadeu.mundozantixray.infrastructure.minecraft.adapter.ReplacementContextMapper;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.binding.MinecraftResidencySubjectBinder;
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
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;

import java.util.Objects;
import java.util.Optional;

import static com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftRepresentationRuntimeFailure.failOwnership;

/**
 * Disconnected, synchronous preparation for an already-established binding.
 * Collaborators must be read-only and non-reentrant: no world mutation, loading,
 * yielding, task pumping, scheduling, or output. End checks reject observed drift;
 * they cannot make arbitrary reentrant world mutation safe.
 *
 * <p>A present result is ephemeral operation-local evidence, never output authorization,
 * durable freshness, delivery evidence, or disclosure commitment. A synchronous
 * delivery consumer must recompute preparation for every attempt.
 * Empty denotes only ordinary stale/unavailable work; structural failures escape.</p>
 */
public final class MinecraftCurrentBindingRepresentationPreparer {
    private final MinecraftObservationPathCollector observationCollector;
    private final ObservationPathEvaluationService observationEvaluation;
    private final MinecraftSectionReplacementCandidateSource replacementCandidates;
    private final ReplacementContextMapper replacementContextMapper;
    private final RevealCoordinationService revealCoordination;
    private final MinecraftBlockRepresentationResolver resolver;

    public MinecraftCurrentBindingRepresentationPreparer() {
        this(new MinecraftObservationPathCollector(new MinecraftObservationTargetSampler(),
                        new MinecraftObservationPathClassifier()),
                new ObservationPathEvaluationService(new ObservationEvaluationService(new DefaultObservationPolicy())),
                new MinecraftSectionReplacementCandidateSource(), new ReplacementContextMapper(),
                new RevealCoordinationService(new ProtectionEvaluationService(
                        new DefaultProtectionPolicy(new DefaultBlockProtectionRule())),
                        new DefaultRevealPolicy(), new ReplacementEvaluationService(new DefaultReplacementPolicy())),
                new MinecraftBlockRepresentationResolver(new MinecraftDesiredBlockStateMapper()));
    }

    public MinecraftCurrentBindingRepresentationPreparer(
            MinecraftObservationPathCollector observationCollector,
            ObservationPathEvaluationService observationEvaluation,
            MinecraftSectionReplacementCandidateSource replacementCandidates,
            ReplacementContextMapper replacementContextMapper,
            RevealCoordinationService revealCoordination,
            MinecraftBlockRepresentationResolver resolver
    ) {
        this.observationCollector = Objects.requireNonNull(observationCollector, "observationCollector");
        this.observationEvaluation = Objects.requireNonNull(observationEvaluation, "observationEvaluation");
        this.replacementCandidates = Objects.requireNonNull(replacementCandidates, "replacementCandidates");
        this.replacementContextMapper = Objects.requireNonNull(replacementContextMapper, "replacementContextMapper");
        this.revealCoordination = Objects.requireNonNull(revealCoordination, "revealCoordination");
        this.resolver = Objects.requireNonNull(resolver, "resolver");
    }

    public Optional<PreparedRepresentation> prepare(
            ServerLevel level, ServerPlayer player, MinecraftRepresentationResidency expectedResidency,
            LevelChunk candidate, BoundCandidate binding
    ) {
        return prepareDecision(level, player, expectedResidency, candidate, binding)
                .map(PreparedDecision::position);
    }

    /** Same current decision, retained for synchronous complete-section composition only. */
    Optional<MinecraftSectionBlockRepresentation> prepareSectionRepresentation(
            ServerLevel level, ServerPlayer player, MinecraftRepresentationResidency expectedResidency,
            LevelChunk candidate, BoundCandidate binding
    ) {
        return prepareDecision(level, player, expectedResidency, candidate, binding)
                .map(PreparedDecision::section);
    }

    private Optional<PreparedDecision> prepareDecision(
            ServerLevel level, ServerPlayer player, MinecraftRepresentationResidency expectedResidency,
            LevelChunk candidate, BoundCandidate binding
    ) {
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(player, "player");
        Objects.requireNonNull(expectedResidency, "expectedResidency");
        Objects.requireNonNull(candidate, "candidate");
        Objects.requireNonNull(binding, "binding");
        MinecraftServer server = Objects.requireNonNull(level.getServer(), "level.server");
        if (!server.isSameThread()) throw new IllegalStateException("Preparation requires the server thread");
        if (!(server instanceof MinecraftRepresentationRuntimeAccess access)) {
            throw new IllegalStateException("MinecraftServer runtime accessor is unavailable");
        }
        var attachment = Objects.requireNonNull(access.mundozAntiXray$representationRuntimeAttachment(), "attachment");
        var snapshot = attachment.snapshot();
        var root = snapshot.diagnosticRoot().orElse(null);
        if (root != null && root.server() != server) {
            throw new IllegalStateException("Preparation accessor supplied foreign server ownership");
        }
        if (snapshot.state() == MinecraftRepresentationRuntimeAttachment.State.INACTIVE
                || snapshot.state() == MinecraftRepresentationRuntimeAttachment.State.STOPPED) return Optional.empty();
        if (snapshot.operationalRoot().orElse(null) != root || root == null) {
            throw ownershipFailure(attachment, root, "Preparation ownership is not operational");
        }
        var runtime = root.findLevel(level).orElseThrow(
                () -> ownershipFailure(attachment, root, "Exact preparation level is absent"));
        var observer = runtime.activeMutationObserver().orElseThrow(
                () -> ownershipFailure(attachment, root, "Preparation mutation observer is absent"));
        Ownership ownership = new Ownership(attachment, root, runtime, observer, level, player, expectedResidency);
        if (!ownership.eligible(null)) return Optional.empty();
        ProtectedState protectedState = expectedResidency.protectedState().orElseThrow();
        if (!expectedResidency.baselineComplete()) return Optional.empty();
        if (candidate.getLevel() != level || !candidate.getPos().equals(expectedResidency.chunkPosition())) {
            throw new IllegalArgumentException("Preparation candidate belongs to another level/chunk");
        }
        if (!live(level, candidate)) return Optional.empty();
        LevelChunkSection section = associatedSection(level, candidate, binding);
        BlockState authoritative = Objects.requireNonNull(candidate.getBlockState(binding.authoritativePosition()),
                "authoritativeState");
        var identity = BlockIdentityMapper.map(authoritative);
        // A normal observed mutation can change identity. Establish currentness
        // before interpreting a disagreement as lost authoritative continuity.
        if (!ownership.current(protectedState, binding)) return Optional.empty();
        if (identity.orElse(null) != binding.candidate().blockIdentity()) {
            throw ownership.poison("Current binding disagrees with authoritative identity");
        }

        var observation = observationEvaluation.evaluate(observationCollector.collect(
                level, player, binding.authoritativePosition()));
        var available = replacementContextMapper.mapAvailableRepresentations(replacementCandidates.candidatesFrom(section));
        var desired = revealCoordination.evaluate(binding.candidate().blockIdentity(), observation, available);
        var approved = protectedState.disclosureLifecycle().approve(binding.subject(), desired);
        var concrete = resolver.resolve(candidate, BlockPositionMapper.toDomain(binding.authoritativePosition()),
                binding.candidate().blockIdentity(), approved);

        if (!ownership.eligible(protectedState)) return Optional.empty();
        if (!expectedResidency.baselineComplete()) {
            throw ownership.failure("Preparation baseline disappeared without residency termination");
        }
        if (!live(level, candidate) || associatedSection(level, candidate, binding) != section) {
            throw ownership.poison("Authoritative chunk/section continuity changed during preparation");
        }
        BlockState currentState = Objects.requireNonNull(candidate.getBlockState(binding.authoritativePosition()),
                "currentAuthoritativeState");
        var currentIdentity = BlockIdentityMapper.map(currentState);
        if (!ownership.current(protectedState, binding)) return Optional.empty();
        if (currentIdentity.orElse(null) != binding.candidate().blockIdentity()) {
            throw ownership.poison("Current binding disagrees with final authoritative identity");
        }
        // Freshness queries must not allow revoked ownership or changed association
        // to escape via a previously captured ProtectedState.
        if (!ownership.eligible(protectedState)) return Optional.empty();
        if (!expectedResidency.baselineComplete()) throw ownership.failure("Preparation baseline was revoked");
        if (!live(level, candidate) || associatedSection(level, candidate, binding) != section) {
            throw ownership.poison("Final preparation association changed");
        }
        if (currentState != authoritative
                || candidate.getBlockState(binding.authoritativePosition()) != currentState) return Optional.empty();
        if (concrete.isEmpty()) return Optional.empty();
        BlockState representationState = concrete.orElseThrow();
        // Canonical state identity includes properties; classify only after the final proof.
        var local = binding.candidate().position();
        return Optional.of(new PreparedDecision(
                new PreparedRepresentation(representationState, representationState == authoritative),
                new MinecraftSectionBlockRepresentation(local.x(), local.y(), local.z(),
                        binding.candidate().blockIdentity(), approved)));
    }

    private record PreparedDecision(PreparedRepresentation position, MinecraftSectionBlockRepresentation section) {
    }

    /**
     * Ephemeral evidence from one completed preparation, not output authorization
     * or durable freshness. Do not retain for queued/asynchronous reuse. A synchronous
     * delivery consumer must recompute preparation for each attempt and still perform
     * its ownership, listener-association, and connection-admission checks.
     * This result neither replaces BoundCandidate nor commits disclosure or performs output.
     */
    public static final class PreparedRepresentation {
        private final BlockState representationState;
        private final boolean exposesAuthoritativeState;

        private PreparedRepresentation(BlockState representationState, boolean exposesAuthoritativeState) {
            this.representationState = Objects.requireNonNull(representationState, "representationState");
            this.exposesAuthoritativeState = exposesAuthoritativeState;
        }

        /** The exact concrete state resolved from this invocation's lifecycle-approved representation. */
        public BlockState representationState() {
            return representationState;
        }

        /**
         * Whether that representation is the exact authoritative concrete state covered
         * by this invocation's final freshness proof. Canonical reference identity includes
         * all block properties; this is evidence of possible exposure, not evidence of output.
         */
        public boolean exposesAuthoritativeState() {
            return exposesAuthoritativeState;
        }
    }

    private static boolean live(ServerLevel level, LevelChunk candidate) {
        var chunk = candidate.getPos();
        return candidate.getLevel() == level
                && level.getChunkSource().getChunkNow(chunk.x(), chunk.z()) == candidate
                && candidate.getFullStatus().isOrAfter(FullChunkStatus.FULL);
    }

    private static LevelChunkSection associatedSection(ServerLevel level, LevelChunk chunk, BoundCandidate binding) {
        var position = binding.authoritativePosition();
        var local = binding.candidate().position();
        if (!chunk.getPos().contains(position) || (position.getX() & 15) != local.x()
                || (position.getY() & 15) != local.y() || (position.getZ() & 15) != local.z()) {
            throw new IllegalArgumentException("Binding local/absolute position association is invalid");
        }
        int y = position.getY();
        int sectionY = y >> 4;
        int index = chunk.getSectionIndex(y);
        var sections = Objects.requireNonNull(chunk.getSections(), "sections");
        if (level.isOutsideBuildHeight(y) || chunk.isOutsideBuildHeight(y)
                || chunk.getMinY() != level.getMinY() || chunk.getHeight() != level.getHeight()
                || index < 0 || index >= sections.length || sections.length != chunk.getSectionsCount()
                || chunk.getSectionsCount() != level.getSectionsCount()
                || level.getSectionIndex(y) != index
                || level.getSectionYFromSectionIndex(index) != sectionY
                || chunk.getSectionYFromSectionIndex(index) != sectionY
                || level.getSectionIndexFromSectionY(sectionY) != index
                || chunk.getSectionIndexFromSectionY(sectionY) != index
                || sections[index] == null || chunk.getSection(index) != sections[index]) {
            throw new IllegalStateException("Preparation authoritative section association is invalid");
        }
        return sections[index];
    }

    private static IllegalStateException ownershipFailure(MinecraftRepresentationRuntimeAttachment attachment,
                                                          MinecraftServerRepresentationRuntime root, String message) {
        var failure = new IllegalStateException(message);
        failOwnership(attachment, root, message, failure);
        return failure;
    }

    /** Operation-local ownership evidence, never retained by the preparer. */
    private record Ownership(MinecraftRepresentationRuntimeAttachment attachment,
                             MinecraftServerRepresentationRuntime root,
                             MinecraftServerLevelRepresentationRuntime runtime,
                             MinecraftServerLevelAuthoritativeMutationObserver observer,
                             ServerLevel level, ServerPlayer player, MinecraftRepresentationResidency residency) {
        boolean eligible(ProtectedState expected) {
            healthy();
            if (runtime.findResidency(player, residency.chunkPosition()).orElse(null) != residency) {
                if (residency.state() == MinecraftRepresentationResidency.State.CLOSED) return false;
                throw failure("Exact preparation residency is not owned");
            }
            if (player.level() != level) throw failure("Preparation player belongs to another exact level");
            if (residency.state() == MinecraftRepresentationResidency.State.VISIBLE_ONLY) return false;
            var actual = residency.protectedState().orElseThrow(() -> failure("Preparation protected state is absent"));
            if (expected != null && (actual.subjectBinder() != expected.subjectBinder()
                    || actual.disclosureLifecycle() != expected.disclosureLifecycle())) {
                throw failure("Preparation protected components changed");
            }
            if (actual.subjectBinder().state() != MinecraftResidencySubjectBinder.State.OPEN) {
                throw failure("Preparation binder is unusable");
            }
            return true;
        }

        boolean current(ProtectedState expected, BoundCandidate binding) {
            if (!eligible(expected)) return false;
            continuity(expected);
            boolean current = expected.subjectBinder().isCurrentBinding(binding);
            if (!eligible(expected)) return false;
            continuity(expected);
            healthy();
            return current;
        }

        void continuity(ProtectedState expected) {
            var problem = expected.subjectBinder().continuityFailure();
            if (problem.isPresent()) {
                if (problem.orElseThrow() == MinecraftResidencySubjectBinder.BindingFailureReason.TRACKER_INVALIDATED) {
                    throw poison("Preparation found invalidated occurrence continuity");
                }
                throw failure("Preparation binding accounting is untrustworthy: " + problem.orElseThrow());
            }
        }

        void healthy() {
            if (((MinecraftRepresentationRuntimeAccess) root.server())
                    .mundozAntiXray$representationRuntimeAttachment() != attachment
                    || attachment.snapshot().operationalRoot().orElse(null) != root
                    || root.server() != level.getServer() || root.state() != MinecraftServerRepresentationRuntime.State.ACTIVE
                    || root.findLevel(level).orElse(null) != runtime || runtime.level() != level
                    || runtime.state() != MinecraftServerLevelRepresentationRuntime.State.ACTIVE
                    || runtime.activeMutationObserver().orElse(null) != observer
                    || observer.state() != MinecraftServerLevelAuthoritativeMutationObserver.State.ACTIVE) {
                throw failure("Exact preparation ownership is not healthy");
            }
        }

        IllegalStateException failure(String message) {
            return ownershipFailure(attachment, root, message);
        }

        IllegalStateException poison(String message) {
            healthy();
            // Only containment itself is caught; preparation/policy failures are
            // never blanket-converted into an empty or authoritative candidate.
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
