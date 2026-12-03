package com.amadeu.mundozantixray.infrastructure.minecraft.adapter;

import com.amadeu.mundozantixray.application.protection.ProtectionEvaluationService;
import com.amadeu.mundozantixray.domain.model.ProtectionDecision;
import com.amadeu.mundozantixray.domain.protection.AdjacencyExposurePolicy;
import com.amadeu.mundozantixray.domain.protection.DefaultBlockProtectionRule;
import com.amadeu.mundozantixray.domain.protection.DefaultProtectionPolicy;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Disconnected current-state evaluation, not delivery authorization. No callbacks or retained world evidence. */
public final class MinecraftLocalRevelationEvaluator {
    public enum Evaluation { NOT_PROTECTED, EXPOSED, ENCLOSED, INSUFFICIENT_EVIDENCE, UNAVAILABLE_TARGET }
    private static final AdjacencyExposurePolicy.Face[] FACES = AdjacencyExposurePolicy.Face.values();
    private final MinecraftExposureBlockClassifier classifier = new MinecraftExposureBlockClassifier();
    private final AdjacencyExposurePolicy exposure = new AdjacencyExposurePolicy();
    private final ProtectionEvaluationService protection = new ProtectionEvaluationService(
            new DefaultProtectionPolicy(new DefaultBlockProtectionRule()));

    /**
     * Only six neighbors, never the changed position. Historical transition states admit work;
     * they never prove current exposure. Results must be freshly validated before future delivery.
     */
    public List<BlockPos> evaluateMutation(ServerLevel level, BlockPos changed, BlockState oldState, BlockState newState) {
        if (!classifier.createsExposure(oldState, newState)) return List.of();
        validate(level, changed);
        ArrayList<BlockPos> exposed = null;
        for (var face : FACES) {
            int x = changed.getX(), y = changed.getY(), z = changed.getZ();
            switch (face) {
                case NORTH -> z = Math.subtractExact(z, 1);
                case SOUTH -> z = Math.addExact(z, 1);
                case EAST -> x = Math.addExact(x, 1);
                case WEST -> x = Math.subtractExact(x, 1);
                case UP -> y = Math.addExact(y, 1);
                case DOWN -> y = Math.subtractExact(y, 1);
            }
            if (outsideHeight(level, y)) continue;
            if (evaluateCurrent(level, x, y, z) == Evaluation.EXPOSED) {
                if (exposed == null) exposed = new ArrayList<>(6);
                exposed.add(new BlockPos(x, y, z));
            }
        }
        return exposed == null ? List.of() : List.copyOf(exposed);
    }

    /** A single target, with explicit uncertainty and no retained authoritative BlockState. */
    public Evaluation evaluateTarget(ServerLevel level, BlockPos target) {
        validate(level, target);
        return evaluateCurrent(level, target.getX(), target.getY(), target.getZ());
    }

    private static void validate(ServerLevel level, BlockPos position) {
        MinecraftAuthoritativeAdjacencyAccess.requireServerThread(level);
        Objects.requireNonNull(position, "position");
        if (level.getHeight() <= 0 || (level.getHeight() & 15) != 0 || (level.getMinY() & 15) != 0
                || outsideHeight(level, position.getY())) {
            throw new IllegalArgumentException("Invalid position/build-height structure");
        }
    }

    private static boolean outsideHeight(ServerLevel level, int y) {
        return y < level.getMinY() || (long) y >= (long) level.getMinY() + level.getHeight();
    }

    private Evaluation evaluateCurrent(ServerLevel level, int x, int y, int z) {
        var chunk = MinecraftAuthoritativeAdjacencyAccess.findFullChunk(level, x >> 4, z >> 4);
        if (chunk == null) return Evaluation.UNAVAILABLE_TARGET;
        int sectionIndex = (y - level.getMinY()) >> 4;
        var section = Objects.requireNonNull(chunk.getSections()[sectionIndex], "target section");
        var identity = BlockIdentityMapper.map(section.getBlockState(x & 15, y & 15, z & 15));
        if (identity.isEmpty() || protection.evaluate(identity.orElseThrow()) != ProtectionDecision.PROTECTED) {
            return Evaluation.NOT_PROTECTED;
        }
        var neighbors = new MinecraftAuthoritativeAdjacencyAccess.Neighbors(level, chunk, sectionIndex, classifier);
        neighbors.x = x & 15;
        neighbors.y = y & 15;
        neighbors.z = z & 15;
        return switch (exposure.evaluateEvidence(ProtectionDecision.PROTECTED, neighbors)) {
            case EXPOSED -> Evaluation.EXPOSED;
            case ENCLOSED -> Evaluation.ENCLOSED;
            case INSUFFICIENT_EVIDENCE -> Evaluation.INSUFFICIENT_EVIDENCE;
            case NOT_PROTECTED -> throw new IllegalStateException("Protected evaluation lost target classification");
        };
    }
}
