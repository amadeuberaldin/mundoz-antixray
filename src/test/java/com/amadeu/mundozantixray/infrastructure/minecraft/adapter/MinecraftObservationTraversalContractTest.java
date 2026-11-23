package com.amadeu.mundozantixray.infrastructure.minecraft.adapter;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.tree.ClassNode;

import java.util.HexFormat;
import java.security.MessageDigest;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** Pins the installed arithmetic behind the reservation proof, without debug metadata. */
class MinecraftObservationTraversalContractTest {
    @Test
    void installedTraversalAndArithmeticMatchAudited26_2Contract() throws Exception {
        assertEquals("5eb5c1c3bed470a985f75e0d8aa43d857164ee47fb7ec434bc948e179928fefb", fingerprint("net/minecraft/world/level/BlockGetter",
                Set.of("traverseBlocks")));
        assertEquals("a3749de4437ce5af4295bdbcceefc3f9769d677d30eb8670e42f70910a3baf47", fingerprint("net/minecraft/util/Mth",
                Set.of("lerp", "frac", "lfloor", "floor", "sign")));
    }

    private static String fingerprint(String name, Set<String> methods) throws Exception {
        ClassNode node = new ClassNode();
        try (var stream = MinecraftObservationTraversalContractTest.class.getResourceAsStream("/" + name + ".class")) {
            assertNotNull(stream);
            new ClassReader(stream).accept(node, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        }
        ClassWriter writer = new ClassWriter(0);
        writer.visit(node.version, node.access, node.name, null, node.superName, null);
        int selected = 0;
        for (var method : node.methods) {
            if (methods.contains(method.name)) { method.accept(writer); selected++; }
        }
        assertTrue(selected >= methods.size());
        writer.visitEnd();
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(writer.toByteArray()));
    }
}
