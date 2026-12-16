package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

/** Surviving authority/diagnostic isolation, without abandoned foundation admissions. */
public class MinecraftStatelessFoundationIsolationTest {
    @Test void defaultAuthorityRemainsFalse() throws Exception {
        var node=new ClassNode();
        try(var input=MinecraftRepresentationRuntimeAccess.class.getResourceAsStream("MinecraftRepresentationRuntimeAccess.class")) {
            new ClassReader(input).accept(node,0);
        }
        var method=node.methods.stream().filter(m->m.name.equals("mundozAntiXray$isV2RepresentationAuthority")).findFirst().orElseThrow();
        assertEquals(List.of(Opcodes.ICONST_0,Opcodes.IRETURN),Arrays.stream(method.instructions.toArray())
                .map(i->i.getOpcode()).filter(i->i>=0).toList());
    }
    @Test void onlyRequiredMixinsRemainRegistered() throws Exception {
        var json=com.google.gson.JsonParser.parseString(Files.readString(Path.of("src/main/resources/mundoz_antixray.mixins.json"))).getAsJsonObject();
        var names=new HashSet<String>(); json.getAsJsonArray("mixins").forEach(v->names.add(v.getAsString()));
        assertEquals(Set.of("MinecraftServerMixin","LevelChunkMutationMixin","PistonBaseMutationMixin",
                "PistonFinalizationMutationMixin","PlayerChunkSenderMixin","ClientboundLevelChunkPacketDataMixin"),names);
    }
    @Test void dormantOperationalStateIsNotAllocated() throws Throwable { verifyInactiveFoundationWithDiagnostics(); }
    public static void verifyInactiveFoundationWithDiagnostics() throws Throwable {
        var f=MinecraftOperationalFixture.fixture();
        var coordinator=new MinecraftServerRepresentationLifecycleCoordinator();
        coordinator.onEndServerTick(f.server());
        coordinator.onChunkUnavailable(f.level(),f.chunk());
        assertNull(f.root().existingRevelation());
        var calls=new java.util.concurrent.atomic.AtomicInteger();
        new MinecraftChunkOutputCoordinator().sendChunk(null,f.level(),f.chunk(),calls::incrementAndGet);
        assertEquals(1,calls.get());
        assertNull(f.root().existingRevelation());
        f.root().close();
    }
}
