package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.VarInsnNode;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.JarOutputStream;

/** Installed recipient send transformation plus isolated zero/extra target drift fixtures. */
public final class OrdinaryUpdateMixinTransformationAudit {
    private static final String COMMON = "net/minecraft/server/network/ServerCommonPacketListenerImpl";
    private static final String CONNECTION = "net/minecraft/network/Connection";
    private static final String SEND = "(Lnet/minecraft/network/protocol/Packet;Lio/netty/channel/ChannelFutureListener;)V";
    private static final String OUTPUT = "(Lnet/minecraft/network/protocol/Packet;Lio/netty/channel/ChannelFutureListener;Z)V";
    private static final String HOOK = "mundozAntiXray$accountOrdinaryUpdate";

    public static void main(String[] args) throws Exception {
        if (args.length != 0) {
            BaselineMixinTransformationAudit.main(new String[]{"transform"});
            var loader = net.fabricmc.loader.impl.launch.FabricLauncherBase.getLauncher().getTargetClassLoader();
            Class.forName(COMMON.replace('/', '.'), true, loader);
            var node = new ClassNode();
            new ClassReader(Files.readAllBytes(Path.of(".mixin.out/class", COMMON + ".class"))).accept(node, 0);
            var send = node.methods.stream().filter(m -> m.name.equals("send") && m.desc.equals(SEND)).findFirst().orElseThrow();
            long wrapped = Arrays.stream(send.instructions.toArray()).filter(i -> i instanceof MethodInsnNode c && c.name.contains(HOOK)).count();
            require(wrapped == 1, "Expected exactly one recipient wrapper");
            require(Arrays.stream(send.instructions.toArray()).noneMatch(i -> i instanceof MethodInsnNode c && isOutput(c)), "Unwrapped recipient send");
            require(send.tryCatchBlocks.stream().anyMatch(t -> "java/lang/Throwable".equals(t.type)), "Vanilla send exception wrapper lost");
            long originals = node.methods.stream().flatMap(m -> Arrays.stream(m.instructions.toArray()))
                    .filter(i -> i instanceof MethodInsnNode c && isOutput(c)).count();
            require(originals == 1, "Original connection handoff must exist exactly once");
            var probe = Class.forName(MinecraftOrdinaryBlockUpdateCoordinatorTest.class.getName(), true, loader)
                    .getDeclaredMethod("verifyTransformedWrapper");
            probe.setAccessible(true);
            probe.invoke(null);
            System.out.println("ORDINARY_UPDATE_TRANSFORMATION_OK");
            return;
        }
        var classpath = Arrays.asList(System.getProperty("java.class.path").split(File.pathSeparator));
        Path minecraft = null;
        for (String entry : classpath) if (entry.endsWith(".jar")) {
            try (var jar = new JarFile(entry)) {
                if (jar.getJarEntry(COMMON + ".class") != null) {
                    require(minecraft == null, "Multiple Minecraft jars");
                    minecraft = Path.of(entry);
                }
            }
        }
        require(minecraft != null, "Minecraft jar missing");
        Path run = Files.createTempDirectory(Path.of(".").toAbsolutePath(), "run-");
        launch(classpath, minecraft, run.resolve("installed"), null);
        for (boolean duplicate : List.of(false, true)) {
            Path patched = run.resolve(duplicate ? "duplicate.jar" : "missing.jar");
            patch(minecraft, patched, duplicate);
            Path original = minecraft;
            var replaced = classpath.stream().map(s -> Path.of(s).equals(original) ? patched.toString() : s).toList();
            launch(replaced, patched, run.resolve(duplicate ? "duplicate" : "missing"),
                    duplicate ? "2 succeeded of 1 allowed" : "(0/1) succeeded");
        }
        System.out.println("Ordinary update Mixin audit passed: installed 26.2; missing and duplicate send targets reject.");
        System.out.println("Audit artifacts: " + run);
    }

    private static void launch(List<String> classpath, Path minecraft, Path directory, String failure) throws Exception {
        Files.createDirectories(directory);
        Path log = directory.resolve("transformation.log");
        var child = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin/java").toString(),
                "-Dfabric.development=true", "-Dfabric.gameJarPath=" + minecraft, "-Dmixin.debug.export=true",
                "-Dmixin.debug.export.decompile=false", "-Dmixin.debug.countInjections=false", "-cp",
                String.join(File.pathSeparator, classpath), OrdinaryUpdateMixinTransformationAudit.class.getName(), "transform")
                .directory(directory.toFile()).redirectErrorStream(true).redirectOutput(log.toFile()).start();
        if (!child.waitFor(60, TimeUnit.SECONDS)) { child.destroyForcibly(); throw new AssertionError("Timed out: " + log); }
        String output = Files.readString(log);
        if (failure == null) require(child.exitValue() == 0 && output.contains("ORDINARY_UPDATE_TRANSFORMATION_OK")
                && output.contains("TRANSFORMED_ORDINARY_UPDATE_WRAPPER_EXECUTED_OK"), output);
        else require(child.exitValue() != 0 && output.contains(HOOK) && output.contains(failure), output);
    }

    private static boolean isOutput(MethodInsnNode call) {
        return call.owner.equals(CONNECTION) && call.name.equals("send") && call.desc.equals(OUTPUT);
    }

    private static void patch(Path source, Path target, boolean duplicate) throws Exception {
        try (var jar = new JarFile(source.toFile()); var out = new JarOutputStream(Files.newOutputStream(target))) {
            var entries = jar.entries();
            while (entries.hasMoreElements()) {
                var entry = entries.nextElement();
                out.putNextEntry(new JarEntry(entry.getName()));
                try (var input = jar.getInputStream(entry)) {
                    if (!entry.getName().equals(COMMON + ".class")) input.transferTo(out);
                    else {
                        var node = new ClassNode(); new ClassReader(input).accept(node, 0);
                        var send = node.methods.stream().filter(m -> m.name.equals("send") && m.desc.equals(SEND)).findFirst().orElseThrow();
                        var calls = Arrays.stream(send.instructions.toArray()).filter(i -> i instanceof MethodInsnNode c && isOutput(c)).toList();
                        require(calls.size() == 1, "Installed send target count changed");
                        var call = calls.getFirst();
                        var instructions = new InsnList();
                        if (duplicate) {
                            // Reproduce receiver and arguments without changing the enclosing method locals.
                            instructions.add(new VarInsnNode(Opcodes.ALOAD, 0));
                            instructions.add(new org.objectweb.asm.tree.FieldInsnNode(Opcodes.GETFIELD, COMMON, "connection", "L" + CONNECTION + ";"));
                            instructions.add(new VarInsnNode(Opcodes.ALOAD, 1));
                            instructions.add(new VarInsnNode(Opcodes.ALOAD, 2));
                            instructions.add(new VarInsnNode(Opcodes.ILOAD, 3));
                            instructions.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, CONNECTION, "send", OUTPUT, false));
                            send.instructions.insert(call, instructions);
                        } else {
                            for (int i = 0; i < 4; i++) instructions.add(new InsnNode(Opcodes.POP));
                            send.instructions.insertBefore(call, instructions);
                            send.instructions.remove(call);
                        }
                        var writer = new ClassWriter(0); node.accept(writer); out.write(writer.toByteArray());
                    }
                }
                out.closeEntry();
            }
        }
    }
    private static void require(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
}
