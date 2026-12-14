package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment;

import com.amadeu.mundozantixray.mixin.LevelChunkMutationMixin;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.world.level.chunk.ImposterProtoChunk;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.util.Arrays;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class LevelChunkMutationMixinStructureTest {
    private static final String STATE = "Lnet/minecraft/world/level/block/state/BlockState;";
    private static final String SET = "(Lnet/minecraft/core/BlockPos;" + STATE + "I)" + STATE;
    private static final String WRITE = "(III" + STATE + ")" + STATE;

    @Test
    void exactlyOneUnfilteredRequiredInvocationInExactInstalledMethod() throws Exception {
        var wrappers = Arrays.stream(LevelChunkMutationMixin.class.getDeclaredMethods())
                .filter(m -> m.isAnnotationPresent(WrapOperation.class)).toList();
        assertEquals(1, wrappers.size());
        var wrap = wrappers.getFirst().getAnnotation(WrapOperation.class);
        assertArrayEquals(new String[]{"setBlockState" + SET}, wrap.method());
        assertEquals(1, wrap.require());
        assertEquals(1, wrap.allow());
        assertEquals(1, wrap.at().length);
        assertEquals("INVOKE", wrap.at()[0].value());
        assertEquals("Lnet/minecraft/world/level/chunk/LevelChunkSection;setBlockState" + WRITE,
                wrap.at()[0].target());
        assertEquals(-1, wrap.at()[0].ordinal());
        assertEquals(0, wrap.slice().length);
        var calls = calls(method(LevelChunk.class, "setBlockState", SET));
        var writes = calls.stream().filter(c -> c.owner.equals("net/minecraft/world/level/chunk/LevelChunkSection")
                && c.name.equals("setBlockState") && c.desc.equals(WRITE)).toList();
        assertEquals(1, writes.size());
        assertEquals(Opcodes.INVOKEVIRTUAL, writes.getFirst().getOpcode());
        for (String callback : List.of("update", "affectNeighborsAfterRemoval", "onPlace")) {
            assertTrue(index(calls, "setBlockState") < index(calls, callback));
        }
    }

    @Test
    void mutationHasNoAvailabilityMembershipOutputOrClassificationCalls() throws Exception {
        Set<String> forbidden = Set.of("beginResidency", "endResidency", "onTrackingAdded", "onTrackingRemoved",
                "difference", "onPlayerRemoved", "removePlayerWithCleanup", "closeAllForPlayerIncarnation",
                "onFullStatusTransition", "commitVisibility", "approve", "send", "resolve", "prepare", "append",
                "getPlayerList", "getBlockState", "setBlockState", "map", "acquire");
        for (Class<?> type : List.of(LevelChunkMutationMixin.class, MinecraftRepresentationMutationCoordinator.class)) {
            var node = read(type);
            for (var method : node.methods) {
                for (var call : calls(method)) {
                    assertFalse(forbidden.contains(call.name), call.owner + "." + call.name);
                    assertFalse(call.owner.startsWith("net/minecraft/network/"));
                    assertFalse(call.owner.contains("AvailabilityCoordinator"));
                    assertFalse(call.owner.contains("TrackingAdapter"));
                }
                assertTrue(method.tryCatchBlocks.stream()
                        .allMatch(handler -> "java/lang/RuntimeException".equals(handler.type)));
            }
        }
        var mixin = read(LevelChunkMutationMixin.class);
        assertTrue(mixin.methods.stream().allMatch(m -> m.tryCatchBlocks.isEmpty()));
        assertEquals(1, mixin.methods.stream().flatMap(m -> calls(m).stream())
                .filter(c -> c.name.equals("observeOperationalSectionWrite")).count());
        var coordinator = read(MinecraftRepresentationMutationCoordinator.class);
        var write = coordinator.methods.stream().filter(m -> m.name.equals("observeSectionWrite") && m.desc.contains("AdmissionAttempt")).findFirst().orElseThrow();
        assertEquals(2, calls(write).stream().filter(c -> c.name.equals("eligibleLevel")).count());
        assertEquals(1, calls(write).stream().filter(c -> c.name.equals("onAuthoritativeBlockTransition")).count());
        assertEquals(1, calls(write).stream().filter(c -> c.owner.equals("java/util/function/Supplier")
                && c.name.equals("get")).count());
    }

    @Test
    void installedLookupNeverRequestsLoadingAndAdmissionUsesMappedFullPredicate() throws Exception {
        var lookup = calls(method(ServerChunkCache.class, "getChunkNow", "(II)Lnet/minecraft/world/level/chunk/LevelChunk;"));
        assertTrue(lookup.stream().anyMatch(c -> c.name.equals("getChunkIfPresent")));
        assertTrue(lookup.stream().noneMatch(c -> Set.of("getChunk", "getChunkFuture", "getChunkFutureMainThread",
                "getChunkFutureMainThreadOrSchedule", "schedule", "join").contains(c.name)));
        var admission = read(MinecraftRepresentationMutationCoordinator.class).methods.stream()
                .filter(m -> m.name.equals("eligibleLevel")).findFirst().orElseThrow();
        var names = calls(admission).stream().map(c -> c.name).toList();
        assertTrue(names.indexOf("isSameThread") < names.indexOf("contains"));
        assertTrue(names.indexOf("contains") < names.indexOf("getChunkNow"));
        assertTrue(names.indexOf("getChunkNow") < names.indexOf("getFullStatus"));
        assertTrue(names.indexOf("getFullStatus") < names.indexOf("isOrAfter"));
        assertEquals(List.of("FULL"), Arrays.stream(admission.instructions.toArray())
                .filter(FieldInsnNode.class::isInstance).map(FieldInsnNode.class::cast)
                .filter(f -> f.owner.equals("net/minecraft/server/level/FullChunkStatus")).map(f -> f.name).toList());
    }

    @Test
    void installedImposterDelegatesOnlyWritableBranchToActualWrappedCandidate() throws Exception {
        var method = method(ImposterProtoChunk.class, "setBlockState", SET);
        var calls = calls(method);
        assertEquals(1, calls.size());
        assertEquals("net/minecraft/world/level/chunk/LevelChunk", calls.getFirst().owner);
        assertEquals("setBlockState", calls.getFirst().name);
        assertEquals(SET, calls.getFirst().desc);
        var instructions = Arrays.stream(method.instructions.toArray()).filter(i -> i.getOpcode() >= 0).toList();
        var guard = (org.objectweb.asm.tree.JumpInsnNode) instructions.get(2);
        assertEquals(Opcodes.IFEQ, guard.getOpcode());
        assertEquals("allowWrites", ((FieldInsnNode) instructions.get(1)).name);
        assertEquals("wrapped", ((FieldInsnNode) instructions.get(4)).name);
        var target = guard.label.getNext();
        while (target.getOpcode() < 0) target = target.getNext();
        assertEquals(Opcodes.ACONST_NULL, target.getOpcode());
        assertEquals(Opcodes.ARETURN, target.getNext().getOpcode());
    }

    @Test
    void installedSectionStoragePrecedesFalliblePaletteReadAndBookkeeping() throws Exception {
        var overload = calls(method(LevelChunkSection.class, "setBlockState", WRITE));
        assertEquals("setBlockState", overload.getFirst().name);
        assertEquals("(III" + STATE + "Z)" + STATE, overload.getFirst().desc);
        var section = calls(method(LevelChunkSection.class, "setBlockState", "(III" + STATE + "Z)" + STATE));
        assertTrue(index(section, "getAndSet") < index(section, "isRandomlyTicking"));
        var storage = calls(method(PalettedContainer.class, "getAndSet", "(ILjava/lang/Object;)Ljava/lang/Object;"));
        assertTrue(index(storage, "getAndSet") < index(storage, "valueFor"));
    }

    private static int index(List<MethodInsnNode> calls, String name) {
        return calls.indexOf(calls.stream().filter(c -> c.name.equals(name)).findFirst().orElseThrow());
    }

    private static MethodNode method(Class<?> type, String name, String descriptor) throws Exception {
        return read(type).methods.stream().filter(m -> m.name.equals(name) && m.desc.equals(descriptor))
                .findFirst().orElseThrow();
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
