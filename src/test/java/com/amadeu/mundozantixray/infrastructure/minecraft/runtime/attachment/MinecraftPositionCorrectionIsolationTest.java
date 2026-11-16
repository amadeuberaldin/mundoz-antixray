package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Handle;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class MinecraftPositionCorrectionIsolationTest {
    private static final String PREFIX = "com/amadeu/mundozantixray/infrastructure/minecraft/runtime/attachment/";
    private static final String DELIVERY = PREFIX + "MinecraftAuthoritativePositionCorrectionDelivery";
    private static final String RECEIPT = PREFIX + "MinecraftCorrectionWriteReceipt";
    private static final String SERVICE = PREFIX + "MinecraftCorrectionService";

    @Test void compiledAdapterHasOnlyDormantHandoffCallerAndApprovedOutputAndAccounting() throws Exception {
        int sends = 0, accounting = 0;
        try (var files = Files.walk(Path.of("build/classes/java/main"))) {
            for (var file : files.filter(p -> p.toString().endsWith(".class")).toList()) {
                var node = new ClassNode();
                new ClassReader(Files.readAllBytes(file)).accept(node, 0);
                boolean adapter = node.name.equals(DELIVERY) || node.name.equals(RECEIPT);
                for (var method : node.methods) for (var insn : method.instructions) {
                    if (insn instanceof InvokeDynamicInsnNode dynamic) {
                        for (Object arg : dynamic.bsmArgs) if (arg instanceof Handle handle) {
                            if (handle.getOwner().equals(DELIVERY) || handle.getOwner().equals(RECEIPT)) assertTrue(adapter);
                            if (handle.getOwner().equals(SERVICE) && handle.getName().equals("step")) fail("Production service hook");
                        }
                    }
                    if (!(insn instanceof MethodInsnNode call)) continue;
                    if (call.owner.equals(DELIVERY)) assertTrue(Set.of(DELIVERY, PREFIX + "MinecraftAuthoritativeCorrectionDelivery").contains(node.name), "Unapproved positional delivery caller");
                    if (call.owner.equals(RECEIPT)) assertTrue(adapter || node.name.equals(PREFIX + "MinecraftAuthoritativeCorrectionDelivery"), "External receipt owner");
                    if (call.owner.equals(SERVICE) && call.name.equals("step")) assertTrue(Set.of(SERVICE, PREFIX + "MinecraftCorrectionTickDriver").contains(node.name));
                    if (!adapter) continue;
                    assertFalse(call.owner.startsWith("net/fabricmc/"));
                    assertFalse(call.owner.contains("mixin"));
                    assertFalse(Set.of("commitVisibility", "approve", "evaluate", "resolve", "inventory", "collect",
                            "acquire", "bindCompleteInventory", "beginResidency", "beginBaseline", "publishBaseline",
                            "getChunk", "getChunkFuture", "setBlockState", "setBlock", "register").contains(call.name), call.name);
                    assertFalse(call.owner.contains("RepresentationPreparer"));
                    assertFalse(call.owner.contains("RepresentationWriter"));
                    assertFalse(call.owner.contains("ClientboundLevelChunk"));
                    assertFalse(call.owner.contains("ClientboundSection"));
                    if (call.name.equals("send")) {
                        sends++;
                        assertEquals("net/minecraft/server/network/ServerGamePacketListenerImpl", call.owner);
                        assertTrue(call.desc.contains("ChannelFutureListener"));
                    }
                    if (call.name.equals("accountAuthoritativeExposure")) accounting++;
                }
            }
        }
        assertEquals(1, sends);
        assertEquals(1, accounting);
    }

    @Test void receiptDoesNotRetainPreparedWorldOrProtectedMaterial() {
        for (var field : MinecraftCorrectionWriteReceipt.class.getDeclaredFields()) {
            String type = field.getType().getName();
            for (String forbidden : Set.of("BlockState", "LevelChunk", "Capture", "Binding", "Subject", "Packet", "Occurrence")) {
                assertFalse(type.contains(forbidden), type);
            }
        }
    }
}
