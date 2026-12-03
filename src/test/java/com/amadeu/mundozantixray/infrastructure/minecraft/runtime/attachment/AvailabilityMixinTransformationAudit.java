package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment;

import net.fabricmc.api.EnvType;
import net.fabricmc.loader.impl.launch.knot.Knot;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.JarOutputStream;

/** Exact-two availability audit using real Fabric; no world or network listener. */
public final class AvailabilityMixinTransformationAudit {
    private static final String CHUNK_MAP = "net/minecraft/server/level/ChunkMap";
    private static final String VIEW = "net/minecraft/server/level/ChunkTrackingView";
    private static final String DIFFERENCE = "(L" + VIEW + ";L" + VIEW
            + ";Ljava/util/function/Consumer;Ljava/util/function/Consumer;)V";
    private static final String APPLY = "(Lnet/minecraft/server/level/ServerPlayer;L" + VIEW + ";)V";

    private static final String SCHEDULE = "(JILnet/minecraft/server/level/ChunkHolder;I)Lnet/minecraft/server/level/ChunkHolder;";

    public static void main(String[] arguments) throws Exception {
        if (arguments.length != 0) {
            transformAndInspect();
            return;
        }
        List<String> classpath = Arrays.asList(System.getProperty("java.class.path").split(File.pathSeparator));
        Path minecraft = null;
        for (String entry : classpath) {
            if (!entry.endsWith(".jar")) continue;
            try (JarFile jar = new JarFile(entry)) {
                if (jar.getJarEntry(CHUNK_MAP + ".class") != null) {
                    require(minecraft == null, "Multiple Minecraft jars on audit classpath");
                    minecraft = Path.of(entry);
                }
            }
        }
        require(minecraft != null, "Minecraft jar absent from Loom test runtime");
        Path run = Files.createTempDirectory(Path.of(".").toAbsolutePath(), "run-");
        launch(classpath, minecraft, run.resolve("installed"), null);
        for (int count : List.of(0, 1, 3)) {
            Path modified = run.resolve(count + "-targets-minecraft.jar");
            patchMinecraft(minecraft, modified, count);
            Path original = minecraft;
            List<String> changedClasspath = classpath.stream()
                    .map(entry -> Path.of(entry).equals(original) ? modified.toString() : entry).toList();
            launch(changedClasspath, modified, run.resolve("targets-" + count),
                    count < 2 ? "(" + count + "/2) succeeded" : "3 succeeded of 2 allowed");
        }
        System.out.println("Availability audit passed: installed two-site wrapper and existing Mixins; zero/one/extra targets fail.");
        System.out.println("Transformation logs, exported classes, and isolated fixtures: " + run);
    }

    private static void launch(List<String> classpath, Path minecraft, Path directory,
                               String expectedFailure) throws Exception {
        Files.createDirectories(directory);
        Path log = directory.resolve("transformation.log");
        Process child = new ProcessBuilder(
                Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-Dfabric.development=true", "-Dfabric.gameJarPath=" + minecraft,
                "-Dmixin.debug.export=true", "-Dmixin.debug.export.decompile=false",
                "-Dmixin.debug.countInjections=false", "-cp", String.join(File.pathSeparator, classpath),
                AvailabilityMixinTransformationAudit.class.getName(), "transform")
                .directory(directory.toFile()).redirectErrorStream(true).redirectOutput(log.toFile()).start();
        if (!child.waitFor(Duration.ofSeconds(60).toMillis(), TimeUnit.MILLISECONDS)) {
            child.destroyForcibly();
            throw new AssertionError("Transformation timed out: " + log);
        }
        String output = Files.readString(log);
        if (expectedFailure == null) {
            require(child.exitValue() == 0 && output.contains("TRANSFORMED_AVAILABILITY_AND_EXISTING_MIXINS_OK"), output);
        } else {
            require(child.exitValue() != 0 && output.contains("Critical injection failure")
                    && output.contains("mundozAntiXray$updateAvailability")
                    && output.contains(expectedFailure), output);
        }
    }

