package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment;

import com.amadeu.mundozantixray.mixin.ServerLevelPlayerRemovalMixin;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ServerLevelPlayerRemovalMixinTest {
    static final String PLAYER = "net/minecraft/server/level/ServerPlayer";
    static final String REASON = "Lnet/minecraft/world/entity/Entity$RemovalReason;";
    static final String REMOVE = "removePlayerImmediately(L" + PLAYER + ";" + REASON + ")V";

    @Test
    void exactRequiredSemanticWrapMatchesTheOnlyVanillaRemovalOperation() throws Exception {
        var wrappers = Arrays.stream(ServerLevelPlayerRemovalMixin.class.getDeclaredMethods())
                .filter(method -> method.isAnnotationPresent(WrapOperation.class)).toList();
        assertEquals(1, wrappers.size());
        var wrap = wrappers.getFirst().getAnnotation(WrapOperation.class);
        assertArrayEquals(new String[]{REMOVE}, wrap.method());
        assertEquals(1, wrap.require());
        assertEquals(1, wrap.allow());
        assertEquals(1, wrap.at().length);
        assertEquals("INVOKE", wrap.at()[0].value());
        assertEquals("L" + PLAYER + ";remove(" + REASON + ")V", wrap.at()[0].target());
        assertEquals(-1, wrap.at()[0].ordinal());
        assertEquals(0, wrap.slice().length);
        var method = read(ServerLevel.class).methods.stream()
                .filter(candidate -> (candidate.name + candidate.desc).equals(REMOVE)).findFirst().orElseThrow();
        var calls = calls(method);
        assertEquals(1, calls.size());
        assertEquals(PLAYER, calls.getFirst().owner);
        assertEquals("remove", calls.getFirst().name);
        assertEquals("(" + REASON + ")V", calls.getFirst().desc);
        assertEquals(Opcodes.INVOKEVIRTUAL, calls.getFirst().getOpcode());
    }

    @Test
    void vanillaTeleportRemovesFromOldLevelBeforeChangingLevelAndDestinationInsertion() throws Exception {
        var teleport = read(ServerPlayer.class).methods.stream()
                .filter(method -> method.name.equals("teleport") && method.desc.endsWith("L" + PLAYER + ";"))
                .findFirst().orElseThrow();
        var calls = calls(teleport);
        int removal = index(calls, "removePlayerImmediately");
        assertTrue(removal < index(calls, "setServerLevel"));
        assertTrue(removal < index(calls, "addDuringTeleport"));
    }

    @Test
    void vanillaRespawnRemovesOldPlayerBeforeConstructingReplacement() throws Exception {
        var respawn = read(PlayerList.class).methods.stream()
                .filter(method -> method.name.equals("respawn")).findFirst().orElseThrow();
        var calls = calls(respawn);
        int construction = calls.indexOf(calls.stream()
                .filter(call -> call.owner.equals(PLAYER) && call.name.equals("<init>"))
                .findFirst().orElseThrow());
        assertTrue(index(calls, "removePlayerImmediately") < construction);
    }

    @Test
    void removalPolicyContainsOnlyRuntimeExceptionsAndOrdinaryFinallyHandlers() throws Exception {
        var removal = read(MinecraftRepresentationTrackingAdapter.class).methods.stream()
                .filter(method -> method.name.equals("removePlayerWithCleanup")).findFirst().orElseThrow();
        assertTrue(removal.tryCatchBlocks.stream()
                .anyMatch(handler -> "java/lang/RuntimeException".equals(handler.type)));
        assertTrue(removal.tryCatchBlocks.stream().allMatch(handler -> handler.type == null
                || "java/lang/RuntimeException".equals(handler.type)));
        // A null handler type is javac's finally rethrow, not Throwable containment.
    }

    private static int index(List<MethodInsnNode> calls, String name) {
        return calls.indexOf(calls.stream().filter(call -> call.name.equals(name)).findFirst().orElseThrow());
    }

    private static ClassNode read(Class<?> type) throws Exception {
        try (var resource = type.getResourceAsStream("/" + type.getName().replace('.', '/') + ".class")) {
            assertNotNull(resource);
            ClassNode node = new ClassNode();
            new ClassReader(resource).accept(node, 0);
            return node;
        }
    }

    private static List<MethodInsnNode> calls(MethodNode method) {
        return Arrays.stream(method.instructions.toArray()).filter(MethodInsnNode.class::isInstance)
                .map(MethodInsnNode.class::cast).toList();
    }
}
