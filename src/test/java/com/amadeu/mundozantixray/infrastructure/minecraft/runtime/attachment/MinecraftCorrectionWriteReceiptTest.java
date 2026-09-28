package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment;

import io.netty.channel.ChannelFuture;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.RejectedExecutionException;

import static com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftRepresentationResidency.CorrectionOutcome.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class MinecraftCorrectionWriteReceiptTest {
    private final List<Runnable> tasks = new ArrayList<>();
    private final MinecraftCorrectionService.Completion completion = mock(MinecraftCorrectionService.Completion.class);
    private final Runnable thread = mock(Runnable.class);

    @Test void allWritesAndSealRequiredAndDuplicatesIgnored() throws Exception {
        var receipt = receipt(2);
        receipt.listener(0).operationComplete(future(true));
        receipt.listener(0).operationComplete(future(false));
        receipt.seal();
        assertTrue(tasks.isEmpty());
        receipt.listener(1).operationComplete(future(true));
        assertEquals(1, tasks.size());
        verifyNoInteractions(completion, thread);
        tasks.getFirst().run();
        tasks.getFirst().run();
        verify(completion).complete(SUCCESS);
        verifyNoMoreInteractions(completion);
    }

    @Test void failureBeforeSealIsStagedAndDoesNotRequireAllOtherCallbacks() throws Exception {
        var receipt = receipt(2);
        receipt.listener(1).operationComplete(future(false));
        assertTrue(tasks.isEmpty());
        receipt.seal();
        tasks.getFirst().run();
        verify(completion).complete(FAILURE);
    }

    @Test void cancelledHandoffCannotApplyQueuedSuccess() throws Exception {
        var receipt = receipt(1);
        receipt.listener(0).operationComplete(future(true));
        receipt.seal();
        receipt.cancel();
        tasks.getFirst().run();
        receipt.listener(0).operationComplete(future(true));
        verifyNoInteractions(completion);
    }

    @Test void wrongThreadCannotMutateCompletion() throws Exception {
        var receipt = receipt(1);
        receipt.seal();
        receipt.listener(0).operationComplete(future(true));
        doThrow(new IllegalStateException("wrong thread")).when(thread).run();
        assertThrows(IllegalStateException.class, () -> tasks.getFirst().run());
        verifyNoInteractions(completion);
    }

    @Test void rejectedDispatchPropagatesWithoutFallbackCompletion() throws Exception {
        var failure = new RejectedExecutionException("shutdown");
        var receipt = new MinecraftCorrectionWriteReceipt(1, task -> { throw failure; }, thread, completion);
        receipt.seal();
        assertSame(failure, assertThrows(RejectedExecutionException.class,
                () -> receipt.listener(0).operationComplete(future(true))));
        verifyNoInteractions(completion, thread);
    }

    @Test void concurrentCallbacksScheduleExactlyOneCompletion() throws Exception {
        var scheduled = java.util.Collections.synchronizedList(new ArrayList<Runnable>());
        var receipt = new MinecraftCorrectionWriteReceipt(2, scheduled::add, thread, completion);
        receipt.seal();
        ChannelFuture success = future(true);
        Thread a = Thread.ofPlatform().start(() -> complete(receipt, 0, success));
        Thread b = Thread.ofPlatform().start(() -> complete(receipt, 1, success));
        a.join(); b.join();
        assertEquals(1, scheduled.size());
        scheduled.getFirst().run();
        verify(completion).complete(SUCCESS);
    }

    private static void complete(MinecraftCorrectionWriteReceipt receipt, int index, ChannelFuture future) {
        try { receipt.listener(index).operationComplete(future); }
        catch (Exception failure) { throw new AssertionError(failure); }
    }

    private MinecraftCorrectionWriteReceipt receipt(int writes) {
        return new MinecraftCorrectionWriteReceipt(writes, tasks::add, thread, completion);
    }
    static ChannelFuture future(boolean success) {
        var result = mock(ChannelFuture.class);
        when(result.isSuccess()).thenReturn(success);
        return result;
    }
}