    private static void transformAndInspect() throws Exception {
        ClassLoader loader = new Knot(EnvType.SERVER).init(new String[0]);
        for (String target : List.of("net.minecraft.server.MinecraftServer",
                "net.minecraft.server.network.PlayerChunkSender",
                "net.minecraft.network.protocol.game.ClientboundLevelChunkPacketData",
                "net.minecraft.server.level.ChunkMap", "net.minecraft.server.level.ServerLevel")) {
            require(Class.forName(target, false, loader).getClassLoader() == loader,
                    "Target bypassed Fabric's transforming classloader: " + target);
        }
        ClassNode chunkMap = exported(CHUNK_MAP);
        MethodNode apply = chunkMap.methods.stream()
                .filter(method -> method.name.equals("applyChunkTrackingView") && method.desc.equals(APPLY))
                .findFirst().orElseThrow();
        List<MethodInsnNode> wrappers = calls(apply).stream()
                .filter(call -> call.name.contains("mundozAntiXray$trackMembershipDifference")).toList();
        require(wrappers.size() == 1, "Transformed apply must call exactly one tracking wrapper");
        require(calls(apply).stream().noneMatch(AvailabilityMixinTransformationAudit::isDifference),
                "Original difference invocation bypasses wrapper");
        MethodNode wrapper = chunkMap.methods.stream()
                .filter(method -> method.name.equals(wrappers.getFirst().name)).findFirst().orElseThrow();
        require(calls(wrapper).stream().filter(call -> call.owner.equals(
                "com/llamalad7/mixinextras/injector/wrapoperation/Operation") && call.name.equals("call")).count() == 2,
                "Expected one original-operation call site per mutually exclusive authority branch");
        require(chunkMap.methods.stream().flatMap(method -> calls(method).stream())
                .filter(AvailabilityMixinTransformationAudit::isDifference).count() == 1,
                "Operation must retain exactly one original static difference invocation");
        MethodNode scheduling = chunkMap.methods.stream()
                .filter(method -> method.name.equals("updateChunkScheduling") && method.desc.equals(SCHEDULE))
                .findFirst().orElseThrow();
        var availabilityCalls = calls(scheduling).stream()
                .filter(call -> call.name.contains("mundozAntiXray$updateAvailability")).toList();
        require(availabilityCalls.size() == 2, "Both scheduling sites must invoke the availability wrapper");
        require(availabilityCalls.stream().map(call -> call.name).distinct().count() == 1,
                "Both sites must use one wrapper implementation");
        require(calls(scheduling).stream().noneMatch(AvailabilityMixinTransformationAudit::isSetter),
                "Setter bypasses availability wrapper");
        MethodNode availability = chunkMap.methods.stream()
                .filter(method -> method.name.equals(availabilityCalls.getFirst().name)).findFirst().orElseThrow();
        var sequence = calls(availability).stream().map(call -> call.name).toList();
        require(sequence.equals(List.of("getServer", "mundozAntiXray$isV2RepresentationAuthority", "valueOf", "call",
                        "getFullStatus", "valueOf", "call", "getFullStatus", "getPos",
                        "onFullStatusTransition")), "Unexpected wrapper ordering: " + sequence);
        require(availability.tryCatchBlocks.isEmpty(), "Wrapper must not contain exceptions");
        var allCalls = chunkMap.methods.stream().flatMap(method -> calls(method).stream()).toList();
        require(allCalls.stream().filter(call -> call.name.equals("onFullStatusTransition")).count() == 1,
                "Expected one availability coordinator delegation");
        require(allCalls.stream().filter(AvailabilityMixinTransformationAudit::isSetter).count() == 2,
                "Expected one retained vanilla setter bridge per target site");
        ClassNode level = exported("net/minecraft/server/level/ServerLevel");
        requireHook(level, "removePlayerImmediately", "removePlayer");
        require(level.methods.stream().flatMap(method -> calls(method).stream())
                .filter(call -> call.name.equals("removePlayerWithCleanup")).count() == 1,
                "Existing player cleanup delegation missing");
        ClassNode server = exported("net/minecraft/server/MinecraftServer");
        require(server.interfaces.contains("com/amadeu/mundozantixray/infrastructure/minecraft/runtime/attachment/"
                + "MinecraftRepresentationRuntimeAccess"), "Server storage Mixin did not apply");
        requireHook(exported("net/minecraft/server/network/PlayerChunkSender"), "sendChunk", "setContext");
        requireHook(exported("net/minecraft/server/network/PlayerChunkSender"), "sendChunk", "clearContext");
        requireHook(exported("net/minecraft/network/protocol/game/ClientboundLevelChunkPacketData"),
                "extractChunkData", "writeObfuscatedSection");
        System.out.println("TRANSFORMED_AVAILABILITY_AND_EXISTING_MIXINS_OK");
    }

