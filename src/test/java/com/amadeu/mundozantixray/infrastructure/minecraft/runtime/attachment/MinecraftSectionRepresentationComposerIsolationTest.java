package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment;

import net.minecraft.network.protocol.game.ClientboundLevelChunkPacketData;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class MinecraftSectionRepresentationComposerIsolationTest {
    private static final String PREFIX = "com/amadeu/mundozantixray/infrastructure/minecraft/runtime/attachment/";
    private static final String COMPOSER = PREFIX + "MinecraftSectionRepresentationComposer";
    private static final String PREPARER = PREFIX + "MinecraftCurrentBindingRepresentationPreparer";

    @Test void compiledComposerHasOnlyDormantChunkConsumerAndNoActivationDependencies() throws Exception {
        try (var paths = Files.walk(Path.of("build/classes/java/main"))) {
            for (var path : paths.filter(p -> p.toString().endsWith(".class")).toList()) {
                var node = new ClassNode();
                new ClassReader(Files.readAllBytes(path)).accept(node, 0);
                boolean own = node.name.startsWith(COMPOSER);
                boolean allowed = own || node.name.equals(PREFIX + "MinecraftChunkOutputCoordinator")
                        || node.name.equals(PREFIX + "MinecraftChunkOutputCoordinator$Scope");
                if (!allowed) for (var field : node.fields) assertFalse(field.desc.contains(COMPOSER), node.name);
                for (var method : node.methods) {
                    if (!allowed) assertFalse(method.desc.contains(COMPOSER), node.name);
                    for (var instruction : method.instructions) {
                        if (instruction instanceof TypeInsnNode type && !allowed) {
                            assertFalse(type.desc.startsWith(COMPOSER), node.name);
                        }
                        if (instruction instanceof FieldInsnNode field && !allowed) {
                            assertFalse(field.owner.startsWith(COMPOSER), node.name);
                        }
                        if (instruction instanceof InvokeDynamicInsnNode dynamic && !allowed) {
                            for (var argument : dynamic.bsmArgs) if (argument instanceof org.objectweb.asm.Handle handle) {
                                assertFalse(handle.getOwner().startsWith(COMPOSER), node.name);
                            }
                        }
                        if (!(instruction instanceof MethodInsnNode call)) continue;
                        if (call.owner.startsWith(COMPOSER)) assertTrue(allowed, node.name + "." + method.name);
                        if (call.owner.equals("com/amadeu/mundozantixray/infrastructure/minecraft/adapter/MinecraftAdjacencySectionPreparer")) {
                            assertTrue(node.name.equals(call.owner) || node.name.equals(PREFIX + "MinecraftChunkOutputCoordinator"),
                                    "Only the authority-gated chunk coordinator may call stateless preparation: " + node.name);
                        }
                        if (call.owner.equals(PREPARER) && call.name.equals("prepareSectionRepresentation")) {
                            assertEquals(COMPOSER, node.name);
                        }
                        if (!own) continue;
                        assertFalse(call.owner.contains("/legacy/") || call.owner.contains("/mixin/"), call.owner);
                        assertFalse(call.owner.startsWith("net/fabricmc/"), call.owner);
                        assertFalse(call.owner.startsWith("net/minecraft/network/protocol/"), call.owner);
                        assertFalse(call.owner.contains("CorrectionService"), call.owner);
                        assertFalse(Set.of("send", "register", "schedule", "execute", "bindCompleteInventory",
                                "ensureBaseline", "acquire", "getChunk", "getChunkFuture", "setBlockState",
                                "completeCorrection").contains(call.name), call.owner + "." + call.name);
                    }
                }
            }
        }
    }

    @Test void sourceHasOnlyDormantChunkComposerConsumer() throws Exception {
        try (var paths = Files.walk(Path.of("src/main/java"))) {
            for (var path : paths.filter(p -> p.toString().endsWith(".java")).toList()) {
                String source = Files.readString(path);
                if (path.getFileName().toString().equals("MinecraftChunkOutputCoordinator.java")) continue;
                if (!path.getFileName().toString().equals("MinecraftSectionRepresentationComposer.java")) {
                    assertFalse(source.contains("MinecraftSectionRepresentationComposer"), path.toString());
                } else {
                    for (String forbidden : List.of("@Mixin", "ServerTickEvents", "Clientbound", "AntiXrayContext",
                            "System.getProperty", "Boolean.getBoolean", "MinecraftCorrectionService")) {
                        assertFalse(source.contains(forbidden), forbidden);
                    }
                }
            }
        }
    }

    @Test void installedSectionSerializationRetainsBothCountsAndBothPalettes() throws Exception {
        var node = bytecode(LevelChunkSection.class);
        var write = method(node, "write", "(Lnet/minecraft/network/FriendlyByteBuf;)V");
        var fields = new ArrayList<String>();
        int shorts = 0;
        var palettes = new ArrayList<String>();
        for (var instruction : write.instructions) {
            if (instruction instanceof FieldInsnNode field && field.getOpcode() == Opcodes.GETFIELD) fields.add(field.name);
            if (instruction instanceof MethodInsnNode call) {
                if (call.name.equals("writeShort")) shorts++;
                if (call.name.equals("write")) palettes.add(call.owner);
            }
        }
        assertEquals(List.of("nonEmptyBlockCount", "fluidCount", "states", "biomes"), fields);
        assertEquals(2, shorts);
        assertEquals(List.of("net/minecraft/world/level/chunk/PalettedContainer",
                "net/minecraft/world/level/chunk/PalettedContainerRO"), palettes);
        var size = method(node, "getSerializedSize", "()I");
        assertTrue(java.util.stream.StreamSupport.stream(size.instructions.spliterator(), false)
                .anyMatch(insn -> insn.getOpcode() == Opcodes.ICONST_4));
        assertEquals(2, calls(size, "getSerializedSize").size());
    }

    @Test void installedPacketDataUsesAuthoritativeSizesAndChecksFixedBufferCompletion() throws Exception {
        var node = bytecode(ClientboundLevelChunkPacketData.class);
        var constructor = method(node, "<init>", "(Lnet/minecraft/world/level/chunk/LevelChunk;)V");
        assertEquals(1, calls(constructor, "calculateChunkSize").size());
        assertEquals(1, calls(constructor, "extractChunkData").size());
        assertTrue(java.util.stream.StreamSupport.stream(constructor.instructions.spliterator(), false)
                .anyMatch(insn -> insn.getOpcode() == Opcodes.NEWARRAY));
        var size = method(node, "calculateChunkSize", "(Lnet/minecraft/world/level/chunk/LevelChunk;)I");
        assertEquals(1, calls(size, "getSections").size());
        assertEquals(1, calls(size, "getSerializedSize").size());
        var extract = method(node, "extractChunkData",
                "(Lnet/minecraft/network/FriendlyByteBuf;Lnet/minecraft/world/level/chunk/LevelChunk;)V");
        assertEquals("net/minecraft/world/level/chunk/LevelChunkSection", calls(extract, "write").getFirst().owner);
        assertFalse(calls(extract, "writerIndex").isEmpty());
        assertFalse(calls(extract, "capacity").isEmpty());
        assertTrue(java.util.stream.StreamSupport.stream(extract.instructions.spliterator(), false)
                .anyMatch(insn -> insn.getOpcode() == Opcodes.IF_ICMPEQ));
        assertTrue(java.util.stream.StreamSupport.stream(extract.instructions.spliterator(), false)
                .anyMatch(insn -> insn.getOpcode() == Opcodes.ATHROW));
    }

    private static List<MethodInsnNode> calls(MethodNode method, String name) {
        var result = new ArrayList<MethodInsnNode>();
        for (var instruction : method.instructions) if (instruction instanceof MethodInsnNode call && call.name.equals(name)) {
            result.add(call);
        }
        return result;
    }

    private static MethodNode method(ClassNode node, String name, String descriptor) {
        return node.methods.stream().filter(m -> m.name.equals(name) && m.desc.equals(descriptor)).findFirst().orElseThrow();
    }

    private static ClassNode bytecode(Class<?> type) throws Exception {
        try (var input = type.getResourceAsStream("/" + type.getName().replace('.', '/') + ".class")) {
            assertNotNull(input);
            var node = new ClassNode();
            new ClassReader(input).accept(node, 0);
            return node;
        }
    }
}
