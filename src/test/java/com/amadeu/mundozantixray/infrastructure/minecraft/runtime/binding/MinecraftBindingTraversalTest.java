package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.binding;

import com.amadeu.mundozantixray.domain.model.BlockIdentity;
import com.amadeu.mundozantixray.infrastructure.minecraft.adapter.MinecraftProtectedSectionCandidate;
import com.amadeu.mundozantixray.infrastructure.minecraft.adapter.MinecraftSectionBlockPosition;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.occurrence.MinecraftAuthoritativeOccurrenceTracker;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.ChunkPos;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Collection;
import java.util.Set;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class MinecraftBindingTraversalTest {
    static { SharedConstants.tryDetectVersion(); Bootstrap.bootStrap(); }
    private final MinecraftAuthoritativeOccurrenceTracker tracker = spy(new MinecraftAuthoritativeOccurrenceTracker());
    private final MinecraftResidencySubjectBinder binder = new MinecraftResidencySubjectBinder(new ChunkPos(0, 0), tracker);
    @AfterEach void cleanup() { framework().clearInlineMocks(); }

    private void bind(int count) {
        var candidates = new ArrayList<MinecraftProtectedSectionCandidate>();
        for (int i = 0; i < count; i++) candidates.add(new MinecraftProtectedSectionCandidate(
                new MinecraftSectionBlockPosition(i & 15, i >> 8, (i >> 4) & 15), BlockIdentity.DIAMOND_ORE));
        binder.bindCompleteInventory(0, candidates);
    }

    @Test void zeroNegativeAndOversizedBudgets() {
        bind(3);
        assertEquals(0, binder.visitExistingBindings(0).examined());
        assertThrows(IllegalArgumentException.class, () -> binder.visitExistingBindings(-1));
        var visit = binder.visitExistingBindings(Integer.MAX_VALUE);
        assertEquals(3, visit.examined()); assertEquals(3, visit.candidates().size());
        assertEquals(0, visit.candidates().getFirst().authoritativePosition().getX());
        assertThrows(UnsupportedOperationException.class, () -> visit.candidates().clear());
    }

    @Test void rotationDoesNotAcquireReleaseOrEvenQueryTracker() {
        bind(4); clearInvocations(tracker);
        var first = binder.visitExistingBindings(3);
        var next = binder.visitExistingBindings(3);
        assertEquals(List.of(0, 1, 2), first.candidates().stream().map(b -> b.authoritativePosition().getX()).toList());
        assertEquals(List.of(3, 0, 1), next.candidates().stream().map(b -> b.authoritativePosition().getX()).toList());
        verifyNoInteractions(tracker);
    }

    @Test void rebindAndNewArrivalsPreserveOutstandingOrder() {
        bind(3);
        var original = binder.visitExistingBindings(1).candidates().getFirst();
        bind(4);
        assertEquals(List.of(1, 2, 0, 3), binder.visitExistingBindings(4).candidates().stream()
                .map(b -> b.authoritativePosition().getX()).toList());
        assertSame(original.subject(), binder.existingBinding(original.authoritativePosition()).orElseThrow().subject());
        var waiting = List.of(1, 2, 0, 3);
        for (int i = 0; i < waiting.size(); i++) {
            bind(5 + i);
            assertEquals(waiting.get(i), binder.visitExistingBindings(1).candidates().getFirst().authoritativePosition().getX());
        }
    }

    @Test void failedRebindingDoesNotResetProgressOrPublishPartialEntries() {
        bind(3); binder.visitExistingBindings(1);
        var stale = new MinecraftProtectedSectionCandidate(new MinecraftSectionBlockPosition(0, 0, 0), BlockIdentity.GOLD_ORE);
        assertInstanceOf(MinecraftResidencySubjectBinder.BindingFailure.class, binder.bindCompleteInventory(0, List.of(stale)));
        assertEquals(List.of(1, 2, 0), binder.visitExistingBindings(3).candidates().stream()
                .map(b -> b.authoritativePosition().getX()).toList());
    }

    @Test void closeRemovesTraversalWithoutReleasingTwice() {
        bind(5); var old = binder.visitExistingBindings(1).candidates().getFirst();
        binder.close(); clearInvocations(tracker);
        assertEquals(0, binder.visitExistingBindings(10).examined());
        assertFalse(binder.isCurrentBinding(old)); binder.close(); verifyNoInteractions(tracker);
    }

    @Test void turnDoesNotIterateOrCopyUnvisitedMapEntries() throws Exception {
        bind(1000);
        var field = MinecraftResidencySubjectBinder.class.getDeclaredField("bindings"); field.setAccessible(true);
        @SuppressWarnings("unchecked") var original = (Map<Object,Object>) field.get(binder);
        var guarded = new GuardedMap(original); field.set(binder, guarded);
        var visit = binder.visitExistingBindings(3);
        assertEquals(3, visit.examined()); assertEquals(3, guarded.reads); assertEquals(3, guarded.moves); assertEquals(3, guarded.entries);
    }

    private static final class GuardedMap extends LinkedHashMap<Object,Object> {
        int reads, moves, entries;
        GuardedMap(Map<Object,Object> original) { super(original); }
        @Override public Map.Entry<Object,Object> firstEntry() { reads++; return super.firstEntry(); }
        @Override public Object putLast(Object key, Object value) { moves++; return super.putLast(key, value); }
        @Override public Set<Map.Entry<Object,Object>> entrySet() {
            var delegate = super.entrySet();
            return new java.util.AbstractSet<>() {
                @Override public int size() { return delegate.size(); }
                @Override public java.util.Iterator<Map.Entry<Object,Object>> iterator() {
                    var iterator = delegate.iterator();
                    return new java.util.Iterator<>() {
                        public boolean hasNext() { return iterator.hasNext(); }
                        public Map.Entry<Object,Object> next() {
                            if (++entries > 3) throw new AssertionError("Read beyond visit budget");
                            return iterator.next();
                        }
                    };
                }
            };
        }
        @Override public Set<Object> keySet() { throw new AssertionError("Full traversal/copy"); }
        @Override public Collection<Object> values() { throw new AssertionError("Full traversal/copy"); }
    }
}
