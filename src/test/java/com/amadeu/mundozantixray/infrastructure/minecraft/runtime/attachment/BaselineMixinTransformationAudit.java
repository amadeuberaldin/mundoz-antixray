package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

/** Installed disconnection check. Native/Fabric initial transmission remains intact. */
public final class BaselineMixinTransformationAudit {
    public static void main(String[] arguments) throws Exception {
        if (arguments.length == 0) {
            ChunkOutputMixinTransformationAudit.main(arguments);
            return;
        }
        MutationMixinTransformationAudit.main(new String[]{"transform"});
        var sender = new ClassNode();
        new ClassReader(Files.readAllBytes(Path.of(".mixin.out/class/net/minecraft/server/network/PlayerChunkSender.class"))).accept(sender,0);
        if (sender.methods.stream().anyMatch(m -> m.name.contains("establishBaselineBeforeSend")))
            throw new AssertionError("Legacy baseline wrapper remains installed");
        long nativeCalls = sender.methods.stream().flatMap(m -> Arrays.stream(m.instructions.toArray()))
                .filter(i -> i instanceof MethodInsnNode c && c.owner.equals(sender.name) && c.name.equals("sendChunk")
                        && c.desc.equals("(Lnet/minecraft/server/network/ServerGamePacketListenerImpl;Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/level/chunk/LevelChunk;)V")).count();
        if (nativeCalls != 1) throw new AssertionError("Native initial transmission must remain exactly once");
        System.out.println("BASELINE_DISCONNECTED_AUDIT_OK");
    }
}
