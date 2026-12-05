package com.amadeu.mundozantixray.infrastructure.minecraft.adapter;

import com.amadeu.mundozantixray.domain.model.BlockIdentity;
import com.amadeu.mundozantixray.domain.protection.AdjacencyExposurePolicy.Face;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import java.util.List;
import java.util.Locale;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static com.amadeu.mundozantixray.infrastructure.minecraft.adapter.MinecraftLocalRevelationEvaluator.Evaluation.*;

class MinecraftLocalRevelationEvaluatorTest {
    final MinecraftAdjacencySectionPreparerTest f = new MinecraftAdjacencySectionPreparerTest();
    final MinecraftLocalRevelationEvaluator evaluator = new MinecraftLocalRevelationEvaluator();
    final BlockPos p = new BlockPos(-8, 8, -8);
    @AfterEach void release() { org.mockito.Mockito.framework().clearInlineMocks(); }
    void set(BlockPos pos, BlockState state) {
        f.sections[(pos.getY() + 16) >> 4].setBlockState(pos.getX() & 15, pos.getY() & 15, pos.getZ() & 15, state, false);
    }
    BlockPos offset(Face face) {
        return switch(face) {
            case NORTH -> p.north(); case SOUTH -> p.south(); case EAST -> p.east();
            case WEST -> p.west(); case UP -> p.above(); case DOWN -> p.below();
        };
    }
    List<BlockPos> evaluate() {
        return evaluator.evaluateMutation(f.level, p, Blocks.STONE.defaultBlockState(), Blocks.AIR.defaultBlockState());
    }

    @Test void irrelevantTransitionDoesNotTouchWorldOrAllocateCandidatePositions() {
        ServerLevel level = mock(ServerLevel.class);
        BlockPos pos = mock(BlockPos.class);
        assertTrue(evaluator.evaluateMutation(level, pos, Blocks.STONE.defaultBlockState(), Blocks.DIRT.defaultBlockState()).isEmpty());
        verifyNoInteractions(level, pos);
    }
    @ParameterizedTest @EnumSource(value = BlockIdentity.class, names = {
            "COAL_ORE", "DEEPSLATE_COAL_ORE",
            "COPPER_ORE", "DEEPSLATE_COPPER_ORE",
            "REDSTONE_ORE", "DEEPSLATE_REDSTONE_ORE",
            "LAPIS_ORE", "DEEPSLATE_LAPIS_ORE",
            "NETHER_QUARTZ_ORE"})
    void excludedOresAreNotRevelationTargets(BlockIdentity identity) {
        var block = BuiltInRegistries.BLOCK.getValue(Identifier.parse("minecraft:" + identity.name().toLowerCase(Locale.ROOT)));
        set(p, block.defaultBlockState());
        assertEquals(NOT_PROTECTED, evaluator.evaluateTarget(f.level, p));
        set(p.north(), Blocks.AIR.defaultBlockState());
        assertEquals(NOT_PROTECTED, evaluator.evaluateTarget(f.level, p));
    }

