package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class MinecraftServerRepresentationRuntimeTest {
    @Test void exactLevelsHaveIndependentLifetimesAndCannotBeReplaced() {
        var server=mock(MinecraftServer.class); when(server.isSameThread()).thenReturn(true);
        var root=new MinecraftServerRepresentationRuntime(server);
        var a=mock(ServerLevel.class); var b=mock(ServerLevel.class);
        when(a.getServer()).thenReturn(server); when(b.getServer()).thenReturn(server);
        var first=root.registerLevel(a); var second=root.registerLevel(b);
        assertThrows(IllegalStateException.class,()->root.registerLevel(a));
        assertSame(first,root.findActiveLevel(a).orElseThrow());
        root.removeLevel(a); assertEquals(MinecraftServerLevelRepresentationRuntime.State.CLOSED,first.state());
        assertTrue(root.findLevel(a).isEmpty()); assertSame(second,root.findActiveLevel(b).orElseThrow());
        var replacement=root.registerLevel(a); assertNotSame(first,replacement);
        root.close(); root.close(); assertTrue(root.registeredLevels().isEmpty());
        assertEquals(MinecraftServerLevelRepresentationRuntime.State.CLOSED,second.state());
        assertEquals(MinecraftServerLevelRepresentationRuntime.State.CLOSED,replacement.state());
        assertThrows(IllegalStateException.class,()->root.registerLevel(a));
    }
    @Test void failureRevokesOwnershipWithoutHistoricalRecoveryAndCloseReleasesLevels() {
        var server=mock(MinecraftServer.class); when(server.isSameThread()).thenReturn(true);
        var root=new MinecraftServerRepresentationRuntime(server); var level=mock(ServerLevel.class);
        when(level.getServer()).thenReturn(server); var child=root.registerLevel(level);
        root.fail(); root.fail(); assertTrue(root.findActiveLevel(level).isEmpty());
        assertEquals(MinecraftServerLevelRepresentationRuntime.State.FAILED,child.state());
        assertThrows(IllegalStateException.class,()->root.registerLevel(level));
        root.close(); assertEquals(MinecraftServerRepresentationRuntime.State.FAILED,root.state());
        assertTrue(root.registeredLevels().isEmpty());
    }
    @Test void wrongThreadForeignLevelAndAbsentRemovalReject() {
        var server=mock(MinecraftServer.class); when(server.isSameThread()).thenReturn(true);
        var root=new MinecraftServerRepresentationRuntime(server); var foreign=mock(ServerLevel.class);
        assertThrows(IllegalArgumentException.class,()->root.registerLevel(foreign));
        assertThrows(IllegalStateException.class,()->root.removeLevel(foreign));
        when(server.isSameThread()).thenReturn(false);
        assertThrows(IllegalStateException.class,root::close);
        assertThrows(IllegalStateException.class,root::fail);
        assertThrows(IllegalStateException.class,root::registeredLevels);
        assertThrows(IllegalStateException.class,()->root.findLevel(foreign));
    }
}
