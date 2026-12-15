package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment;

import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftRepresentationResidency;
import com.amadeu.mundozantixray.infrastructure.minecraft.adapter.MinecraftAdjacencySectionPreparer;
import com.amadeu.mundozantixray.infrastructure.minecraft.adapter.MinecraftSectionRepresentationWriter;
import com.amadeu.mundozantixray.infrastructure.minecraft.adapter.MinecraftDesiredBlockStateMapper;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftServerLevelRepresentationRuntime;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.FullChunkStatus;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftServerRepresentationRuntime;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;

import java.util.Objects;

/** One synchronous, non-reentrant vanilla construction/send operation. No activation,
 * ownership acquisition, policy duplication or correction scheduling. The thread-local
 * is only an operation scope, never retained representation ownership. */
public final class MinecraftChunkOutputCoordinator {
    private static final ThreadLocal<Scope> CURRENT = new ThreadLocal<>();
    private final MinecraftAdjacencySectionPreparer preparer;
    private final MinecraftSectionRepresentationWriter writer;

    public MinecraftChunkOutputCoordinator() {
        this(new MinecraftSectionRepresentationWriter(new MinecraftDesiredBlockStateMapper()));
    }

    private MinecraftChunkOutputCoordinator(MinecraftSectionRepresentationWriter writer) {
        this(new MinecraftAdjacencySectionPreparer(writer), writer);
    }

    MinecraftChunkOutputCoordinator(MinecraftAdjacencySectionPreparer preparer,
                                   MinecraftSectionRepresentationWriter writer) {
        this.preparer = Objects.requireNonNull(preparer);
        this.writer = Objects.requireNonNull(writer);
    }

    public static boolean isV2(ServerLevel level) {
        boolean selected = level.getServer() instanceof MinecraftRepresentationRuntimeAccess access
                && access.mundozAntiXray$isV2RepresentationAuthority();
        if (!selected && CURRENT.get() != null) throw rejected("Authority changed inside V2 chunk output");
        return selected;
    }

    public void sendChunk(ServerGamePacketListenerImpl connection, ServerLevel level, LevelChunk chunk, Runnable original) {
        if (!isV2(level)) {
            original.run();
            return;
        }
        if (CURRENT.get() != null) throw rejected("Nested V2 chunk output");
        if (!level.getServer().isSameThread()) throw rejected("Chunk output requires the server thread");
        var access = (MinecraftRepresentationRuntimeAccess) level.getServer();
        var root = access.mundozAntiXray$representationRuntimeAttachment().snapshot().operationalRoot()
                .orElseThrow(() -> rejected("Chunk output ownership unavailable"));
        var runtime = root.findLevel(level).orElseThrow(() -> rejected("Chunk output level absent"));
        var player = Objects.requireNonNull(connection.player);
        var residency = runtime.findResidency(player, chunk.getPos())
                .orElseThrow(() -> rejected("Chunk output requires an existing residency"));
        var scope = new Scope(this, connection, level, chunk, root, runtime, residency);
        scope.ready();
        scope.capture();
        CURRENT.set(scope);
        try {
            original.run();
            if (!scope.handedOff) throw rejected("Chunk construction returned without handoff");
        } finally {
            CURRENT.remove();
        }
    }

    /** Called exclusively by the existing section redirect, instead of the V1 writer. */
    public static void writeSection(LevelChunk chunk, LevelChunkSection section, FriendlyByteBuf destination) {
        var scope = requireScope();
        scope.ready();
        if (scope.chunk != chunk || scope.handedOff || scope.next >= scope.sections.length
                || scope.sections[scope.next] != section) throw rejected("Unexpected chunk section/order");
        if (scope.destination == null) {
            if (destination.writerIndex() != 0 || destination.capacity() != scope.totalSize) {
                throw rejected("Unexpected chunk buffer layout");
            }
            scope.destination = destination;
        }
        if (scope.destination != destination || destination.writerIndex() != scope.written) {
            throw rejected("Chunk output destination changed");
        }
        scope.evidence[scope.next].validate();
        var prepared = scope.coordinator.preparer.prepare(scope.level, chunk, scope.next);
        scope.ready();
        scope.evidence[scope.next].validate();
        scope.coordinator.writer.appendSerialized(prepared, destination);
        scope.written += scope.sizes[scope.next++];
        if (destination.writerIndex() != scope.written) throw rejected("Chunk section size changed");
    }

