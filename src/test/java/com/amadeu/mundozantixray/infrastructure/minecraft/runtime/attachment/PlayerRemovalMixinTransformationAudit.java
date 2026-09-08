package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment;

import net.fabricmc.api.EnvType;
import net.fabricmc.loader.impl.launch.knot.Knot;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.concurrent.TimeUnit;
import java.util.jar.JarFile;

/** Installed-target transformation only; no altered jars, server, world, or listener. */
public final class PlayerRemovalMixinTransformationAudit {
    private static final String LEVEL = "net/minecraft/server/level/ServerLevel";

    public static void main(String[] arguments) throws Exception {
        if (arguments.length == 0) {
            String classpath = System.getProperty("java.class.path");
            Path minecraft = null;
            for (String entry : classpath.split(File.pathSeparator)) {
                if (!entry.endsWith(".jar")) continue;
                try (JarFile jar = new JarFile(entry)) {
                    if (jar.getJarEntry(LEVEL + ".class") != null) {
                        require(minecraft == null, "Multiple Minecraft jars");
                        minecraft = Path.of(entry);
                    }
                }
            }
            require(minecraft != null, "Minecraft jar absent");
            Path directory = Files.createTempDirectory(Path.of(".").toAbsolutePath(), "installed-");
            Path log = directory.resolve("transformation.log");
            Process child = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                    "-Dfabric.development=true", "-Dfabric.gameJarPath=" + minecraft,
                    "-Dmixin.debug.export=true", "-Dmixin.debug.export.decompile=false",
                    "-Dmixin.debug.countInjections=false", "-cp", classpath,
                    PlayerRemovalMixinTransformationAudit.class.getName(), "transform")
                    .directory(directory.toFile()).redirectErrorStream(true).redirectOutput(log.toFile()).start();
            if (!child.waitFor(60, TimeUnit.SECONDS)) {
                child.destroyForcibly();
                throw new AssertionError("Transformation timed out: " + log);
            }
            String output = Files.readString(log);
            require(child.exitValue() == 0 && output.contains("TRANSFORMED_PLAYER_REMOVAL_OK"), output);
            System.out.println("Player removal transformation passed: " + log);
            return;
        }
        ClassLoader loader = new Knot(EnvType.SERVER).init(new String[0]);
        require(Class.forName(LEVEL.replace('/', '.'), false, loader).getClassLoader() == loader,
                "ServerLevel bypassed transforming loader");
        ClassNode node = new ClassNode();
        new ClassReader(Files.readAllBytes(Path.of(".mixin.out", "class", LEVEL + ".class"))).accept(node, 0);
        var removal = node.methods.stream().filter(method -> method.name.equals("removePlayerImmediately"))
                .findFirst().orElseThrow();
        var calls = Arrays.stream(removal.instructions.toArray()).filter(MethodInsnNode.class::isInstance)
                .map(MethodInsnNode.class::cast).toList();
        require(calls.stream().filter(call -> call.name.contains("mundozAntiXray$removePlayer")).count() == 1,
                "Removal must call exactly one wrapper");
        require(calls.stream().noneMatch(call -> call.name.equals("remove")), "Vanilla call bypasses wrapper");
        var allCalls = node.methods.stream().flatMap(method -> Arrays.stream(method.instructions.toArray()))
                .filter(MethodInsnNode.class::isInstance).map(MethodInsnNode.class::cast).toList();
        require(allCalls.stream().filter(call -> call.name.equals("removePlayerWithCleanup") && call.owner.equals(
                "com/amadeu/mundozantixray/infrastructure/minecraft/runtime/attachment/MinecraftRepresentationTrackingAdapter"))
                .count() == 1, "Expected one infrastructure delegation");
        require(allCalls.stream().filter(call -> call.owner.equals("net/minecraft/server/level/ServerPlayer")
                && call.name.equals("remove") && call.desc.equals("(Lnet/minecraft/world/entity/Entity$RemovalReason;)V"))
                .count() == 1, "Expected one retained vanilla operation");
        System.out.println("TRANSFORMED_PLAYER_REMOVAL_OK");
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
