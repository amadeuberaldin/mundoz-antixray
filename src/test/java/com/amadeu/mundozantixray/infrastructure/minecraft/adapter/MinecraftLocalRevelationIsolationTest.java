package com.amadeu.mundozantixray.infrastructure.minecraft.adapter;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import static org.junit.jupiter.api.Assertions.*;

class MinecraftLocalRevelationIsolationTest {
    @Test void evaluationOnlyFeedsDisconnectedDeliveryAndAccessCannotLoadOrSend() throws Exception {
        String prefix = "com/amadeu/mundozantixray/infrastructure/minecraft/adapter/";
        String evaluator = prefix + "MinecraftLocalRevelationEvaluator";
        String access = prefix + "MinecraftAuthoritativeAdjacencyAccess";
        String delivery = "com/amadeu/mundozantixray/infrastructure/minecraft/runtime/revelation/MinecraftStatelessRevelationDelivery";
        try (var files = Files.walk(Path.of("build/classes/java/main"))) {
            for (var path : files.filter(p -> p.toString().endsWith(".class")).toList()) {
                var node = new ClassNode(); new ClassReader(Files.readAllBytes(path)).accept(node, 0);
                for (var method : node.methods) for (var instruction : method.instructions) {
                    if (!(instruction instanceof MethodInsnNode call)) continue;
                    if (call.owner.equals(evaluator)) assertTrue(node.name.startsWith(evaluator) || node.name.equals(delivery), node.name);
                    if (call.owner.startsWith(delivery)) assertTrue(node.name.startsWith(delivery)
                            || node.name.startsWith("com/amadeu/mundozantixray/infrastructure/minecraft/runtime/revelation/MinecraftStatelessRevelationRuntime"), node.name);
                    if (call.name.equals("createsExposure")) assertTrue(Set.of(evaluator,
                            "com/amadeu/mundozantixray/infrastructure/minecraft/runtime/revelation/MinecraftMutationRevelationAdmission",
                            "com/amadeu/mundozantixray/infrastructure/minecraft/runtime/revelation/MinecraftStatelessRevelationRuntime")
                            .contains(node.name), node.name);
                    if (!node.name.startsWith(evaluator) && !node.name.startsWith(access)) continue;
                    assertFalse(call.owner.contains("packet") || call.owner.contains("runtime/"), call.owner);
                    assertFalse(Set.of("getChunk", "getChunkFuture", "addTicket", "send", "execute", "managedBlock",
                            "setBlock", "setBlockState", "mundozAntiXray$isV2RepresentationAuthority").contains(call.name), call.name);
                    if (call.name.equals("getBlockState")) assertEquals("net/minecraft/world/level/chunk/LevelChunkSection", call.owner);
                }
            }
        }
    }
}
