package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment;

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
public final class BaselineMixinTransformationAudit {
    private static final String SENDER = "net/minecraft/server/network/PlayerChunkSender";
    private static final String PLAYER = "Lnet/minecraft/server/level/ServerPlayer;";
    private static final String NEXT = "(" + PLAYER + ")V";
    private static final String SEND = "(Lnet/minecraft/server/network/ServerGamePacketListenerImpl;"
            + "Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/level/chunk/LevelChunk;)V";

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
                if (jar.getJarEntry(SENDER + ".class") != null) {
                    require(minecraft == null, "Multiple Minecraft jars on audit classpath");
                    minecraft = Path.of(entry);
                }
            }
        }
        require(minecraft != null, "Minecraft jar absent from Loom test runtime");
        inspectInstalled(minecraft);
        Path run = Files.createTempDirectory(Path.of(".").toAbsolutePath(), "run-");
        launch(classpath, minecraft, run.resolve("installed"), null);
        for (String variant : List.of("missing", "duplicate")) {
            Path modified = run.resolve(variant + "-minecraft.jar");
            patchMinecraft(minecraft, modified, variant.equals("duplicate"));
            Path original = minecraft;
            List<String> changedClasspath = classpath.stream()
                    .map(entry -> Path.of(entry).equals(original) ? modified.toString() : entry).toList();
            // Fabric wraps the same call and its defaultRequire would reject zero first.
            // Relax only that competing minimum in an isolated test jar, so our own
            // production require=1 is independently exercised. Installed run is untouched.
            if (variant.equals("missing")) changedClasspath = relaxFabricMinimum(changedClasspath, run);
            launch(changedClasspath, modified, run.resolve(variant), variant.equals("missing")
                    ? "(0/1) succeeded" : "2 succeeded of 1 allowed");
        }
        System.out.println("Baseline Mixin audit passed: installed 26.2 transforms; missing and duplicate targets fail.");
        System.out.println("Transformation logs, exported classes, and isolated fixtures: " + run);
    }

    private static List<String> relaxFabricMinimum(List<String> classpath, Path run) throws Exception {
        String target = "net/fabricmc/fabric/mixin/attachment/PlayerChunkSenderMixin.class";
        List<String> result = new java.util.ArrayList<>(classpath);
        int changed = 0;
        for (int i = 0; i < classpath.size(); i++) {
            String entry = classpath.get(i);
            if (!entry.endsWith(".jar")) continue;
            try (JarFile jar = new JarFile(entry)) {
                if (jar.getJarEntry(target) == null) continue;
                Path patched = run.resolve("fabric-attachment-zero-target-fixture.jar");
                try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(patched))) {
                    var entries = jar.entries();
                    while (entries.hasMoreElements()) {
                        var item = entries.nextElement();
                        out.putNextEntry(new JarEntry(item.getName()));
                        try (var input = jar.getInputStream(item)) {
                            if (!item.getName().equals(target)) input.transferTo(out);
                            else {
                                ClassNode node = new ClassNode();
                                new ClassReader(input).accept(node, 0);
                                var wrapper = node.methods.stream().filter(m -> m.name.equals("sendInitialAttachmentData"))
                                        .findFirst().orElseThrow();
                                var annotation = wrapper.visibleAnnotations.stream().filter(a -> a.desc.endsWith("/WrapOperation;"))
                                        .findFirst().orElseThrow();
                                require(!annotation.values.contains("require"), "Fabric fixture minimum changed");
                                annotation.values.add("require");
                                annotation.values.add(0);
                                ClassWriter writer = new ClassWriter(0);
                                node.accept(writer);
                                out.write(writer.toByteArray());
                            }
                        }
                        out.closeEntry();
                    }
                }
                result.set(i, patched.toString());
                changed++;
            }
        }
        require(changed == 1, "Expected one installed Fabric attachment jar");
        return result;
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
                BaselineMixinTransformationAudit.class.getName(), "transform")
                .directory(directory.toFile()).redirectErrorStream(true).redirectOutput(log.toFile()).start();
        if (!child.waitFor(Duration.ofSeconds(60).toMillis(), TimeUnit.MILLISECONDS)) {
            child.destroyForcibly();
            throw new AssertionError("Transformation timed out: " + log);
        }
        String output = Files.readString(log);
        if (expectedFailure == null) {
            for (String version : List.of("Loading Minecraft 26.2 with Fabric Loader 0.19.3",
                    "fabric-api 0.149.2+26.2", "mixinextras 0.5.4", "0.17.3+mixin.0.8.7")) {
                require(output.contains(version), "Installed environment changed: " + version);
            }
            require(child.exitValue() == 0 && output.contains("TRANSFORMED_BASELINE_AND_EXISTING_MIXINS_OK"), output);
        } else {
            require(child.exitValue() != 0 && output.contains("Critical injection failure")
                    && output.contains("mundozAntiXray$establishBaselineBeforeSend")
                    && output.contains(expectedFailure), output);
        }
    }

    private static void transformAndInspect() throws Exception {
        // One Knot environment verifies mutation, availability, tracking, removal, and V1 Mixins.
        MutationMixinTransformationAudit.main(new String[]{"transform"});
        ClassLoader loader = net.fabricmc.loader.impl.launch.FabricLauncherBase.getLauncher().getTargetClassLoader();
        ClassNode sender = exported(SENDER);
        MethodNode next = method(sender, "sendNextChunks", NEXT);
        String wrapperDescriptor = SEND.substring(0, SEND.length() - 2)
                + "Lcom/llamalad7/mixinextras/injector/wrapoperation/Operation;" + PLAYER + ")V";
        MethodNode wrapper = sender.methods.stream().filter(m -> m.name.contains("mundozAntiXray$establishBaselineBeforeSend")
                && m.desc.equals(wrapperDescriptor)).findFirst().orElseThrow();
        require(sender.methods.stream().flatMap(m -> calls(m).stream()).filter(c -> c.name.equals(wrapper.name)).count() == 1,
                "Expected exactly one baseline invocation in the composed operation chain");
        require(reachable(sender, next, new java.util.HashSet<>()).contains(wrapper.name),
                "Expected invocation does not reach baseline wrapper");
        require(calls(next).stream().noneMatch(BaselineMixinTransformationAudit::isSend), "Unwrapped send invocation");
        // Either wrapper can be outermost at equal priority. Both use the enclosing
        // player argument; generated operation bridges retain it for the inner wrapper.
        var outer = calls(next).stream().filter(c -> c.name.startsWith("wrapOperation$")).toList();
        require(outer.size() == 1, "Expected one composed send operation at original invocation");
        var previous = outer.getFirst().getPrevious();
        while (previous.getOpcode() < 0) previous = previous.getPrevious();
        require(previous instanceof VarInsnNode argument && argument.getOpcode() == Opcodes.ALOAD && argument.var == 1,
                "Outer wrapper must receive the enclosing ServerPlayer argument directly");
        MethodNode fabric = sender.methods.stream().filter(m -> m.name.startsWith("wrapOperation$")
                && m.name.endsWith("sendInitialAttachmentData")).findFirst().orElseThrow();
        require(calls(fabric).getFirst().name.equals("call"), "Fabric must call original before attachment sync work");
        require(calls(wrapper).stream().map(c -> c.name).toList().equals(List.of("getServer", "mundozAntiXray$isV2RepresentationAuthority",
                        "call", "ensureBaseline", "call")),
                "Inactive bypass and authoritative coordination must each retain native delivery");
        require(wrapper.tryCatchBlocks.isEmpty(), "Mixin-specific recovery is forbidden");
        require(Arrays.stream(wrapper.instructions.toArray()).noneMatch(i -> i instanceof org.objectweb.asm.tree.InvokeDynamicInsnNode), "No synthetic lambda capture");
        var variables = Arrays.stream(wrapper.instructions.toArray()).filter(VarInsnNode.class::isInstance)
                .map(VarInsnNode.class::cast).map(v -> v.var).toList();
        require(variables.equals(List.of(2, 7, 7, 7, 6, 6, 4, 1, 2, 3, 0, 2, 5, 3, 4, 1, 2, 3)), "Exact context/vanilla forwarding changed: " + variables);
        require(sender.methods.stream().flatMap(m -> calls(m).stream()).filter(BaselineMixinTransformationAudit::isSend).count() == 1,
                "Operation bridge must retain exactly one original invocation");
        MethodNode entry = method(sender, "sendChunk", SEND);
        MethodNode send = sender.methods.stream().filter(m -> calls(m).stream().anyMatch(c ->
                c.owner.endsWith("ClientboundLevelChunkWithLightPacket") && c.name.equals("<init>")))
                .findFirst().orElseThrow();
        require(reachable(sender, entry, new java.util.HashSet<>()).contains(send.name),
                "Scoped sender must reach the original construction body");
        var sequence = calls(send).stream().map(c -> c.name).toList();
        int context = java.util.stream.IntStream.range(0, sequence.size())
                .filter(i -> sequence.get(i).contains("mundozAntiXray$setContext")).findFirst().orElseThrow();
        int packet = java.util.stream.IntStream.range(0, calls(send).size())
                .filter(i -> calls(send).get(i).owner.endsWith("ClientboundLevelChunkWithLightPacket")
                        && calls(send).get(i).name.equals("<init>")).findFirst().orElseThrow();
        require(context < packet, "V1 context must still precede packet construction inside sendChunk");
        require(sequence.getLast().contains("mundozAntiXray$clearContext"), "V1 normal-return context cleanup changed");
        Class<?> probe = Class.forName(
                "com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.PlayerChunkSenderBaselineIntegrationTest",
                true, loader);
        var execute = probe.getDeclaredMethod("verifyTransformedWrapper");
        execute.setAccessible(true);
        execute.invoke(null);
        System.out.println("TRANSFORMED_BASELINE_AND_EXISTING_MIXINS_OK");
    }

    private static java.util.Set<String> reachable(ClassNode type, MethodNode method, java.util.Set<String> visited) {
        if (!visited.add(method.name)) return visited;
        List<String> references = new java.util.ArrayList<>();
        for (var instruction : method.instructions) {
            if (instruction instanceof MethodInsnNode call && call.owner.equals(type.name)) references.add(call.name);
            if (instruction instanceof org.objectweb.asm.tree.InvokeDynamicInsnNode dynamic) {
                for (Object argument : dynamic.bsmArgs) {
                    if (argument instanceof org.objectweb.asm.Handle handle && handle.getOwner().equals(type.name)) {
                        references.add(handle.getName());
                    }
                }
            }
        }
        for (var candidate : type.methods) if (references.contains(candidate.name)) reachable(type, candidate, visited);
        return visited;
    }

    private static void inspectInstalled(Path minecraft) throws Exception {
        try (JarFile jar = new JarFile(minecraft.toFile())) {
            ClassNode sender = installed(jar, SENDER);
            require(calls(method(sender, "sendNextChunks", NEXT)).stream().filter(BaselineMixinTransformationAudit::isSend).count() == 1,
                    "Installed exact send invocation cardinality is not one");
            method(sender, "sendChunk", SEND);
            ClassNode server = installed(jar, "net/minecraft/server/MinecraftServer");
            String tick = "(Ljava/util/function/BooleanSupplier;)V";
            requireCall(method(server, "runServer", "()V"), server.name, "processPacketsAndTick", "(Z)V");
            requireCall(method(server, "processPacketsAndTick", "(Z)V"), server.name, "tickServer", tick);
            requireCall(method(server, "tickServer", tick), server.name, "tickChildren", tick);
            requireCall(method(server, "tickChildren", tick), SENDER, "sendNextChunks", NEXT);
            ClassNode map = installed(jar, "net/minecraft/server/level/ChunkMap");
            String chunk = "Lnet/minecraft/world/level/chunk/LevelChunk;";
            requireCall(method(map, "markChunkPendingToSend", "(" + PLAYER + "Lnet/minecraft/world/level/ChunkPos;)V"),
                    map.name, "getChunkToSend", "(J)" + chunk);
            requireCall(method(map, "onChunkReadyToSend", "(Lnet/minecraft/server/level/ChunkHolder;" + chunk + ")V"),
                    map.name, "markChunkPendingToSend", "(" + PLAYER + chunk + ")V");
            requireCall(method(map, "markChunkPendingToSend", "(" + PLAYER + chunk + ")V"),
                    SENDER, "markChunkPendingToSend", "(" + chunk + ")V");
        }
    }

    private static ClassNode installed(JarFile jar, String name) throws Exception {
        ClassNode node = new ClassNode();
        try (var input = jar.getInputStream(jar.getJarEntry(name + ".class"))) {
            new ClassReader(input).accept(node, 0);
        }
        return node;
    }

    private static MethodNode method(ClassNode node, String name, String descriptor) {
        return node.methods.stream().filter(m -> m.name.equals(name) && m.desc.equals(descriptor)).findFirst().orElseThrow();
    }

    private static void requireCall(MethodNode method, String owner, String name, String descriptor) {
        require(calls(method).stream().anyMatch(c -> c.owner.equals(owner) && c.name.equals(name) && c.desc.equals(descriptor)),
                "Installed caller chain changed: " + method.name + " -> " + name);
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

    private static boolean isSend(MethodInsnNode call) {
        return call.getOpcode() == Opcodes.INVOKESTATIC && call.owner.equals(SENDER)
                && call.name.equals("sendChunk") && call.desc.equals(SEND);
    }

    private static void patchMinecraft(Path original, Path destination, boolean duplicate) throws Exception {
        try (JarFile jar = new JarFile(original.toFile());
             JarOutputStream output = new JarOutputStream(Files.newOutputStream(destination))) {
            var entries = jar.entries();
            while (entries.hasMoreElements()) {
                JarEntry entry = entries.nextElement();
                output.putNextEntry(new JarEntry(entry.getName()));
                try (var input = jar.getInputStream(entry)) {
                    if (!entry.getName().equals(SENDER + ".class")) input.transferTo(output);
                    else {
                        ClassNode node = new ClassNode();
                        new ClassReader(input).accept(node, 0);
                        MethodNode method = node.methods.stream().filter(candidate ->
                                candidate.name.equals("sendNextChunks") && candidate.desc.equals(NEXT))
                                .findFirst().orElseThrow();
                        var matches = calls(method).stream().filter(BaselineMixinTransformationAudit::isSend).toList();
                        require(matches.size() == 1, "Installed exact-one send target changed");
                        if (!duplicate) matches.getFirst().name = "sendChunkAbsentForAudit";
                        else {
                            InsnList extra = new InsnList();
                            for (int i = 0; i < 3; i++) extra.add(new org.objectweb.asm.tree.InsnNode(Opcodes.ACONST_NULL));
                            extra.add(new MethodInsnNode(Opcodes.INVOKESTATIC, SENDER, "sendChunk", SEND, false));
                            method.instructions.insert(extra);
                            method.maxStack = Math.max(method.maxStack, 3);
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
