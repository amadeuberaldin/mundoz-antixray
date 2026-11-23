package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.Handle;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class MinecraftObservationTraversalIsolationTest {
    private static final String RUNTIME = "com/amadeu/mundozantixray/infrastructure/minecraft/runtime/ownership/MinecraftServerLevelRepresentationRuntime";
    private static final Set<String> ENTRY = Set.of("visitObservationMemberships", "visitObservationCandidates", "isCurrentObservationCandidate");
    private static final Set<String> INTERNAL = Set.of("visitObservationMemberships", "visitObservationCandidates",
            "isCurrentObservationCandidate", "observationEligible", "requireObservationOwner", "visitExistingBindings");

    @Test void traversalHasNoProductionDriverOrUnboundedAcquisitionPath() throws Exception {
        int callers = 0;
        try (var files = Files.walk(Path.of("build/classes/java/main"))) {
            for (var file : files.filter(p -> p.toString().endsWith(".class")).toList()) {
                var node = new ClassNode(); new ClassReader(Files.readAllBytes(file)).accept(node, 0);
                for (var method : node.methods) for (var instruction : method.instructions) {
                    if (instruction instanceof InvokeDynamicInsnNode dynamic) {
                        for (var argument : dynamic.bsmArgs) if (argument instanceof Handle handle
                                && handle.getOwner().equals(RUNTIME) && ENTRY.contains(handle.getName())) {
                            fail("Unexpected production traversal method reference: " + node.name);
                        }
                    }
                    if (!(instruction instanceof MethodInsnNode call)) continue;
                    if (call.owner.equals(RUNTIME) && ENTRY.contains(call.name)) {
                        assertEquals(RUNTIME, node.name, "No tick, Mixin or output consumer authorized"); callers++;
                    }
                    if (!INTERNAL.contains(method.name)) continue;
                    assertFalse(call.owner.contains("ObservationPath") || call.owner.startsWith("net/minecraft/network/"));
                    assertFalse(Set.of("continuityFailure", "inventory", "bindCompleteInventory", "acquire", "release",
                            "requireCorrection", "commitVisibility", "send", "getBlockState", "entrySet", "values", "keySet").contains(call.name),
                            () -> method.name + " must not call " + call.name);
                }
            }
        }
        assertEquals(1, callers); // Only candidate enumeration's immediate freshness filter.
    }
}
