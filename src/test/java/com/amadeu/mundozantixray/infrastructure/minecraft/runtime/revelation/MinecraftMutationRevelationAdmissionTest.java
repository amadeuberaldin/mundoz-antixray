package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.revelation;

import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftRepresentationRuntimeAccess;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static com.amadeu.mundozantixray.infrastructure.minecraft.runtime.revelation.MinecraftPendingRevelationWork.Admission.*;
import static com.amadeu.mundozantixray.infrastructure.minecraft.runtime.revelation.MinecraftMutationRevelationAdmission.Status.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class MinecraftMutationRevelationAdmissionTest {
    static { SharedConstants.tryDetectVersion(); Bootstrap.bootStrap(); }
    private final MinecraftServer server = mock(MinecraftServer.class,
            withSettings().extraInterfaces(MinecraftRepresentationRuntimeAccess.class));
    private final ServerLevel level = mock(ServerLevel.class);
    private final ServerChunkCache cache = mock(ServerChunkCache.class);
    private final LevelChunk source;
    private int candidateReads;
    private final BlockPos origin = new BlockPos(-16, 15, -1);

    MinecraftMutationRevelationAdmissionTest() {
        when(((MinecraftRepresentationRuntimeAccess) server).mundozAntiXray$isV2RepresentationAuthority()).thenReturn(true);
        when(server.isSameThread()).thenReturn(true);
        when(level.getServer()).thenReturn(server);
        when(level.getChunkSource()).thenReturn(cache);
        when(level.getMinY()).thenReturn(-64);
        when(level.getHeight()).thenReturn(384);
        when(level.isOutsideBuildHeight(anyInt())).thenAnswer(c -> (int)c.getArgument(0) < -64 || (int)c.getArgument(0) >= 320);
        source = chunk(-1, -1);
    }

    @AfterEach void releaseMocks() { framework().clearInlineMocks(); }

    private LevelChunk chunk(int x, int z) {
        var chunk = mock(LevelChunk.class);
        when(chunk.getLevel()).thenReturn(level);
        when(chunk.getPos()).thenReturn(new ChunkPos(x, z));
        when(chunk.getMinY()).thenReturn(-64);
        when(chunk.getHeight()).thenReturn(384);
        when(chunk.getFullStatus()).thenReturn(FullChunkStatus.FULL);
        var section = mock(LevelChunkSection.class);
        when(section.getBlockState(anyInt(), anyInt(), anyInt())).thenAnswer(call -> {
            candidateReads++; return Blocks.DIAMOND_ORE.defaultBlockState();
        });
        var sections = new LevelChunkSection[24];
        java.util.Arrays.fill(sections, section);
        when(chunk.getSections()).thenReturn(sections);
        when(cache.getChunkNow(x, z)).thenReturn(chunk);
        return chunk;
    }

    private MinecraftPendingRevelationWork work(int capacity, int batch) {
        return new MinecraftPendingRevelationWork(level, capacity, batch, 6);
    }

    private MinecraftMutationRevelationAdmission.Result admit(MinecraftMutationRevelationAdmission admission, BlockPos pos) {
        return admission.admit(source, pos, Blocks.STONE.defaultBlockState(), Blocks.AIR.defaultBlockState(), false);
    }

    @Test void sixPackedFaceDependenciesGroupedAcrossNegativeChunkCornerAndSectionBoundary() {
        chunk(-2, -1); chunk(-1, 0);
        var pending = work(10, 6);
        clearInvocations(cache, source);
        var result = admit(new MinecraftMutationRevelationAdmission(pending), origin);
        assertEquals(ATTEMPTED, result.status());
        Set<Long> expected = Set.of(origin.below().asLong(), origin.above().asLong(), origin.north().asLong(),
                origin.south().asLong(), origin.west().asLong(), origin.east().asLong());
        Set<Long> actual = new HashSet<>();
        for (int i = 0; i < result.size(); i++) {
            actual.add(result.position(i)); assertEquals(ADDED, result.outcome(i));
        }
        assertEquals(expected, actual);
        assertEquals(6, pending.pendingSize());
        assertEquals(3, pending.chunkCount());
        assertTrue(pending.hasPending(ChunkPos.pack(-1, -1), 1));
        verify(cache, times(2)).getChunkNow(-1, -1); // source freshness + container batch
        verify(cache, times(2)).getChunkNow(-2, -1); // grouped resolution + container live recheck
        verify(cache, times(2)).getChunkNow(-1, 0);
        verifyNoMoreInteractions(cache);
        verify(source, never()).getBlockState(any(BlockPos.class));
        assertEquals(6, candidateReads);
        verify(level, never()).getBlockState(any(BlockPos.class));
    }

    @Test void rejectionPrecedesPositionCaptureOwnershipLookupAndPendingAccess() {
        var pending = work(10, 6);
        var admission = new MinecraftMutationRevelationAdmission(pending);
        BlockPos unread = mock(BlockPos.class);
        clearInvocations(cache, source);
        assertEquals(PISTON, admission.admit(source, unread, null, null, true).status());
        assertEquals(IRRELEVANT, admission.admit(source, unread, Blocks.AIR.defaultBlockState(), Blocks.STONE.defaultBlockState(), false).status());
        assertEquals(IRRELEVANT, admission.admit(source, unread, Blocks.STONE.defaultBlockState(), Blocks.STONE.defaultBlockState(), false).status());
        when(((MinecraftRepresentationRuntimeAccess) server).mundozAntiXray$isV2RepresentationAuthority()).thenReturn(false);
        assertEquals(DISABLED, admission.admit(source, unread, null, null, false).status());
        verifyNoInteractions(unread, cache);
        verify(source, never()).getPos();
        assertEquals(0, pending.pendingSize());
    }

    @Test void smallBatchLimitsDeduplicateAndReportCapacityWithoutEviction() {
        chunk(-2, -1); chunk(-1, 0);
        var pending = work(2, 1);
        var admission = new MinecraftMutationRevelationAdmission(pending);
        var first = admit(admission, origin);
        assertEquals(ADDED, first.outcome(0)); assertEquals(ADDED, first.outcome(1));
        for (int i = 2; i < 6; i++) assertEquals(CAPACITY_EXHAUSTED, first.outcome(i));
        var second = admit(admission, origin);
        assertEquals(DUPLICATE, second.outcome(0)); assertEquals(DUPLICATE, second.outcome(1));
        for (int i = 2; i < 6; i++) assertEquals(CAPACITY_EXHAUSTED, second.outcome(i));
        assertEquals(2, pending.pendingSize());
        admission.admit(source, origin, Blocks.AIR.defaultBlockState(), Blocks.STONE.defaultBlockState(), false);
        admission.admit(source, origin, Blocks.STONE.defaultBlockState(), Blocks.AIR.defaultBlockState(), true);
        assertEquals(2, pending.pendingSize());
    }

    @Test void unavailableAndReplacedTargetOwnersDoNotEnterPendingWork() {
        var old = chunk(-2, -1);
        var replacement = mock(LevelChunk.class);
        when(cache.getChunkNow(-2, -1)).thenReturn(old, replacement);
        var pending = work(10, 6);
        var result = admit(new MinecraftMutationRevelationAdmission(pending), origin);
        for (int i = 0; i < result.size(); i++) {
            long position = result.position(i);
            if ((BlockPos.getX(position) >> 4) == -2) assertEquals(STALE_OWNER, result.outcome(i));
            else if ((BlockPos.getZ(position) >> 4) == 0) assertEquals(UNAVAILABLE, result.outcome(i));
            else assertEquals(ADDED, result.outcome(i));
        }
        assertEquals(4, pending.pendingSize());
    }

    @Test void staleSourceAndUnavailableFullTargetAreExplicit() {
        var target = chunk(-2, -1);
        when(target.getFullStatus()).thenReturn(FullChunkStatus.INACCESSIBLE);
        var pending = work(10, 6);
        var admission = new MinecraftMutationRevelationAdmission(pending);
        var result = admit(admission, origin);
        for (int i = 0; i < result.size(); i++) if ((BlockPos.getX(result.position(i)) >> 4) == -2)
            assertEquals(UNAVAILABLE, result.outcome(i));
        int retained = pending.pendingSize();
        when(cache.getChunkNow(-1, -1)).thenReturn(null);
        assertEquals(STALE_SOURCE, admit(admission, origin).status());
        assertEquals(retained, pending.pendingSize());
    }

    @Test void heightBoundariesOmitOnlyOutOfWorldFacesAndNoMutatedPosition() {
        var pending = work(20, Integer.MAX_VALUE);
        var admission = new MinecraftMutationRevelationAdmission(pending);
        for (int y : new int[]{-64, 319}) {
            var pos = new BlockPos(-8, y, -8);
            var result = admit(admission, pos);
            assertEquals(5, result.size());
            for (int i = 0; i < result.size(); i++) {
                assertNotEquals(pos.asLong(), result.position(i));
                assertTrue(BlockPos.getY(result.position(i)) >= -64 && BlockPos.getY(result.position(i)) < 320);
                assertEquals(ADDED, result.outcome(i));
            }
        }
    }

    @Test void partialAdmissionFailureIsReportedAndExistingWorkSurvives() {
        var pending = work(10, 6);
        when(cache.getChunkNow(-2, -1)).thenThrow(new IllegalStateException("lookup"));
        var result = admit(new MinecraftMutationRevelationAdmission(pending), origin);
        assertEquals(FAILED, result.status());
        assertEquals("lookup", result.failure().getMessage());
        for (int i = 0; i < 4; i++) assertEquals(ADDED, result.outcome(i));
        assertNull(result.outcome(4)); assertNull(result.outcome(5));
        assertEquals(4, pending.pendingSize());
    }

    @Test void foreignLevelWrongThreadAndClosedContainerAreFailuresNotSuccessfulAdmission() {
        var pending = work(10, 6);
        var admission = new MinecraftMutationRevelationAdmission(pending);
        when(server.isSameThread()).thenReturn(false);
        assertEquals(FAILED, admit(admission, origin).status());
        when(server.isSameThread()).thenReturn(true);
        var other = mock(ServerLevel.class);
        when(other.getServer()).thenReturn(server);
        when(source.getLevel()).thenReturn(other);
        assertEquals(FAILED, admit(admission, origin).status());
        when(source.getLevel()).thenReturn(level);
        pending.close();
        assertEquals(FAILED, admit(admission, origin).status());
    }
}
