package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment;

import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftRepresentationResidency.CorrectionOutcome;
import io.netty.channel.ChannelFutureListener;

import java.util.Objects;
import java.util.function.Consumer;

/** Local write aggregation only. No world state, protected evidence or delivery authorization.
 * Networking callbacks record outcomes; only the supplied server-thread task applies completion. */
final class MinecraftCorrectionWriteReceipt {
    private final boolean[] completed;
    private final Consumer<Runnable> dispatch;
    private final Runnable requireServerThread;
    private final MinecraftCorrectionService.Completion completion;
    private int remaining;
    private boolean failed, sealed, cancelled, scheduled, applied;

    MinecraftCorrectionWriteReceipt(int writes, Consumer<Runnable> dispatch, Runnable requireServerThread,
                                    MinecraftCorrectionService.Completion completion) {
        if (writes <= 0) throw new IllegalArgumentException("Empty correction write coverage");
        this.completed = new boolean[writes];
        this.remaining = writes;
        this.dispatch = Objects.requireNonNull(dispatch, "dispatch");
        this.requireServerThread = Objects.requireNonNull(requireServerThread, "requireServerThread");
        this.completion = Objects.requireNonNull(completion, "completion");
    }

    ChannelFutureListener listener(int index) {
        if (index < 0 || index >= completed.length) throw new IndexOutOfBoundsException(index);
        return future -> record(index, future.isSuccess());
    }

    private void record(int index, boolean success) {
        synchronized (this) {
            if (cancelled || completed[index]) return;
            completed[index] = true;
            remaining--;
            failed |= !success;
        }
        publishIfReady();
    }

    /** Called only after every send invocation returned normally. */
    void seal() {
        synchronized (this) { sealed = true; }
        publishIfReady();
    }

    synchronized void cancel() { cancelled = true; }

    private void publishIfReady() {
        CorrectionOutcome outcome;
        synchronized (this) {
            if (cancelled || !sealed || scheduled || (!failed && remaining != 0)) return;
            scheduled = true;
            outcome = failed ? CorrectionOutcome.FAILURE : CorrectionOutcome.SUCCESS;
        }
        // A rejected dispatch propagates; it must never cause off-thread completion.
        // The claim stays outstanding until owner lifecycle/service can handle it.
        dispatch.accept(() -> apply(outcome));
    }

    private void apply(CorrectionOutcome outcome) {
        requireServerThread.run();
        synchronized (this) {
            if (cancelled || applied) return;
            applied = true;
        }
        completion.complete(outcome);
    }
}
