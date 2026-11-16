package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment;

import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftRepresentationResidency;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class MinecraftCorrectionServiceIsolationTest {
    private static final String PREFIX = "com/amadeu/mundozantixray/infrastructure/minecraft/runtime/attachment/";
    private static final String SERVICE = PREFIX + "MinecraftCorrectionService";
    private static final String READINESS = PREFIX + "MinecraftCorrectionReadiness";

    @Test void compiledServiceHasNoExternalProductionCallerOrOutputPolicyDependency() throws Exception {
        var accountingCallers = new HashSet<String>();
        try (var paths = Files.walk(Path.of("build/classes/java/main"))) {
            for (var path : paths.filter(p -> p.toString().endsWith(".class")).toList()) {
                var node = new ClassNode();
                new ClassReader(Files.readAllBytes(path)).accept(node, 0);
                boolean service = node.name.startsWith(SERVICE) || node.name.startsWith(READINESS);
                for (var method : node.methods) for (var insn : method.instructions) {
                    if (!(insn instanceof MethodInsnNode call)) continue;
                    if (call.owner.equals(PREFIX + "MinecraftAuthoritativeCorrectionDelivery")) {
                        assertTrue(Set.of(PREFIX + "MinecraftAuthoritativeCorrectionDelivery", PREFIX + "MinecraftCorrectionTickDriver").contains(node.name),
                                "Only the dormant tick driver may construct delivery");
                    }
                    if (call.owner.startsWith(SERVICE) || call.owner.startsWith(READINESS)) {
                        boolean adapter = node.name.equals(PREFIX + "MinecraftAuthoritativeCorrectionDelivery")
                                || node.name.startsWith(PREFIX + "MinecraftChunkOutputCoordinator")
                                || node.name.equals(PREFIX + "MinecraftAuthoritativePositionCorrectionDelivery")
                                || node.name.equals(PREFIX + "MinecraftCorrectionWriteReceipt")
                                || node.name.equals(PREFIX + "MinecraftOrdinaryBlockUpdateCoordinator")
                                || node.name.equals(PREFIX + "MinecraftOrdinaryBlockUpdateCoordinator$Owner")
                                || node.name.equals(PREFIX + "MinecraftOrdinaryBlockUpdateCoordinator$FailedUpdate");
                        assertTrue(service || node.name.equals(PREFIX + "MinecraftCorrectionTickDriver") || (adapter && !call.owner.equals(SERVICE)),
                                () -> "External production correction caller: " + node.name + "." + method.name);
                    }
                    if (call.name.equals("commitVisibility")) accountingCallers.add(node.name);
                    if (!service) continue;
                    assertFalse(call.owner.startsWith("net/minecraft/network/"), call.owner);
                    assertFalse(call.owner.startsWith("io/netty/"), call.owner);
                    assertFalse(call.owner.startsWith("net/fabricmc/"), call.owner);
                    assertFalse(call.owner.contains("mixin"), call.owner);
                    assertFalse(call.owner.contains("AuthoritativeExposureAccountant"), call.owner);
                    assertFalse(call.owner.contains("RepresentationPreparer"), call.owner);
                    assertFalse(call.owner.contains("BlockUpdateCapture"), call.owner);
                    assertFalse(Set.of("commitVisibility", "approve", "send", "acquire", "bind", "beginBaseline",
                            "getBlockState", "getChunk", "getChunkFuture", "register").contains(call.name), call.name);
                }
            }
        }
        assertEquals(Set.of(PREFIX + "MinecraftCurrentBindingRepresentationDelivery",
                PREFIX + "MinecraftAuthoritativeExposureAccountant", PREFIX + "MinecraftSectionRepresentationComposer"), accountingCallers);
    }

    @Test void durableAttemptHasOnlyImmutableScopeAndNoWorldOrProtectedAuthority() {
        var fields = MinecraftRepresentationResidency.CorrectionAttempt.class.getDeclaredFields();
        assertEquals(1, fields.length);
        assertEquals(MinecraftRepresentationResidency.CorrectionObligation.class, fields[0].getType());
        assertTrue(java.lang.reflect.Modifier.isFinal(fields[0].getModifiers()));
        for (var type : List.of(MinecraftRepresentationResidency.CorrectionObligation.class,
                MinecraftRepresentationResidency.CorrectionTiming.class)) {
            for (var field : type.getDeclaredFields()) {
                assertFalse(field.getType().getName().contains("BlockState"));
                assertFalse(field.getType().getName().contains("LevelChunk"));
                assertFalse(field.getType().getName().contains("Binding"));
                assertFalse(field.getType().getName().contains("Subject"));
            }
        }
    }

    @Test void sourceHasNoHookClockOrProductionPolicyDefaults() throws Exception {
        for (String name : List.of("MinecraftCorrectionService", "MinecraftCorrectionReadiness")) {
            String source = Files.readString(Path.of("src/main/java", PREFIX, name + ".java"));
            for (String forbidden : List.of("ServerTickEvents", "@Mixin", "Connection.send", "Clientbound",
                    "currentTimeMillis", "nanoTime", "getGameTime", "getDayTime", "DEFAULT_")) {
                assertFalse(source.contains(forbidden), forbidden);
            }
        }
    }
}
