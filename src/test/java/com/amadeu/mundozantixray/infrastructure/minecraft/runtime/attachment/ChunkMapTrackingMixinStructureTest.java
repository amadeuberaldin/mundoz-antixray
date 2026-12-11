package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment;

import com.amadeu.mundozantixray.mixin.ChunkMapTrackingMixin;
import com.google.gson.JsonParser;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ChunkTrackingView;
import net.minecraft.server.level.ServerPlayer;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.io.InputStreamReader;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChunkMapTrackingMixinStructureTest {
    private static final String VIEW = "Lnet/minecraft/server/level/ChunkTrackingView;";
    private static final String DIFFERENCE = "(" + VIEW + VIEW
            + "Ljava/util/function/Consumer;Ljava/util/function/Consumer;)V";
    private static final String APPLY = "applyChunkTrackingView(Lnet/minecraft/server/level/ServerPlayer;" + VIEW + ")V";

    @Test
    void exactChunkMapTargetHasOneRequiredWrapOperationWithoutLocalsOrOrdinal() throws Exception {
        ClassNode node = read(ChunkMapTrackingMixin.class);
        AnnotationNode mixin = node.invisibleAnnotations.stream()
                .filter(annotation -> annotation.desc.equals("Lorg/spongepowered/asm/mixin/Mixin;"))
                .findFirst().orElseThrow();
        assertEquals(List.of(Type.getType(ChunkMap.class)), value(mixin, "value"));
        List<Method> wrappers = Arrays.stream(ChunkMapTrackingMixin.class.getDeclaredMethods())
                .filter(method -> method.isAnnotationPresent(WrapOperation.class)).toList();
        assertEquals(1, wrappers.size());
        Method wrapper = wrappers.getFirst();
        WrapOperation operation = wrapper.getAnnotation(WrapOperation.class);
        assertArrayEquals(new String[]{APPLY}, operation.method());
        assertEquals(1, operation.require());
        assertEquals(1, operation.allow());
        assertEquals(1, operation.at().length);
        assertEquals("INVOKE", operation.at()[0].value());
        assertEquals(VIEW + "difference" + DIFFERENCE, operation.at()[0].target());
        assertEquals(-1, operation.at()[0].ordinal());
        assertEquals(0, operation.slice().length);
        assertArrayEquals(new Class<?>[]{ChunkTrackingView.class, ChunkTrackingView.class,
                Consumer.class, Consumer.class, Operation.class, ServerPlayer.class}, wrapper.getParameterTypes());
        for (var annotations : wrapper.getParameterAnnotations()) assertEquals(0, annotations.length);
        MethodNode bytecode = node.methods.stream().filter(method -> method.name.equals(wrapper.getName()))
                .findFirst().orElseThrow();
        AnnotationNode annotation = bytecode.visibleAnnotations.stream()
                .filter(candidate -> candidate.desc.endsWith("/WrapOperation;")).findFirst().orElseThrow();
        assertNull(value(annotation, "expect"));
        List<?> points = (List<?>) value(annotation, "at");
        assertNull(value((AnnotationNode) points.getFirst(), "ordinal"));
        assertFalse(APPLY.contains("lambda$"));
    }

    @Test
    void installedMinecraftHasOneExactStaticDifferenceBeforeTrackingViewAssignment() throws Exception {
        ClassNode chunkMap = read(ChunkMap.class);
        MethodNode apply = chunkMap.methods.stream()
                .filter(method -> (method.name + method.desc).equals(APPLY)).findFirst().orElseThrow();
        List<MethodInsnNode> calls = Arrays.stream(apply.instructions.toArray())
                .filter(MethodInsnNode.class::isInstance).map(MethodInsnNode.class::cast).toList();
        List<MethodInsnNode> differences = calls.stream()
                .filter(call -> call.owner.equals("net/minecraft/server/level/ChunkTrackingView")
                        && call.name.equals("difference") && call.desc.equals(DIFFERENCE)).toList();
        assertEquals(1, differences.size());
        assertEquals(Opcodes.INVOKESTATIC, differences.getFirst().getOpcode());
        assertTrue(differences.getFirst().itf);
        MethodInsnNode assignment = calls.stream().filter(call -> call.name.equals("setChunkTrackingView"))
                .findFirst().orElseThrow();
        assertTrue(calls.indexOf(differences.getFirst()) < calls.indexOf(assignment));
    }

    @Test
    void commonConfigurationKeepsMembershipAndDefensiveRemovalHooksSeparate() throws Exception {
        try (var resource = getClass().getResourceAsStream("/mundoz_antixray.mixins.json")) {
            assertNotNull(resource);
            var config = JsonParser.parseReader(new InputStreamReader(resource)).getAsJsonObject();
            assertTrue(config.get("required").getAsBoolean());
            List<String> mixins = config.getAsJsonArray("mixins").asList().stream()
                    .map(element -> element.getAsString()).toList();
            assertEquals(List.of("MinecraftServerMixin", "ServerCommonPacketListenerMixin", "ChunkMapTrackingMixin", "ChunkMapAvailabilityMixin",
                    "LevelChunkMutationMixin", "PistonBaseMutationMixin", "PistonFinalizationMutationMixin",
                    "ServerLevelPlayerRemovalMixin", "PlayerChunkSenderMixin",
                    "PlayerChunkSenderBaselineMixin", "ClientboundLevelChunkPacketDataMixin"), mixins);
            for (String name : mixins) {
                ClassNode node = read(Class.forName("com.amadeu.mundozantixray.mixin." + name));
                for (MethodNode method : node.methods) {
                    if (method.visibleAnnotations != null) {
                        for (AnnotationNode annotation : method.visibleAnnotations) {
                            Object selector = value(annotation, "method");
                            if (selector != null) {
                                String text = selector.toString();
                                for (String forbidden : List.of("lambda$", "updateChunkTracking", "onChunkReadyToSend",
                                        "markChunkPendingToSend", "dropChunk")) {
                                    assertFalse(text.contains(forbidden), name + ": " + text);
                                }
                            }
                            if (name.equals("ChunkMapTrackingMixin")) {
                                assertFalse(annotation.desc.endsWith("/Redirect;"));
                            }
                        }
                    }
                    for (var instruction : method.instructions) {
                        if (!(instruction instanceof MethodInsnNode call)) continue;
                        if (call.owner.endsWith("/MinecraftRepresentationTrackingAdapter")) {
                            assertTrue(name.equals("ChunkMapTrackingMixin")
                                    || (name.equals("ServerLevelPlayerRemovalMixin")
                                    && (call.name.equals("removePlayerWithCleanup") || call.name.equals("<init>"))));
                        }
                        if (name.equals("ChunkMapTrackingMixin")) {
                            assertFalse(call.owner.contains("RuntimeAttachment"));
                            assertFalse(call.owner.contains("RuntimeFailure"));
                            assertFalse(call.owner.contains("/ownership/"));
                        }
                    }
                }
            }
        }
    }

    private static ClassNode read(Class<?> type) throws Exception {
        try (var resource = type.getResourceAsStream("/" + type.getName().replace('.', '/') + ".class")) {
            assertNotNull(resource);
            ClassNode node = new ClassNode();
            new ClassReader(resource).accept(node, 0);
            return node;
        }
    }

    private static Object value(AnnotationNode annotation, String key) {
        if (annotation.values == null) return null;
        for (int index = 0; index < annotation.values.size(); index += 2) {
            if (annotation.values.get(index).equals(key)) return annotation.values.get(index + 1);
        }
        return null;
    }
}
