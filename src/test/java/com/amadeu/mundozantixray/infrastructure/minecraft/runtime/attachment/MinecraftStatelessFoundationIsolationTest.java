package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.*;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

/** Sole implementation registration and operational ownership, without version selection. */
public class MinecraftStatelessFoundationIsolationTest {
    static { net.minecraft.SharedConstants.tryDetectVersion(); net.minecraft.server.Bootstrap.bootStrap(); }
    @Test void runtimeAccessContainsOnlyExactAttachmentAccessor() {
        var methods=MinecraftRepresentationRuntimeAccess.class.getDeclaredMethods();
        assertEquals(1, methods.length);
        assertEquals("mundozAntiXray$representationRuntimeAttachment", methods[0].getName());
    }
    @Test void onlyRequiredMixinsRemainRegistered() throws Exception {
        var json=com.google.gson.JsonParser.parseString(Files.readString(Path.of("src/main/resources/mundoz_antixray.mixins.json"))).getAsJsonObject();
        var names=new HashSet<String>(); json.getAsJsonArray("mixins").forEach(v->names.add(v.getAsString()));
        assertEquals(Set.of("MinecraftServerMixin","LevelChunkMutationMixin","PistonBaseMutationMixin",
                "PistonFinalizationMutationMixin","PlayerChunkSenderMixin","ClientboundLevelChunkPacketDataMixin"),names);
    }
    @Test void initializationRegistersOnlyTheOperationalLifecycle() throws Exception {
        var node=new ClassNode();
        try(var input=com.amadeu.mundozantixray.MundoZAntiXrayMod.class.getResourceAsStream("MundoZAntiXrayMod.class")) {
            new ClassReader(input).accept(node,0);
        }
        var init=node.methods.stream().filter(m->m.name.equals("onInitialize")).findFirst().orElseThrow();
        var registrations=new ArrayList<String>();
        for(var instruction:init.instructions) if(instruction instanceof MethodInsnNode call && call.name.equals("register")) registrations.add(call.owner);
        assertEquals(List.of("com/amadeu/mundozantixray/infrastructure/minecraft/runtime/attachment/MinecraftServerRepresentationLifecycleCoordinator"),registrations);
        try(var paths=Files.walk(Path.of("build/classes/java/main"))) {
            for(var file:paths.filter(f->f.toString().endsWith(".class")).toList()) {
                var bytes=Files.readAllBytes(file);
                var text=new String(bytes,java.nio.charset.StandardCharsets.ISO_8859_1);
                for(var retired:List.of("AntiXrayRevealer","AntiXrayObfuscator","AntiXrayContext","ShadowRuntime",
                        "isV2RepresentationAuthority","v2-shadow")) assertFalse(text.contains(retired),file+": "+retired);
            }
        }
    }
    @Test void normalLifecycleCreatesOwnershipWithoutEagerRevelationState() {
        var server=org.mockito.Mockito.mock(net.minecraft.server.MinecraftServer.class,
                org.mockito.Mockito.withSettings().extraInterfaces(MinecraftRepresentationRuntimeAccess.class));
        org.mockito.Mockito.when(server.isSameThread()).thenReturn(true);
        var level=org.mockito.Mockito.mock(net.minecraft.server.level.ServerLevel.class);
        org.mockito.Mockito.when(level.getServer()).thenReturn(server);
        org.mockito.Mockito.when(server.getAllLevels()).thenReturn(List.of(level));
        var attachment=new MinecraftRepresentationRuntimeAttachment(server);
        org.mockito.Mockito.when(((MinecraftRepresentationRuntimeAccess)server).mundozAntiXray$representationRuntimeAttachment()).thenReturn(attachment);
        var lifecycle=new MinecraftServerRepresentationLifecycleCoordinator();
        lifecycle.onServerStarting(server); lifecycle.onLevelLoad(server,level); lifecycle.onServerStarted(server);
        var root=attachment.snapshot().operationalRoot().orElseThrow();
        assertSame(level,root.findActiveLevel(level).orElseThrow().level());
        lifecycle.onEndServerTick(server);
        assertNull(root.existingRevelation());
        lifecycle.onServerStopping(server); lifecycle.onServerStopped(server);
        assertTrue(attachment.snapshot().operationalRoot().isEmpty());
    }
}
