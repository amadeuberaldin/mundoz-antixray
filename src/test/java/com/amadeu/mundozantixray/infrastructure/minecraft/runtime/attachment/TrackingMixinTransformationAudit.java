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
import org.objectweb.asm.tree.VarInsnNode;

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

/** Focused real-Fabric transformation audit; never starts a world or a network listener. */
public final class TrackingMixinTransformationAudit {
    private static final String CHUNK_MAP = "net/minecraft/server/level/ChunkMap";
    private static final String VIEW = "net/minecraft/server/level/ChunkTrackingView";
    private static final String DIFFERENCE = "(L" + VIEW + ";L" + VIEW
            + ";Ljava/util/function/Consumer;Ljava/util/function/Consumer;)V";
    private static final String APPLY = "(Lnet/minecraft/server/level/ServerPlayer;L" + VIEW + ";)V";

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
        for (String variant : List.of("missing", "duplicate")) {
            Path modified = run.resolve(variant + "-minecraft.jar");
            patchMinecraft(minecraft, modified, variant.equals("duplicate"));
            Path original = minecraft;
            List<String> changedClasspath = classpath.stream()
                    .map(entry -> Path.of(entry).equals(original) ? modified.toString() : entry).toList();
            launch(changedClasspath, modified, run.resolve(variant), variant.equals("missing")
                    ? "(0/1) succeeded" : "2 succeeded of 1 allowed");
        }
        System.out.println("Tracking Mixin audit passed: installed 26.2 transforms; missing and duplicate targets fail.");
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
                TrackingMixinTransformationAudit.class.getName(), "transform")
                .directory(directory.toFile()).redirectErrorStream(true).redirectOutput(log.toFile()).start();
        if (!child.waitFor(Duration.ofSeconds(60).toMillis(), TimeUnit.MILLISECONDS)) {
            child.destroyForcibly();
            throw new AssertionError("Transformation timed out: " + log);
        }
        String output = Files.readString(log);
        if (expectedFailure == null) {
            require(child.exitValue() == 0 && output.contains("TRANSFORMED_TRACKING_AND_V1_OK"), output);
        } else {
            require(child.exitValue() != 0 && output.contains("Critical injection failure")
                    && output.contains("mundozAntiXray$trackMembershipDifference")
                    && output.contains(expectedFailure), output);
        }
    }

    private static void transformAndInspect() throws Exception {
        ClassLoader loader = new Knot(EnvType.SERVER).init(new String[0]);
        for (String target : List.of("net.minecraft.server.MinecraftServer",
                "net.minecraft.server.network.PlayerChunkSender",
                "net.minecraft.network.protocol.game.ClientboundLevelChunkPacketData",
                "net.minecraft.server.level.ChunkMap")) {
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
        require(calls(apply).stream().noneMatch(TrackingMixinTransformationAudit::isDifference),
                "Original difference invocation bypasses wrapper");
        MethodNode wrapper = chunkMap.methods.stream()
                .filter(method -> method.name.equals(wrappers.getFirst().name)).findFirst().orElseThrow();
        require(calls(wrapper).stream().filter(call -> call.owner.equals(
                "com/llamalad7/mixinextras/injector/wrapoperation/Operation") && call.name.equals("call")).count() == 2,
                "Expected one original-operation call site per mutually exclusive authority branch");
        require(chunkMap.methods.stream().flatMap(method -> calls(method).stream())
                .filter(TrackingMixinTransformationAudit::isDifference).count() == 1,
                "Operation must retain exactly one original static difference invocation");
        ClassNode server = exported("net/minecraft/server/MinecraftServer");
        require(server.interfaces.contains("com/amadeu/mundozantixray/infrastructure/minecraft/runtime/attachment/"
                + "MinecraftRepresentationRuntimeAccess"), "Server storage Mixin did not apply");
        requireHook(exported("net/minecraft/server/network/PlayerChunkSender"), "sendChunk", "setContext");
        requireHook(exported("net/minecraft/server/network/PlayerChunkSender"), "sendChunk", "clearContext");
        requireHook(exported("net/minecraft/network/protocol/game/ClientboundLevelChunkPacketData"),
                "extractChunkData", "writeObfuscatedSection");
        System.out.println("TRANSFORMED_TRACKING_AND_V1_OK");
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

    private static void patchMinecraft(Path original, Path destination, boolean duplicate) throws Exception {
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
                                candidate.name.equals("applyChunkTrackingView") && candidate.desc.equals(APPLY))
                                .findFirst().orElseThrow();
                        List<MethodInsnNode> matches = calls(method).stream()
                                .filter(TrackingMixinTransformationAudit::isDifference).toList();
                        require(matches.size() == 1, "Installed semantic target count changed");
                        MethodInsnNode call = matches.getFirst();
                        if (!duplicate) call.name = "differenceAbsentForAudit";
                        else {
                            int firstLocal = method.maxLocals;
                            method.maxLocals += 4;
                            InsnList extra = new InsnList();
                            for (int index = 3; index >= 0; index--) {
                                extra.add(new VarInsnNode(Opcodes.ASTORE, firstLocal + index));
                            }
                            for (int index = 0; index < 4; index++) {
                                extra.add(new VarInsnNode(Opcodes.ALOAD, firstLocal + index));
                            }
                            extra.add(new MethodInsnNode(call.getOpcode(), call.owner, call.name, call.desc, call.itf));
                            for (int index = 0; index < 4; index++) {
                                extra.add(new VarInsnNode(Opcodes.ALOAD, firstLocal + index));
                            }
                            method.instructions.insertBefore(call, extra);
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
