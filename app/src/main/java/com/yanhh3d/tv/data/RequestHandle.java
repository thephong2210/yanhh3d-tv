package com.yanhh3d.tv.data;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import okhttp3.Call;

/**
 * Lightweight cancellation handle for asynchronous repository operations.
 */
public final class RequestHandle {

    public static final RequestHandle NOOP = new RequestHandle();

    private final AtomicBoolean cancelled = new AtomicBoolean(false);
    private final AtomicReference<Call> activeCall = new AtomicReference<>();

    public void attachCall(Call call) {
        if (cancelled.get()) {
            if (call != null) {
                call.cancel();
            }
            return;
        }
        activeCall.set(call);
        if (cancelled.get() && call != null) {
            call.cancel();
        }
    }

    public void clearCall(Call call) {
        activeCall.compareAndSet(call, null);
    }

    public void cancel() {
        cancelled.set(true);
        Call call = activeCall.getAndSet(null);
        if (call != null) {
            call.cancel();
        }
    }

    public boolean isCancelled() {
        return cancelled.get();
    }
}
