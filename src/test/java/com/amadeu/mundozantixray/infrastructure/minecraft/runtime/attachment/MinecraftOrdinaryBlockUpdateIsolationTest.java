package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class MinecraftOrdinaryBlockUpdateIsolationTest {
    private static final String PREFIX = "com/amadeu/mundozantixray/infrastructure/minecraft/runtime/attachment/";
    private static final String COORDINATOR = PREFIX + "MinecraftOrdinaryBlockUpdateCoordinator";
    private static final String ACCESS = PREFIX + "MinecraftRepresentationRuntimeAccess";
    private static final String AUTHORITY = "mundozAntiXray$isV2RepresentationAuthority";

    @Test void foundationGuardsPrecedeCapturesAndCoordination() throws Exception {
        for (String name : java.util.List.of("LevelChunkMutationMixin", "ChunkMapTrackingMixin",
                "PlayerChunkSenderBaselineMixin", "ChunkMapAvailabilityMixin")) {
            var node = new ClassNode();
            new ClassReader(Files.readAllBytes(Path.of("build/classes/java/main/com/amadeu/mundozantixray/mixin/" + name + ".class")))
                    .accept(node, 0);
            var wrapper = node.methods.stream().filter(m -> m.visibleAnnotations != null
                    && m.visibleAnnotations.stream().anyMatch(a -> a.desc.endsWith("/WrapOperation;")))
                    .findFirst().orElseThrow();
            boolean checked = false;
            for (var instruction : wrapper.instructions) {
                if (instruction instanceof org.objectweb.asm.tree.InvokeDynamicInsnNode) {
                    assertTrue(checked, name + " captures before authority check");
                }
                if (instruction instanceof MethodInsnNode call) {
                    if (call.name.equals(AUTHORITY)) checked = true;
                    if (call.owner.contains("Coordinator") || call.name.equals("getFullStatus")
                            || call.name.equals("immutable") || call.name.equals("getChunkNow")
                            || call.name.equals("onTrackingAdded") || call.name.equals("onTrackingRemoved")) {
                        assertTrue(checked, name + ": " + call.name);
                    }
                }
            }
            assertTrue(checked, name);
        }
    }

    @Test void productionAuthorityHasOnlyDefaultFalseAndNoOverridesOrActivation() throws Exception {
        int definitions = 0;
        Set<String> queries = new HashSet<>();
        try (var files = Files.walk(Path.of("build/classes/java/main"))) {
            for (var path : files.filter(p -> p.toString().endsWith(".class")).toList()) {
                var node = new ClassNode(); new ClassReader(Files.readAllBytes(path)).accept(node, 0);
                for (var method : node.methods) {
                    if (method.name.equals(AUTHORITY)) {
                        definitions++;
                        assertEquals(ACCESS, node.name);
                        var instructions = java.util.Arrays.stream(method.instructions.toArray())
                                .mapToInt(i -> i.getOpcode()).filter(i -> i >= 0).toArray();
                        assertArrayEquals(new int[]{Opcodes.ICONST_0, Opcodes.IRETURN}, instructions);
                    }
                    for (var instruction : method.instructions) if (instruction instanceof MethodInsnNode call && call.name.equals(AUTHORITY)) {
                        queries.add(node.name);
                    }
                }
            }
        }
        assertEquals(1, definitions);
        assertEquals(Set.of(COORDINATOR, PREFIX + "MinecraftChunkOutputCoordinator",
                PREFIX + "MinecraftRepresentationMutationCoordinator",
                "com/amadeu/mundozantixray/infrastructure/minecraft/runtime/ownership/MinecraftServerRepresentationRuntime",
                "com/amadeu/mundozantixray/infrastructure/minecraft/runtime/revelation/MinecraftStatelessRevelationRuntime",
                "com/amadeu/mundozantixray/infrastructure/minecraft/runtime/revelation/MinecraftMutationRevelationAdmission",
                "com/amadeu/mundozantixray/infrastructure/minecraft/runtime/mutation/MinecraftPistonMutationContext",
                PREFIX + "MinecraftAuthoritativeCorrectionDelivery", PREFIX + "MinecraftServerRepresentationLifecycleCoordinator",
                "com/amadeu/mundozantixray/mixin/LevelChunkMutationMixin",
                "com/amadeu/mundozantixray/mixin/ChunkMapTrackingMixin",
                "com/amadeu/mundozantixray/mixin/PlayerChunkSenderBaselineMixin",
                "com/amadeu/mundozantixray/mixin/ChunkMapAvailabilityMixin"), queries);
    }

    @Test void onlyCommonSendHookCallsCoordinatorAndNoHiddenPolicyOrSchedulerWasAdded() throws Exception {
        var consumers = new HashSet<String>();
        try (var files = Files.walk(Path.of("build/classes/java/main"))) {
            for (var path : files.filter(p -> p.toString().endsWith(".class")).toList()) {
                var node = new ClassNode(); new ClassReader(Files.readAllBytes(path)).accept(node, 0);
                for (var method : node.methods) for (var instruction : method.instructions) {
                    if (!(instruction instanceof MethodInsnNode call)) continue;
                    if (call.owner.equals(COORDINATOR) && !node.name.startsWith(COORDINATOR)) consumers.add(node.name);
                    if (call.owner.equals(PREFIX + "MinecraftCorrectionService") && call.name.equals("step")) {
                        assertTrue(Set.of(PREFIX + "MinecraftCorrectionService", PREFIX + "MinecraftCorrectionTickDriver").contains(node.name));
                    }
                    if (!node.name.startsWith(COORDINATOR)) continue;
                    assertFalse(call.owner.contains("RepresentationPreparer") || call.owner.contains("RepresentationComposer"));
                    assertFalse(call.owner.contains("Observation") || call.owner.contains("Replacement"), call.owner);
                    assertFalse(Set.of("approve", "commitVisibility", "setBlockState", "setBlock", "beginResidency",
                            "getChunk", "getChunkFuture", "schedule", "register").contains(call.name), call.name);
                    assertFalse(call.owner.equals("net/minecraft/network/Connection"), "Recursive/bypassing connection send");
                    assertFalse(call.owner.startsWith("net/minecraft/server/network/Server") && call.name.equals("send"));
                }
            }
        }
        assertEquals(Set.of("com/amadeu/mundozantixray/mixin/ServerCommonPacketListenerMixin"), consumers);
    }

    @Test void newCoordinatorRetainsOnlyStatelessDependencies() {
        for (var field : MinecraftOrdinaryBlockUpdateCoordinator.class.getDeclaredFields()) {
            String name = field.getType().getSimpleName();
            assertTrue(Set.of("MinecraftBlockUpdatePacketAdapter", "MinecraftProtectedSectionCandidateInventory",
                    "MinecraftAuthoritativeBlockUpdateCaptureCoordinator", "MinecraftAuthoritativeExposureAccountant").contains(name), name);
        }
    }
}
