package net.luojiayuan.jython.mod.threading;

import org.graalvm.polyglot.Value;

/** One tick-driven task (used by {@link ThreadScheduler} and {@link TaskHandle}). */
final class TickTask {
    final TaskHandle handle;
    final Value function;
    final int interval;
    int remaining;

    TickTask(TaskHandle handle, Value function, int delay, int interval) {
        this.handle = handle;
        this.function = function;
        this.remaining = delay;
        this.interval = interval;
    }
}
