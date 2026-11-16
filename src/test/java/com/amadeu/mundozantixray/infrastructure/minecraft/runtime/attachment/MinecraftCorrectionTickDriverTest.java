package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment;

import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftServerLevelRepresentationRuntime;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftRepresentationResidency;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.server.level.*;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.level.chunk.LevelChunk;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.CorrectionServiceFixture.*;
import static com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftCorrectionService.*;
import static com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftRepresentationResidency.CorrectionObligation.Scope.*;
import static com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftRepresentationResidency.CorrectionOutcome.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class MinecraftCorrectionTickDriverTest {
    private final CorrectionServiceFixture f = new CorrectionServiceFixture();
    private int stamp;
    @AfterEach void releaseMocks() { framework().clearInlineMocks(); }

    private void tick(MinecraftCorrectionTickDriver driver) {
        when(f.server.getTickCount()).thenReturn(stamp++);
        driver.tick();
    }
    private MinecraftServerLevelRepresentationRuntime level() {
        var level = mock(ServerLevel.class); when(level.getServer()).thenReturn(f.server);
        var cache = mock(ServerChunkCache.class); when(level.getChunkSource()).thenReturn(cache);
        var chunk = mock(LevelChunk.class); when(chunk.getLevel()).thenReturn(level);
        when(chunk.getPos()).thenReturn(CHUNK); when(chunk.getFullStatus()).thenReturn(FullChunkStatus.FULL);
        when(cache.getChunkNow(CHUNK.x(),CHUNK.z())).thenReturn(chunk);
        var runtime = f.root.registerLevel(level);
        var player = mock(ServerPlayer.class); when(player.level()).thenReturn(level);
        var listener = mock(ServerGamePacketListenerImpl.class); player.connection = listener; listener.player = player;
        when(listener.isAcceptingMessages()).thenReturn(true);
        var residency = runtime.beginResidency(player,CHUNK); runtime.requireCorrection(player,residency,A);
        return runtime;
    }

    @Test void registrationIsOnceAndDefaultFalseDoesNotReadRuntimeOrSend() {
        MinecraftServerRepresentationLifecycleCoordinator.register();
        MinecraftServerRepresentationLifecycleCoordinator.register();
        clearInvocations(f.server,f.chunk,f.player.connection);
        ServerTickEvents.END_SERVER_TICK.invoker().onEndTick(f.server);
        verify((MinecraftRepresentationRuntimeAccess)f.server,times(1)).mundozAntiXray$isV2RepresentationAuthority();
        verify((MinecraftRepresentationRuntimeAccess)f.server,never()).mundozAntiXray$representationRuntimeAttachment();
        verifyNoInteractions(f.chunk,f.player.connection);
    }

    @Test void onePairPerRuntimeAndNoDuplicateServicingAtSameTick() {
        f.latch(); var creations = new AtomicInteger(); var calls = new AtomicInteger();
        var driver = new MinecraftCorrectionTickDriver(f.root,runtime -> {
            creations.incrementAndGet(); return (work,completion) -> { calls.incrementAndGet(); return StartResult.NOT_READY; };
        });
        tick(driver); driver.tick(); assertEquals(1,calls.get());
        tick(driver); assertEquals(2,calls.get()); assertEquals(1,creations.get());
        assertEquals(POSITIONS,f.residency.correctionSummary().scope());
    }

    @Test void rotationIsFairAndTwoLevelsMaximum() {
        f.latch(); level(); level(); level(); level();
        var calls = new ArrayList<MinecraftServerLevelRepresentationRuntime>();
        var driver = new MinecraftCorrectionTickDriver(f.root,runtime -> (work,completion) -> {
            calls.add(runtime); return StartResult.NOT_READY;
        });
        for (int i=0;i<5;i++) {
            int before=calls.size(); tick(driver);
            assertEquals(2,calls.size()-before);
            assertNotSame(calls.get(before),calls.get(before+1));
        }
        assertEquals(5,new HashSet<>(calls).size());
        for (var runtime:new HashSet<>(calls)) assertEquals(2,Collections.frequency(calls,runtime));
    }

    @Test void serviceAttemptBudgetAndInFlightLimitRemainFinite() {
        f.latch();
        for(int i=0;i<12;i++) { var player=f.player(); var residency=f.runtime.beginResidency(player,CHUNK); f.runtime.requireCorrection(player,residency,A); }
        var attempts=new AtomicInteger();
        var driver=new MinecraftCorrectionTickDriver(f.root,r -> (work,completion) -> { attempts.incrementAndGet(); return StartResult.ACCEPTED; });
        for(int i=0;i<8;i++) { int before=attempts.get(); tick(driver); assertTrue(attempts.get()-before<=2); }
        assertEquals(8,attempts.get()); assertEquals(8,f.runtime.activeCorrectionAttempts());
    }

    @Test void failureRestoresClaimAndDoesNotStarveOtherLevelOrRetrySameTick() {
        f.latch(); var other=level(); var calls=new HashMap<MinecraftServerLevelRepresentationRuntime,Integer>();
        var driver=new MinecraftCorrectionTickDriver(f.root,r -> (work,completion) -> {
            calls.merge(r,1,Integer::sum);
            if(r==f.runtime) throw new IllegalStateException("transport failure");
            completion.complete(SUCCESS); return StartResult.ACCEPTED;
        });
        tick(driver); assertEquals(1,calls.get(f.runtime)); assertEquals(1,calls.get(other));
        assertEquals(POSITIONS,f.residency.correctionSummary().scope()); assertFalse(f.residency.correctionSummary().activeAttempt());
        tick(driver); assertEquals(2,calls.get(f.runtime));
    }

    @Test void structuralFailureAndFatalErrorAreNotSwallowed() {
        f.latch();
        var driver=new MinecraftCorrectionTickDriver(f.root,r -> (work,completion) -> {
            f.attachment.fail(); throw new IllegalStateException("ownership lost");
        });
        assertThrows(IllegalStateException.class,()->tick(driver));
    }

    @Test void fatalHandoffErrorEscapesWithoutClearingWork() {
        f.latch(); var error=new AssertionError("fatal");
        var driver=new MinecraftCorrectionTickDriver(f.root,r -> (work,completion) -> { throw error; });
        assertSame(error,assertThrows(AssertionError.class,()->tick(driver)));
        assertTrue(f.residency.correctionSummary().activeAttempt());
    }

    @Test void newWorkDuringDeliveryAndLateCompletionRemainOwnedByService() {
        f.latch(); var callback=new AtomicReference<Completion>();
        var driver=new MinecraftCorrectionTickDriver(f.root,r -> (work,completion) -> { callback.set(completion); return StartResult.ACCEPTED; });
        tick(driver); f.runtime.requireCorrection(f.player,f.residency,B);
        assertEquals(CompletionResult.APPLIED,callback.get().complete(SUCCESS));
        assertEquals(Set.of(B),f.residency.correctionObligation().positions());
        tick(driver); var old=callback.get(); f.runtime.endResidency(f.player,CHUNK);
        var next=f.runtime.beginResidency(f.player,CHUNK);
        assertEquals(CompletionResult.STALE,old.complete(FAILURE)); assertEquals(NONE,next.correctionSummary().scope());
    }

    @Test void unloadDuringHandoffDoesNotRetainAnIteratorOrServiceRemovedRuntime() {
        f.latch(); level(); var calls=new ArrayList<MinecraftServerLevelRepresentationRuntime>();
        var driver=new MinecraftCorrectionTickDriver(f.root,r -> (work,completion) -> {
            calls.add(r);
            for(var level:f.root.registeredLevels()) if(level!=r.level()) f.root.removeLevel(level);
            completion.complete(SUCCESS); return StartResult.ACCEPTED;
        });
        tick(driver); assertEquals(1,calls.size()); tick(driver); assertEquals(1,calls.size());
    }

    @Test void unloadReloadCreatesOnePairForNewExactRuntime() {
        var made=new ArrayList<MinecraftServerLevelRepresentationRuntime>();
        var driver=new MinecraftCorrectionTickDriver(f.root,r -> { made.add(r); return (w,c)->StartResult.NOT_READY; });
        tick(driver); driver.removeLevel(f.level); f.root.removeLevel(f.level);
        var next=f.root.registerLevel(f.level); tick(driver); tick(driver);
        assertEquals(List.of(f.runtime,next),made);
    }

    @Test void shutdownDuringHandoffStopsRemainingTurnsAndCloseRejectsStaleTicks() {
        f.latch(); level(); var ref=new AtomicReference<MinecraftCorrectionTickDriver>(); var calls=new AtomicInteger();
        var driver=new MinecraftCorrectionTickDriver(f.root,r -> (w,c)-> {
            calls.incrementAndGet(); ref.get().close(); f.root.close(); return StartResult.NOT_READY;
        }); ref.set(driver);
        tick(driver); assertEquals(1,calls.get()); assertThrows(IllegalStateException.class,()->tick(driver));
    }

    @Test void disconnectAndDimensionExitDoNotRecreateResidency() {
        f.latch(); var calls=new AtomicInteger();
        var driver=new MinecraftCorrectionTickDriver(f.root,r -> (w,c)->{ calls.incrementAndGet(); return StartResult.NOT_READY; });
        when(f.player.hasDisconnected()).thenReturn(true); tick(driver); assertEquals(0,calls.get());
        f.root.closeAllForPlayerIncarnation(f.player); when(f.player.level()).thenReturn(mock(ServerLevel.class));
        tick(driver); assertEquals(0,calls.get()); assertTrue(f.runtime.findResidency(f.player,CHUNK).isEmpty());
    }

    @Test void monotonicServiceTimeSurvivesVanillaIntegerWrapAndDeadlinesDoNotSlide() {
        f.latch(); var driver=new MinecraftCorrectionTickDriver(f.root,r -> (w,c)->StartResult.NOT_READY);
        when(f.server.getTickCount()).thenReturn(Integer.MAX_VALUE); driver.tick();
        long deadline=f.residency.correctionSummary().timing().orElseThrow().deadline();
        when(f.server.getTickCount()).thenReturn(Integer.MIN_VALUE); driver.tick();
        assertEquals(0,deadline); // Existing untimed debt is due immediately, not given a new grace period.
         assertEquals(deadline,f.residency.correctionSummary().timing().orElseThrow().deadline());
    }

    @Test void lifecycleRemovesDriverOnUnloadAndShutdown() throws Exception {
        when(((MinecraftRepresentationRuntimeAccess)f.server).mundozAntiXray$isV2RepresentationAuthority()).thenReturn(true);
        var lifecycle=new MinecraftServerRepresentationLifecycleCoordinator(); lifecycle.onEndServerTick(f.server);
        var field=MinecraftServerRepresentationLifecycleCoordinator.class.getDeclaredField("correctionDrivers");field.setAccessible(true);
        var drivers=(Map<?,?>)field.get(lifecycle); assertEquals(1,drivers.size());
        lifecycle.onLevelUnload(f.server,f.level); assertTrue(f.root.registeredLevels().isEmpty());
        lifecycle.onServerStopping(f.server); assertTrue(drivers.isEmpty());
        lifecycle.onServerStopped(f.server); lifecycle.onEndServerTick(f.server); assertTrue(drivers.isEmpty());
    }

    @Test void independentServersHaveIndependentDriverLifetime() throws Exception {
        var other=new CorrectionServiceFixture();
        when(((MinecraftRepresentationRuntimeAccess)f.server).mundozAntiXray$isV2RepresentationAuthority()).thenReturn(true);
        when(((MinecraftRepresentationRuntimeAccess)other.server).mundozAntiXray$isV2RepresentationAuthority()).thenReturn(true);
        var lifecycle=new MinecraftServerRepresentationLifecycleCoordinator();
        lifecycle.onEndServerTick(f.server); lifecycle.onEndServerTick(other.server);
        var field=MinecraftServerRepresentationLifecycleCoordinator.class.getDeclaredField("correctionDrivers"); field.setAccessible(true);
        var drivers=(Map<?,?>)field.get(lifecycle); assertEquals(2,drivers.size());
        lifecycle.onServerStopping(f.server); assertEquals(1,drivers.size());
        when(other.server.getTickCount()).thenReturn(1); lifecycle.onEndServerTick(other.server);
        lifecycle.onServerStopping(other.server); assertTrue(drivers.isEmpty());
    }

    @Test void replacedRootRejectsStaleDriverInsteadOfSubstitutingOwnership() {
        when(((MinecraftRepresentationRuntimeAccess)f.server).mundozAntiXray$isV2RepresentationAuthority()).thenReturn(true);
        var lifecycle=new MinecraftServerRepresentationLifecycleCoordinator(); lifecycle.onEndServerTick(f.server);
        var attachment=new MinecraftRepresentationRuntimeAttachment(f.server);
        var root=new com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftServerRepresentationRuntime(f.server);
        attachment.beginStarting(root); attachment.activate();
        when(((MinecraftRepresentationRuntimeAccess)f.server).mundozAntiXray$representationRuntimeAttachment()).thenReturn(attachment);
        assertThrows(IllegalStateException.class,()->lifecycle.onEndServerTick(f.server));
        assertSame(root,attachment.snapshot().operationalRoot().orElseThrow());
    }

    @Test void reentrantTickRejectsWithoutDuplicatingWork() {
        f.latch(); var ref=new AtomicReference<MinecraftCorrectionTickDriver>(); var calls=new AtomicInteger();
        var driver=new MinecraftCorrectionTickDriver(f.root,r -> (work,completion)-> {
            calls.incrementAndGet(); assertThrows(IllegalStateException.class,()->ref.get().tick());
            return StartResult.NOT_READY;
        }); ref.set(driver);
        tick(driver); assertEquals(1,calls.get()); tick(driver); assertEquals(2,calls.get());
    }

    @Test void wrongThreadAndMissingSelectedOwnershipReject() {
        var lifecycle=new MinecraftServerRepresentationLifecycleCoordinator();
        when(f.server.isSameThread()).thenReturn(false); assertThrows(IllegalStateException.class,()->lifecycle.onEndServerTick(f.server));
        when(f.server.isSameThread()).thenReturn(true);
        when(((MinecraftRepresentationRuntimeAccess)f.server).mundozAntiXray$isV2RepresentationAuthority()).thenReturn(true);
        f.attachment.fail(); assertThrows(IllegalStateException.class,()->lifecycle.onEndServerTick(f.server));
    }
}
