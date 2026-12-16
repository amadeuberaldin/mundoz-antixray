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
    @Test void coordinationHasNoSnapshotCopiesOrContentScans() throws Exception {
        try (var paths = Files.walk(Path.of("build/classes/java/main/" + PREFIX))) {
            for (var path : paths.filter(p -> p.getFileName().toString().startsWith("MinecraftChunkOutputCoordinator")
                    && p.toString().endsWith(".class")).toList()) {
                var node = new ClassNode(); new ClassReader(Files.readAllBytes(path)).accept(node, 0);
                assertFalse(node.name.contains("SectionEvidence"));
                for (var method : node.methods) for (var instruction : method.instructions) {
                    if (instruction instanceof MethodInsnNode call) {
                        assertFalse(Set.of("copy", "getBlockState", "getNoiseBiome", "capture", "execute",
                                "executeIfPossible", "managedBlock", "join", "schedule", "submit").contains(call.name),
                                node.name + "." + method.name + ": " + call.name);
                    }
                }
            }
        }
        var coordinator = read(MinecraftChunkOutputCoordinator.class);
        var write = coordinator.methods.stream().filter(m -> m.name.equals("writeSection")).findFirst().orElseThrow();
        var calls = calls(write);
        int prepare = index(calls, "prepare"), append = index(calls, "appendSerialized");
        assertEquals(prepare + 1, append, "No intervening callback between preparation and append");
        assertEquals(1, calls.stream().filter(c -> c.name.equals("ready")).count());
    }

    @Test void installedExtractionIsSynchronousAndBlockEntityCallbacksFollowIt() throws Exception {
        var data = read(net.minecraft.network.protocol.game.ClientboundLevelChunkPacketData.class);
        var constructor = data.methods.stream().filter(m -> m.name.equals("<init>")
                && m.desc.equals("(Lnet/minecraft/world/level/chunk/LevelChunk;)V")).findFirst().orElseThrow();
        var construction = calls(constructor);
        assertTrue(index(construction, "extractChunkData") < index(construction, "create"));
        var extract = data.methods.stream().filter(m -> m.name.equals("extractChunkData")).findFirst().orElseThrow();
        var extraction = calls(extract);
        assertEquals(1, extraction.stream().filter(c -> c.owner.endsWith("LevelChunkSection")
                && c.name.equals("write")).count());
        assertTrue(extraction.stream().allMatch(c -> Set.of("getSections", "write", "<init>", "writerIndex",
                "capacity").contains(c.name)), "Installed extraction contract changed");
    }

    private static ClassNode read(Class<?> type) throws Exception {
        try (var input = type.getResourceAsStream("/" + type.getName().replace('.', '/') + ".class")) {
            assertNotNull(input);
            var node = new ClassNode(); new ClassReader(input).accept(node, 0); return node;
        }
    }
    private static java.util.List<MethodInsnNode> calls(MethodNode method) {
        return java.util.Arrays.stream(method.instructions.toArray()).filter(MethodInsnNode.class::isInstance)
                .map(MethodInsnNode.class::cast).toList();
    }
    private static int index(java.util.List<MethodInsnNode> calls, String name) {
        return calls.indexOf(calls.stream().filter(c -> c.name.equals(name)).findFirst().orElseThrow());
    }
}
