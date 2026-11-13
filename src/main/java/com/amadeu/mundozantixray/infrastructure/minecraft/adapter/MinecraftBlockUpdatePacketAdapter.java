package com.amadeu.mundozantixray.infrastructure.minecraft.adapter;

import it.unimi.dsi.fastutil.shorts.ShortOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.network.protocol.BundlePacket;
import net.minecraft.network.protocol.BundlerInfo;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
import net.minecraft.network.protocol.game.ClientboundSectionBlocksUpdatePacket;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Only ordinary block deltas. Incoming states never supply authoritative evidence.
 * Supports flat block-only bundles; mixed/nested update bundles abort before output. */
public final class MinecraftBlockUpdatePacketAdapter {
    public Plan inspect(Packet<?> packet) {
        Objects.requireNonNull(packet, "packet");
        var entries = new ArrayList<Entry>();
        boolean bundled = packet instanceof BundlePacket<?>;
        if (bundled) {
            if (!(packet instanceof ClientboundBundlePacket bundle)) throw new IllegalArgumentException("Unsupported bundle type");
            for (var child : bundle.subPackets()) {
                if (entries.size() == BundlerInfo.BUNDLE_SIZE_LIMIT) throw new IllegalArgumentException("Oversized bundle");
                if (child instanceof BundlePacket<?>) throw new IllegalArgumentException("Nested bundle is not supported");
                entries.add(entry(Objects.requireNonNull(child, "bundle child")));
            }
        } else entries.add(entry(packet));
        boolean updates = entries.stream().anyMatch(e -> !e.positions().isEmpty());
        if (bundled && updates && entries.stream().anyMatch(e -> !blockPacket(e.original()))) {
            throw new IllegalArgumentException("Mixed block-update bundle is not supported");
        }
        return new Plan(packet, List.copyOf(entries), bundled);
    }

    private static boolean blockPacket(Packet<?> packet) {
        return packet instanceof ClientboundBlockUpdatePacket || packet instanceof ClientboundSectionBlocksUpdatePacket;
    }

    private static Entry entry(Packet<?> packet) {
        var positions = new LinkedHashSet<BlockPos>();
        if (packet instanceof ClientboundBlockUpdatePacket single) positions.add(single.getPos().immutable());
        if (packet instanceof ClientboundSectionBlocksUpdatePacket section) {
            section.runUpdates((position, ignored) -> {
                if (!positions.add(position.immutable())) throw new IllegalArgumentException("Duplicate section position");
                if (positions.size() > 4096) throw new IllegalArgumentException("Oversized section delta");
            });
            if (!positions.isEmpty()) {
                SectionPos expected = SectionPos.of(positions.iterator().next());
                if (positions.stream().anyMatch(p -> !SectionPos.of(p).equals(expected))) {
                    throw new IllegalArgumentException("Section delta spans sections");
                }
            }
        }
        return new Entry(packet, List.copyOf(positions));
    }

    /** Constructors copy only listed states. No complete-section scan/copy or packet-field mutation. */
    public Packet<?> prepare(Plan plan, Map<BlockPos, BlockState> states, Map<BlockPos, LevelChunkSection> sections) {
        if (plan.positions().isEmpty()) return plan.original();
        var output = new ArrayList<Packet<? super ClientGamePacketListener>>();
        for (var entry : plan.entries()) {
            Packet<? super ClientGamePacketListener> selected;
            if (entry.original() instanceof ClientboundBlockUpdatePacket) {
                BlockPos position = entry.positions().getFirst();
                selected = new ClientboundBlockUpdatePacket(position, Objects.requireNonNull(states.get(position)));
            } else if (entry.original() instanceof ClientboundSectionBlocksUpdatePacket && !entry.positions().isEmpty()) {
                BlockPos first = entry.positions().getFirst();
                var relative = new ShortOpenHashSet();
                for (var position : entry.positions()) relative.add(SectionPos.sectionRelativePos(position));
                var packet = new ClientboundSectionBlocksUpdatePacket(SectionPos.of(first), relative,
                        Objects.requireNonNull(sections.get(first)));
                packet.runUpdates((position, state) -> {
                    if (states.get(position) != state) throw new IllegalStateException("Section changed during packet preparation");
                });
                selected = packet;
            } else if (entry.original() instanceof ClientboundSectionBlocksUpdatePacket empty) selected = empty;
            else throw new IllegalArgumentException("Unsupported update member");
            output.add(selected);
        }
        return plan.bundled() ? new ClientboundBundlePacket(List.copyOf(output)) : output.getFirst();
    }

    public record Entry(Packet<?> original, List<BlockPos> positions) { }
    public record Plan(Packet<?> original, List<Entry> entries, boolean bundled) {
        public List<BlockPos> positions() {
            var unique = new LinkedHashSet<BlockPos>();
            for (var entry : entries) unique.addAll(entry.positions());
            return List.copyOf(unique);
        }
    }
}
