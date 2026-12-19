package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.JarOutputStream;

/** Installed complete wrapper chain plus isolated missing/duplicate output sites. */
public final class ChunkOutputMixinTransformationAudit {
    private static final String SENDER = "net/minecraft/server/network/PlayerChunkSender";
    private static final String DATA = "net/minecraft/network/protocol/game/ClientboundLevelChunkPacketData";

    public static void main(String[] args) throws Exception {
        if (args.length != 0) {
            OrdinaryUpdateMixinTransformationAudit.main(new String[]{"transform"});
            var loader = net.fabricmc.loader.impl.launch.FabricLauncherBase.getLauncher().getTargetClassLoader();
            var sender = exported(SENDER);
            require(sender.methods.stream().flatMap(m -> Arrays.stream(m.instructions.toArray()))
                    .filter(i -> i instanceof MethodInsnNode c && c.owner.endsWith("ClientboundLevelChunkWithLightPacket")
                            && c.name.equals("<init>")).count() == 1, "Exactly one vanilla packet construction");
            var scope = sender.methods.stream().filter(m -> m.name.contains("mundozAntiXray$scopeChunkOutput")
                    && m.desc.equals("(Lnet/minecraft/server/network/ServerGamePacketListenerImpl;Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/level/chunk/LevelChunk;Lcom/llamalad7/mixinextras/injector/wrapoperation/Operation;)V")).toList();
            require(scope.size() == 1, "Exactly one method scope wrapper");
            require(sender.methods.stream().flatMap(m -> Arrays.stream(m.instructions.toArray()))
                    .filter(i -> i instanceof MethodInsnNode c && c.name.equals(scope.getFirst().name)).count() == 1,
                    "Exactly one scope invocation");
            var data = exported(DATA);
            var extract = data.methods.stream().filter(m -> m.name.equals("extractChunkData")).findFirst().orElseThrow();
            require(Arrays.stream(extract.instructions.toArray()).filter(i -> i instanceof MethodInsnNode c
                    && c.name.contains("mundozAntiXray$writeObfuscatedSection")).count() == 1, "One exclusive section redirect");
            require(Arrays.stream(extract.instructions.toArray()).noneMatch(i -> i instanceof MethodInsnNode c
                    && c.owner.endsWith("LevelChunkSection") && c.name.equals("write")), "No bypassing section write");
            var probe = Class.forName(MinecraftChunkOutputCoordinatorTest.class.getName(), true, loader)
                    .getDeclaredMethod("verifyTransformedChunkOutput");
            probe.setAccessible(true); probe.invoke(null);
            var tickProbe = Class.forName(MinecraftOperationalTickIntegrationTest.class.getName(), true, loader)
                    .getDeclaredMethod("verifyInstalledTick");
            tickProbe.setAccessible(true); tickProbe.invoke(null);
            System.out.println("CHUNK_OUTPUT_TRANSFORMATION_OK");
            return;
        }
        var classpath = Arrays.asList(System.getProperty("java.class.path").split(File.pathSeparator));
        Path minecraft = null;
        for (String entry : classpath) if (entry.endsWith(".jar")) {
            try (var jar = new JarFile(entry)) {
                if (jar.getJarEntry(SENDER + ".class") != null) {
                    require(minecraft == null, "Multiple Minecraft jars"); minecraft = Path.of(entry);
                }
            }
        }
        require(minecraft != null, "Minecraft jar missing");
        Path run = Files.createTempDirectory(Path.of(".").toAbsolutePath(), "run-");
        launch(classpath, minecraft, run.resolve("installed"), null, null);
        for (String target : List.of(SENDER, DATA)) for (boolean duplicate : List.of(false, true)) {
            String name = (target.equals(SENDER) ? "handoff" : "section") + (duplicate ? "-duplicate" : "-missing");
            Path patched = run.resolve(name + ".jar");
            patch(minecraft, patched, target, duplicate);
            Path original = minecraft;
            var replaced = classpath.stream().map(s -> Path.of(s).equals(original) ? patched.toString() : s).toList();
            launch(replaced, patched, run.resolve(name), target.equals(SENDER) ? "mundozAntiXray$handoffChunk" : "mundozAntiXray$writeObfuscatedSection",
                    duplicate ? "2 succeeded of 1 allowed" : "(0/1) succeeded");
        }
        System.out.println("Chunk output Mixin audit passed: installed " + AuditEnvironment.minecraftVersion()
                + "; missing/duplicate section and handoff targets reject.");
        System.out.println("Audit artifacts: " + run);
    }

