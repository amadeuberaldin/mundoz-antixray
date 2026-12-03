package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment;

import com.amadeu.mundozantixray.domain.model.AuthoritativeInformationSubject;
import com.amadeu.mundozantixray.mixin.ChunkMapTrackingMixin;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftRepresentationTrackingAdapter.Result;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftRepresentationResidency;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftServerLevelRepresentationRuntime;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftServerRepresentationRuntime;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ChunkTrackingView;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.same;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

class ChunkMapTrackingMixinTest {
    static {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static final ChunkPos CHUNK = new ChunkPos(2, -3);
    private static final ChunkPos EARLIER = new ChunkPos(3, -3);
    private final ServerLevel level = mock(ServerLevel.class);
    private final ServerPlayer player = mock(ServerPlayer.class);
    private final MinecraftRepresentationTrackingAdapter adapter = mock(MinecraftRepresentationTrackingAdapter.class);
    private final ChunkTrackingView oldView = mock(ChunkTrackingView.class);
    private final ChunkTrackingView newView = mock(ChunkTrackingView.class);

    ChunkMapTrackingMixinTest() {
        MinecraftServer server = mock(MinecraftServer.class,
                withSettings().extraInterfaces(MinecraftRepresentationRuntimeAccess.class));
        when(level.getServer()).thenReturn(server);
        when(((MinecraftRepresentationRuntimeAccess) server).mundozAntiXray$isV2RepresentationAuthority()).thenReturn(true);
    }

    @ParameterizedTest
    @EnumSource(Result.class)
    void everyNormalResultCallsOriginalConsumersExactlyOnceInOrder(Result result) throws Throwable {
        when(adapter.onTrackingAdded(level, player, CHUNK)).thenReturn(result);
        when(adapter.onTrackingRemoved(level, player, CHUNK)).thenReturn(result);
        Consumer<ChunkPos> added = consumer();
        Consumer<ChunkPos> removed = consumer();
        AtomicInteger operations = new AtomicInteger();

        invoke(mixin(adapter), oldView, newView, added, removed, arguments -> {
            operations.incrementAndGet();
            assertSame(oldView, arguments[0]);
            assertSame(newView, arguments[1]);
            callback(arguments, 2).accept(CHUNK);
            callback(arguments, 3).accept(CHUNK);
            return null;
        });

        assertEquals(1, operations.get());
        var order = inOrder(adapter, added, removed);
        order.verify(adapter).onTrackingAdded(same(level), same(player), same(CHUNK));
        order.verify(added).accept(same(CHUNK));
        order.verify(adapter).onTrackingRemoved(same(level), same(player), same(CHUNK));
        order.verify(removed).accept(same(CHUNK));
        verifyNoMoreInteractions(adapter, added, removed);
        verifyNoInteractions(player);
        verify(level).getServer();
        verifyNoMoreInteractions(level);
    }

    @Test
    void interleavedCallbacksAreForwardedWithoutRegrouping() throws Throwable {
        List<String> events = new ArrayList<>();
        recordAdapterEvents(events);
        invoke(mixin(adapter), oldView, newView,
                chunk -> events.add("vanilla +" + chunk),
                chunk -> events.add("vanilla -" + chunk), arguments -> {
                    callback(arguments, 3).accept(CHUNK);
                    callback(arguments, 2).accept(EARLIER);
                    callback(arguments, 3).accept(EARLIER);
                    callback(arguments, 2).accept(CHUNK);
                    return null;
                });
        assertEquals(List.of("adapter -" + CHUNK, "vanilla -" + CHUNK,
                "adapter +" + EARLIER, "vanilla +" + EARLIER,
                "adapter -" + EARLIER, "vanilla -" + EARLIER,
                "adapter +" + CHUNK, "vanilla +" + CHUNK), events);
    }

    @Test
    void actualVanillaDifferenceKeepsItsCompleteCallbackSequence() throws Throwable {
        ChunkTrackingView old = ChunkTrackingView.of(CHUNK, 2);
        ChunkTrackingView next = ChunkTrackingView.of(EARLIER, 2);
        List<String> expected = new ArrayList<>();
        ChunkTrackingView.difference(old, next,
                chunk -> expected.addAll(List.of("adapter +" + chunk, "vanilla +" + chunk)),
                chunk -> expected.addAll(List.of("adapter -" + chunk, "vanilla -" + chunk)));
        assertFalse(expected.isEmpty());
        List<String> actual = new ArrayList<>();
        recordAdapterEvents(actual);

        invoke(mixin(adapter), old, next, chunk -> actual.add("vanilla +" + chunk),
                chunk -> actual.add("vanilla -" + chunk), vanillaDifference());

        assertEquals(expected, actual);
    }

    @Test
    void equalVanillaViewsNeverCallTheAdapter() throws Throwable {
        Consumer<ChunkPos> added = consumer();
        Consumer<ChunkPos> removed = consumer();
        invoke(mixin(adapter), ChunkTrackingView.of(CHUNK, 2), ChunkTrackingView.of(CHUNK, 2),
                added, removed, vanillaDifference());
        verifyNoInteractions(adapter, added, removed);
    }

    @Test
    void equalViewsProduceNoCallbacksAndPreserveExistingDisclosure() throws Throwable {
        Fixture fixture = activeFixture();
        MinecraftRepresentationTrackingAdapter real = new MinecraftRepresentationTrackingAdapter();
        ChunkMapTrackingMixin mixin = mixin(real);
        ChunkTrackingView view = ChunkTrackingView.of(CHUNK, 2);
        invoke(mixin, ChunkTrackingView.EMPTY, view, chunk -> {}, chunk -> {}, vanillaDifference());
        MinecraftRepresentationResidency residency = fixture.runtime.findResidency(player, CHUNK).orElseThrow();
        var disclosure = residency.protectedState().orElseThrow().disclosureLifecycle();
        disclosure.commitVisibility(AuthoritativeInformationSubject.create());
        Consumer<ChunkPos> added = consumer();
        Consumer<ChunkPos> removed = consumer();

        invoke(mixin, view, ChunkTrackingView.of(CHUNK, 2), added, removed, vanillaDifference());
        invoke(mixin, view, view, added, removed, vanillaDifference());

        verifyNoInteractions(added, removed);
        assertSame(residency, fixture.runtime.findResidency(player, CHUNK).orElseThrow());
        assertSame(disclosure, residency.protectedState().orElseThrow().disclosureLifecycle());
        assertEquals(MinecraftRepresentationRuntimeAttachment.State.ACTIVE, fixture.attachment.snapshot().state());
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void adapterContractExceptionNeverCallsConsumerOrReportsConsumerFailure(boolean added) throws Throwable {
        RuntimeException contract = new IllegalStateException("adapter contract");
        if (added) doThrow(contract).when(adapter).onTrackingAdded(level, player, CHUNK);
        else doThrow(contract).when(adapter).onTrackingRemoved(level, player, CHUNK);
        Consumer<ChunkPos> vanilla = consumer();
        ChunkMapTrackingMixin mixin = mixin(adapter);

        assertSame(contract, assertThrows(RuntimeException.class, () -> invoke(mixin,
                oldView, newView, vanilla, vanilla, oneCallback(added))));

        verifyNoInteractions(vanilla);
        verify(adapter, never()).onMinecraftTrackingConsumerFailure(any(), any());
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void vanillaFailureAfterRealTransitionRevokesScopeAndNeverCompensates(boolean added) throws Throwable {
        Fixture fixture = activeFixture();
        MinecraftRepresentationTrackingAdapter real = spy(new MinecraftRepresentationTrackingAdapter());
        if (!added) real.onTrackingAdded(level, player, CHUNK);
        MinecraftRepresentationResidency earlier = fixture.runtime.beginResidency(player, EARLIER);
        clearInvocations(real);
        RuntimeException original = new IllegalStateException("vanilla consumer");
        Consumer<ChunkPos> vanilla = consumer();
        doThrow(original).when(vanilla).accept(CHUNK);
        ChunkMapTrackingMixin mixin = mixin(real);

        assertSame(original, assertThrows(RuntimeException.class, () -> invoke(mixin,
                oldView, newView, vanilla, vanilla, oneCallback(added))));

        verify(vanilla, times(1)).accept(same(CHUNK));
        verify(real, times(1)).onMinecraftTrackingConsumerFailure(same(level), same(original));
        if (added) {
            verify(real, never()).onTrackingRemoved(any(), any(), any());
            var retained = fixture.runtime.findResidency(player, CHUNK).orElseThrow();
            assertEquals(MinecraftRepresentationResidency.State.VISIBLE_ONLY, retained.state());
            assertTrue(retained.protectedState().isEmpty());
        } else {
            verify(real, never()).onTrackingAdded(any(), any(), any());
            assertTrue(fixture.runtime.findResidency(player, CHUNK).isEmpty());
        }
        assertTrue(earlier.protectedState().isEmpty());
        assertTrue(fixture.attachment.snapshot().operationalRoot().isEmpty());
        assertSame(fixture.root, fixture.attachment.snapshot().diagnosticRoot().orElseThrow());
        assertEquals(MinecraftServerRepresentationRuntime.State.FAILED, fixture.root.state());
        assertEquals(Result.OWNERSHIP_REVOKED, real.onTrackingAdded(level, player, new ChunkPos(4, -3)));
        assertTrue(fixture.runtime.findResidency(player, new ChunkPos(4, -3)).isEmpty());
    }

    @Test
    void laterConsumerFailureRevokesEarlierCompletedCallbacksWithoutRollback() throws Throwable {
        Fixture fixture = activeFixture();
        MinecraftRepresentationTrackingAdapter real = new MinecraftRepresentationTrackingAdapter();
        ChunkPos departed = new ChunkPos(1, -3);
        var removed = fixture.runtime.beginResidency(player, departed);
        List<ChunkPos> vanillaCompleted = new ArrayList<>();
        RuntimeException original = new IllegalStateException("later callback");
        AtomicInteger completedDifferences = new AtomicInteger();
        ChunkMapTrackingMixin mixin = mixin(real);

        assertSame(original, assertThrows(RuntimeException.class, () -> invoke(mixin, oldView, newView,
                chunk -> {
                    if (chunk == CHUNK) throw original;
                    vanillaCompleted.add(chunk);
                }, vanillaCompleted::add, arguments -> {
                    callback(arguments, 2).accept(EARLIER);
                    callback(arguments, 3).accept(departed);
                    callback(arguments, 2).accept(CHUNK);
                    completedDifferences.incrementAndGet();
                    return null;
                })));

        assertEquals(List.of(EARLIER, departed), vanillaCompleted);
        assertEquals(0, completedDifferences.get());
        assertEquals(MinecraftRepresentationResidency.State.CLOSED, removed.state());
        assertTrue(fixture.runtime.findResidency(player, departed).isEmpty());
        for (ChunkPos chunk : List.of(EARLIER, CHUNK)) {
            var residency = fixture.runtime.findResidency(player, chunk).orElseThrow();
            assertEquals(MinecraftRepresentationResidency.State.VISIBLE_ONLY, residency.state());
            assertTrue(residency.protectedState().isEmpty());
        }
        assertTrue(fixture.attachment.snapshot().operationalRoot().isEmpty());
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void reportingExceptionIsSuppressedUnderOriginalWithoutSelfSuppression(boolean sameException) throws Throwable {
        RuntimeException original = new IllegalStateException("vanilla");
        RuntimeException reporting = sameException ? original : new IllegalStateException("reporting");
        Consumer<ChunkPos> vanilla = consumer();
        doThrow(original).when(vanilla).accept(CHUNK);
        doThrow(reporting).when(adapter).onMinecraftTrackingConsumerFailure(level, original);
        ChunkMapTrackingMixin mixin = mixin(adapter);

        assertSame(original, assertThrows(RuntimeException.class, () -> invoke(mixin,
                oldView, newView, vanilla, vanilla, oneCallback(true))));

        assertArrayEquals(sameException ? new Throwable[0] : new Throwable[]{reporting}, original.getSuppressed());
        verify(vanilla, times(1)).accept(CHUNK);
        verify(adapter, times(1)).onMinecraftTrackingConsumerFailure(level, original);
        verify(adapter, never()).onTrackingRemoved(any(), any(), any());
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void fatalErrorsInConsumerOrReportingAreNeverContained(boolean duringReporting) throws Throwable {
        Error fatal = new AssertionError("fatal");
        RuntimeException original = new IllegalStateException("vanilla");
        Consumer<ChunkPos> vanilla = consumer();
        doThrow(duringReporting ? original : fatal).when(vanilla).accept(CHUNK);
        if (duringReporting) doThrow(fatal).when(adapter).onMinecraftTrackingConsumerFailure(level, original);
        ChunkMapTrackingMixin mixin = mixin(adapter);

        assertSame(fatal, assertThrows(Error.class, () -> invoke(mixin,
                oldView, newView, vanilla, vanilla, oneCallback(true))));

        verify(vanilla, times(1)).accept(CHUNK);
        verify(adapter, times(duringReporting ? 1 : 0)).onMinecraftTrackingConsumerFailure(any(), any());
        assertEquals(0, original.getSuppressed().length);
    }

    @Test
    void inactiveTrackingPreservesConsumersWithoutCreatingResidencies() throws Throwable {
        var f = activeFixture();
        var access = (MinecraftRepresentationRuntimeAccess) level.getServer();
        when(access.mundozAntiXray$isV2RepresentationAuthority()).thenReturn(false);
        var tracking = spy(new MinecraftRepresentationTrackingAdapter());
        Consumer<ChunkPos> added = consumer(), removed = consumer();
        AtomicInteger calls = new AtomicInteger();
        invoke(mixin(tracking), oldView, newView, added, removed, arguments -> {
            calls.incrementAndGet();
            assertArrayEquals(new Object[]{oldView, newView, added, removed}, arguments);
            callback(arguments, 2).accept(CHUNK);
            callback(arguments, 3).accept(CHUNK);
            return null;
        });
        assertEquals(1, calls.get());
        verify(added).accept(CHUNK); verify(removed).accept(CHUNK);
        verifyNoInteractions(tracking);
        assertTrue(f.runtime.findResidency(player, CHUNK).isEmpty());
        f.root.close(); // Empty cleanup still works after native membership changes.
    }

    @ParameterizedTest @ValueSource(booleans = {false, true})
    void inactiveTrackingPropagatesOriginalFailure(boolean fatal) throws Exception {
        when(((MinecraftRepresentationRuntimeAccess) level.getServer()).mundozAntiXray$isV2RepresentationAuthority()).thenReturn(false);
        Throwable failure = fatal ? new AssertionError("native") : new IllegalStateException("native");
        var mixin = mixin(adapter);
        AtomicInteger calls = new AtomicInteger();
        assertSame(failure, assertThrows(Throwable.class, () -> invoke(mixin, oldView, newView, consumer(), consumer(), args -> {
            calls.incrementAndGet();
            if (failure instanceof Error e) throw e;
            throw (RuntimeException) failure;
        })));
        assertEquals(1, calls.get()); verifyNoInteractions(adapter);
    }

    private void recordAdapterEvents(List<String> events) {
        when(adapter.onTrackingAdded(any(), any(), any())).thenAnswer(call -> {
            events.add("adapter +" + call.getArgument(2));
            return Result.ACCEPTED;
        });
        when(adapter.onTrackingRemoved(any(), any(), any())).thenAnswer(call -> {
            events.add("adapter -" + call.getArgument(2));
            return Result.ACCEPTED;
        });
    }

    private Fixture activeFixture() {
        MinecraftServer server = mock(MinecraftServer.class,
                withSettings().extraInterfaces(MinecraftRepresentationRuntimeAccess.class));
        when(server.isSameThread()).thenReturn(true);
        when(((MinecraftRepresentationRuntimeAccess) server).mundozAntiXray$isV2RepresentationAuthority()).thenReturn(true);
        when(level.getServer()).thenReturn(server);
        when(player.level()).thenReturn(level);
        var attachment = new MinecraftRepresentationRuntimeAttachment(server);
        when(((MinecraftRepresentationRuntimeAccess) server)
                .mundozAntiXray$representationRuntimeAttachment()).thenReturn(attachment);
        var root = new MinecraftServerRepresentationRuntime(server);
        var runtime = root.registerLevel(level);
        attachment.beginStarting(root);
        attachment.activate();
        return new Fixture(attachment, root, runtime);
    }

    private ChunkMapTrackingMixin mixin(MinecraftRepresentationTrackingAdapter tracking) throws Exception {
        ChunkMapTrackingMixin mixin = new ChunkMapTrackingMixin() {};
        setField(mixin, "level", level);
        setField(mixin, "mundozAntiXray$trackingAdapter", tracking);
        return mixin;
    }

    private static void setField(Object mixin, String name, Object value) throws Exception {
        Field field = ChunkMapTrackingMixin.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(mixin, value);
    }

    private void invoke(ChunkMapTrackingMixin mixin, ChunkTrackingView old, ChunkTrackingView next,
                        Consumer<ChunkPos> added, Consumer<ChunkPos> removed, Operation<Void> operation) throws Throwable {
        Method wrapper = Arrays.stream(ChunkMapTrackingMixin.class.getDeclaredMethods())
                .filter(method -> method.isAnnotationPresent(WrapOperation.class)).findFirst().orElseThrow();
        wrapper.setAccessible(true);
        try {
            wrapper.invoke(mixin, old, next, added, removed, operation, player);
        } catch (InvocationTargetException failure) {
            throw failure.getCause();
        }
    }

    private static Operation<Void> oneCallback(boolean added) {
        return arguments -> {
            callback(arguments, added ? 2 : 3).accept(CHUNK);
            return null;
        };
    }

    private static Operation<Void> vanillaDifference() {
        return arguments -> {
            ChunkTrackingView.difference((ChunkTrackingView) arguments[0], (ChunkTrackingView) arguments[1],
                    callback(arguments, 2), callback(arguments, 3));
            return null;
        };
    }

    @SuppressWarnings("unchecked")
    private static Consumer<ChunkPos> callback(Object[] arguments, int index) {
        return (Consumer<ChunkPos>) arguments[index];
    }

    @SuppressWarnings("unchecked")
    private static Consumer<ChunkPos> consumer() {
        return mock(Consumer.class);
    }

    private record Fixture(MinecraftRepresentationRuntimeAttachment attachment,
                           MinecraftServerRepresentationRuntime root,
                           MinecraftServerLevelRepresentationRuntime runtime) {}
}
