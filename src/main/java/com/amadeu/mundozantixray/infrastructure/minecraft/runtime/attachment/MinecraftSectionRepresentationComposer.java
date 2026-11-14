package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment;

import com.amadeu.mundozantixray.application.protection.ProtectionEvaluationService;
import com.amadeu.mundozantixray.domain.protection.DefaultBlockProtectionRule;
import com.amadeu.mundozantixray.domain.protection.DefaultProtectionPolicy;
import com.amadeu.mundozantixray.infrastructure.minecraft.adapter.MinecraftDesiredBlockStateMapper;
import com.amadeu.mundozantixray.infrastructure.minecraft.adapter.MinecraftProtectedSectionCandidateInventory;
import com.amadeu.mundozantixray.infrastructure.minecraft.adapter.MinecraftSectionBlockRepresentation;
import com.amadeu.mundozantixray.infrastructure.minecraft.adapter.MinecraftSectionRepresentationWriter;
import com.amadeu.mundozantixray.infrastructure.minecraft.adapter.PreparedMinecraftSectionRepresentation;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.binding.MinecraftResidencySubjectBinder;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.binding.MinecraftResidencySubjectBinder.BoundCandidate;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.mutation.MinecraftServerLevelAuthoritativeMutationObserver;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftRepresentationResidency;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftRepresentationResidency.ProtectedState;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftServerLevelRepresentationRuntime;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftServerRepresentationRuntime;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import static com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftRepresentationRuntimeFailure.failOwnership;

/**
 * Disclosure-safe complete-section composition. One uninterrupted server-thread call
 * captures evidence, prepares private bytes, commits selected exposure, then appends.
 * Collaborators must be synchronous, read-only and non-reentrant: no mutation,
 * loading, yielding, task pumping or output. Checks detect observed drift; they do
 * not make arbitrary reentrancy safe. No prepared permission escapes this call.
 * An outcome means append returned, not packet delivery or correction completion.
 */
public final class MinecraftSectionRepresentationComposer {
    public enum Mode { EVALUATED, AUTHORITATIVE }

    private final MinecraftProtectedSectionCandidateInventory inventory;
    private final MinecraftCurrentBindingRepresentationPreparer preparer;
    private final MinecraftSectionRepresentationWriter writer;

    public MinecraftSectionRepresentationComposer() {
        this(new MinecraftProtectedSectionCandidateInventory(new ProtectionEvaluationService(
                        new DefaultProtectionPolicy(new DefaultBlockProtectionRule()))),
                new MinecraftCurrentBindingRepresentationPreparer(),
                new MinecraftSectionRepresentationWriter(new MinecraftDesiredBlockStateMapper()));
    }

    public MinecraftSectionRepresentationComposer(MinecraftProtectedSectionCandidateInventory inventory,
            MinecraftCurrentBindingRepresentationPreparer preparer, MinecraftSectionRepresentationWriter writer) {
        this.inventory = Objects.requireNonNull(inventory, "inventory");
        this.preparer = Objects.requireNonNull(preparer, "preparer");
        this.writer = Objects.requireNonNull(writer, "writer");
    }

