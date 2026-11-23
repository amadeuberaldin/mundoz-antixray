package com.amadeu.mundozantixray.infrastructure.minecraft.adapter;

import com.amadeu.mundozantixray.domain.model.BlockPosition;
import com.amadeu.mundozantixray.domain.model.ObservationContext;
import com.amadeu.mundozantixray.domain.model.ObservationPathBehavior;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

public final class MinecraftObservationPathCollector {
    /** Compatibility ceiling, not a visibility radius or a validated production budget. */
    public static final long DEFAULT_VISIT_BUDGET = 8192;
    private final MinecraftObservationTargetSampler targetSampler;
    private final MinecraftObservationPathClassifier classifier;

    public MinecraftObservationPathCollector(
            MinecraftObservationTargetSampler targetSampler,
            MinecraftObservationPathClassifier classifier
    ) {
        this.targetSampler = Objects.requireNonNull(targetSampler, "targetSampler");
        this.classifier = Objects.requireNonNull(classifier, "classifier");
    }

    public List<ObservationContext> collect(
            ServerLevel level,
            ServerPlayer player,
            BlockPos target
    ) {
        return collect(level, player, target, DEFAULT_VISIT_BUDGET).requireComplete();
    }

    public CollectionResult collect(ServerLevel level, ServerPlayer player, BlockPos target, long visitBudget) {
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(player, "player");
        return collect(player.getCamera().getEyePosition(), target,
                position -> stateIfLoaded(level, position), visitBudget);
    }

    List<ObservationContext> collect(Vec3 origin, BlockPos target, BlockStateLookup lookup) {
        return collect(origin, target, lookup, DEFAULT_VISIT_BUDGET).requireComplete();
    }

    CollectionResult collect(Vec3 origin, BlockPos target, BlockStateLookup lookup, long visitBudget) {
        Objects.requireNonNull(origin, "origin");
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(lookup, "lookup");
        if (visitBudget < 0) throw new IllegalArgumentException("Negative voxel visit budget");
        requireCoordinate(origin.x); requireCoordinate(origin.y); requireCoordinate(origin.z);
        var samples = targetSampler.samples(origin, target);
        // At most four constant-time calculations, not a preliminary traversal.
        long[] reservations = new long[samples.size()];
        long restartBudget = 0;
        for (int i = 0; i < samples.size(); i++) {
            reservations[i] = sampleReservation(origin, samples.get(i));
            restartBudget = Math.addExact(restartBudget, reservations[i]);
        }
        BlockPosition observerPosition = BlockPositionMapper.toDomain(BlockPos.containing(origin));
        BlockPosition targetPosition = BlockPositionMapper.toDomain(target);
        var contexts = new ArrayList<ObservationContext>();
        long visits = 0;
        for (int i = 0; i < samples.size(); i++) {
            // Reserve only THIS sample. Earlier UNKNOWN exits leave actual unused
            // budget available to later samples. No partial contexts escape on failure.
            if (reservations[i] > visitBudget - visits) {
                return new IncompleteCollection(visits, reservations[i], restartBudget);
            }
            var path = new ArrayList<ObservationPathBehavior>();
            long[] sampleVisits = {0};
            BlockGetter.traverseBlocks(origin, samples.get(i), path, (behaviors, position) -> {
                sampleVisits[0]++; // Includes target cells and unreadable terminating cells.
                if (position.equals(target)) return null;
                Optional<BlockState> state = lookup.stateAt(position.immutable());
                if (state.isEmpty()) {
                    behaviors.add(ObservationPathBehavior.UNKNOWN);
                    return Boolean.TRUE;
                }
                behaviors.add(classifier.classify(state.orElseThrow()));
                return null; // Do not stop on an occluder: later UNKNOWN still matters.
            }, behaviors -> Boolean.FALSE);
            if (sampleVisits[0] > reservations[i]) {
                throw new IllegalStateException("Installed Minecraft traversal exceeded its audited reservation");
            }
            visits += sampleVisits[0];
            contexts.add(new ObservationContext(observerPosition, targetPosition, path));
        }
        return new CompleteCollection(visits, restartBudget, contexts);
    }

