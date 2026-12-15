package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment;

import io.netty.channel.ChannelFutureListener;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.level.block.Blocks;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;

import static com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftResidencyBaselineCoordinatorTest.*;
import static com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftRepresentationResidency.CorrectionObligation.Scope.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class MinecraftCorrectionTickIntegrationTest {
    private final Fixture f=fixture();
    private final MinecraftServerRepresentationLifecycleCoordinator lifecycle=new MinecraftServerRepresentationLifecycleCoordinator();
    private final ArrayList<ChannelFutureListener> writes=new ArrayList<>();
    private final ArrayList<Runnable> tasks=new ArrayList<>();
    private final ArrayList<ClientboundBlockUpdatePacket> packets=new ArrayList<>();
    private Runnable tick=()->lifecycle.onEndServerTick(f.server());
    private int stamp;

    MinecraftCorrectionTickIntegrationTest() {
        var listener=mock(ServerGamePacketListenerImpl.class); listener.player=f.player(); f.player().connection=listener;
        when(listener.isAcceptingMessages()).thenReturn(true);
        when(((MinecraftRepresentationRuntimeAccess)f.server()).mundozAntiXray$isV2RepresentationAuthority()).thenReturn(true);
        when(f.chunk().getBlockState(any(BlockPos.class))).thenReturn(Blocks.DIAMOND_ORE.defaultBlockState());
        var binder=f.residency().protectedState().orElseThrow().subjectBinder();
        binder.bindCompleteInventory(FIRST.getY()>>4,f.inventory().inventory(f.sections()[0]));
        doAnswer(call->{ tasks.add(call.getArgument(0)); return null; }).when(f.server()).executeIfPossible(any());
        doAnswer(call->{
            var subject=binder.existingBinding(FIRST).orElseThrow().subject();
            assertEquals(com.amadeu.mundozantixray.domain.model.ReplacementResult.keepVisible(),
                    f.residency().protectedState().orElseThrow().disclosureLifecycle().approve(subject,
                            com.amadeu.mundozantixray.domain.model.ReplacementResult.replaceWith(
                                    com.amadeu.mundozantixray.domain.model.ReplacementRepresentation.STONE)));
            packets.add(call.getArgument(0)); writes.add(call.getArgument(1)); return null;
        }).when(listener).send(any(ClientboundBlockUpdatePacket.class),any(ChannelFutureListener.class));
        f.runtime().requireCorrection(f.player(),f.residency(),FIRST);
    }

    @AfterEach void cleanup() {
        lifecycle.onServerStopping(f.server());
        framework().clearInlineMocks();
    }
    private void advance() { when(f.server().getTickCount()).thenReturn(stamp++); tick.run(); }
    private void complete(boolean success) throws Exception {
        writes.getLast().operationComplete(MinecraftCorrectionWriteReceiptTest.future(success));
        while(!tasks.isEmpty()) tasks.removeFirst().run();
    }

    @Test void legacyDebtIsNotServicedByNativeTick() {
        advance(); advance(); tick.run();
        assertTrue(packets.isEmpty()); assertTrue(writes.isEmpty()); assertTrue(tasks.isEmpty());
        assertEquals(POSITIONS,f.residency().correctionSummary().scope());
        assertFalse(f.residency().correctionSummary().activeAttempt());
        assertNull(((MinecraftRepresentationRuntimeAccess)f.server()).mundozAntiXray$representationRuntimeAttachment()
                .snapshot().operationalRoot().orElseThrow().existingRevelation());
    }

    /** Invoked by the existing installed transformation audit inside Fabric's loader. */
    public static void verifyInstalledTick() throws Exception {
        var node=new ClassNode();
        new ClassReader(Files.readAllBytes(Path.of(".mixin.out/class/net/minecraft/server/MinecraftServer.class"))).accept(node,0);
        var hooks=node.methods.stream().filter(m->Arrays.stream(m.instructions.toArray()).anyMatch(i->
                i instanceof FieldInsnNode field && field.owner.equals("net/fabricmc/fabric/api/event/lifecycle/v1/ServerTickEvents")
                        && field.name.equals("END_SERVER_TICK"))).toList();
        assertEquals(1,hooks.size()); var hook=hooks.getFirst();
        var tick=node.methods.stream().filter(m->m.name.equals("tickServer")
                && m.desc.equals("(Ljava/util/function/BooleanSupplier;)V")).findFirst().orElseThrow();
        int children=-1,end=-1,count=0;
        for(int i=0;i<tick.instructions.size();i++) if(tick.instructions.get(i) instanceof MethodInsnNode call) {
            if(call.name.equals("tickChildren")) children=i;
            if(call.name.equals(hook.name)) { end=i; count++; }
        }
        assertEquals(1,count); assertTrue(children>=0 && end>children,"END_SERVER_TICK follows tickChildren");
        var callback=net.minecraft.server.MinecraftServer.class.getDeclaredMethod(hook.name,BooleanSupplier.class,CallbackInfo.class);
        callback.setAccessible(true);
        MinecraftServerRepresentationLifecycleCoordinator.register();
        MinecraftServerRepresentationLifecycleCoordinator.register();
        var test=new MinecraftCorrectionTickIntegrationTest();
        test.tick=()->{try { callback.invoke(test.f.server(),(BooleanSupplier)()->true,new CallbackInfo("tickServer",false)); }
            catch(ReflectiveOperationException failure) { throw new AssertionError(failure); }};
        test.legacyDebtIsNotServicedByNativeTick();
        ServerLifecycleEvents.SERVER_STOPPING.invoker().onServerStopping(test.f.server());
        System.out.println("TICK_LEGACY_DISCONNECTED_AUDIT_OK");
    }
}
