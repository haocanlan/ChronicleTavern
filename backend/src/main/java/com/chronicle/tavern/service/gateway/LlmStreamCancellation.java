package com.chronicle.tavern.service.gateway;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;

public class LlmStreamCancellation {

    private final AtomicBoolean cancelled = new AtomicBoolean(false);
    private final List<Runnable> cancelHooks = new CopyOnWriteArrayList<>();

    public boolean isCancelled() {
        return cancelled.get();
    }

    public void registerHook(Runnable hook) {
        if (hook == null) {
            return;
        }
        cancelHooks.add(hook);
        if (cancelled.get()) {
            runQuietly(hook);
        }
    }

    public void cancel() {
        if (cancelled.compareAndSet(false, true)) {
            for (Runnable hook : cancelHooks) {
                runQuietly(hook);
            }
        }
    }

    private void runQuietly(Runnable hook) {
        try {
            hook.run();
        } catch (Exception ignored) {
            // Best-effort abort hook
        }
    }

    public static LlmStreamCancellation none() {
        return new LlmStreamCancellation();
    }
}
