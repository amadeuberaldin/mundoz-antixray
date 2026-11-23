package com.amadeu.mundozantixray.infrastructure.minecraft.adapter;

import com.amadeu.mundozantixray.application.observation.ObservationPathEvaluationService;
import com.amadeu.mundozantixray.domain.model.*;
import com.amadeu.mundozantixray.domain.policy.DefaultObservationPolicy;
import com.amadeu.mundozantixray.domain.service.ObservationEvaluationService;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.concurrent.atomic.AtomicInteger;

import static com.amadeu.mundozantixray.infrastructure.minecraft.adapter.MinecraftObservationPathCollector.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class MinecraftBoundedObservationPathTest {
    static { SharedConstants.tryDetectVersion(); Bootstrap.bootStrap(); }
    private final MinecraftObservationTargetSampler sampler = new MinecraftObservationTargetSampler();
    private final MinecraftObservationPathClassifier classifier = new MinecraftObservationPathClassifier();
    private final MinecraftObservationPathCollector collector = new MinecraftObservationPathCollector(sampler, classifier);
    private final ObservationPathEvaluationService evaluator = new ObservationPathEvaluationService(new ObservationEvaluationService(new DefaultObservationPolicy()));
    private static final Vec3 ORIGIN = new Vec3(0.5, 0.5, 0.5);
    private static final BlockPos TARGET = new BlockPos(3, 0, 0);
    private static Optional<BlockState> air(BlockPos position) { return Optional.of(Blocks.AIR.defaultBlockState()); }
    @AfterEach void cleanup() { framework().clearInlineMocks(); }

    @Test void firstSampleReservationBelowExactAndAbove() {
        long first = sampleReservation(ORIGIN, sampler.samples(ORIGIN, TARGET).getFirst());
        var reads = new AtomicInteger();
        var below = assertInstanceOf(IncompleteCollection.class, collector.collect(ORIGIN, TARGET, p -> { reads.incrementAndGet(); return air(p); }, first - 1));
        assertEquals(0, below.visitsConsumed()); assertEquals(first, below.requiredSampleVisits()); assertEquals(0, reads.get());
        var admitted = assertInstanceOf(IncompleteCollection.class, collector.collect(ORIGIN, TARGET, MinecraftBoundedObservationPathTest::air, first));
        assertEquals(4, admitted.visitsConsumed()); // Three reads plus the excluded target visit.
        assertInstanceOf(IncompleteCollection.class, collector.collect(ORIGIN, TARGET, MinecraftBoundedObservationPathTest::air, first + 1));
    }

    @Test void exactFinalSampleAdmissionBoundaryUsesSharedActualConsumption() {
        var samples = sampler.samples(ORIGIN, TARGET);
        long firstVisits = 4;
        long sufficient = firstVisits + sampleReservation(ORIGIN, samples.get(1));
        assertInstanceOf(IncompleteCollection.class, collector.collect(ORIGIN, TARGET, MinecraftBoundedObservationPathTest::air, sufficient - 1));
        var exact = assertInstanceOf(CompleteCollection.class, collector.collect(ORIGIN, TARGET, MinecraftBoundedObservationPathTest::air, sufficient));
        var greater = assertInstanceOf(CompleteCollection.class, collector.collect(ORIGIN, TARGET, MinecraftBoundedObservationPathTest::air, sufficient + 100));
        assertEquals(exact, greater); assertEquals(8, exact.visitsConsumed());
        assertTrue(sufficient < exact.restartVisitBudget(), "No whole-collection admission requirement");
    }

    @Test void earlyUnknownReturnsUnusedReservationToSharedBudget() {
        var samples = sampler.samples(ORIGIN, TARGET);
        long budget = Math.max(sampleReservation(ORIGIN, samples.get(0)), 1 + sampleReservation(ORIGIN, samples.get(1)));
        var result = assertInstanceOf(CompleteCollection.class, collector.collect(ORIGIN, TARGET, p -> Optional.empty(), budget));
        assertEquals(2, result.visitsConsumed());
        assertTrue(result.restartVisitBudget() > budget);
        assertEquals(ObservationDecision.OBSERVED, evaluator.evaluate(result.contexts()));
        assertEquals(List.of(ObservationPathBehavior.UNKNOWN), result.contexts().getFirst().pathBeforeTarget());
    }

    @Test void zeroBudgetDoesNoWorldReadsAndCoincidentSampleNeedsNoVisits() {
        var reads = new AtomicInteger();
        assertInstanceOf(IncompleteCollection.class, collector.collect(ORIGIN, TARGET, p -> { reads.incrementAndGet(); return air(p); }, 0));
        assertEquals(0, reads.get());
        var same = assertInstanceOf(CompleteCollection.class, collector.collect(ORIGIN, BlockPos.ZERO, p -> { fail("No traversal"); return air(p); }, 0));
        assertEquals(0, same.visitsConsumed()); assertEquals(ObservationDecision.OBSERVED, evaluator.evaluate(same.contexts()));
        assertThrows(IllegalArgumentException.class, () -> collector.collect(ORIGIN, TARGET, MinecraftBoundedObservationPathTest::air, -1));
    }

    @Test void incompleteHasNoEvaluableContextsAndIsNotUnknown() {
        var result = assertInstanceOf(IncompleteCollection.class, collector.collect(ORIGIN, TARGET, MinecraftBoundedObservationPathTest::air, 0));
        var failure = assertThrows(IncompleteCollectionException.class, result::requireComplete);
        assertSame(result, failure.result());
        assertTrue(java.util.Arrays.stream(IncompleteCollection.class.getRecordComponents()).allMatch(c -> c.getType() == long.class));
    }

    @Test void oversizedRequestsReportSufficientFreshBudgetWithoutRetryLoop() {
        var target = new BlockPos(20000, 0, 0);
        var first = assertInstanceOf(IncompleteCollection.class, collector.collect(ORIGIN, target, MinecraftBoundedObservationPathTest::air, 16));
        assertEquals(first, collector.collect(ORIGIN, target, MinecraftBoundedObservationPathTest::air, 16));
        var completed = assertInstanceOf(CompleteCollection.class, collector.collect(ORIGIN, target, MinecraftBoundedObservationPathTest::air, first.restartVisitBudget()));
        assertEquals(ObservationDecision.OBSERVED, evaluator.evaluate(completed.contexts()));
        assertThrows(IncompleteCollectionException.class, () -> collector.collect(ORIGIN, target, MinecraftBoundedObservationPathTest::air));
    }

    @Test void noSnapshotSurvivesAnIncompleteAttempt() {
        var incomplete = assertInstanceOf(IncompleteCollection.class, collector.collect(ORIGIN, TARGET, p -> Optional.of(Blocks.STONE.defaultBlockState()), 0));
        var fresh = collector.collect(ORIGIN, TARGET, MinecraftBoundedObservationPathTest::air, incomplete.restartVisitBudget()).requireComplete();
        assertEquals(ObservationDecision.OBSERVED, evaluator.evaluate(fresh));
    }

    @Test void shortCaveLargeCaveDistantAndBehindObserverHaveNoRadiusOrFacingRestriction() {
        for (int x : new int[]{3, 70, 120, -70}) {
            var result = collector.collect(ORIGIN, new BlockPos(x, 0, 0), MinecraftBoundedObservationPathTest::air, 10000);
            assertEquals(ObservationDecision.OBSERVED, evaluator.evaluate(result.requireComplete()));
            var blocked = collector.collect(ORIGIN, new BlockPos(x, 0, 0), p -> Optional.of(Blocks.STONE.defaultBlockState()), 10000);
            assertEquals(ObservationDecision.NOT_OBSERVED, evaluator.evaluate(blocked.requireComplete()));
        }
    }

    @Test void unknownAfterOccluderStillPreventsHiding() {
        var result = collector.collect(ORIGIN, TARGET, p -> p.getX() == 2 ? Optional.empty() : Optional.of(Blocks.STONE.defaultBlockState()), 100);
        assertEquals(ObservationDecision.OBSERVED, evaluator.evaluate(result.requireComplete()));
        assertEquals(List.of(ObservationPathBehavior.OCCLUDING, ObservationPathBehavior.OCCLUDING, ObservationPathBehavior.UNKNOWN), result.requireComplete().getFirst().pathBeforeTarget());
        assertEquals(6, result.visitsConsumed());
    }

    @Test void productionLookupUsesOnlyCameraEyeAndNonLoadingChunks() {
        var player = mock(ServerPlayer.class); var camera = mock(Entity.class);
        var level = mock(ServerLevel.class); var source = mock(ServerChunkCache.class); var chunk = mock(LevelChunk.class);
        when(player.getCamera()).thenReturn(camera); when(camera.getEyePosition()).thenReturn(ORIGIN);
        when(level.getChunkSource()).thenReturn(source);
        when(source.getChunkNow(anyInt(), anyInt())).thenAnswer(c -> (int)c.getArgument(0) == 1 ? null : chunk);
        when(chunk.getBlockState(any())).thenReturn(Blocks.STONE.defaultBlockState());
        var target = new BlockPos(70, 0, 0);
        var first = collector.collect(level, player, target, 1000);
        when(camera.getYRot()).thenReturn(180f); when(camera.getXRot()).thenReturn(80f);
        var rotated = collector.collect(level, player, target, 1000);
        assertEquals(first, rotated);
        assertEquals(ObservationDecision.OBSERVED, evaluator.evaluate(first.requireComplete()));
        verify(camera, times(2)).getEyePosition(); verifyNoMoreInteractions(camera);
        verify(source, atLeastOnce()).getChunkNow(anyInt(), anyInt()); verifyNoMoreInteractions(source);
    }

    @Test void targetExclusionOriginInclusionAndSampleOrderMatchVanillaReference() {
        var origin = new Vec3(-2.5, 3.5, -4.5); var target = BlockPos.ZERO;
        var readPositions = new ArrayList<BlockPos>();
        var result = collector.collect(origin, target, p -> { readPositions.add(p); return air(p); }, 1000);
        assertFalse(readPositions.contains(target)); assertEquals(BlockPos.containing(origin), readPositions.getFirst());
        assertEquals(reference(origin, target, MinecraftBoundedObservationPathTest::air), result.requireComplete());
        assertEquals(4, result.requireComplete().size());
        assertThrows(UnsupportedOperationException.class, () -> result.requireComplete().clear());
        assertThrows(UnsupportedOperationException.class, () -> result.requireComplete().getFirst().pathBeforeTarget().clear());
    }

    @Test void numericalBoundariesAndRandomPathsStayWithinReservationAndPreserveFacts() {
        var random = new Random(20261123);
        for (int i = 0; i < 250; i++) {
            double x = i < 8 ? new double[]{0, -0.0, Math.nextDown(0.0), Math.nextUp(0.0), 1, Math.nextDown(1.0), -1, Math.nextUp(-1.0)}[i] : random.nextDouble(-20, 20);
            var origin = new Vec3(x, i % 3 == 0 ? 0 : random.nextDouble(-10, 10), i % 4 == 0 ? 0 : random.nextDouble(-10, 10));
            var target = new BlockPos(random.nextInt(-20, 20), random.nextInt(-10, 10), random.nextInt(-10, 10));
            long bound = sampler.samples(origin, target).stream().mapToLong(s -> sampleReservation(origin, s)).sum();
            var result = collector.collect(origin, target, MinecraftBoundedObservationPathTest::air, bound);
            assertTrue(result.visitsConsumed() <= bound);
            assertEquals(reference(origin, target, MinecraftBoundedObservationPathTest::air), result.requireComplete());
        }
    }

    @Test void extremeWorldCoordinatesReserveInConstantWorkWithoutWorldReads() {
        var origin = new Vec3(-30000000, -64, -30000000); var target = new BlockPos(30000000, 320, 30000000);
        var result = assertInstanceOf(IncompleteCollection.class, collector.collect(origin, target, p -> { fail("No reads allowed"); return air(p); }, 8192));
        assertEquals(0, result.visitsConsumed()); assertTrue(result.restartVisitBudget() > 8192);
        assertTrue(result.restartVisitBudget() < Long.MAX_VALUE);
    }

    @Test void invalidNumericInputsRejectInsteadOfProducingHidingEvidence() {
        for (double x : new double[]{Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.MAX_VALUE}) {
            assertThrows(IllegalArgumentException.class, () -> collector.collect(new Vec3(x, 0, 0), TARGET, MinecraftBoundedObservationPathTest::air, 100));
        }
    }

    @Test
    void translatedWorldBoundaryPathsAndZeroAxisTiesPreserveVanillaVisits() {
        for (int offset : new int[]{-30_000_000, 30_000_000}) {
            for (double fraction : new double[]{0, Math.nextUp(0.0), 0.5, Math.nextDown(1.0)}) {
                Vec3 origin = new Vec3(offset + fraction, 64, offset + fraction);
                BlockPos target = new BlockPos(offset + 8, 64, offset - 8);
                var result = assertInstanceOf(CompleteCollection.class,
                        collector.collect(origin, target, MinecraftBoundedObservationPathTest::air, 1000));
                assertTrue(result.visitsConsumed() <= result.restartVisitBudget());
                assertEquals(reference(origin, target, MinecraftBoundedObservationPathTest::air), result.contexts());
            }
        }
    }

    private List<ObservationContext> reference(Vec3 origin, BlockPos target, BlockStateLookup lookup) {
        var contexts = new ArrayList<ObservationContext>();
        for (var sample : sampler.samples(origin, target)) {
            var facts = new ArrayList<ObservationPathBehavior>();
            BlockGetter.traverseBlocks(origin, sample, facts, (path, position) -> {
                if (position.equals(target)) return null;
                var state = lookup.stateAt(position.immutable());
                if (state.isEmpty()) { path.add(ObservationPathBehavior.UNKNOWN); return Boolean.TRUE; }
                path.add(classifier.classify(state.orElseThrow())); return null;
            }, path -> Boolean.FALSE);
            contexts.add(new ObservationContext(BlockPositionMapper.toDomain(BlockPos.containing(origin)), BlockPositionMapper.toDomain(target), facts));
        }
        return contexts;
    }
}
