package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment;

import io.netty.channel.ChannelFuture;
import io.netty.channel.ChannelFutureListener;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.server.network.ServerCommonPacketListenerImpl;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.junit.jupiter.api.Test;
import java.util.Arrays;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class MinecraftNativePacketForwardingTest {
    @Test void productionRegistrationExcludesHistoricalWrappers() throws Exception {
        try(var input=getClass().getResourceAsStream("/mundoz_antixray.mixins.json")) {
            String configuration=new String(input.readAllBytes(),java.nio.charset.StandardCharsets.UTF_8);
            assertFalse(configuration.contains("ServerCommonPacketListenerMixin"));
            assertFalse(configuration.contains("PlayerChunkSenderBaselineMixin"));
        }
    }

    /** Native installed send, including V2-selected server: unchanged packet/callback and vanilla failure wrapping. */
    public static void verifyInstalledNativeSend() throws Exception {
        assertFalse(Arrays.stream(ServerCommonPacketListenerImpl.class.getDeclaredMethods())
                .anyMatch(m -> m.getName().contains("accountOrdinaryUpdate")));
        var f=MinecraftResidencyBaselineCoordinatorTest.fixture();
        when(((MinecraftRepresentationRuntimeAccess)f.server()).mundozAntiXray$isV2RepresentationAuthority()).thenReturn(true);
        var listener=mock(ServerGamePacketListenerImpl.class);
        var connection=mock(Connection.class);
        for(var entry:java.util.Map.of("server",(Object)f.server(),"connection",connection).entrySet()) {
            var field=ServerCommonPacketListenerImpl.class.getDeclaredField(entry.getKey());
            field.setAccessible(true); field.set(listener,entry.getValue());
        }
        var packet=new net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket(
                net.minecraft.core.BlockPos.ZERO,net.minecraft.world.level.block.Blocks.DIAMOND_ORE.defaultBlockState());
        var callback=mock(ChannelFutureListener.class);
        doCallRealMethod().when(listener).send(any(Packet.class),any(ChannelFutureListener.class));
        var future=mock(ChannelFuture.class);
        doAnswer(call -> { call.<ChannelFutureListener>getArgument(1).operationComplete(future); return null; })
                .when(connection).send(same(packet),same(callback),eq(true));
        listener.send(packet,callback);
        verify(connection).send(same(packet),same(callback),eq(true));
        verify(callback).operationComplete(future);
        var failure=new IllegalArgumentException("native write failure");
        doThrow(failure).when(connection).send(same(packet),same(callback),eq(true));
        var thrown=assertThrows(net.minecraft.ReportedException.class,()->listener.send(packet,callback));
        assertSame(failure,thrown.getCause());
        verify(connection,times(2)).send(same(packet),same(callback),eq(true));
        assertEquals(com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftRepresentationResidency.CorrectionObligation.Scope.NONE,
                f.residency().correctionSummary().scope());
    }
}