    @ParameterizedTest @EnumSource(Face.class)
    void eachDirectFaceAndNoChangedPositionOrDiagonal(Face face) {
        set(p, Blocks.AIR.defaultBlockState());
        set(offset(face), Blocks.DIAMOND_ORE.defaultBlockState());
        set(p.offset(1, 1, 1), Blocks.GOLD_ORE.defaultBlockState());
        assertEquals(List.of(offset(face)), evaluate());
        set(p, Blocks.DIAMOND_ORE.defaultBlockState());
        assertFalse(evaluate().contains(p));
    }
    @ParameterizedTest @EnumSource(value = BlockIdentity.class, names = {
            "DIAMOND_ORE", "DEEPSLATE_DIAMOND_ORE",
            "ANCIENT_DEBRIS", "IRON_ORE",
            "DEEPSLATE_IRON_ORE", "GOLD_ORE",
            "DEEPSLATE_GOLD_ORE", "NETHER_GOLD_ORE",
            "EMERALD_ORE", "DEEPSLATE_EMERALD_ORE"})
    void allTenTargetsUseCurrentEvidence(BlockIdentity identity) {
        var block = BuiltInRegistries.BLOCK.getValue(Identifier.parse("minecraft:" + identity.name().toLowerCase(Locale.ROOT)));
        set(p, block.defaultBlockState());
        assertEquals(ENCLOSED, evaluator.evaluateTarget(f.level, p));
        set(p.north(), Blocks.TINTED_GLASS.defaultBlockState());
        assertEquals(EXPOSED, evaluator.evaluateTarget(f.level, p));
        set(p.north(), Blocks.STONE.defaultBlockState());
        assertEquals(ENCLOSED, evaluator.evaluateTarget(f.level, p));
    }
    @Test void historicalAdmissionNeverProvesExposureAndNoDiscoveryHistoryIsRetained() {
        set(p.north(), Blocks.DIAMOND_ORE.defaultBlockState());
        set(p, Blocks.AIR.defaultBlockState());
        assertEquals(List.of(p.north()), evaluate());
        set(p, Blocks.STONE.defaultBlockState());
        assertTrue(evaluate().isEmpty());
        set(p.north(), Blocks.GOLD_ORE.defaultBlockState());
        assertTrue(evaluate().isEmpty());
        set(p, Blocks.WATER.defaultBlockState());
        assertEquals(List.of(p.north()), evaluate());
    }
    @Test void unknownNeighborIsNotExposureButKnownExposureWins() {
        BlockPos corner = new BlockPos(-16, 8, -16);
        set(corner, Blocks.DIAMOND_ORE.defaultBlockState());
        assertEquals(INSUFFICIENT_EVIDENCE, evaluator.evaluateTarget(f.level, corner));
        set(corner.east(), Blocks.GLASS.defaultBlockState());
        assertEquals(EXPOSED, evaluator.evaluateTarget(f.level, corner));
        verify(f.cache, never()).getChunkNow(-2, -2);
    }
    @Test void missingOrInaccessibleTargetHasNoFabricatedState() {
        when(f.cache.getChunkNow(-1, -1)).thenReturn(null);
        assertEquals(UNAVAILABLE_TARGET, evaluator.evaluateTarget(f.level, p));
        when(f.cache.getChunkNow(-1, -1)).thenReturn(f.chunk);
        when(f.chunk.getFullStatus()).thenReturn(FullChunkStatus.INACCESSIBLE);
        assertEquals(UNAVAILABLE_TARGET, evaluator.evaluateTarget(f.level, p));
    }
    @Test void verticalSectionsAndKnownWorldBoundaries() {
        for (int y : new int[]{-16, -1, 0, 15, 16, 31}) {
            BlockPos target = new BlockPos(-8, y, -8);
            set(target, Blocks.DIAMOND_ORE.defaultBlockState());
            assertEquals(ENCLOSED, evaluator.evaluateTarget(f.level, target));
            set(target.east(), Blocks.AIR.defaultBlockState());
            assertEquals(EXPOSED, evaluator.evaluateTarget(f.level, target));
            set(target.east(), Blocks.STONE.defaultBlockState());
        }
        set(new BlockPos(-8, 0, -8), Blocks.AIR.defaultBlockState());
        assertEquals(EXPOSED, evaluator.evaluateTarget(f.level, new BlockPos(-8, -1, -8)));
        assertThrows(IllegalArgumentException.class, () -> evaluator.evaluateTarget(f.level, new BlockPos(-8, 32, -8)));
    }
    @Test void crossChunkCandidateAndAdjacencyUseNonLoadingAccess() {
        var otherSections = new net.minecraft.world.level.chunk.LevelChunkSection[]{
                f.section(Blocks.STONE.defaultBlockState()), f.section(Blocks.STONE.defaultBlockState()),
                f.section(Blocks.STONE.defaultBlockState())};
        f.chunk(0, -1, otherSections);
        BlockPos origin = new BlockPos(-1, 8, -8);
        set(origin, Blocks.AIR.defaultBlockState());
        otherSections[1].setBlockState(0, 8, 8, Blocks.DIAMOND_ORE.defaultBlockState(), false);
        assertEquals(List.of(origin.east()), evaluator.evaluateMutation(f.level, origin,
                Blocks.LAVA.defaultBlockState(), Blocks.GLASS.defaultBlockState()));
        verify(f.level, never()).getBlockState(any());
        assertEquals(EXPOSED, evaluator.evaluateTarget(f.level, origin.east()));
    }
    @Test void structuralErrorsAndWrongThreadReject() {
        when(f.server.isSameThread()).thenReturn(false);
        clearInvocations(f.cache);
        assertThrows(IllegalStateException.class, () -> evaluator.evaluateTarget(f.level, p));
        verifyNoInteractions(f.cache);
        when(f.server.isSameThread()).thenReturn(true);
        when(f.chunk.getLevel()).thenReturn(mock(ServerLevel.class));
        assertThrows(IllegalArgumentException.class, () -> evaluator.evaluateTarget(f.level, p));
        when(f.chunk.getLevel()).thenReturn(f.level);
        when(f.chunk.getPos()).thenReturn(new ChunkPos(5, 5));
        assertThrows(IllegalArgumentException.class, () -> evaluator.evaluateTarget(f.level, p));
        when(f.chunk.getPos()).thenReturn(new ChunkPos(-1, -1));
        when(f.chunk.getHeight()).thenReturn(16);
        assertThrows(IllegalArgumentException.class, () -> evaluator.evaluateTarget(f.level, p));
    }
    @Test void readsAreBoundedAndNonprotectedTargetsNeedNoAdjacency() {
        var section = spy(f.sections[1]);
        f.sections[1] = section;
        clearInvocations(section, f.cache);
        assertTrue(evaluate().isEmpty());
        verify(section, times(6)).getBlockState(anyInt(), anyInt(), anyInt());
        verify(f.cache, times(6)).getChunkNow(-1, -1);
        for (var face : Face.values()) set(offset(face), Blocks.DIAMOND_ORE.defaultBlockState());
        clearInvocations(section);
        assertTrue(evaluate().isEmpty());
        verify(section, times(42)).getBlockState(anyInt(), anyInt(), anyInt());
        set(p, Blocks.AIR.defaultBlockState());
        clearInvocations(section);
        assertEquals(6, evaluate().size());
        verify(section, atMost(42)).getBlockState(anyInt(), anyInt(), anyInt());
    }
    @Test void v1RepairsUnrelatedExposedOresButLocalEvaluationDoesNot() throws Exception {
        BlockPos direct = p.north(), incidental = p.offset(3, 0, 0);
        set(p, Blocks.AIR.defaultBlockState());
        set(direct, Blocks.DIAMOND_ORE.defaultBlockState());
        set(incidental, Blocks.GOLD_ORE.defaultBlockState());
        set(incidental.above(), Blocks.AIR.defaultBlockState());
        when(f.level.getBlockState(any())).thenAnswer(call -> {
            BlockPos pos = call.getArgument(0);
            if (pos.equals(p) || pos.equals(incidental.above())) return Blocks.AIR.defaultBlockState();
            if (pos.equals(direct)) return Blocks.DIAMOND_ORE.defaultBlockState();
            if (pos.equals(incidental)) return Blocks.GOLD_ORE.defaultBlockState();
            return Blocks.STONE.defaultBlockState();
        });
        var player = mock(net.minecraft.server.level.ServerPlayer.class);
        player.connection = mock(net.minecraft.server.network.ServerGamePacketListenerImpl.class);
        var packets = org.mockito.ArgumentCaptor.forClass(net.minecraft.network.protocol.Packet.class);
        var reveal = com.amadeu.mundozantixray.AntiXrayRevealer.class.getDeclaredMethod(
                "revealAround", ServerLevel.class, net.minecraft.server.level.ServerPlayer.class, BlockPos.class);
        reveal.setAccessible(true);
        reveal.invoke(null, f.level, player, p);
        verify(player.connection, times(2)).send(packets.capture());
        var positions = packets.getAllValues().stream().map(packet ->
                ((net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket) packet).getPos()).toList();
        assertTrue(positions.containsAll(List.of(direct, incidental)));
        assertEquals(List.of(direct), evaluate());
    }