    /** Preserve vanilla's original handoff, callback and connection-failure behavior. */
    public static void handoff(ServerGamePacketListenerImpl connection, ServerLevel level, LevelChunk chunk,
                               Packet<?> packet, Runnable original) {
        if (!isV2(level)) {
            original.run();
            return;
        }
        var scope = requireScope();
        scope.ready();
        if (scope.connection != connection || scope.level != level || scope.chunk != chunk || scope.handedOff
                || scope.next != scope.sections.length || scope.destination == null || scope.written != scope.totalSize
                || !(packet instanceof ClientboundLevelChunkWithLightPacket selected)
                || selected.getX() != chunk.getPos().x() || selected.getZ() != chunk.getPos().z()) {
            throw rejected("Incomplete or foreign chunk handoff");
        }
        // Prove this packet owns the exact buffer populated by the section loop.
        var data = selected.getChunkData().getReadBuffer();
        try {
            if (!data.hasArray() || !scope.destination.hasArray() || data.array() != scope.destination.array()
                    || data.arrayOffset() != scope.destination.arrayOffset() || data.readableBytes() != scope.totalSize) {
                throw rejected("Packet does not own composed section bytes");
            }
        } finally { data.release(); }
        scope.ready();
        for (var evidence : scope.evidence) evidence.validate();
        scope.ready();
        scope.handedOff = true; // Also rejects a second handoff if the first throws.
        original.run();
    }

    private static Scope requireScope() {
        var scope = CURRENT.get();
        if (scope == null) throw rejected("V2 chunk output has no recipient scope");
        return scope;
    }

    private static IllegalStateException rejected(String reason) { return new IllegalStateException(reason); }

    private static final class Scope {
        final MinecraftChunkOutputCoordinator coordinator;
        final ServerGamePacketListenerImpl connection;
        final ServerPlayer player;
        final ServerLevel level;
        final LevelChunk chunk;
        final MinecraftRepresentationResidency residency;
        final MinecraftServerRepresentationRuntime root;
        final MinecraftServerLevelRepresentationRuntime runtime;
        final LevelChunkSection[] sections;
        final int[] sizes;
        final int totalSize;
        final SectionEvidence[] evidence;
        FriendlyByteBuf destination;
        int next, written;
        boolean handedOff;

        Scope(MinecraftChunkOutputCoordinator coordinator, ServerGamePacketListenerImpl connection, ServerLevel level,
              LevelChunk chunk, MinecraftServerRepresentationRuntime root,
              MinecraftServerLevelRepresentationRuntime runtime, MinecraftRepresentationResidency residency) {
            this.coordinator = coordinator;
            this.connection = connection;
            this.player = connection.player;
            this.level = level;
            this.chunk = chunk;
            this.root = root;
            this.runtime = runtime;
            this.residency = residency;
            sections = chunk.getSections().clone();
            sizes = new int[sections.length];
            int total = 0;
            for (int i = 0; i < sections.length; i++) {
                sizes[i] = sections[i].getSerializedSize();
                total = Math.addExact(total, sizes[i]);
            }
            totalSize = total;
            evidence = new SectionEvidence[sections.length];
        }

        void capture() {
            for (int i = 0; i < sections.length; i++) {
                evidence[i] = new SectionEvidence(sections[i], sections[i].copy());
            }
            ready();
        }

        void ready() {
            var server = level.getServer();
            if (!server.isSameThread() || !isV2(level)
                    || ((MinecraftRepresentationRuntimeAccess) server).mundozAntiXray$representationRuntimeAttachment()
                        .snapshot().operationalRoot().orElse(null) != root
                    || root.server() != server || root.state() != MinecraftServerRepresentationRuntime.State.ACTIVE
                    || root.findLevel(level).orElse(null) != runtime || runtime.level() != level
                    || runtime.state() != MinecraftServerLevelRepresentationRuntime.State.ACTIVE
                    || player.level() != level || connection.player != player || player.connection != connection
                    || player.hasDisconnected() || player.isRemoved() || !connection.isAcceptingMessages()
                    || runtime.findResidency(player, chunk.getPos()).orElse(null) != residency
                    || residency.state() == MinecraftRepresentationResidency.State.CLOSED
                    || !residency.chunkPosition().equals(chunk.getPos()) || chunk.getLevel() != level
                    || !chunk.getFullStatus().isOrAfter(FullChunkStatus.FULL)) {
                throw rejected("Chunk output ownership/availability changed");
            }
            if (level.getChunkSource().getChunkNow(chunk.getPos().x(), chunk.getPos().z()) != chunk
                    || chunk.getSectionsCount() != sections.length || chunk.getSections().length != sections.length) {
                throw rejected("Chunk output candidate/layout changed");
            }
            for (int i = 0; i < sections.length; i++) {
                if (chunk.getSection(i) != sections[i] || chunk.getSections()[i] != sections[i]
                        || sections[i].getSerializedSize() != sizes[i]) throw rejected("Chunk section layout changed");
            }
        }
    }

    /** Operation-local block/biome snapshots retained until A4.4b.3. No occurrence history. */
    private record SectionEvidence(LevelChunkSection live, LevelChunkSection captured) {
        void validate() {
            for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                if (live.getBlockState(x, y, z) != captured.getBlockState(x, y, z)) {
                    throw rejected("Chunk state changed during construction");
                }
            }
            for (int y = 0; y < 4; y++) for (int z = 0; z < 4; z++) for (int x = 0; x < 4; x++) {
                if (live.getNoiseBiome(x, y, z) != captured.getNoiseBiome(x, y, z)) {
                    throw rejected("Chunk biome changed during construction");
                }
            }
        }
    }
}
