package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import java.nio.file.*;
import java.util.Arrays;
import java.util.function.BooleanSupplier;
import static org.junit.jupiter.api.Assertions.*;
class MinecraftOperationalTickIntegrationTest {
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
        var f = MinecraftOperationalFixture.fixture();
        callback.invoke(f.server(), (BooleanSupplier) () -> true, new CallbackInfo("tickServer", false));
        assertNull(f.root().existingRevelation());
        ServerLifecycleEvents.SERVER_STOPPING.invoker().onServerStopping(f.server());
        System.out.println("TICK_STATELESS_LIFECYCLE_AUDIT_OK");
    }
}
