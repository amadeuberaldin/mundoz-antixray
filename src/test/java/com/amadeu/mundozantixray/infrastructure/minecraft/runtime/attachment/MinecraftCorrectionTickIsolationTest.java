package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import static org.junit.jupiter.api.Assertions.*;

class MinecraftCorrectionTickIsolationTest {
    private static final String PREFIX="com/amadeu/mundozantixray/infrastructure/minecraft/runtime/attachment/";
    private static final String DRIVER=PREFIX+"MinecraftCorrectionTickDriver";
    private static final String LIFECYCLE=PREFIX+"MinecraftServerRepresentationLifecycleCoordinator";

    @Test void onlyLifecycleCallsDriverAndOnlyDriverStepsService() throws Exception {
        var callers=new HashSet<String>(); int steps=0, tickRegistrations=0;
        try(var files=Files.walk(Path.of("build/classes/java/main"))) {
            for(var path:files.filter(p->p.toString().endsWith(".class")).toList()) {
                var node=new ClassNode(); new ClassReader(Files.readAllBytes(path)).accept(node,0);
                for(var method:node.methods) for(var insn:method.instructions) {
                    if(insn instanceof FieldInsnNode field && field.owner.endsWith("/ServerTickEvents")) {
                        assertEquals(LIFECYCLE,node.name); assertEquals("END_SERVER_TICK",field.name); tickRegistrations++;
                    }
                    if(!(insn instanceof MethodInsnNode call)) continue;
                    if(call.owner.equals(DRIVER) && !node.name.startsWith(DRIVER)) callers.add(node.name);
                    if(call.owner.equals(PREFIX+"MinecraftCorrectionService") && call.name.equals("step")) {
                        assertEquals(DRIVER,node.name); steps++;
                    }
                    if(!node.name.startsWith(DRIVER)) continue;
                    assertFalse(call.owner.startsWith("net/minecraft/network/"));
                    assertFalse(call.owner.contains("Observation") || call.owner.contains("RepresentationPreparer"));
                    assertFalse(Set.of("beginResidency","bindCompleteInventory","collect","commitVisibility","send","setBlockState").contains(call.name));
                }
            }
        }
        assertEquals(Set.of(LIFECYCLE),callers); assertEquals(1,steps); assertEquals(1,tickRegistrations);
    }
}