    /** Empty is ordinary stale/unavailable work with no append. Structural failures escape. */
    public Optional<PreparedMinecraftSectionRepresentation.Outcome> composeAndAppend(
            ServerLevel level, ServerPlayer player, MinecraftRepresentationResidency expectedResidency,
            LevelChunk candidate, int sectionIndex, Mode mode, FriendlyByteBuf destination) {
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(player, "player");
        Objects.requireNonNull(expectedResidency, "expectedResidency");
        Objects.requireNonNull(candidate, "candidate");
        Objects.requireNonNull(mode, "mode");
        Objects.requireNonNull(destination, "destination");
        var server = Objects.requireNonNull(level.getServer(), "level.server");
        if (!server.isSameThread()) throw new IllegalStateException("Section composition requires the server thread");
        if (!(server instanceof MinecraftRepresentationRuntimeAccess access)) {
            throw new IllegalStateException("MinecraftServer runtime accessor is unavailable");
        }
        var attachment = Objects.requireNonNull(access.mundozAntiXray$representationRuntimeAttachment(), "attachment");
        var snapshot = attachment.snapshot();
        var root = snapshot.diagnosticRoot().orElse(null);
        if (root != null && root.server() != server) throw new IllegalStateException("Foreign server ownership");
        if (snapshot.state() == MinecraftRepresentationRuntimeAttachment.State.INACTIVE
                || snapshot.state() == MinecraftRepresentationRuntimeAttachment.State.STOPPED) return Optional.empty();
        if (root == null || snapshot.operationalRoot().orElse(null) != root) {
            throw ownershipFailure(attachment, root, "Section ownership is not operational");
        }
        var runtime = root.findLevel(level).orElseThrow(
                () -> ownershipFailure(attachment, root, "Exact section level is absent"));
        var observer = runtime.activeMutationObserver().orElseThrow(
                () -> ownershipFailure(attachment, root, "Section mutation observer is absent"));
        var ownership = new Ownership(attachment, root, runtime, observer, level, player, expectedResidency);
        if (!ownership.eligible(null, mode)) return Optional.empty();
        ProtectedState components = expectedResidency.protectedState().orElse(null);
        if (candidate.getLevel() != level || !candidate.getPos().equals(expectedResidency.chunkPosition())) {
            throw new IllegalArgumentException("Section candidate belongs to another level/chunk");
        }
        if (!live(level, candidate)) return Optional.empty();
        LevelChunkSection section = associatedSection(level, candidate, sectionIndex);
        int size = section.getSerializedSize();
        LevelChunkSection captured = section.copy();
        if (captured.getSerializedSize() != size || !sameStates(section, captured)) return Optional.empty();
        var protectedCandidates = inventory.inventory(captured);
        var bindings = new ArrayList<BoundCandidate>(protectedCandidates.size());
        var representations = new ArrayList<MinecraftSectionBlockRepresentation>(protectedCandidates.size());
        if (components != null) {
            if (!ownership.current(components, List.of(), mode)) return Optional.empty();
            int sectionY = candidate.getSectionYFromSectionIndex(sectionIndex);
            for (var protectedCandidate : protectedCandidates) {
                var local = protectedCandidate.position();
                var position = new BlockPos(candidate.getPos().getMinBlockX() + local.x(),
                        (sectionY << 4) + local.y(), candidate.getPos().getMinBlockZ() + local.z());
                var binding = components.subjectBinder().existingBinding(position).orElse(null);
                if (binding == null) return Optional.empty();
                if (!position.equals(binding.authoritativePosition()) || !local.equals(binding.candidate().position())) {
                    throw new IllegalArgumentException("Binding local/absolute section association is invalid");
                }
                bindings.add(binding);
            }
            if (!ownership.current(components, bindings, mode)) return Optional.empty();
            for (int i = 0; i < bindings.size(); i++) {
                if (!protectedCandidates.get(i).equals(bindings.get(i).candidate())) {
                    throw ownership.poison("Current binding disagrees with captured protected identity");
                }
            }
            if (mode == Mode.EVALUATED) {
                for (var binding : bindings) {
                    var prepared = preparer.prepareSectionRepresentation(level, player, expectedResidency, candidate, binding);
                    if (prepared.isEmpty()) return Optional.empty();
                    representations.add(prepared.orElseThrow());
                }
            }
        }

        // Only this immutable selected result determines exposure, including writer fallback.
        var selected = writer.prepare(captured, representations);
        var exposed = bindings.stream().filter(binding ->
                selected.outcome() == PreparedMinecraftSectionRepresentation.Outcome.AUTHORITATIVE
                        || !selected.replacedPositions().contains(binding.candidate().position())).toList();
        if (!ownership.current(components, bindings, mode)) return Optional.empty();
        if (!live(level, candidate) || associatedSection(level, candidate, sectionIndex) != section
                || section.getSerializedSize() != size || !sameStates(section, captured)) return Optional.empty();
        if (!ownership.eligible(components, mode)) return Optional.empty();
        // A terminal residency must remain terminal throughout this operation, and
        // an open one must never use newly discarded subjects for old prepared bytes.
        if ((components == null) != (expectedResidency.state() == MinecraftRepresentationResidency.State.VISIBLE_ONLY)) {
            return Optional.empty();
        }
        if (components != null) {
            for (var binding : exposed) components.disclosureLifecycle().commitVisibility(binding.subject());
        }
        // No policy/world queries, retries or rollback after commitment.
        writer.append(selected, destination);
        return Optional.of(selected.outcome());
    }

    private static boolean live(ServerLevel level, LevelChunk chunk) {
        return chunk.getLevel() == level
                && level.getChunkSource().getChunkNow(chunk.getPos().x(), chunk.getPos().z()) == chunk
                && chunk.getFullStatus().isOrAfter(FullChunkStatus.FULL);
    }

