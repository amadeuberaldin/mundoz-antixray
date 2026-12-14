package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment;

import com.amadeu.mundozantixray.domain.model.BlockIdentity;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.revelation.MinecraftMutationRevelationAdmission;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.revelation.MinecraftPendingRevelationWork;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.mutation.MinecraftPistonMutationContext;
import com.amadeu.mundozantixray.infrastructure.minecraft.adapter.MinecraftProtectedSectionCandidate;
import com.amadeu.mundozantixray.infrastructure.minecraft.adapter.MinecraftSectionBlockPosition;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftRepresentationRuntimeAttachment.State;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.binding.MinecraftResidencySubjectBinder;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.binding.MinecraftResidencySubjectBinder.BindingSuccess;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.binding.MinecraftResidencySubjectBinder.BoundCandidate;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.mutation.MinecraftServerLevelAuthoritativeMutationObserver;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.mutation.MinecraftServerLevelAuthoritativeMutationObserver.ObservationResult;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.occurrence.MinecraftAuthoritativeOccurrenceTracker;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftRepresentationResidency;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftServerLevelRepresentationRuntime;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftServerRepresentationRuntime;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RedStoneOreBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.MockedConstruction;

import java.util.List;
import java.util.ArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.Strategy;
import net.minecraft.world.level.block.Block;
import net.minecraft.core.IdMapper;
import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.Biome;