    @Test void ordinaryChangedPositionPacketsCarryAuthoritativeOreWithoutExposureFiltering() {
        for (var state : List.of(Blocks.DIAMOND_ORE.defaultBlockState(), Blocks.AIR.defaultBlockState(),
                Blocks.GOLD_ORE.defaultBlockState(), Blocks.REDSTONE_ORE.defaultBlockState(),
                Blocks.REDSTONE_ORE.defaultBlockState().setValue(
                        net.minecraft.world.level.block.state.properties.BlockStateProperties.LIT, true))) {
            var packet = new net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket(p, state);
            assertSame(state, packet.getBlockState());
            assertEquals(p, packet.getPos());
        }
    }

    @Test void unavailableEvidenceDoesNotCreateDynamicRevelation() {
        BlockPos origin = new BlockPos(-16, 8, -15);
        set(origin.north(), Blocks.DIAMOND_ORE.defaultBlockState());
        // The admitted transition is historical: current origin is enclosed stone.
        assertTrue(evaluator.evaluateMutation(f.level, origin,
                Blocks.STONE.defaultBlockState(), Blocks.AIR.defaultBlockState()).isEmpty());
        set(origin, Blocks.AIR.defaultBlockState());
        assertEquals(List.of(origin.north()), evaluator.evaluateMutation(f.level, origin,
                Blocks.STONE.defaultBlockState(), Blocks.AIR.defaultBlockState()));
    }

    @Test void malformedSectionIsRejectedRatherThanTreatedAsMissingEvidence() {
        f.sections[1] = null;
        assertThrows(NullPointerException.class, () -> evaluator.evaluateTarget(f.level, p));
    }

    @Test void firstExposingFaceStopsReadsAndBoundaryCandidatesAreSkipped() {
        var section = spy(f.sections[1]);
        f.sections[1] = section;
        set(p, Blocks.DIAMOND_ORE.defaultBlockState());
        set(p.north(), Blocks.AIR.defaultBlockState());
        clearInvocations(section);
        assertEquals(EXPOSED, evaluator.evaluateTarget(f.level, p));
        verify(section, times(2)).getBlockState(anyInt(), anyInt(), anyInt());
        for (int y : new int[]{-16, 31}) {
            clearInvocations(f.cache);
            assertTrue(evaluator.evaluateMutation(f.level, new BlockPos(-8, y, -8),
                    Blocks.STONE.defaultBlockState(), Blocks.AIR.defaultBlockState()).isEmpty());
            verify(f.cache, times(5)).getChunkNow(-1, -1);
        }
    }

}
