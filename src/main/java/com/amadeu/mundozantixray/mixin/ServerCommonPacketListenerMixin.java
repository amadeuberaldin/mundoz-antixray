package com.amadeu.mundozantixray.mixin;

import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftOrdinaryBlockUpdateCoordinator;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.netty.channel.ChannelFutureListener;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerCommonPacketListenerImpl;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/** Inert under V1; the original operation retains vanilla's exception and flush semantics. */
@Mixin(ServerCommonPacketListenerImpl.class)
public abstract class ServerCommonPacketListenerMixin {
    @Shadow @Final protected MinecraftServer server;
    @Unique private final MinecraftOrdinaryBlockUpdateCoordinator mundozAntiXray$ordinaryUpdates =
            new MinecraftOrdinaryBlockUpdateCoordinator();

    @WrapOperation(method = "send(Lnet/minecraft/network/protocol/Packet;Lio/netty/channel/ChannelFutureListener;)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/network/Connection;send(Lnet/minecraft/network/protocol/Packet;Lio/netty/channel/ChannelFutureListener;Z)V"),
            require = 1, allow = 1)
    private void mundozAntiXray$accountOrdinaryUpdate(Connection connection, Packet<?> packet,
            ChannelFutureListener completion, boolean flush, Operation<Void> original) {
        mundozAntiXray$ordinaryUpdates.send(server, (ServerCommonPacketListenerImpl) (Object) this,
                packet, completion, flush, (selected, callback, flushing) ->
                        original.call(connection, selected, callback, flushing));
    }
}