    /**
     * Upper bound for installed 26.2 traverseBlocks, including duplicate cells on
     * zero axes and endpoint epsilon. See the numerical proof in readiness docs.
     * Uses the SAME adjusted doubles and reciprocal increments as Minecraft.
     */
    static long sampleReservation(Vec3 origin, Vec3 sample) {
        if (origin.equals(sample)) return 0; // Vanilla performs no voxel callback.
        return 1 + axisReservation(origin.x, sample.x)
                + axisReservation(origin.y, sample.y) + axisReservation(origin.z, sample.z);
    }

    private static long axisReservation(double from, double to) {
        double start = Mth.lerp(-1.0E-7D, from, to);
        double end = Mth.lerp(-1.0E-7D, to, from);
        requireCoordinate(start); requireCoordinate(end);
        double delta = end - start;
        double increment = delta == 0 ? Double.MAX_VALUE : Mth.sign(delta) / delta;
        if (!Double.isFinite(increment) || increment < 0x1.0p-34) {
            throw new IllegalArgumentException("Unsupported traversal arithmetic");
        }
        // While phase <= 1, a step < 1 advances it by at least increment/2:
        // rounding error is <= 2^-52, far smaller than increment/2. For steps
        // >= 1 at most two selections suffice. nextUp rounds the quotient outward.
        return (long) Math.ceil(Math.nextUp(2.0 / increment)) + 1;
    }

    private static void requireCoordinate(double coordinate) {
        // Numeric representability, NOT distance from the recipient. Real Minecraft
        // world coordinates are inside this interval. Reject NaN/infinite/overflow
        // inputs rather than letting an invalid DDA produce hiding evidence.
        if (!Double.isFinite(coordinate) || coordinate < Integer.MIN_VALUE
                || coordinate >= Integer.MAX_VALUE) {
            throw new IllegalArgumentException("Observation coordinate is not representable");
        }
    }

    public sealed interface CollectionResult permits CompleteCollection, IncompleteCollection {
        long visitsConsumed();
        /** Sufficient reservation for a fresh attempt with the same origin and target,
         * regardless of world reads/early UNKNOWN exits. Recompute after input changes. */
        long restartVisitBudget();

        default List<ObservationContext> requireComplete() {
            if (this instanceof CompleteCollection complete) return complete.contexts();
            throw new IncompleteCollectionException((IncompleteCollection) this);
        }
    }

    public record CompleteCollection(long visitsConsumed, long restartVisitBudget,
                                     List<ObservationContext> contexts) implements CollectionResult {
        public CompleteCollection { contexts = List.copyOf(contexts); }
    }

    /** No contexts, world states, continuation or authorization are retained. */
    public record IncompleteCollection(long visitsConsumed, long requiredSampleVisits,
                                       long restartVisitBudget) implements CollectionResult { }

    /** Narrow adaptation for existing list-based preparer and shadow callers. */
    public static final class IncompleteCollectionException extends IllegalStateException {
        private final IncompleteCollection result;
        private IncompleteCollectionException(IncompleteCollection result) {
            super("Observation collection incomplete; fresh-attempt reservation: " + result.restartVisitBudget());
            this.result = result;
        }
        public IncompleteCollection result() { return result; }
    }

    private static Optional<BlockState> stateIfLoaded(
            ServerLevel level,
            BlockPos position
    ) {
        if (level.isOutsideBuildHeight(position)) {
            return Optional.empty();
        }

        LevelChunk chunk = level.getChunkSource().getChunkNow(
                position.getX() >> 4,
                position.getZ() >> 4
        );
        if (chunk == null) {
            return Optional.empty();
        }

        return Optional.of(chunk.getBlockState(position));
    }

    @FunctionalInterface
    interface BlockStateLookup {
        Optional<BlockState> stateAt(BlockPos position);
    }
}
