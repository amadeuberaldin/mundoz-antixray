package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.revelation;

import com.amadeu.mundozantixray.infrastructure.minecraft.adapter.MinecraftExposureBlockClassifier;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftRepresentationRuntimeAccess;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;

import java.util.Arrays;
import java.util.Objects;

/** Opt-in admission only. No owner registration, servicing, terrain reads or output. */
public final class MinecraftMutationRevelationAdmission {
    private static final MinecraftExposureBlockClassifier EXPOSURE = new MinecraftExposureBlockClassifier();
    private final MinecraftPendingRevelationWork pending;

    public MinecraftMutationRevelationAdmission(MinecraftPendingRevelationWork pending) {
        this.pending = Objects.requireNonNull(pending, "pending");
    }

    /**
     * Call only after successful observation of the storage transition. Piston origin
     * must have been consumed before the write. Outcomes describe admission, not exposure
     * or delivery. Failure can follow partial admission; existing work is never rolled back.
     */
    public Result admit(LevelChunk source, BlockPos origin, BlockState oldState, BlockState newState, boolean piston) {
        long[] positions = null;
        MinecraftPendingRevelationWork.Admission[] outcomes = null;
        try {
            if (!(source.getLevel() instanceof ServerLevel level)
                    || !(level.getServer() instanceof MinecraftRepresentationRuntimeAccess access)
                    || !access.mundozAntiXray$isV2RepresentationAuthority()) return Result.DISABLED;
            if (piston) return Result.PISTON;
            if (!EXPOSURE.createsExposure(oldState, newState)) return Result.IRRELEVANT;
            if (level != pending.level()) throw new IllegalArgumentException("Pending work belongs to another exact level");
            if (!level.getServer().isSameThread()) throw new IllegalStateException("Admission requires server thread");
            ChunkPos sourcePos = Objects.requireNonNull(source.getPos(), "source.position");
            if (!sourcePos.isValid() || !sourcePos.contains(origin)
                    || level.isOutsideBuildHeight(origin.getY())) {
                throw new IllegalArgumentException("Invalid mutation source coordinates");
            }
            if (level.getChunkSource().getChunkNow(sourcePos.x(), sourcePos.z()) != source
                    || !source.getFullStatus().isOrAfter(FullChunkStatus.FULL)) return Result.STALE_SOURCE;
            // Six packed dependencies, with no BlockPos objects and no diagonal chunks.
            int x = origin.getX(), y = origin.getY(), z = origin.getZ();
            positions = new long[6];
            int count = 0;
            if (!level.isOutsideBuildHeight(y - 1)) positions[count++] = BlockPos.asLong(x, y - 1, z);
            if (!level.isOutsideBuildHeight(y + 1)) positions[count++] = BlockPos.asLong(x, y + 1, z);
            positions[count++] = BlockPos.asLong(x, y, z - 1);
            positions[count++] = BlockPos.asLong(x, y, z + 1);
            positions[count++] = BlockPos.asLong(x - 1, y, z);
            positions[count++] = BlockPos.asLong(x + 1, y, z);
            if (count != positions.length) positions = Arrays.copyOf(positions, count);
            outcomes = new MinecraftPendingRevelationWork.Admission[count];
            // Partition this tiny array in place by target chunk; no second grouping index.
            for (int start = 0; start < count;) {
                int cx = BlockPos.getX(positions[start]) >> 4, cz = BlockPos.getZ(positions[start]) >> 4;
                int end = start + 1;
                for (int i = end; i < count; i++) {
                    if ((BlockPos.getX(positions[i]) >> 4) == cx && (BlockPos.getZ(positions[i]) >> 4) == cz) {
                        long swap = positions[end]; positions[end++] = positions[i]; positions[i] = swap;
                    }
                }
                // Reuse the exact source; resolve each other chunk once. The container
                // deliberately rechecks live ownership for every bounded admission batch.
                LevelChunk owner = cx == sourcePos.x() && cz == sourcePos.z() ? source
                        : level.getChunkSource().getChunkNow(cx, cz);
                if (owner == null) {
                    Arrays.fill(outcomes, start, end, MinecraftPendingRevelationWork.Admission.UNAVAILABLE);
                } else {
                    for (int offset = start; offset < end;) {
                        int limit = Math.min(end, offset + Math.min(end - offset, pending.admissionLimit()));
                        long[] batch = offset == 0 && limit == count ? positions : Arrays.copyOfRange(positions, offset, limit);
                        var admitted = pending.admit(owner, batch);
                        System.arraycopy(admitted, 0, outcomes, offset, admitted.length);
                        offset = limit;
                    }
                }
                start = end;
            }
            return new Result(Status.ATTEMPTED, positions, outcomes, null);
        } catch (RuntimeException failure) {
            // The authoritative operation already succeeded. Do not throw a new mutation
            // failure or erase partial work. Null outcomes explicitly mean not confirmed.
            return new Result(Status.FAILED, positions, outcomes, failure);
        }
    }

    public enum Status { DISABLED, PISTON, IRRELEVANT, UNOBSERVED, STALE_SOURCE, ATTEMPTED, FAILED }

    /** Invocation-local report; no block state, player or chunk reference is retained. */
    public static final class Result {
        public static final Result DISABLED = new Result(Status.DISABLED, null, null, null);
        public static final Result PISTON = new Result(Status.PISTON, null, null, null);
        public static final Result IRRELEVANT = new Result(Status.IRRELEVANT, null, null, null);
        public static final Result UNOBSERVED = new Result(Status.UNOBSERVED, null, null, null);
        public static final Result STALE_SOURCE = new Result(Status.STALE_SOURCE, null, null, null);
        private final Status status;
        private final long[] positions;
        private final MinecraftPendingRevelationWork.Admission[] outcomes;
        private final RuntimeException failure;

        private Result(Status status, long[] positions, MinecraftPendingRevelationWork.Admission[] outcomes,
                RuntimeException failure) {
            this.status = status;
            this.positions = positions;
            this.outcomes = outcomes;
            this.failure = failure;
        }

        public Status status() { return status; }
        public int size() { return positions == null ? 0 : positions.length; }
        public long position(int index) { return positions[Objects.checkIndex(index, size())]; }
        /** Null means admission was not confirmed, including a failure within that batch. */
        public MinecraftPendingRevelationWork.Admission outcome(int index) {
            Objects.checkIndex(index, size());
            return outcomes == null ? null : outcomes[index];
        }
        public RuntimeException failure() { return failure; }
    }
}
