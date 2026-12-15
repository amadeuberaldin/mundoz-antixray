package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class MinecraftChunkOutputIsolationTest {
    private static final String PREFIX = "com/amadeu/mundozantixray/infrastructure/minecraft/runtime/attachment/";
    private static final String COORDINATOR = PREFIX + "MinecraftChunkOutputCoordinator";

    @Test void onlyNativeOutputCallersUseBridgeWithoutLegacyAccounting() throws Exception {
        var callers = new HashSet<String>();
        try (var paths = Files.walk(Path.of("build/classes/java/main"))) {
            for (var path : paths.filter(p -> p.toString().endsWith(".class")).toList()) {
                var node = new ClassNode(); new ClassReader(Files.readAllBytes(path)).accept(node,0);
                for (var method : node.methods) for (var insn : method.instructions) {
                    if (!(insn instanceof MethodInsnNode call)) continue;
                    if (call.owner.equals(COORDINATOR) && !node.name.startsWith(COORDINATOR)) callers.add(node.name);
                    if (!node.name.startsWith(COORDINATOR)) continue;
                    if (call.name.equals("<init>") && call.owner.startsWith("net/minecraft/network/protocol/")) {
                        fail("Coordinator must not construct packets");
                    }
                    assertFalse(Set.of("beginResidency", "ensureBaseline", "bindCompleteInventory", "completeCorrection",
                            "claimCorrection", "setBlockState", "setBlock", "getChunk", "getChunkFuture", "register").contains(call.name),call.name);
                    assertFalse(call.owner.contains("CorrectionService") || call.owner.contains("Observation")
                            || call.owner.contains("CorrectionReadiness") || call.owner.contains("SectionRepresentationComposer")
                            || call.owner.contains("ResidencySubjectBinder") || call.owner.contains("Disclosure")
                            || call.owner.contains("ReplacementEvaluation") || call.owner.contains("ReplacementPolicy"));
                    assertFalse(call.owner.equals("net/minecraft/network/Connection"));
                    assertFalse(call.owner.equals("net/minecraft/server/network/PlayerChunkSender"));
                    assertNotEquals("send",call.name,"Native operation alone owns packet handoff");
                }
            }
        }
        assertEquals(Set.of("com/amadeu/mundozantixray/mixin/PlayerChunkSenderMixin",
                "com/amadeu/mundozantixray/mixin/ClientboundLevelChunkPacketDataMixin"),callers);
    }

    @Test void noFailureReceiptOrHistoricalEvidenceIsRetained() {
        assertFalse(java.util.Arrays.stream(MinecraftChunkOutputCoordinator.class.getDeclaredClasses())
                .anyMatch(type -> type.getSimpleName().equals("FailedChunk")));
    }
}
