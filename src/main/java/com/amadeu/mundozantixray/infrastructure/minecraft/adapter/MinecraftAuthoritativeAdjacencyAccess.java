package com.amadeu.mundozantixray.infrastructure.minecraft.adapter;

import com.amadeu.mundozantixray.domain.protection.AdjacencyExposurePolicy.Evidence;
import com.amadeu.mundozantixray.domain.protection.AdjacencyExposurePolicy.Face;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import java.util.Objects;
import java.util.function.Function;

/** Synchronous authoritative access shared by preparation and local evaluation; never retained. */
public final class MinecraftAuthoritativeAdjacencyAccess {
    private MinecraftAuthoritativeAdjacencyAccess() {}

    static void requireServerThread(ServerLevel level) {
        Objects.requireNonNull(level, "level");
        if (!Objects.requireNonNull(level.getServer(), "server").isSameThread()) {
            throw new IllegalStateException("Authoritative adjacency requires the server thread");
        }
    }

    /** Null means unavailable, never fabricated block state. Validates returned ownership before use. */
    public static LevelChunk findFullChunk(ServerLevel level, int x, int z) {
        LevelChunk chunk = level.getChunkSource().getChunkNow(x, z);
        if (chunk == null) return null;
        ChunkPos pos = Objects.requireNonNull(chunk.getPos(), "chunk position");
        if (!pos.isValid() || chunk.getLevel() != level || pos.x() != x || pos.z() != z) {
            throw new IllegalArgumentException("Foreign authoritative chunk");
        }
        if (!chunk.getFullStatus().isOrAfter(FullChunkStatus.FULL)) return null;
        validateShape(level, chunk);
        return chunk;
    }

    public static void validateShape(ServerLevel level, LevelChunk chunk) {
        int height = level.getHeight();
        if (height <= 0 || (height & 15) != 0 || (level.getMinY() & 15) != 0
                || chunk.getMinY() != level.getMinY() || chunk.getHeight() != height
                || chunk.getSections().length != height / 16) {
            throw new IllegalArgumentException("Inconsistent chunk/build-height structure");
        }
    }

    /** One invocation-local reader. Four lazily resolved cardinal references, never retained across calls. */
    static final class Neighbors implements Function<Face, Evidence> {
        private final ServerLevel level;
        private final LevelChunk source;
        private final int sectionIndex;
        private final MinecraftExposureBlockClassifier classifier;
        private final LevelChunk[] horizontal = new LevelChunk[4];
        private int resolved;
        int x, y, z;

        Neighbors(ServerLevel level, LevelChunk source, int sectionIndex, MinecraftExposureBlockClassifier classifier) {
            this.level = level;
            this.source = source;
            this.sectionIndex = sectionIndex;
            this.classifier = classifier;
        }

        @Override public Evidence apply(Face face) {
            int nx = x, ny = y, nz = z;
            switch (face) {
                case NORTH -> nz--;
                case SOUTH -> nz++;
                case EAST -> nx++;
                case WEST -> nx--;
                case UP -> ny++;
                case DOWN -> ny--;
            }
            int targetSection = sectionIndex + (ny >> 4);
            if (targetSection < 0 || targetSection >= source.getSections().length) {
                return Evidence.NON_EXPOSING; // Known world boundary, not unavailable data or synthetic air.
            }
            LevelChunk chunk = source;
            if (nx < 0 || nx > 15 || nz < 0 || nz > 15) {
                int slot = nz < 0 ? 0 : nz > 15 ? 1 : nx > 15 ? 2 : 3;
                if ((resolved & (1 << slot)) == 0) {
                    int cx = source.getPos().x() + (nx >> 4);
                    int cz = source.getPos().z() + (nz >> 4);
                    horizontal[slot] = findFullChunk(level, cx, cz);
                    resolved |= 1 << slot;
                }
                chunk = horizontal[slot];
                if (chunk == null) return Evidence.UNAVAILABLE;
            }
            LevelChunkSection section = Objects.requireNonNull(chunk.getSections()[targetSection], "neighbor section");
            BlockState state = section.getBlockState(nx & 15, ny & 15, nz & 15);
            return classifier.exposes(state) ? Evidence.EXPOSING : Evidence.NON_EXPOSING;
        }
    }
}
