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

    @Test void realDeliveryCommitsBeforeHandoffAndCompletesOnServerThread() throws Exception {
        advance(); assertEquals(1,packets.size()); assertEquals(FIRST,packets.getFirst().getPos());
        assertSame(Blocks.DIAMOND_ORE.defaultBlockState(),packets.getFirst().getBlockState());
        tick.run(); assertEquals(1,packets.size());
        Thread owner=Thread.currentThread(); when(f.server().isSameThread()).thenAnswer(c->Thread.currentThread()==owner);
        var failure=new AtomicReference<Throwable>();
        var network=new Thread(()->{try { writes.getFirst().operationComplete(MinecraftCorrectionWriteReceiptTest.future(true)); }
            catch(Throwable error) { failure.set(error); }});
        clearInvocations(f.chunk(),f.tracker()); network.start(); network.join();
        assertNull(failure.get()); verifyNoInteractions(f.chunk(),f.tracker());
        assertTrue(f.residency().correctionSummary().activeAttempt());
        assertEquals(1,tasks.size()); tasks.removeFirst().run();
        assertEquals(NONE,f.residency().correctionSummary().scope());
        advance(); assertEquals(1,packets.size());
    }

    @Test void asynchronousFailureRetriesOnLaterTickWithoutNewPlayerActivity() throws Exception {
        advance(); complete(false); assertEquals(POSITIONS,f.residency().correctionSummary().scope());
        advance(); assertEquals(2,packets.size()); complete(true);
        assertEquals(NONE,f.residency().correctionSummary().scope());
    }

    @Test void newerDebtSurvivesAndExitMakesOldCallbackStale() throws Exception {
        advance(); f.runtime().requireCorrection(f.player(),f.residency(),FIRST); complete(true);
        assertEquals(POSITIONS,f.residency().correctionSummary().scope());
        advance(); f.runtime().endResidency(f.player(),CHUNK); var next=f.runtime().beginResidency(f.player(),CHUNK);
        complete(false); assertEquals(NONE,next.correctionSummary().scope());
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
        test.realDeliveryCommitsBeforeHandoffAndCompletesOnServerThread();
        ServerLifecycleEvents.SERVER_STOPPING.invoker().onServerStopping(test.f.server());
        System.out.println("TICK_CORRECTION_LIFECYCLE_AUDIT_OK");
    }
}
