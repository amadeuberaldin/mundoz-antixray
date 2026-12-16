package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.revelation;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class MinecraftMutationRevelationAdmissionIsolationTest {
    @Test void operationalAdmissionHasNoHistoricalEntryAndCannotEvaluateOrDeliver() throws Exception {
        String prefix = "com/amadeu/mundozantixray/infrastructure/minecraft/runtime/";
        String admission = prefix + "revelation/MinecraftMutationRevelationAdmission";
        String coordinator = prefix + "attachment/MinecraftRepresentationMutationCoordinator";
        int entryDefinitions = 0, admissionCalls = 0;
        try (var files = Files.walk(Path.of("build/classes/java/main"))) {
            for (var path : files.filter(p -> p.toString().endsWith(".class")).toList()) {
                var node = new ClassNode(); new ClassReader(Files.readAllBytes(path)).accept(node, 0);
                for (var method : node.methods) {
                    if (method.name.equals("observeSectionWriteAndAdmit")) {
                        assertEquals(coordinator, node.name); entryDefinitions++;
                    }
                    for (var instruction : method.instructions) {
                        if (!(instruction instanceof MethodInsnNode call)) continue;
                        assertFalse(call.name.equals("observeSectionWriteAndAdmit"), node.name);
                        if (call.owner.equals(admission)) {
                            assertTrue(node.name.equals(coordinator)
                                    || node.name.startsWith(prefix + "revelation/MinecraftStatelessRevelationRuntime"));
                            assertTrue(Set.of("admit", "<init>").contains(call.name));
                            admissionCalls++;
                        }
                        if (!node.name.startsWith(admission)) continue;
                        assertFalse(Set.of("getChunk", "getChunkFuture", "getPlayers",
                                "send", "evaluateEvidence", "claim", "claimEligible", "addTicket", "execute",
                                "managedBlock", "join", "prepare", "setBlock", "setBlockState").contains(call.name), call.name);
                        assertFalse(call.owner.startsWith("net/minecraft/network/"));
                    }
                }
            }
        }
        assertEquals(0, entryDefinitions);
        assertEquals(2, admissionCalls);
    }
}