    private static void launch(List<String> cp, Path minecraft, Path directory, String hook, String failure) throws Exception {
        Files.createDirectories(directory);
        Path log = directory.resolve("transformation.log");
        var child = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin/java").toString(),
                AuditEnvironment.jomlArgument(),
                "-Dfabric.development=true", "-Dfabric.gameJarPath=" + minecraft, "-Dmixin.debug.export=true",
                "-Dmixin.debug.export.decompile=false", "-Dmixin.debug.countInjections=false", "-cp",
                String.join(File.pathSeparator, cp), ChunkOutputMixinTransformationAudit.class.getName(), "transform")
                .directory(directory.toFile()).redirectErrorStream(true).redirectOutput(log.toFile()).start();
        if (!child.waitFor(60, TimeUnit.SECONDS)) { child.destroyForcibly(); throw new AssertionError("Timed out: " + log); }
        String output = Files.readString(log);
        if (failure == null) AuditEnvironment.verifyInstalled(output);
        if (failure == null) require(child.exitValue() == 0 && output.contains("CHUNK_OUTPUT_TRANSFORMATION_OK")
                && output.contains("TRANSFORMED_CHUNK_OUTPUT_EXECUTED_OK")
                && output.contains("TICK_STATELESS_LIFECYCLE_AUDIT_OK"), output);
        else require(child.exitValue() != 0 && output.contains(hook) && output.contains(failure), output);
    }

    private static void patch(Path source, Path target, String owner, boolean duplicate) throws Exception {
        try (var jar = new JarFile(source.toFile()); var out = new JarOutputStream(Files.newOutputStream(target))) {
            var entries = jar.entries();
            while (entries.hasMoreElements()) {
                var entry = entries.nextElement(); out.putNextEntry(new JarEntry(entry.getName()));
                try (var input = jar.getInputStream(entry)) {
                    if (!entry.getName().equals(owner + ".class")) input.transferTo(out);
                    else {
                        var node = new ClassNode(); new ClassReader(input).accept(node,0);
                        var method = node.methods.stream().filter(m -> m.name.equals(owner.equals(SENDER) ? "sendChunk" : "extractChunkData"))
                                .findFirst().orElseThrow();
                        var calls = Arrays.stream(method.instructions.toArray()).filter(i -> i instanceof MethodInsnNode c
                                && (owner.equals(SENDER) ? c.owner.endsWith("ServerGamePacketListenerImpl") && c.name.equals("send")
                                : c.owner.endsWith("LevelChunkSection") && c.name.equals("write"))).toList();
                        require(calls.size() == 1, "Installed target count changed");
                        var call = (MethodInsnNode) calls.getFirst();
                        if (duplicate) {
                            method.instructions.insertBefore(call, new InsnNode(Opcodes.DUP2));
                            method.instructions.insert(call, new MethodInsnNode(call.getOpcode(),call.owner,call.name,call.desc,call.itf));
                            method.maxStack += 2;
                        } else {
                            method.instructions.insertBefore(call,new InsnNode(Opcodes.POP2)); method.instructions.remove(call);
                        }
                        var writer = new ClassWriter(0); node.accept(writer); out.write(writer.toByteArray());
                    }
                }
                out.closeEntry();
            }
        }
    }
    private static ClassNode exported(String name) throws Exception {
        var node = new ClassNode(); new ClassReader(Files.readAllBytes(Path.of(".mixin.out/class", name + ".class"))).accept(node,0); return node;
    }
    private static void require(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
}
