package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment;

import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.binding.MinecraftResidencySubjectBinder.BoundCandidate;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftRepresentationResidency;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.level.chunk.LevelChunk;

import java.util.Objects;

/**
 * Disconnected synchronous position handoff for an already-established binding.
 * Preparation is recomputed for every attempt. Its ephemeral evidence is consumed
 * without yielding, scheduling, loading, task pumping, reentrant callbacks, or world
 * mutation between the final freshness proof and handoff. There is no production caller.
 */
public final class MinecraftCurrentBindingRepresentationDelivery {
    private final MinecraftCurrentBindingRepresentationPreparer preparer;

    public MinecraftCurrentBindingRepresentationDelivery() {
        this(new MinecraftCurrentBindingRepresentationPreparer());
    }

    public MinecraftCurrentBindingRepresentationDelivery(MinecraftCurrentBindingRepresentationPreparer preparer) {
        this.preparer = Objects.requireNonNull(preparer, "preparer");
    }

    /**
     * Returns true only when the exact recipient's synchronous send call returns
     * normally, never as evidence of transmission, receipt, application, or rendering.
     * False denotes ordinary admission rejection or stale/unavailable preparation.
     * Structural failures and fatal Errors propagate. Exposure commitment precedes
     * handoff and is never rolled back, including when send enqueues before throwing.
     */
    public boolean deliver(
            ServerLevel level, ServerPlayer player, MinecraftRepresentationResidency expectedResidency,
            LevelChunk candidate, BoundCandidate binding
    ) {
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(player, "player");
        Objects.requireNonNull(expectedResidency, "expectedResidency");
        Objects.requireNonNull(candidate, "candidate");
        Objects.requireNonNull(binding, "binding");
        MinecraftServer server = Objects.requireNonNull(level.getServer(), "level.server");
        if (!server.isSameThread()) throw new IllegalStateException("Delivery requires the server thread");

        ServerGamePacketListenerImpl listener = player.connection;
        if (!admitted(player, listener)) return false;
        var preparation = preparer.prepare(level, player, expectedResidency, candidate, binding);
        if (preparation.isEmpty()) return false;
        var prepared = preparation.orElseThrow();
        var protectedState = expectedResidency.protectedState().orElseThrow(
                () -> new IllegalStateException("Prepared delivery protected components are absent"));
        var disclosure = protectedState.disclosureLifecycle();
        if (!admitted(player, listener)) return false;

        var packet = new ClientboundBlockUpdatePacket(binding.authoritativePosition(), prepared.representationState());
        if (prepared.exposesAuthoritativeState()) {
            disclosure.commitVisibility(binding.subject());
        }
        listener.send(packet);
        return true;
    }

    private static boolean admitted(ServerPlayer player, ServerGamePacketListenerImpl listener) {
        if (player.hasDisconnected()) return false;
        if (listener == null || player.connection != listener || listener.player != player) {
            throw new IllegalStateException("Delivery requires the exact player/listener association");
        }
        return listener.isAcceptingMessages();
    }
}
