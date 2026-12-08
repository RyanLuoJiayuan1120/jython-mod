package net.luojiayuan.jython.mod.threading;

import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Handle returned by the Java-side scheduler methods. Python code receives it
 * as a normal Java object and can call {@link #cancel()} / {@link #isCancelled()}.
 */
public final class TaskHandle {

    private final ThreadScheduler owner;
    private final String label;
    private final AtomicBoolean cancelled = new AtomicBoolean();
    private final AtomicBoolean done = new AtomicBoolean();
    private final boolean periodic;

    private volatile Future<?> future;
    private volatile TickTask tickTask;

    TaskHandle(ThreadScheduler owner, String label, boolean periodic) {
        this.owner = owner;
        this.label = label;
        this.periodic = periodic;
    }

    /** Cancels the task. Returns {@code true} when this call actually cancelled it. */
    public boolean cancel() {
        if (!cancelled.compareAndSet(false, true)) {
            return false;
        }
        Future<?> current = future;
        if (current != null) {
            current.cancel(false);
        }
        TickTask task = tickTask;
        if (task != null) {
            owner.removeTickTask(task);
        }
        owner.onHandleFinished(this);
        return true;
    }

    public boolean isCancelled() {
        return cancelled.get();
    }

    public boolean isDone() {
        return done.get() || cancelled.get();
    }

    public String getLabel() {
        return label;
    }

    boolean isPeriodic() {
        return periodic;
    }

    void attachFuture(Future<?> future) {
        this.future = future;
        if (cancelled.get() && future != null) {
            future.cancel(false);
        }
    }

    void attachTickTask(TickTask task) {
        this.tickTask = task;
    }

    void finish() {
        done.set(true);
    }
}
