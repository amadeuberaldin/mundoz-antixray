package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

/** Installed native send check: no replacement accounting wrapper. */
public final class OrdinaryUpdateMixinTransformationAudit {
    public static void main(String[] args) throws Exception {
        if (args.length == 0) {
            ChunkOutputMixinTransformationAudit.main(args);
            return;
        }
        BaselineMixinTransformationAudit.main(new String[]{"transform"});
        var loader = net.fabricmc.loader.impl.launch.FabricLauncherBase.getLauncher().getTargetClassLoader();
        Class.forName("net.minecraft.server.network.ServerCommonPacketListenerImpl",true,loader);
        var node = new ClassNode();
        new ClassReader(Files.readAllBytes(Path.of(".mixin.out/class/net/minecraft/server/network/ServerCommonPacketListenerImpl.class"))).accept(node,0);
        if (node.methods.stream().anyMatch(m -> m.name.contains("accountOrdinaryUpdate")))
            throw new AssertionError("Legacy ordinary-update wrapper remains installed");
        var send = node.methods.stream().filter(m -> m.name.equals("send") && m.desc.equals(
                "(Lnet/minecraft/network/protocol/Packet;Lio/netty/channel/ChannelFutureListener;)V")).findFirst().orElseThrow();
        long calls = Arrays.stream(send.instructions.toArray()).filter(i -> i instanceof MethodInsnNode c
                && c.owner.equals("net/minecraft/network/Connection") && c.name.equals("send")
                && c.desc.equals("(Lnet/minecraft/network/protocol/Packet;Lio/netty/channel/ChannelFutureListener;Z)V")).count();
        if (calls != 1 || send.tryCatchBlocks.stream().noneMatch(t -> "java/lang/Throwable".equals(t.type)))
            throw new AssertionError("Native handoff/exception handling changed");
        var probe = Class.forName(MinecraftNativePacketForwardingTest.class.getName(),true,loader)
                .getDeclaredMethod("verifyInstalledNativeSend");
        probe.setAccessible(true); probe.invoke(null);
        System.out.println("ORDINARY_UPDATE_DISCONNECTED_AUDIT_OK");
    }
}