    private static LevelChunkSection associatedSection(ServerLevel level, LevelChunk chunk, int index) {
        var sections = Objects.requireNonNull(chunk.getSections(), "sections");
        if (index < 0 || index >= sections.length) throw new IllegalArgumentException("Section index is outside chunk");
        int sectionY = chunk.getSectionYFromSectionIndex(index);
        int y = sectionY << 4;
        if (chunk.getMinY() != level.getMinY() || chunk.getHeight() != level.getHeight()
                || sections.length != chunk.getSectionsCount() || sections.length != level.getSectionsCount()
                || level.isOutsideBuildHeight(y) || chunk.isOutsideBuildHeight(y)
                || level.getSectionIndex(y) != index || chunk.getSectionIndex(y) != index
                || level.getSectionYFromSectionIndex(index) != sectionY
                || level.getSectionIndexFromSectionY(sectionY) != index
                || chunk.getSectionIndexFromSectionY(sectionY) != index
                || sections[index] == null || chunk.getSection(index) != sections[index]) {
            throw new IllegalStateException("Section composition association is invalid");
        }
        return sections[index];
    }

    private static boolean sameStates(LevelChunkSection live, LevelChunkSection captured) {
        for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
            if (live.getBlockState(x, y, z) != captured.getBlockState(x, y, z)) return false;
        }
        return true;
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
            MinecraftRepresentationResidency residency) {
        void healthy() {
            if (((MinecraftRepresentationRuntimeAccess) root.server()).mundozAntiXray$representationRuntimeAttachment()
                    != attachment || attachment.snapshot().operationalRoot().orElse(null) != root
                    || root.server() != level.getServer() || root.state() != MinecraftServerRepresentationRuntime.State.ACTIVE
                    || root.findLevel(level).orElse(null) != runtime || runtime.level() != level
                    || runtime.state() != MinecraftServerLevelRepresentationRuntime.State.ACTIVE
                    || runtime.activeMutationObserver().orElse(null) != observer
                    || observer.state() != MinecraftServerLevelAuthoritativeMutationObserver.State.ACTIVE) {
                throw failure("Exact section ownership is not healthy");
            }
        }

        boolean eligible(ProtectedState expected, Mode mode) {
            healthy();
            if (runtime.findResidency(player, residency.chunkPosition()).orElse(null) != residency) {
                if (residency.state() == MinecraftRepresentationResidency.State.CLOSED) return false;
                throw failure("Exact section residency is not owned");
            }
            if (player.level() != level) throw failure("Section player belongs to another exact level");
            if (residency.state() == MinecraftRepresentationResidency.State.VISIBLE_ONLY) {
                return expected == null && mode == Mode.AUTHORITATIVE;
            }
            if (residency.state() != MinecraftRepresentationResidency.State.OPEN_PROTECTED) {
                throw failure("Section residency is unusable");
            }
            ProtectedState actual;
            try {
                actual = residency.protectedState().orElseThrow(() -> failure("Section protected state is absent"));
            } catch (NullPointerException missingComponent) {
                failOwnership(attachment, root, "Section protected component is missing", missingComponent);
                throw missingComponent;
            }
            if (expected != null && (actual.subjectBinder() != expected.subjectBinder()
                    || actual.disclosureLifecycle() != expected.disclosureLifecycle())) {
                throw failure("Section protected components changed");
            }
            if (actual.subjectBinder().state() != MinecraftResidencySubjectBinder.State.OPEN) {
                throw failure("Section binder is unusable");
            }
            return mode == Mode.AUTHORITATIVE || residency.baselineComplete();
        }

        boolean current(ProtectedState expected, List<BoundCandidate> bindings, Mode mode) {
            if (!eligible(expected, mode)) return false;
            if (expected == null) return true; // Existing terminal visible-only capability, ADR 0011.
            continuity(expected);
            for (var binding : bindings) {
                if (!expected.subjectBinder().isCurrentBinding(binding)) return false;
                if (!eligible(expected, mode)) return false;
            }
            continuity(expected);
            return eligible(expected, mode);
        }

        void continuity(ProtectedState expected) {
            var problem = expected.subjectBinder().continuityFailure();
            if (problem.isEmpty()) return;
            if (problem.orElseThrow() == MinecraftResidencySubjectBinder.BindingFailureReason.TRACKER_INVALIDATED) {
                throw poison("Section occurrence continuity invalidated");
            }
            throw failure("Section occurrence accounting is untrustworthy: " + problem.orElseThrow());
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

        IllegalStateException failure(String message) {
            return ownershipFailure(attachment, root, message);
        }
    }
}
