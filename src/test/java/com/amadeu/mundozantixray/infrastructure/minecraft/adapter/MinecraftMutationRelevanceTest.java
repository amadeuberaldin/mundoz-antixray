package com.amadeu.mundozantixray.infrastructure.minecraft.adapter;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class MinecraftMutationRelevanceTest {
    static { SharedConstants.tryDetectVersion(); Bootstrap.bootStrap(); }
    final MinecraftExposureBlockClassifier classifier = new MinecraftExposureBlockClassifier();
    @Test void transitionsUseOnlyApprovedExposureClasses() {
        BlockState[] exposing = {Blocks.AIR.defaultBlockState(), Blocks.WATER.defaultBlockState(),
                Blocks.GLASS.defaultBlockState(), Blocks.TINTED_GLASS.defaultBlockState()};
        BlockState[] hidden = {Blocks.STONE.defaultBlockState(), Blocks.DIRT.defaultBlockState(),
                Blocks.LAVA.defaultBlockState(), Blocks.DIAMOND_ORE.defaultBlockState(), Blocks.PISTON.defaultBlockState()};
        for (var old : hidden) for (var next : exposing) assertTrue(classifier.createsExposure(old, next));
        for (var old : exposing) for (var next : hidden) assertFalse(classifier.createsExposure(old, next));
        for (var old : exposing) for (var next : exposing) assertFalse(classifier.createsExposure(old, next));
        for (var old : hidden) for (var next : hidden) assertFalse(classifier.createsExposure(old, next));
    }
    @Test void propertyChangesCannotAffectBlockIdentityClassification() {
        for (var block : new net.minecraft.world.level.block.Block[]{Blocks.REDSTONE_ORE, Blocks.REDSTONE_WIRE,
                Blocks.OAK_STAIRS, Blocks.GLASS_PANE, Blocks.WATER, Blocks.LAVA, Blocks.PISTON}) {
            var original = block.defaultBlockState();
            for (var state : block.getStateDefinition().getPossibleStates()) {
                assertFalse(classifier.createsExposure(original, state));
            }
        }
        assertFalse(classifier.createsExposure(Blocks.DIAMOND_ORE.defaultBlockState(), Blocks.GOLD_ORE.defaultBlockState()));
        assertFalse(classifier.createsExposure(Blocks.STONE.defaultBlockState(), Blocks.REDSTONE_ORE.defaultBlockState()));
    }
    @Test void canonicalNoOpDoesNotEvenReadBlockIdentity() {
        BlockState state = mock(BlockState.class);
        assertFalse(classifier.createsExposure(state, state));
        verifyNoInteractions(state);
    }
    @Test void sameBlockRejectionDoesNotInvokeExposureClassification() {
        var spy = spy(classifier);
        var a = Blocks.WATER.defaultBlockState();
        var b = a.setValue(BlockStateProperties.LEVEL, 3);
        assertFalse(spy.createsExposure(a, b));
        verify(spy, never()).exposes(any());
    }
    @Test void newStateIsClassifiedBeforeOldStateAndRejectsEarly() {
        var subject = spy(classifier);
        var old = Blocks.LAVA.defaultBlockState();
        var next = Blocks.STONE.defaultBlockState();
        assertFalse(subject.createsExposure(old, next));
        verify(subject).exposes(next);
        verify(subject, never()).exposes(old);
        clearInvocations(subject);
        next = Blocks.GLASS.defaultBlockState();
        assertTrue(subject.createsExposure(old, next));
        var order = inOrder(subject);
        order.verify(subject).exposes(next);
        order.verify(subject).exposes(old);
    }

}
