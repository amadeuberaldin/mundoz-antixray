package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.revelation;

import com.amadeu.mundozantixray.infrastructure.minecraft.adapter.MinecraftLocalRevelationEvaluator;
import io.netty.channel.ChannelFuture;
import io.netty.channel.ChannelFutureListener;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.*;
import net.minecraft.server.network.PlayerChunkSender;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.*;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;

import static com.amadeu.mundozantixray.infrastructure.minecraft.adapter.MinecraftLocalRevelationEvaluator.Evaluation.*;
import static com.amadeu.mundozantixray.infrastructure.minecraft.runtime.revelation.MinecraftStatelessRevelationDelivery.Status.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class MinecraftStatelessRevelationDeliveryTest {
    static { SharedConstants.tryDetectVersion(); Bootstrap.bootStrap(); }
    private final MinecraftServer server = mock(MinecraftServer.class);
    private final ServerLevel level = mock(ServerLevel.class);
    private final ServerChunkCache cache = mock(ServerChunkCache.class);
    private final ChunkMap tracking = mock(ChunkMap.class);
    private final LevelChunk owner = mock(LevelChunk.class);
    private final BlockPos a = new BlockPos(-8, 8, -8), b = new BlockPos(-4, 8, -8);
    private final Map<BlockPos, BlockState> states = new HashMap<>();
    private final ArrayList<ServerPlayer> players = new ArrayList<>();
    private final ArrayList<Sent> sent = new ArrayList<>();
    private final ArrayDeque<Runnable> tasks = new ArrayDeque<>();
    private final AtomicBoolean serverThread = new AtomicBoolean(true);
    private final MinecraftLocalRevelationEvaluator evaluator = spy(new MinecraftLocalRevelationEvaluator());
    private final MinecraftStatelessRevelationDelivery delivery = new MinecraftStatelessRevelationDelivery(8, evaluator);
    private Runnable sendHook = () -> { };

    MinecraftStatelessRevelationDeliveryTest() throws ReflectiveOperationException {
        when(server.isSameThread()).thenAnswer(call -> serverThread.get());
        when(level.getServer()).thenReturn(server);
        when(level.dimension()).thenReturn(Level.OVERWORLD);
        when(server.getLevel(Level.OVERWORLD)).thenReturn(level);
        when(level.getChunkSource()).thenReturn(cache);
        when(level.getMinY()).thenReturn(-16);
        when(level.getHeight()).thenReturn(48);
        when(level.isOutsideBuildHeight(any(BlockPos.class))).thenAnswer(call -> {
            int y = ((BlockPos) call.getArgument(0)).getY(); return y < -16 || y >= 32;
        });
        when(owner.getLevel()).thenReturn(level);
        when(owner.getPos()).thenReturn(new ChunkPos(-1, -1));
        when(owner.getMinY()).thenReturn(-16);
        when(owner.getHeight()).thenReturn(48);
        when(owner.getFullStatus()).thenReturn(FullChunkStatus.FULL);
        when(cache.getChunkNow(-1, -1)).thenReturn(owner);
        var sections = new LevelChunkSection[3];
        for (int i = 0; i < sections.length; i++) {
            int minY = (i - 1) * 16;
            sections[i] = mock(LevelChunkSection.class);
            when(sections[i].getBlockState(anyInt(), anyInt(), anyInt())).thenAnswer(call -> state(
                    new BlockPos(-16 + (int) call.getArgument(0), minY + (int) call.getArgument(1), -16 + (int) call.getArgument(2))));
        }
        when(owner.getSections()).thenReturn(sections);
        when(owner.getBlockState(any(BlockPos.class))).thenAnswer(call -> state(call.getArgument(0)));
        setField(ServerChunkCache.class, cache, "chunkMap", tracking);
        when(tracking.getPlayers(owner.getPos(), false)).thenAnswer(call -> List.copyOf(players));
        when(tracking.isChunkTracked(any(), eq(-1), eq(-1))).thenReturn(true);
        doAnswer(call -> { tasks.add(call.getArgument(0)); return null; }).when(server).executeIfPossible(any());
        expose(a, Blocks.DIAMOND_ORE.defaultBlockState());
        expose(b, Blocks.GOLD_ORE.defaultBlockState());
    }

    @AfterEach void releaseMocks() { framework().clearInlineMocks(); }
    private BlockState state(BlockPos position) { return states.getOrDefault(position, Blocks.STONE.defaultBlockState()); }
    private void expose(BlockPos position, BlockState state) {
        states.put(position, state); states.put(position.north(), Blocks.AIR.defaultBlockState());
    }
    private static void setField(Class<?> type, Object target, String name, Object value) throws ReflectiveOperationException {
        var field = type.getDeclaredField(name); field.setAccessible(true); field.set(target, value);
    }
    private ServerPlayer player() {
        var player = mock(ServerPlayer.class);
        when(player.level()).thenReturn(level);
        var listener = mock(ServerGamePacketListenerImpl.class);
        listener.player = player; player.connection = listener;
        when(listener.isAcceptingMessages()).thenReturn(true);
        doAnswer(call -> {
            sent.add(new Sent(player, call.getArgument(0), call.getArgument(1)));
            sendHook.run();
            return null;
        }).when(listener).send(any(ClientboundBlockUpdatePacket.class), any(ChannelFutureListener.class));
        players.add(player);
        return player;
    }
    private record Sent(ServerPlayer player, ClientboundBlockUpdatePacket packet, ChannelFutureListener callback) { }
    private void callback(int index, boolean success) throws Exception {
        var future = mock(ChannelFuture.class); when(future.isSuccess()).thenReturn(success);
        sent.get(index).callback.operationComplete(future);
    }
    private void succeedAll() throws Exception {
        for (int i = 0; i < sent.size(); i++) callback(i, true);
    }
    private void drain() { while (!tasks.isEmpty()) tasks.remove().run(); }
    private MinecraftStatelessRevelationDelivery.Attempt deliver(BlockPos... positions) {
        return delivery.evaluateAndDeliver(level, owner, List.of(positions));
    }

    @Test void oneEvaluationAndPacketPerDistinctTargetSharedWithAllTrackersRegardlessOfDistance() throws Exception {
        var first = player(); var distant = player();
        when(distant.getX()).thenReturn(10000.0);
        var before = Map.copyOf(states);
        var attempt = deliver(a, a, b);
        assertEquals(4, sent.size());
        assertSame(sent.get(0).packet, sent.get(1).packet);
        assertSame(sent.get(2).packet, sent.get(3).packet);
        assertSame(first, sent.get(0).player); assertSame(distant, sent.get(1).player);
        assertEquals(a, sent.get(0).packet.getPos());
        assertSame(Blocks.DIAMOND_ORE.defaultBlockState(), sent.get(0).packet.getBlockState());
        assertSame(Blocks.GOLD_ORE.defaultBlockState(), sent.get(2).packet.getBlockState());
        verify(evaluator, times(1)).evaluateTarget(level, a);
        verify(evaluator, times(1)).evaluateTarget(level, b);
        verify(tracking, times(1)).getPlayers(owner.getPos(), false);
        verify(distant, never()).getX();
        verify(level, never()).getBlockState(any());
        assertEquals(before, states);
        assertEquals(PENDING, attempt.outcome().status());
        serverThread.set(false);
        succeedAll();
        assertEquals(1, tasks.size());
        serverThread.set(true);
        assertEquals(PENDING, attempt.outcome().status());
        drain();
        var result = attempt.outcome();
        assertEquals(LOCAL_WRITE_SUCCEEDED, result.status());
        assertEquals(2, result.requestedTargets()); assertEquals(2, result.evaluations().size());
        assertEquals(2, result.recipients()); assertEquals(4, result.handoffs());
        assertEquals(4, result.successfulWrites()); assertEquals(0, result.failedWrites());
    }

    @Test void noRecipientsDoesNotEvaluateExposureOrPretendDeliverySucceeded() {
        var result = deliver(a).outcome();
        assertEquals(NO_RECIPIENTS, result.status());
        assertEquals(0, result.handoffs());
        assertTrue(result.evaluations().isEmpty());
        verifyNoInteractions(evaluator);
        assertTrue(sent.isEmpty());
    }

    @Test void mixedCandidatesDeliverOnlyFreshPositivesAndReportInvalidatedCoverage() throws Exception {
        player(); states.put(b.north(), Blocks.STONE.defaultBlockState());
        var attempt = deliver(a, b);
        assertEquals(1, sent.size());
        assertEquals(a, sent.getFirst().packet.getPos());
        succeedAll(); drain();
        var result = attempt.outcome();
        assertEquals(INVALIDATED_RESULT, result.status());
        assertEquals(EXPOSED, result.evaluations().get(0).evaluation());
        assertEquals(ENCLOSED, result.evaluations().get(1).evaluation());
        assertEquals(b, result.evaluations().get(1).position());
        assertEquals(1, result.successfulWrites());
        verify(evaluator, times(1)).evaluateTarget(level, a);
        verify(evaluator, times(1)).evaluateTarget(level, b);
    }

    @Test void olderPositivePositionsAreNotAuthorityAfterReocclusionRemovalOrUnknownEvidence() {
        player();
        states.put(a.north(), Blocks.STONE.defaultBlockState());
        assertEquals(INVALIDATED_RESULT, deliver(a).outcome().status());
        states.put(a, Blocks.AIR.defaultBlockState());
        assertEquals(NOT_PROTECTED, deliver(a).outcome().evaluations().getFirst().evaluation());
        var boundary = new BlockPos(-16, 8, -16);
        states.put(boundary, Blocks.DIAMOND_ORE.defaultBlockState());
        var unknown = deliver(boundary).outcome();
        assertEquals(INVALIDATED_RESULT, unknown.status());
        assertEquals(INSUFFICIENT_EVIDENCE, unknown.evaluations().getFirst().evaluation());
        assertTrue(sent.isEmpty());
    }

    @Test void replacementAtSamePositionIsRecomputedFromCurrentStateWithoutDiscoveryHistory() {
        player();
        states.put(a, Blocks.AIR.defaultBlockState());
        states.put(a, Blocks.GOLD_ORE.defaultBlockState());
        deliver(a);
        assertSame(Blocks.GOLD_ORE.defaultBlockState(), sent.getFirst().packet.getBlockState());
        verify(evaluator, times(1)).evaluateTarget(level, a);
    }

    @Test void targetStateChangingDuringEvaluationIsRejectedBeforeAnyOutput() {
        player();
        doAnswer(call -> {
            var evaluation = call.callRealMethod();
            states.put(b, Blocks.AIR.defaultBlockState());
            return evaluation;
        }).when(evaluator).evaluateTarget(level, b);
        assertEquals(INVALIDATED_RESULT, deliver(a, b).outcome().status());
        assertTrue(sent.isEmpty());
    }

    @ParameterizedTest @ValueSource(strings = {"missing", "replacement", "fullLoss", "levelReplacement"})
    void staleLevelOrChunkCannotBeginDelivery(String cause) {
        player(); invalidate(cause);
        assertEquals(STALE_OWNERSHIP, deliver(a).outcome().status());
        assertTrue(sent.isEmpty());
        verifyNoInteractions(evaluator, tracking);
    }
    private void invalidate(String cause) {
        switch (cause) {
            case "missing" -> when(cache.getChunkNow(-1, -1)).thenReturn(null);
            case "replacement" -> when(cache.getChunkNow(-1, -1)).thenReturn(mock(LevelChunk.class));
            case "fullLoss" -> when(owner.getFullStatus()).thenReturn(FullChunkStatus.INACCESSIBLE);
            case "levelReplacement" -> when(server.getLevel(Level.OVERWORLD)).thenReturn(mock(ServerLevel.class));
            default -> throw new AssertionError(cause);
        }
    }

    @ParameterizedTest @ValueSource(strings = {"foreignLevel", "removed", "disconnected", "noConnection", "foreignListener", "closed"})
    void initiallyInapplicableRecipientsAreExcluded(String cause) {
        var player = player();
        switch (cause) {
            case "foreignLevel" -> when(player.level()).thenReturn(mock(ServerLevel.class));
            case "removed" -> when(player.isRemoved()).thenReturn(true);
            case "disconnected" -> when(player.hasDisconnected()).thenReturn(true);
            case "noConnection" -> player.connection = null;
            case "foreignListener" -> player.connection.player = mock(ServerPlayer.class);
            case "closed" -> when(player.connection.isAcceptingMessages()).thenReturn(false);
            default -> throw new AssertionError(cause);
        }
        assertEquals(NO_RECIPIENTS, deliver(a).outcome().status());
        assertTrue(sent.isEmpty());
    }

    @Test void nativeTrackingExcludesPendingInitialTransmission() throws ReflectiveOperationException {
        var player = player();
        var playerMap = mock(PlayerMap.class);
        when(playerMap.getAllPlayers()).thenReturn(Set.of(player));
        setField(ChunkMap.class, tracking, "playerMap", playerMap);
        var view = mock(ChunkTrackingView.class);
        when(player.getChunkTrackingView()).thenReturn(view);
        when(view.contains(-1, -1)).thenReturn(true);
        var sender = mock(PlayerChunkSender.class);
        setField(ServerGamePacketListenerImpl.class, player.connection, "chunkSender", sender);
        when(tracking.getPlayers(any(ChunkPos.class), eq(false))).thenCallRealMethod();
        when(tracking.isChunkTracked(eq(player), anyInt(), anyInt())).thenCallRealMethod();
        when(sender.isPending(owner.getPos().pack())).thenReturn(true);
        assertEquals(NO_RECIPIENTS, deliver(a).outcome().status());
        assertTrue(sent.isEmpty());
        when(sender.isPending(owner.getPos().pack())).thenReturn(false);
        assertEquals(PENDING, deliver(a).outcome().status());
        assertEquals(1, sent.size());
    }

    @Test void replacedConnectionDuringFanoutStopsPartialDelivery() throws Exception {
        player(); var second = player();
        var replacement = mock(ServerGamePacketListenerImpl.class);
        replacement.player = second;
        sendHook = () -> second.connection = replacement;
        var attempt = deliver(a);
        assertEquals(STALE_OWNERSHIP, attempt.outcome().status());
        assertEquals(1, attempt.outcome().handoffs());
        assertEquals(1, sent.size());
        verify(replacement, never()).send(any(), any(ChannelFutureListener.class));
        succeedAll(); drain();
        assertEquals(STALE_OWNERSHIP, attempt.outcome().status());
    }

    @Test void currentStateIsCheckedBeforeEachRecipientHandoff() {
        player(); player();
        sendHook = () -> states.put(a, Blocks.STONE.defaultBlockState());
        var result = deliver(a).outcome();
        assertEquals(INVALIDATED_RESULT, result.status());
        assertEquals(1, result.handoffs()); assertEquals(1, sent.size());
        verify(evaluator, times(1)).evaluateTarget(level, a);
    }

    @Test void synchronousPartialFailureCannotBecomeSuccessfulAfterLateCallbacks() throws Exception {
        player(); player();
        sendHook = () -> { if (sent.size() == 2) throw new IllegalStateException("send failed after enqueue"); };
        var attempt = deliver(a);
        assertEquals(DELIVERY_FAILED, attempt.outcome().status());
        assertEquals(1, attempt.outcome().handoffs());
        succeedAll(); drain();
        assertEquals(DELIVERY_FAILED, attempt.outcome().status());
        assertTrue(tasks.isEmpty());
    }

    @Test void fatalSendErrorPropagatesAndCancelsCallbackAccounting() throws Exception {
        player(); var fatal = new AssertionError("fatal handoff");
        sendHook = () -> { throw fatal; };
        assertSame(fatal, assertThrows(AssertionError.class, () -> deliver(a)));
        succeedAll(); assertTrue(tasks.isEmpty());
    }

    @Test void asynchronousFailureAndDuplicateCallbacksNeverReportPartialSuccess() throws Exception {
        player(); player(); player();
        var attempt = deliver(a);
        serverThread.set(false);
        callback(0, true); callback(0, true); callback(1, false);
        assertEquals(1, tasks.size());
        serverThread.set(true);
        assertEquals(PENDING, attempt.outcome().status());
        drain();
        assertEquals(DELIVERY_FAILED, attempt.outcome().status());
        assertEquals(1, attempt.outcome().successfulWrites());
        assertEquals(1, attempt.outcome().failedWrites());
        callback(2, true); drain();
        assertEquals(DELIVERY_FAILED, attempt.outcome().status());
    }

    @Test void synchronousCallbacksAreSealedOnlyAfterAllSendsReturn() {
        player(); player();
        sendHook = () -> {
            try { callback(sent.size() - 1, true); } catch (Exception failure) { throw new AssertionError(failure); }
            assertTrue(tasks.isEmpty());
        };
        var attempt = deliver(a, b);
        assertEquals(4, attempt.outcome().handoffs());
        assertEquals(1, tasks.size());
        drain(); assertEquals(LOCAL_WRITE_SUCCEEDED, attempt.outcome().status());
    }

    @ParameterizedTest @ValueSource(strings = {"replacement", "levelReplacement", "connection", "trackingExit", "dimensionChange"})
    void lateCompletionCannotSettleObsoleteOwnership(String cause) throws Exception {
        var player = player();
        var attempt = deliver(a);
        switch (cause) {
            case "replacement", "levelReplacement" -> invalidate(cause);
            case "connection" -> player.connection = mock(ServerGamePacketListenerImpl.class);
            case "trackingExit" -> when(tracking.isChunkTracked(player, -1, -1)).thenReturn(false);
            case "dimensionChange" -> when(player.level()).thenReturn(mock(ServerLevel.class));
            default -> throw new AssertionError(cause);
        }
        succeedAll(); drain();
        assertEquals(STALE_OWNERSHIP, attempt.outcome().status());
        verify(evaluator, times(1)).evaluateTarget(level, a);
        assertEquals(1, sent.size()); // No replay or re-preparation during callbacks.
    }

    @Test void explicitCancellationAndUnfinishedWritesDoNotInventCompletionOrRetry() throws Exception {
        player(); var attempt = deliver(a);
        assertEquals(PENDING, attempt.outcome().status());
        assertTrue(tasks.isEmpty());
        attempt.cancel(); attempt.cancel();
        succeedAll(); drain();
        assertEquals(STALE_OWNERSHIP, attempt.outcome().status());
        assertEquals(1, sent.size());
    }

    @Test void rejectedCompletionDispatchBecomesExplicitFailureOnServerThread() throws Exception {
        player(); var attempt = deliver(a);
        doThrow(new RejectedExecutionException("stopping")).when(server).executeIfPossible(any());
        serverThread.set(false); succeedAll();
        assertThrows(IllegalStateException.class, attempt::outcome);
        serverThread.set(true);
        assertEquals(DELIVERY_FAILED, attempt.outcome().status());
        assertTrue(tasks.isEmpty());
    }

    @Test void structuralInputsAndWrongThreadRejectWithoutOutput() {
        player();
        assertThrows(IllegalArgumentException.class, () -> new MinecraftStatelessRevelationDelivery(0));
        assertThrows(IllegalArgumentException.class, () -> deliver());
        assertThrows(IllegalArgumentException.class, () -> delivery.evaluateAndDeliver(level, owner, Collections.nCopies(9, a)));
        assertThrows(IllegalArgumentException.class, () -> deliver(new BlockPos(0, 8, 0)));
        assertThrows(IllegalArgumentException.class, () -> deliver(new BlockPos(-8, 32, -8)));
        serverThread.set(false);
        assertThrows(IllegalStateException.class, () -> deliver(a));
        serverThread.set(true);
        when(owner.getLevel()).thenReturn(mock(ServerLevel.class));
        assertThrows(IllegalArgumentException.class, () -> deliver(a));
        verifyNoInteractions(evaluator, tracking);
        assertTrue(sent.isEmpty());
    }

    @Test void mutableInputIsCapturedButNoPacketStateIsReplayedAcrossCalls() throws Exception {
        player();
        var mutable = new BlockPos.MutableBlockPos(a.getX(), a.getY(), a.getZ());
        var first = deliver(mutable);
        mutable.set(0, 0, 0);
        assertEquals(a, sent.getFirst().packet.getPos());
        succeedAll(); drain();
        assertThrows(UnsupportedOperationException.class, () -> first.outcome().evaluations().clear());
        states.put(a.north(), Blocks.STONE.defaultBlockState());
        assertEquals(INVALIDATED_RESULT, deliver(a).outcome().status());
        assertEquals(1, sent.size());
        verify(evaluator, times(2)).evaluateTarget(level, a);
    }
}