import static com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftRepresentationMutationCoordinator.Result;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class LevelChunkMutationIntegrationTest {
    static {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }
    private static final ChunkPos CHUNK = new ChunkPos(2, -3);
    private static final BlockPos POSITION = new BlockPos(33, 66, -45);
    private static final BlockState OLD = Blocks.DIAMOND_ORE.defaultBlockState();
    private static final BlockState NEW = Blocks.GOLD_ORE.defaultBlockState();
    private final MinecraftRepresentationMutationCoordinator coordinator = spy(new MinecraftRepresentationMutationCoordinator());

    @Test
    void snapshotsBeforeVanillaAndDeliversExactReturnedOldAndRequestedNewBeforeCallbacks() {
        Fixture f = fixture();
        var mutable = new BlockPos.MutableBlockPos(POSITION.getX(), POSITION.getY(), POSITION.getZ());
        List<String> order = new ArrayList<>();
        doAnswer(call -> {
            order.add("coordinate");
            assertSame(f.level, call.getArgument(0));
            assertSame(f.chunk, call.getArgument(1));
            assertEquals(POSITION, call.getArgument(2));
            assertNotSame(mutable, call.getArgument(2));
            assertFalse(call.getArgument(2) instanceof BlockPos.MutableBlockPos);
            assertSame(OLD, call.getArgument(3));
            assertSame(NEW, call.getArgument(4));
            return call.callRealMethod();
        }).when(coordinator).onAuthoritativeBlockTransition(any(), any(), any(), any(), any());
        AtomicInteger writes = new AtomicInteger();
        assertSame(OLD, coordinator.observeSectionWrite(f.chunk, mutable, NEW, () -> {
            writes.incrementAndGet();
            order.add("vanilla returned old");
            mutable.set(0, 0, 0);
            verify(coordinator, never()).onAuthoritativeBlockTransition(any(), any(), any(), any(), any());
            verify(f.level, never()).getChunkSource();
            return OLD;
        }));
        order.add("later vanilla callbacks");
        assertEquals(1, writes.get());
        assertEquals(List.of("vanilla returned old", "coordinate", "later vanilla callbacks"), order);
        verify(f.chunk, never()).getBlockState(any());
        verify(f.level, never()).getBlockState(any());
    }

    @Test
    void outerTransitionPrecedesCallbackDrivenNestedTransitionWithoutSuppression() {
        Fixture f = fixture();
        BlockState sponge = Blocks.SPONGE.defaultBlockState();
        BlockState wet = Blocks.WET_SPONGE.defaultBlockState();
        List<BlockState> transitions = new ArrayList<>();
        doAnswer(call -> {
            transitions.add(call.getArgument(3));
            transitions.add(call.getArgument(4));
            return call.callRealMethod();
        }).when(coordinator).onAuthoritativeBlockTransition(any(), any(), any(), any(), any());
        writeWithCallback(f, OLD, sponge, () -> {
            assertEquals(List.of(OLD, sponge), transitions);
            writeWithCallback(f, sponge, wet, () ->
                    assertEquals(List.of(OLD, sponge, sponge, wet), transitions));
        });
        assertEquals(List.of(OLD, sponge, sponge, wet), transitions);
    }

    @ParameterizedTest
    @ValueSource(strings = {"replaced", "unavailable", "inaccessible", "wrongPosition", "nonServer", "changedLevel"})
    void sameAdmissionRejectsIneligibleCompletedAndUncertainCandidatesWithoutPoisoning(String kind) {
        for (boolean fails : List.of(false, true)) {
            Fixture f = fixture();
            var residency = f.runtime.beginResidency(f.player, CHUNK);
            var bound = bind(residency, BlockIdentity.DIAMOND_ORE);
            BlockPos position = kind.equals("wrongPosition") ? new BlockPos(0, 66, 0) : POSITION;
            switch (kind) {
                case "replaced" -> when(f.level.getChunkSource().getChunkNow(CHUNK.x(), CHUNK.z()))
                        .thenReturn(mock(LevelChunk.class));
                case "unavailable" -> when(f.level.getChunkSource().getChunkNow(CHUNK.x(), CHUNK.z())).thenReturn(null);
                case "inaccessible" -> when(f.chunk.getFullStatus()).thenReturn(FullChunkStatus.INACCESSIBLE);
                case "nonServer" -> when(f.chunk.getLevel()).thenReturn(mock(Level.class));
                default -> { }
            }
            RuntimeException vanilla = new IllegalStateException("vanilla");
            AtomicInteger writes = new AtomicInteger();
            java.util.function.Supplier<BlockState> operation = () -> {
                writes.incrementAndGet();
                if (kind.equals("changedLevel")) when(f.chunk.getLevel()).thenReturn(mock(ServerLevel.class));
                if (fails) throw vanilla;
                return OLD;
            };
            if (fails) assertSame(vanilla, assertThrows(RuntimeException.class,
                    () -> coordinator.observeSectionWrite(f.chunk, position, NEW, operation)));
            else assertSame(OLD, coordinator.observeSectionWrite(f.chunk, position, NEW, operation));
            assertEquals(1, writes.get());
            verify(coordinator, never()).onAuthoritativeBlockTransition(same(f.level), any(), any(), any(), any());
            assertTrue(binder(residency).isCurrentBinding(bound));
            assertSame(residency, f.runtime.findResidency(f.player, CHUNK).orElseThrow());
            assertHealthy(f);
            verify(f.root, never()).fail();
            verify(f.server, never()).getPlayerList();
        }
    }

    @ParameterizedTest
    @EnumSource(value = FullChunkStatus.class, names = {"FULL", "BLOCK_TICKING", "ENTITY_TICKING"})
    void currentFullEligibilityIsCheckedAfterVanilla(FullChunkStatus status) {
        Fixture f = fixture();
        when(f.chunk.getFullStatus()).thenReturn(FullChunkStatus.INACCESSIBLE);
        assertSame(OLD, coordinator.observeSectionWrite(f.chunk, POSITION, NEW, () -> {
            when(f.chunk.getFullStatus()).thenReturn(status);
            return OLD;
        }));
        verify(coordinator).onAuthoritativeBlockTransition(f.level, f.chunk, POSITION, OLD, NEW);
        // Replacing the current chunk during the next operation rejects that transition.
        coordinator.observeSectionWrite(f.chunk, POSITION, OLD, () -> {
            when(f.level.getChunkSource().getChunkNow(CHUNK.x(), CHUNK.z())).thenReturn(mock(LevelChunk.class));
            return NEW;
        });
        verify(coordinator, never()).onAuthoritativeBlockTransition(f.level, f.chunk, POSITION, NEW, OLD);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void offThreadIsContractFailureBeforeLookupEvenForUncertainWrite(boolean fails) {
        Fixture f = fixture();
        when(f.server.isSameThread()).thenReturn(false);
        RuntimeException vanilla = new IllegalStateException("vanilla");
        RuntimeException thrown = assertThrows(RuntimeException.class,
                () -> coordinator.observeSectionWrite(f.chunk, POSITION, NEW, () -> {
                    if (fails) throw vanilla;
                    return OLD;
                }));
        if (fails) {
            assertSame(vanilla, thrown);
            assertEquals(1, thrown.getSuppressed().length);
            assertInstanceOf(IllegalStateException.class, thrown.getSuppressed()[0]);
        } else assertTrue(thrown.getMessage().contains("server thread"));
        verify(f.level, never()).getChunkSource();
        verify(f.root, never()).fail();
    }

    @Test
    void noInterestStaysUnwatchedAndSameCanonicalStatePreservesBoundOccurrence() {
        Fixture f = fixture();
        coordinator.observeSectionWrite(f.chunk, POSITION, NEW, () -> OLD);
        assertTrue(f.runtime.findResidency(f.player, CHUNK).isEmpty());
        var residency = f.runtime.beginResidency(f.player, CHUNK);
        var baseline = bind(residency, BlockIdentity.GOLD_ORE);
        assertTrue(binder(residency).isCurrentBinding(baseline));
        coordinator.observeSectionWrite(f.chunk, POSITION, NEW, () -> NEW);
        assertTrue(binder(residency).isCurrentBinding(baseline));
        assertSame(baseline.occurrenceToken(), bind(residency, BlockIdentity.GOLD_ORE).occurrenceToken());
        assertHealthy(f);
    }

    @Test
    void replacementInvalidatesBothResidenciesFreshnessAndKeepsSubjectsDistinct() {
        Fixture f = fixture();
        var first = f.runtime.beginResidency(f.player, CHUNK);
        var second = f.runtime.beginResidency(player(f.level), CHUNK);
        var a = bind(first, BlockIdentity.DIAMOND_ORE);
        var b = bind(second, BlockIdentity.DIAMOND_ORE);
        assertSame(a.occurrenceToken(), b.occurrenceToken());
        coordinator.observeSectionWrite(f.chunk, POSITION, NEW, () -> OLD);
        assertFalse(binder(first).isCurrentBinding(a));
        assertFalse(binder(second).isCurrentBinding(b));
        var nextA = bind(first, BlockIdentity.GOLD_ORE);
        var nextB = bind(second, BlockIdentity.GOLD_ORE);
        assertNotSame(a.occurrenceToken(), nextA.occurrenceToken());
        assertSame(nextA.occurrenceToken(), nextB.occurrenceToken());
        assertNotSame(nextA.subject(), nextB.subject());
        assertTrue(binder(first).isCurrentBinding(nextA));
        assertTrue(binder(second).isCurrentBinding(nextB));
    }

    @Test
    void sameProtectedIdentityPreservesTokenButAirAndReturnCreatesFreshToken() {
        Fixture f = fixture();
        var residency = f.runtime.beginResidency(f.player, CHUNK);
        var before = Blocks.REDSTONE_ORE.defaultBlockState();
        var after = before.setValue(RedStoneOreBlock.LIT, true);
        var bound = bind(residency, BlockIdentity.REDSTONE_ORE);
        coordinator.observeSectionWrite(f.chunk, POSITION, after, () -> before);
        assertTrue(binder(residency).isCurrentBinding(bound));
        assertSame(bound.occurrenceToken(), bind(residency, BlockIdentity.REDSTONE_ORE).occurrenceToken());
        coordinator.observeSectionWrite(f.chunk, POSITION, Blocks.AIR.defaultBlockState(), () -> after);
        assertFalse(binder(residency).isCurrentBinding(bound));
        coordinator.observeSectionWrite(f.chunk, POSITION, before, () -> Blocks.AIR.defaultBlockState());
        assertNotSame(bound.occurrenceToken(), bind(residency, BlockIdentity.REDSTONE_ORE).occurrenceToken());
    }

    @Test
    void vanillaRuntimeFailureContainsOnlyEligibleChunkAndNeverReportsCompletedTransition() {
        Fixture f = fixture();
        var residency = f.runtime.beginResidency(f.player, CHUNK);
        var other = f.runtime.beginResidency(f.player, new ChunkPos(9, 9));
        bind(residency, BlockIdentity.DIAMOND_ORE);
        RuntimeException vanilla = new IllegalStateException("section incomplete");
        var mutable = new BlockPos.MutableBlockPos(POSITION.getX(), POSITION.getY(), POSITION.getZ());
        AtomicInteger writes = new AtomicInteger();
        assertSame(vanilla, assertThrows(RuntimeException.class,
                () -> coordinator.observeSectionWrite(f.chunk, mutable, NEW, () -> {
                    writes.incrementAndGet();
                    mutable.set(0, 0, 0);
                    throw vanilla;
                })));
        assertEquals(1, writes.get());
        verify(coordinator, never()).onAuthoritativeBlockTransition(any(), any(), any(), any(), any());
        assertEquals(MinecraftRepresentationResidency.State.VISIBLE_ONLY, residency.state());
        assertSame(residency, f.runtime.findResidency(f.player, CHUNK).orElseThrow());
        assertTrue(other.protectedState().isPresent());
        assertHealthy(f);
    }

    @Test
    void installedSectionCanThrowAfterRealStorageChangedAndMustNotBeRetried() {
        Fixture f = fixture();
        var residency = f.runtime.beginResidency(f.player, CHUNK);
        var states = new PalettedContainer<BlockState>(OLD, Strategy.createForBlockStates(Block.BLOCK_STATE_REGISTRY));
        IdMapper<Holder<Biome>> biomeIds = new IdMapper<>();
        Holder<Biome> biome = Holder.direct(mock(Biome.class));
        biomeIds.add(biome);
        var section = new LevelChunkSection(states,
                new PalettedContainer<>(biome, Strategy.createForBiomes(biomeIds)));
        BlockState broken = mock(BlockState.class);
        RuntimeException vanilla = new IllegalStateException("post-storage bookkeeping");
        when(broken.isRandomlyTicking()).thenThrow(vanilla);
        assertSame(vanilla, assertThrows(RuntimeException.class,
                () -> coordinator.observeSectionWrite(f.chunk, POSITION, broken,
                        () -> section.setBlockState(1, 2, 3, broken))));
        assertSame(broken, states.get(1, 2, 3));
        assertEquals(MinecraftRepresentationResidency.State.VISIBLE_ONLY, residency.state());
        verify(coordinator, never()).onAuthoritativeBlockTransition(any(), any(), any(), any(), any());
        assertHealthy(f);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void uncertaintyContainmentFailureKeepsVanillaPrimaryAndExistingBroaderFailure(boolean same) {
        try (var observers = observers(ObservationResult.OBSERVED)) {
            Fixture f = fixture();
            RuntimeException vanilla = new IllegalStateException("vanilla");
            RuntimeException containment = same ? vanilla : new IllegalStateException("containment");
            doThrow(containment).when(observers.constructed().getFirst()).invalidateChunk(CHUNK);
            assertSame(vanilla, assertThrows(RuntimeException.class,
                    () -> coordinator.observeSectionWrite(f.chunk, POSITION, NEW, () -> { throw vanilla; })));
            assertArrayEquals(same ? new Throwable[0] : new Throwable[]{containment}, vanilla.getSuppressed());
            assertFailed(f);
        }
    }

    @Test
    void successfulWriteContinuesAfterExistingLocalCoordinatorContainment() {
        try (var observers = observers(ObservationResult.OBSERVED)) {
            Fixture f = fixture();
            var residency = f.runtime.beginResidency(f.player, CHUNK);
            doThrow(new IllegalStateException("processing"))
                    .when(observers.constructed().getFirst()).observeTransition(any(), any(), any(), any());
            assertSame(OLD, coordinator.observeSectionWrite(f.chunk, POSITION, NEW, () -> OLD));
            assertEquals(MinecraftRepresentationResidency.State.VISIBLE_ONLY, residency.state());
            assertHealthy(f);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"vanilla", "observer", "uncertainty"})
    void fatalErrorsEscapeWithoutBroadContainment(String stage) {
        try (var observers = observers(ObservationResult.OBSERVED)) {
            Fixture f = fixture();
            Error fatal = new AssertionError("fatal");
            if (stage.equals("observer")) doThrow(fatal).when(observers.constructed().getFirst())
                    .observeTransition(any(), any(), any(), any());
            if (stage.equals("uncertainty")) doThrow(fatal).when(observers.constructed().getFirst()).invalidateChunk(CHUNK);
            assertSame(fatal, assertThrows(Error.class, () -> coordinator.observeSectionWrite(f.chunk, POSITION, NEW, () -> {
                if (stage.equals("vanilla")) throw fatal;
                if (stage.equals("uncertainty")) throw new IllegalStateException("vanilla");
                return OLD;
            })));
            verify(f.root, never()).fail();
        }
    }

    private void writeWithCallback(Fixture f, BlockState oldState, BlockState newState, Runnable callback) {
        assertSame(oldState, coordinator.observeSectionWrite(f.chunk, POSITION, newState, () -> oldState));
        callback.run();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void uncertaintyUsesCurrentEligibilityAfterTheAttempt(boolean nowEligible) {
        Fixture f = fixture();
        var residency = f.runtime.beginResidency(f.player, CHUNK);
        when(f.level.getChunkSource().getChunkNow(CHUNK.x(), CHUNK.z()))
                .thenReturn(nowEligible ? null : f.chunk);
        RuntimeException vanilla = new IllegalStateException("vanilla");
        assertSame(vanilla, assertThrows(RuntimeException.class, () -> coordinator.observeSectionWrite(
                f.chunk, POSITION, NEW, () -> {
                    when(f.level.getChunkSource().getChunkNow(CHUNK.x(), CHUNK.z()))
                            .thenReturn(nowEligible ? f.chunk : mock(LevelChunk.class));
                    throw vanilla;
                })));
        assertEquals(nowEligible ? MinecraftRepresentationResidency.State.VISIBLE_ONLY
                : MinecraftRepresentationResidency.State.OPEN_PROTECTED, residency.state());
        assertHealthy(f);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void failedEligibilityLookupCannotPoisonAnUnprovenScope(boolean vanillaFails) {
        Fixture f = fixture();
        var residency = f.runtime.beginResidency(f.player, CHUNK);
        RuntimeException lookup = new IllegalStateException("lookup");
        RuntimeException vanilla = new IllegalStateException("vanilla");
        when(f.level.getChunkSource().getChunkNow(CHUNK.x(), CHUNK.z())).thenThrow(lookup);
        RuntimeException thrown = assertThrows(RuntimeException.class, () -> coordinator.observeSectionWrite(
                f.chunk, POSITION, NEW, () -> {
                    if (vanillaFails) throw vanilla;
                    return OLD;
                }));
        assertSame(vanillaFails ? vanilla : lookup, thrown);
        if (vanillaFails) assertArrayEquals(new Throwable[]{lookup}, vanilla.getSuppressed());
        assertTrue(residency.protectedState().isPresent());
        assertHealthy(f);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void noInterestNeverAcquiresOrNotifiesGlobalHistory(boolean unchanged) {
        try (var trackers = mockConstruction(MinecraftAuthoritativeOccurrenceTracker.class)) {
            Fixture f = fixture();
            coordinator.observeSectionWrite(f.chunk, POSITION, unchanged ? OLD : NEW, () -> OLD);
            var tracker = trackers.constructed().getFirst();
            verify(tracker, times(unchanged ? 0 : 1)).query(POSITION);
            verifyNoMoreInteractions(tracker);
            assertTrue(f.runtime.findResidency(f.player, CHUNK).isEmpty());
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void installedImposterWriteDelegatesToCandidateAndNonWritableDoesNothing(boolean writable) throws Exception {
        for (boolean eligible : List.of(false, true)) {
            Fixture f = fixture();
            var residency = f.runtime.beginResidency(f.player, CHUNK);
            var bound = bind(residency, BlockIdentity.DIAMOND_ORE);
            if (!eligible) when(f.level.getChunkSource().getChunkNow(CHUNK.x(), CHUNK.z()))
                    .thenReturn(mock(LevelChunk.class));
            var imposter = mock(net.minecraft.world.level.chunk.ImposterProtoChunk.class, CALLS_REAL_METHODS);
            for (String field : List.of("wrapped", "allowWrites")) {
                var member = net.minecraft.world.level.chunk.ImposterProtoChunk.class.getDeclaredField(field);
                member.setAccessible(true);
                member.set(imposter, field.equals("wrapped") ? f.chunk : writable);
            }
            when(f.chunk.setBlockState(POSITION, NEW, 3)).thenAnswer(call ->
                    coordinator.observeSectionWrite(f.chunk, call.getArgument(0), call.getArgument(1), () -> OLD));
            assertSame(writable ? OLD : null, imposter.setBlockState(POSITION, NEW, 3));
            verify(f.chunk, times(writable ? 1 : 0)).setBlockState(POSITION, NEW, 3);
            assertEquals(!(writable && eligible), binder(residency).isCurrentBinding(bound));
            assertHealthy(f);
        }
    }

    /** Executed by the installed transformation audit in Fabric's classloader. */
    public static void verifyTransformedWrapper() throws Exception {
        Fixture f = fixture();
        var residency = f.runtime.beginResidency(f.player, CHUNK);
        var bound = bind(residency, BlockIdentity.DIAMOND_ORE);
        var wrapper = java.util.Arrays.stream(LevelChunk.class.getDeclaredMethods())
                .filter(m -> m.getName().contains("mundozAntiXray$observeSectionWrite"))
                .filter(m -> java.util.Arrays.equals(m.getParameterTypes(), new Class<?>[]{
                        LevelChunkSection.class, int.class, int.class, int.class, BlockState.class,
                        com.llamalad7.mixinextras.injector.wrapoperation.Operation.class, BlockPos.class}))
                .findFirst().orElseThrow();
        wrapper.setAccessible(true);
        LevelChunkSection section = mock(LevelChunkSection.class);
        var mutable = new BlockPos.MutableBlockPos(POSITION.getX(), POSITION.getY(), POSITION.getZ());
        AtomicInteger writes = new AtomicInteger();
        com.llamalad7.mixinextras.injector.wrapoperation.Operation<BlockState> original = arguments -> {
            assertArrayEquals(new Object[]{section, 1, 2, 3, NEW}, arguments);
            assertFalse(MinecraftPistonMutationContext.consume(f.level, POSITION));
            assertTrue(binder(residency).isCurrentBinding(bound));
            mutable.set(0, 0, 0);
            writes.incrementAndGet();
            return OLD;
        };
        var piston = MinecraftPistonMutationContext.begin(f.level, POSITION);
        try {
            assertSame(OLD, wrapper.invoke(f.chunk, section, 1, 2, 3, NEW, original, mutable));
            assertFalse(MinecraftPistonMutationContext.consume(f.level, POSITION));
        } finally { piston.close(); }
        assertEquals(1, writes.get());
        assertFalse(binder(residency).isCurrentBinding(bound));
        assertTrue(binder(residency).isCurrentBinding(bind(residency, BlockIdentity.GOLD_ORE)));
        var current = bind(residency, BlockIdentity.GOLD_ORE);
        piston = MinecraftPistonMutationContext.begin(f.level, POSITION);
        try {
            com.llamalad7.mixinextras.injector.wrapoperation.Operation<BlockState> noOp = arguments -> {
                assertFalse(MinecraftPistonMutationContext.consume(f.level, POSITION));
                return NEW;
            };
            assertSame(NEW, wrapper.invoke(f.chunk, section, 1, 2, 3, NEW, noOp, POSITION));
            assertFalse(MinecraftPistonMutationContext.consume(f.level, POSITION));
            assertTrue(binder(residency).isCurrentBinding(current));
        } finally { piston.close(); }
        Fixture inactive = fixture();
        var access = (MinecraftRepresentationRuntimeAccess) inactive.server;
        when(access.mundozAntiXray$isV2RepresentationAuthority()).thenReturn(false);
        var position = mock(BlockPos.MutableBlockPos.class);
        var chunks = inactive.level.getChunkSource();
        clearInvocations(inactive.server, chunks, inactive.root);
        AtomicInteger inactiveWrites = new AtomicInteger();
        com.llamalad7.mixinextras.injector.wrapoperation.Operation<BlockState> passthrough = arguments -> {
            assertArrayEquals(new Object[]{section, 1, 2, 3, NEW}, arguments);
            inactiveWrites.incrementAndGet(); return OLD;
        };
        assertSame(OLD, wrapper.invoke(inactive.chunk, section, 1, 2, 3, NEW, passthrough, position));
        for (Throwable failure : List.of(new IllegalStateException("native"), new AssertionError("native"))) {
            com.llamalad7.mixinextras.injector.wrapoperation.Operation<BlockState> throwing = arguments -> {
                inactiveWrites.incrementAndGet();
                if (failure instanceof Error e) throw e;
                throw (RuntimeException) failure;
            };
            var wrapped = assertThrows(java.lang.reflect.InvocationTargetException.class,
                    () -> wrapper.invoke(inactive.chunk, section, 1, 2, 3, NEW, throwing, position));
            assertSame(failure, wrapped.getCause());
        }
        assertEquals(3, inactiveWrites.get());
        verifyNoInteractions(position, chunks, inactive.root);
        verify(inactive.server, never()).isSameThread();
        verify(access, never()).mundozAntiXray$representationRuntimeAttachment();
        System.out.println("TRANSFORMED_INACTIVE_MUTATION_BYPASS_OK");
        System.out.println("TRANSFORMED_MUTATION_WRAPPER_EXECUTED_OK");
    }

    private static MockedConstruction<MinecraftServerLevelAuthoritativeMutationObserver> observers(ObservationResult outcome) {
        return mockConstruction(MinecraftServerLevelAuthoritativeMutationObserver.class, (observer, context) -> {
            when(observer.state()).thenReturn(MinecraftServerLevelAuthoritativeMutationObserver.State.ACTIVE);
            when(observer.observeTransition(any(), any(), any(), any())).thenReturn(outcome);
            when(observer.invalidateChunk(any())).thenReturn(ObservationResult.CHUNK_INVALIDATED);
        });
    }

    private static MinecraftPendingRevelationWork pending(Fixture f) {
        when(f.level.getMinY()).thenReturn(-64);
        when(f.level.getHeight()).thenReturn(384);
        when(f.chunk.getMinY()).thenReturn(-64);
        when(f.chunk.getHeight()).thenReturn(384);
        var section = mock(LevelChunkSection.class);
        when(section.getBlockState(anyInt(), anyInt(), anyInt())).thenReturn(OLD);
        var sections = new LevelChunkSection[24];
        java.util.Arrays.fill(sections, section);
        when(f.chunk.getSections()).thenReturn(sections);
        return new MinecraftPendingRevelationWork(f.level, 32, 6, 6);
    }

    @Test void optInAdmitsAfterExactlyOneStorageAndObservationWhileLegacyEntryDoesNotProduce() {
        Fixture f = fixture();
        var pending = pending(f);
        var admission = new MinecraftMutationRevelationAdmission(pending);
        var calls = new AtomicInteger();
        var air = Blocks.AIR.defaultBlockState();
        var result = coordinator.observeSectionWriteAndAdmit(f.chunk, POSITION, air, () -> {
            assertEquals(0, pending.pendingSize());
            calls.incrementAndGet();
            return OLD;
        }, admission);
        assertSame(OLD, result.previousState());
        assertEquals(MinecraftMutationRevelationAdmission.Status.ATTEMPTED, result.admission().status());
        assertEquals(1, calls.get());
        assertEquals(6, pending.pendingSize());
        verify(coordinator, times(1)).onAuthoritativeBlockTransition(f.level, f.chunk, POSITION, OLD, air);
        assertHealthy(f);
        coordinator.observeSectionWrite(f.chunk, POSITION.above(), air, () -> OLD);
        assertEquals(6, pending.pendingSize());
    }

    @Test void optInPistonMarkerConsumedBeforeNoOpAndUnrelatedNestedMutationRemainsEligible() {
        Fixture f = fixture();
        var pending = pending(f);
        var admission = new MinecraftMutationRevelationAdmission(pending);
        var context = MinecraftPistonMutationContext.begin(f.level, POSITION);
        try {
            var result = coordinator.observeSectionWriteAndAdmit(f.chunk, POSITION, OLD, () -> {
                assertFalse(MinecraftPistonMutationContext.consume(f.level, POSITION));
                var nested = coordinator.observeSectionWriteAndAdmit(f.chunk, POSITION,
                        Blocks.AIR.defaultBlockState(), () -> OLD, admission);
                assertEquals(MinecraftMutationRevelationAdmission.Status.ATTEMPTED, nested.admission().status());
                return OLD;
            }, admission);
            assertEquals(MinecraftMutationRevelationAdmission.Status.PISTON, result.admission().status());
        } finally {
            context.close();
        }
        assertEquals(6, pending.pendingSize());
        assertFalse(MinecraftPistonMutationContext.consume(f.level, POSITION));
        verify(coordinator, times(1)).onAuthoritativeBlockTransition(f.level, f.chunk, POSITION, OLD, OLD);
        verify(coordinator, times(1)).onAuthoritativeBlockTransition(f.level, f.chunk, POSITION, OLD, Blocks.AIR.defaultBlockState());
        assertHealthy(f);
    }

    @Test void optInPistonRelevantWritePreservesBookkeepingAndAlreadyPendingWork() {
        Fixture f = fixture();
        var residency = f.runtime.beginResidency(f.player, CHUNK);
        var binding = bind(residency, BlockIdentity.DIAMOND_ORE);
        var pending = pending(f);
        pending.admit(f.chunk, new long[]{POSITION.above().asLong()});
        var context = MinecraftPistonMutationContext.begin(f.level, POSITION);
        try {
            var result = coordinator.observeSectionWriteAndAdmit(f.chunk, POSITION, Blocks.AIR.defaultBlockState(),
                    () -> OLD, new MinecraftMutationRevelationAdmission(pending));
            assertEquals(MinecraftMutationRevelationAdmission.Status.PISTON, result.admission().status());
        } finally {
            context.close();
        }
        assertEquals(1, pending.pendingSize());
        assertFalse(binder(residency).isCurrentBinding(binding));
        assertHealthy(f);
        verify(coordinator, times(1)).onAuthoritativeBlockTransition(f.level, f.chunk, POSITION, OLD, Blocks.AIR.defaultBlockState());
    }

    @Test void optInOriginalFailurePropagatesAndDoesNotAdmitWhileAdmissionFailureRetainsStorageResult() {
        Fixture f = fixture();
        var pending = pending(f);
        var admission = new MinecraftMutationRevelationAdmission(pending);
        var failure = new IllegalStateException("native");
        var context = MinecraftPistonMutationContext.begin(f.level, POSITION);
        try {
            assertSame(failure, assertThrows(IllegalStateException.class, () -> coordinator.observeSectionWriteAndAdmit(
                    f.chunk, POSITION, Blocks.AIR.defaultBlockState(), () -> { throw failure; }, admission)));
            assertFalse(MinecraftPistonMutationContext.consume(f.level, POSITION));
        } finally {
            context.close();
        }
        assertEquals(0, pending.pendingSize());
        Fixture healthy = fixture();
        var closed = pending(healthy);
        closed.close();
        var result = coordinator.observeSectionWriteAndAdmit(healthy.chunk, POSITION, Blocks.AIR.defaultBlockState(),
                () -> OLD, new MinecraftMutationRevelationAdmission(closed));
        assertSame(OLD, result.previousState());
        assertEquals(MinecraftMutationRevelationAdmission.Status.FAILED, result.admission().status());
        assertNotNull(result.admission().failure());
        assertHealthy(healthy);
    }

    @Test void optInFailedObservationAndUnavailableSourceCannotAdmit() {
        Fixture f = fixture();
        var pending = pending(f);
        var admission = new MinecraftMutationRevelationAdmission(pending);
        doReturn(Result.CHUNK_POISONED).when(coordinator).onAuthoritativeBlockTransition(any(), any(), any(), any(), any());
        var result = coordinator.observeSectionWriteAndAdmit(f.chunk, POSITION, Blocks.AIR.defaultBlockState(), () -> OLD, admission);
        assertSame(OLD, result.previousState());
        assertEquals(MinecraftMutationRevelationAdmission.Status.UNOBSERVED, result.admission().status());
        when(f.level.getChunkSource().getChunkNow(CHUNK.x(), CHUNK.z())).thenReturn(null);
        result = coordinator.observeSectionWriteAndAdmit(f.chunk, POSITION, Blocks.AIR.defaultBlockState(), () -> OLD, admission);
        assertEquals(MinecraftMutationRevelationAdmission.Status.UNOBSERVED, result.admission().status());
        assertEquals(0, pending.pendingSize());
    }

    @Test void optInDisabledAuthorityBypassesCaptureCoordinatorAndAdmissionAndPreservesNativeException() {
        Fixture f = fixture();
        when(((MinecraftRepresentationRuntimeAccess) f.server).mundozAntiXray$isV2RepresentationAuthority()).thenReturn(false);
        var unread = mock(BlockPos.class);
        var calls = new AtomicInteger();
        clearInvocations(f.level.getChunkSource(), coordinator, f.server);
        var result = coordinator.observeSectionWriteAndAdmit(f.chunk, unread, NEW, () -> {
            calls.incrementAndGet(); return OLD;
        }, null);
        assertSame(OLD, result.previousState());
        assertEquals(MinecraftMutationRevelationAdmission.Status.DISABLED, result.admission().status());
        assertEquals(1, calls.get());
        verifyNoInteractions(unread, f.level.getChunkSource());
        verify(f.server, never()).isSameThread();
        verify(coordinator, never()).onAuthoritativeBlockTransition(any(), any(), any(), any(), any());
        var failure = new IllegalStateException("native inactive");
        assertSame(failure, assertThrows(IllegalStateException.class, () -> coordinator.observeSectionWriteAndAdmit(
                f.chunk, unread, NEW, () -> { throw failure; }, null)));
    }

    private static Fixture fixture() {
        MinecraftServer server = mock(MinecraftServer.class,
                withSettings().extraInterfaces(MinecraftRepresentationRuntimeAccess.class));
        when(server.isSameThread()).thenReturn(true);
        when(((MinecraftRepresentationRuntimeAccess) server).mundozAntiXray$isV2RepresentationAuthority()).thenReturn(true);
        ServerLevel level = mock(ServerLevel.class);
        when(level.getServer()).thenReturn(server);
        LevelChunk chunk = mock(LevelChunk.class);
        when(chunk.getLevel()).thenReturn(level);
        when(chunk.getPos()).thenReturn(CHUNK);
        when(chunk.getFullStatus()).thenReturn(FullChunkStatus.FULL);
        ServerChunkCache chunks = mock(ServerChunkCache.class);
        when(level.getChunkSource()).thenReturn(chunks);
        when(chunks.getChunkNow(CHUNK.x(), CHUNK.z())).thenReturn(chunk);
        var attachment = new MinecraftRepresentationRuntimeAttachment(server);
        when(((MinecraftRepresentationRuntimeAccess) server)
                .mundozAntiXray$representationRuntimeAttachment()).thenReturn(attachment);
        var root = spy(new MinecraftServerRepresentationRuntime(server));
        var runtime = root.registerLevel(level);
        attachment.beginStarting(root);
        attachment.activate();
        clearInvocations(root);
        return new Fixture(server, level, chunk, player(level), attachment, root, runtime);
    }

    private static ServerPlayer player(ServerLevel level) {
        ServerPlayer player = mock(ServerPlayer.class);
        when(player.level()).thenReturn(level);
        return player;
    }

    private static MinecraftResidencySubjectBinder binder(MinecraftRepresentationResidency residency) {
        return residency.protectedState().orElseThrow().subjectBinder();
    }

    private static BoundCandidate bind(MinecraftRepresentationResidency residency, BlockIdentity identity) {
        var candidate = new MinecraftProtectedSectionCandidate(new MinecraftSectionBlockPosition(1, 2, 3), identity);
        return ((BindingSuccess) binder(residency).bindCompleteInventory(4, List.of(candidate))).candidates().getFirst();
    }

    private static void assertHealthy(Fixture fixture) {
        assertEquals(State.ACTIVE, fixture.attachment.snapshot().state());
        assertSame(fixture.root, fixture.attachment.snapshot().operationalRoot().orElseThrow());
        assertEquals(MinecraftServerRepresentationRuntime.State.ACTIVE, fixture.root.state());
        assertEquals(MinecraftServerLevelRepresentationRuntime.State.ACTIVE, fixture.runtime.state());
    }

    private static void assertFailed(Fixture fixture) {
        assertEquals(State.FAILED, fixture.attachment.snapshot().state());
        assertTrue(fixture.attachment.snapshot().operationalRoot().isEmpty());
        assertEquals(MinecraftServerRepresentationRuntime.State.FAILED, fixture.root.state());
        assertTrue(fixture.root.findActiveLevel(fixture.level).isEmpty());
        verify(fixture.root, never()).registerLevel(any());
    }

    private record Fixture(MinecraftServer server, ServerLevel level, LevelChunk chunk, ServerPlayer player,
                           MinecraftRepresentationRuntimeAttachment attachment, MinecraftServerRepresentationRuntime root,
                           MinecraftServerLevelRepresentationRuntime runtime) {}
}
