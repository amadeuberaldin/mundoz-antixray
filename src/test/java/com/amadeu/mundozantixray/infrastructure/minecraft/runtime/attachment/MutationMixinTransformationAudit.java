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
public final class MutationMixinTransformationAudit {
    private static final String CHUNK = "net/minecraft/world/level/chunk/LevelChunk";
    private static final String SECTION = "net/minecraft/world/level/chunk/LevelChunkSection";
    private static final String STATE = "Lnet/minecraft/world/level/block/state/BlockState;";
    private static final String SET = "(Lnet/minecraft/core/BlockPos;" + STATE + "I)" + STATE;
    private static final String WRITE = "(III" + STATE + ")" + STATE;

    private static final String BASE = "net/minecraft/world/level/block/piston/PistonBaseBlock";
    private static final String MOVING = "net/minecraft/world/level/block/piston/PistonMovingBlockEntity";
    private record PistonTarget(String owner, String method, String call, String wrapper, int count) { }
    private static final List<PistonTarget> PISTON_TARGETS = List.of(
            new PistonTarget(BASE, "triggerEvent", "setBlock", "pistonEventWrite", 3),
            new PistonTarget(BASE, "moveBlocks", "setBlock", "pistonMoveWrite", 5),
            new PistonTarget(BASE, "triggerEvent", "removeBlock", "pistonHeadRemoval", 2),
            new PistonTarget(MOVING, "tick", "setBlock", "pistonTickWrite", 2),
            new PistonTarget(MOVING, "finalTick", "setBlock", "pistonFinalWrite", 1),
            new PistonTarget(MOVING, "tick", "updateOrDestroy", "pistonFinalDestroy", 1));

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
                if (jar.getJarEntry(CHUNK + ".class") != null) {
                    require(minecraft == null, "Multiple Minecraft jars on audit classpath");
                    minecraft = Path.of(entry);
                }
            }
        }
        require(minecraft != null, "Minecraft jar absent from Loom test runtime");
        Path run = Files.createTempDirectory(Path.of(".").toAbsolutePath(), "run-");
        launch(classpath, minecraft, run.resolve("installed"), null, null);
        for (String variant : List.of("missing", "duplicate")) {
            Path modified = run.resolve(variant + "-minecraft.jar");
            patchMinecraft(minecraft, modified, variant.equals("duplicate"));
            Path original = minecraft;
            List<String> changedClasspath = classpath.stream()
                    .map(entry -> Path.of(entry).equals(original) ? modified.toString() : entry).toList();
            launch(changedClasspath, modified, run.resolve(variant), variant.equals("missing")
                    ? "(0/1) succeeded" : "2 succeeded of 1 allowed", "mundozAntiXray$observeSectionWrite");
        }
        for (var target : PISTON_TARGETS) {
            for (boolean duplicate : List.of(false, true)) {
                String variant = target.wrapper + (duplicate ? "-duplicate" : "-missing");
                Path modified = run.resolve(variant + "-minecraft.jar");
                patchPiston(minecraft, modified, target, duplicate);
                Path original = minecraft;
                var changedClasspath = classpath.stream()
                        .map(entry -> Path.of(entry).equals(original) ? modified.toString() : entry).toList();
                launch(changedClasspath, modified, run.resolve(variant), duplicate
                        ? (target.count + 1) + " succeeded of " + target.count + " allowed"
                        : "(" + (target.count - 1) + "/" + target.count + ") succeeded", "mundozAntiXray$" + target.wrapper);
            }
        }
        System.out.println("Piston audit passed: all six wrappers, fourteen call sites, missing/extra target rejection.");
        System.out.println("Mutation Mixin audit passed: installed 26.2 transforms; missing and duplicate targets fail.");
        System.out.println("Transformation logs, exported classes, and isolated fixtures: " + run);
    }

    private static void launch(List<String> classpath, Path minecraft, Path directory,
                               String expectedFailure, String expectedHandler) throws Exception {
        Files.createDirectories(directory);
        Path log = directory.resolve("transformation.log");
        Process child = new ProcessBuilder(
                Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-Dfabric.development=true", "-Dfabric.gameJarPath=" + minecraft,
                "-Dmixin.debug.export=true", "-Dmixin.debug.export.decompile=false",
                "-Dmixin.debug.countInjections=false", "-cp", String.join(File.pathSeparator, classpath),
                MutationMixinTransformationAudit.class.getName(), "transform")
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
            require(child.exitValue() == 0 && output.contains("TRANSFORMED_MUTATION_AND_EXISTING_MIXINS_OK"), output);
        } else {
            require(child.exitValue() != 0 && output.contains("Critical injection failure")
                    && output.contains(expectedHandler)
                    && output.contains(expectedFailure), output);
        }
    }

    private static void transformAndInspect() throws Exception {
        // Reuse the complete existing audit, with one Knot/Mixin environment.
        new net.fabricmc.loader.impl.launch.knot.Knot(net.fabricmc.api.EnvType.SERVER).init(new String[0]);
        ClassLoader loader = net.fabricmc.loader.impl.launch.FabricLauncherBase.getLauncher().getTargetClassLoader();
        for (String target : java.util.List.of("net.minecraft.server.MinecraftServer",
                "net.minecraft.server.network.PlayerChunkSender",
                "net.minecraft.network.protocol.game.ClientboundLevelChunkPacketData"))
            Class.forName(target, false, loader);
        require(Class.forName(CHUNK.replace('/', '.'), false, loader).getClassLoader() == loader,
                "LevelChunk bypassed Fabric transformer");
        for (var target : PISTON_TARGETS) {
            require(Class.forName(target.owner.replace('/', '.'), false, loader).getClassLoader() == loader,
                    "Piston target bypassed transformer");
            var node = exported(target.owner);
            var method = node.methods.stream().filter(m -> m.name.equals(target.method)).findFirst().orElseThrow();
            var wrapped = calls(method).stream().filter(c -> c.name.contains("mundozAntiXray$" + target.wrapper)).toList();
            require(wrapped.size() == target.count, "Wrong piston wrapper count: " + target);
            require(calls(method).stream().noneMatch(c -> c.name.equals(target.call)), "Unwrapped direct piston mutation: " + target);
            var handler = node.methods.stream().filter(m -> m.name.equals(wrapped.getFirst().name)).findFirst().orElseThrow();
            var handlerCalls = calls(handler);
            require(handlerCalls.getFirst().name.equals("begin"), "Authority must gate context before invocation");
            require(handlerCalls.stream().filter(c -> c.name.equals("call")).count() == 2,
                    "Expected mutually exclusive native bypass and scoped call");
            require(handler.tryCatchBlocks.stream().anyMatch(c -> c.type == null), "Missing exception-safe restoration");
        }
        ClassNode chunk = exported(CHUNK);
        MethodNode set = chunk.methods.stream().filter(m -> m.name.equals("setBlockState") && m.desc.equals(SET))
                .findFirst().orElseThrow();
        var wrappers = calls(set).stream().filter(c -> c.name.contains("mundozAntiXray$observeSectionWrite")).toList();
        require(wrappers.size() == 1, "Expected exactly one mutation wrapper in exact method");
        require(calls(set).stream().noneMatch(MutationMixinTransformationAudit::isWrite), "Unwrapped section write");
        MethodNode wrapper = chunk.methods.stream().filter(m -> m.name.equals(wrappers.getFirst().name))
                .findFirst().orElseThrow();
        require(calls(wrapper).stream().map(c -> c.name).toList().equals(List.of("getLevel", "getServer",
                        "mundozAntiXray$isV2RepresentationAuthority", "valueOf", "valueOf", "valueOf", "call", "observeOperationalSectionWrite")),
                "Wrapper must bypass directly when inactive and delegate only after authority admission");
        require(wrapper.tryCatchBlocks.isEmpty(), "Mixin-specific recovery is forbidden");
        require(chunk.methods.stream().flatMap(m -> calls(m).stream())
                .filter(MutationMixinTransformationAudit::isWrite).count() == 1,
                "Operation bridge must retain exactly one original invocation");
        var lambdas = Arrays.stream(wrapper.instructions.toArray())
                .filter(org.objectweb.asm.tree.InvokeDynamicInsnNode.class::isInstance)
                .map(org.objectweb.asm.tree.InvokeDynamicInsnNode.class::cast).toList();
        require(lambdas.size() == 1, "Expected one vanilla operation supplier");
        var handle = (org.objectweb.asm.Handle) lambdas.getFirst().bsmArgs[1];
        MethodNode operation = chunk.methods.stream().filter(m -> m.name.equals(handle.getName()))
                .findFirst().orElseThrow();
        require(calls(operation).stream().filter(c -> c.owner.equals(
                "com/llamalad7/mixinextras/injector/wrapoperation/Operation") && c.name.equals("call")).count() == 1,
                "Supplier must invoke original Operation exactly once");
        var variables = Arrays.stream(operation.instructions.toArray()).filter(VarInsnNode.class::isInstance)
                .map(VarInsnNode.class::cast).map(v -> v.var).toList();
        require(variables.equals(List.of(0, 1, 2, 3, 4, 5)), "Original receiver/argument forwarding changed: " + variables);
        var setCalls = calls(set);
        int hook = setCalls.indexOf(wrappers.getFirst());
        for (String callback : List.of("update", "affectNeighborsAfterRemoval", "onPlace")) {
            var matches = setCalls.stream().filter(c -> c.name.equals(callback)).toList();
            require(!matches.isEmpty(), "Installed callback absent: " + callback);
            require(matches.stream().allMatch(c -> setCalls.indexOf(c) > hook), "Callback precedes mutation observation");
        }
        Class<?> probe = Class.forName(
                "com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.LevelChunkMutationIntegrationTest",
                true, loader);
        var execute = probe.getDeclaredMethod("verifyTransformedWrapper");
        execute.setAccessible(true);
        execute.invoke(null);
        Class<?> pistonProbe = Class.forName(
                "com.amadeu.mundozantixray.infrastructure.minecraft.runtime.mutation.MinecraftPistonMutationContextTest", true, loader);
        var pistonExecute = pistonProbe.getDeclaredMethod("verifyTransformedWrappers");
        pistonExecute.setAccessible(true);
        pistonExecute.invoke(null);
        System.out.println("TRANSFORMED_MUTATION_AND_EXISTING_MIXINS_OK");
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

    private static boolean isWrite(MethodInsnNode call) {
        return call.getOpcode() == Opcodes.INVOKEVIRTUAL && call.owner.equals(SECTION)
                && call.name.equals("setBlockState") && call.desc.equals(WRITE);
    }

    private static void patchMinecraft(Path original, Path destination, boolean duplicate) throws Exception {
        try (JarFile jar = new JarFile(original.toFile());
             JarOutputStream output = new JarOutputStream(Files.newOutputStream(destination))) {
            var entries = jar.entries();
            while (entries.hasMoreElements()) {
                JarEntry entry = entries.nextElement();
                output.putNextEntry(new JarEntry(entry.getName()));
                try (var input = jar.getInputStream(entry)) {
                    if (!entry.getName().equals(CHUNK + ".class")) input.transferTo(output);
                    else {
                        ClassNode node = new ClassNode();
                        new ClassReader(input).accept(node, 0);
                        MethodNode method = node.methods.stream().filter(candidate ->
                                candidate.name.equals("setBlockState") && candidate.desc.equals(SET))
                                .findFirst().orElseThrow();
                        var matches = calls(method).stream().filter(MutationMixinTransformationAudit::isWrite).toList();
                        require(matches.size() == 1, "Installed exact-one section target changed");
                        if (!duplicate) matches.getFirst().name = "sectionWriteAbsentForAudit";
                        else {
                            InsnList extra = new InsnList();
                            extra.add(new org.objectweb.asm.tree.InsnNode(Opcodes.ACONST_NULL));
                            for (int i = 0; i < 3; i++) extra.add(new org.objectweb.asm.tree.InsnNode(Opcodes.ICONST_0));
                            extra.add(new org.objectweb.asm.tree.InsnNode(Opcodes.ACONST_NULL));
                            extra.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, SECTION, "setBlockState", WRITE, false));
                            extra.add(new org.objectweb.asm.tree.InsnNode(Opcodes.POP));
                            method.instructions.insert(extra);
                            method.maxStack = Math.max(method.maxStack, 5);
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

    private static void patchPiston(Path original, Path destination, PistonTarget target, boolean duplicate) throws Exception {
        try (JarFile jar = new JarFile(original.toFile());
             JarOutputStream output = new JarOutputStream(Files.newOutputStream(destination))) {
            var entries = jar.entries();
            while (entries.hasMoreElements()) {
                JarEntry entry = entries.nextElement();
                output.putNextEntry(new JarEntry(entry.getName()));
                try (var input = jar.getInputStream(entry)) {
                    if (!entry.getName().equals(target.owner + ".class")) input.transferTo(output);
                    else {
                        ClassNode node = new ClassNode(); new ClassReader(input).accept(node, 0);
                        var method = node.methods.stream().filter(m -> m.name.equals(target.method)).findFirst().orElseThrow();
                        var matches = calls(method).stream().filter(c -> c.name.equals(target.call)).toList();
                        require(matches.size() == target.count, "Installed piston call count changed");
                        var call = matches.getFirst();
                        if (!duplicate) call.name = "pistonMutationAbsentForAudit";
                        else {
                            InsnList extra = new InsnList();
                            if (call.getOpcode() != Opcodes.INVOKESTATIC) extra.add(new org.objectweb.asm.tree.InsnNode(Opcodes.ACONST_NULL));
                            for (var argument : org.objectweb.asm.Type.getArgumentTypes(call.desc)) {
                                extra.add(new org.objectweb.asm.tree.InsnNode(argument.getSort() == org.objectweb.asm.Type.OBJECT
                                        ? Opcodes.ACONST_NULL : Opcodes.ICONST_0));
                            }
                            extra.add(new MethodInsnNode(call.getOpcode(), call.owner, call.name, call.desc, call.itf));
                            if (org.objectweb.asm.Type.getReturnType(call.desc).getSort() != org.objectweb.asm.Type.VOID)
                                extra.add(new org.objectweb.asm.tree.InsnNode(Opcodes.POP));
                            method.instructions.insert(extra);
                            method.maxStack = Math.max(method.maxStack, 8);
                        }
                        ClassWriter writer = new ClassWriter(0); node.accept(writer); output.write(writer.toByteArray());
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