    private static void requireHook(ClassNode type, String target, String hook) {
        require(type.methods.stream().filter(method -> reachable(type, target, new java.util.HashSet<>()).contains(method.name))
                .flatMap(method -> calls(method).stream())
                .anyMatch(call -> call.name.contains("mundozAntiXray$" + hook)), "V1 hook missing: " + hook);
    }

    private static java.util.Set<String> reachable(ClassNode node, String name, java.util.Set<String> found) {
        if (!found.add(name)) return found;
        for (var method : node.methods) if (method.name.equals(name)) for (var insn : method.instructions) {
            if (insn instanceof MethodInsnNode call && call.owner.equals(node.name)) reachable(node, call.name, found);
            if (insn instanceof org.objectweb.asm.tree.InvokeDynamicInsnNode dynamic) {
                for (var argument : dynamic.bsmArgs) if (argument instanceof org.objectweb.asm.Handle handle
                        && handle.getOwner().equals(node.name)) reachable(node, handle.getName(), found);
            }
        }
        return found;
    }

    private static ClassNode exported(String name) throws Exception {
        ClassNode node = new ClassNode();
        new ClassReader(Files.readAllBytes(Path.of(".mixin.out", "class", name + ".class"))).accept(node, 0);
        return node;
    }

    private static List<MethodInsnNode> calls(MethodNode method) {
        return Arrays.stream(method.instructions.toArray()).filter(MethodInsnNode.class::isInstance)
                .map(MethodInsnNode.class::cast).toList();
    }

    private static boolean isDifference(MethodInsnNode call) {
        return call.getOpcode() == Opcodes.INVOKESTATIC && call.itf && call.owner.equals(VIEW)
                && call.name.equals("difference") && call.desc.equals(DIFFERENCE);
    }

    private static boolean isSetter(MethodInsnNode call) {
        return call.getOpcode() == Opcodes.INVOKEVIRTUAL
                && call.owner.equals("net/minecraft/server/level/ChunkHolder")
                && call.name.equals("setTicketLevel") && call.desc.equals("(I)V");
    }

    private static void patchMinecraft(Path original, Path destination, int count) throws Exception {
        try (JarFile jar = new JarFile(original.toFile());
             JarOutputStream output = new JarOutputStream(Files.newOutputStream(destination))) {
            var entries = jar.entries();
            while (entries.hasMoreElements()) {
                JarEntry entry = entries.nextElement();
                output.putNextEntry(new JarEntry(entry.getName()));
                try (var input = jar.getInputStream(entry)) {
                    if (!entry.getName().equals(CHUNK_MAP + ".class")) input.transferTo(output);
                    else {
                        ClassNode node = new ClassNode();
                        new ClassReader(input).accept(node, 0);
                        MethodNode method = node.methods.stream().filter(candidate ->
                                candidate.name.equals("updateChunkScheduling") && candidate.desc.equals(SCHEDULE))
                                .findFirst().orElseThrow();
                        var matches = calls(method).stream().filter(AvailabilityMixinTransformationAudit::isSetter).toList();
                        require(matches.size() == 2, "Installed exact-two semantic target changed");
                        if (count < 2) {
                            for (int i = count; i < 2; i++) matches.get(i).name = "setterAbsentForAudit";
                        } else {
                            MethodInsnNode call = matches.getFirst();
                            InsnList extra = new InsnList();
                            extra.add(new org.objectweb.asm.tree.InsnNode(Opcodes.DUP2));
                            extra.add(new MethodInsnNode(call.getOpcode(), call.owner, call.name, call.desc, call.itf));
                            method.instructions.insertBefore(call, extra);
                            method.maxStack += 2;
                        }
                        ClassWriter writer = new ClassWriter(0);
                        node.accept(writer);
                        output.write(writer.toByteArray());
                    }
                }
                output.closeEntry();
            }
        }
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
