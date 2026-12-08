package net.luojiayuan.jython.mod.threading;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.graalvm.polyglot.Value;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Java-side scheduler exposed to Python modules as the global {@code scheduler}.
 *
 * <p>Python threads are not used at all: everything is driven by Java executors
 * and the platform's main-thread/tick hooks. Each Python module gets its own
 * {@code ThreadScheduler} instance so task queues and handles are isolated, but
 * all instances share one bounded worker pool.</p>
 *
 * <p>Python API (camelCase, matching the Java method names):</p>
 * <pre>{@code
 * handle = scheduler.runAsync(lambda: do_background_work())
 * handle = scheduler.runOnMainThread(lambda: change_world_state())
 * handle = scheduler.after(40, lambda: say_hi())      # ticks
 * handle = scheduler.every(20, lambda: tick_work()))   # ticks
 * handle = scheduler.afterSeconds(1.5, lambda: ...)
 * handle = scheduler.everySeconds(1.0, lambda: ...)
 * scheduler.isMainThread()
 * handle.cancel() / handle.isCancelled()
 * }</pre>
 *
 * <p>The GIL still serializes Python execution inside one module/context; this
 * scheduler controls <em>where</em> code runs, not GIL bypassing. CPU-heavy work
 * should be split across modules (separate contexts) or done in Java.</p>
 */
public final class ThreadScheduler {

    private static final Logger FALLBACK_LOGGER = LoggerFactory.getLogger("jython-mod");
    private static final int DEFAULT_WORKERS = 4;
    private static final long SHUTDOWN_TIMEOUT_SECONDS = 5L;

    private static final Map<String, ThreadScheduler> INSTANCES = new ConcurrentHashMap<>();
    private static final Object POOL_LOCK = new Object();
    private static final AtomicInteger WORKER_COUNTER = new AtomicInteger();

    private static volatile ScheduledExecutorService pool;

    private final String moduleId;
    private final Logger logger;
    private final ConcurrentLinkedQueue<TickTask> tickTasks = new ConcurrentLinkedQueue<>();
    private final Set<TaskHandle> handles = ConcurrentHashMap.newKeySet();
    private volatile boolean closed;

    private ThreadScheduler(String moduleId, Logger logger) {
        this.moduleId = moduleId;
        this.logger = logger == null ? FALLBACK_LOGGER : logger;
    }

    /** Returns (and creates on demand) the scheduler bound to a Python module. */
    public static ThreadScheduler forModule(String moduleId, Logger logger) {
        String id = moduleId == null || moduleId.isBlank() ? "module" : moduleId;
        return INSTANCES.computeIfAbsent(id, key -> new ThreadScheduler(key, logger));
    }

    public String getModuleId() {
        return moduleId;
    }

    // ------------------------------------------------------------------
    // Python-facing API
    // ------------------------------------------------------------------

    /** Runs the callable on a shared background worker thread. */
    public TaskHandle runAsync(Value function) {
        ensureOpen();
        TaskHandle handle = new TaskHandle(this, "async", false);
        handles.add(handle);
        if (handle.isCancelled()) {
            handles.remove(handle);
            return handle;
        }
        Future<?> future = pool().submit(() -> execute(function, handle));
        handle.attachFuture(future);
        return handle;
    }

    /** Runs the callable on the platform main thread (game thread). */
    public TaskHandle runOnMainThread(Value function) {
        ensureOpen();
        TaskHandle handle = new TaskHandle(this, "main", false);
        handles.add(handle);
        if (handle.isCancelled()) {
            handles.remove(handle);
            return handle;
        }
        try {
            net.luojiayuan.jython.mod.platform.PlatformHooks.get()
                    .executeOnMainThread(() -> execute(function, handle));
        } catch (Throwable t) {
            logger.error("Failed to dispatch main-thread task for module '{}': {}", moduleId, t.toString());
            handles.remove(handle);
        }
        return handle;
    }

    /** Runs the callable on the main thread after {@code ticks} game ticks. */
    public TaskHandle after(int ticks, Value function) {
        ensureOpen();
        if (ticks <= 0) {
            return runOnMainThread(function);
        }
        return scheduleTickTask(function, ticks, 0, "after");
    }

    /** Runs the callable on the main thread every {@code ticks} game ticks. */
    public TaskHandle every(int ticks, Value function) {
        ensureOpen();
        if (ticks <= 0) {
            throw new IllegalArgumentException("ticks must be > 0");
        }
        return scheduleTickTask(function, ticks, ticks, "every");
    }

    /** Runs the callable on a background worker after a wall-clock delay. */
    public TaskHandle afterSeconds(double seconds, Value function) {
        ensureOpen();
        TaskHandle handle = new TaskHandle(this, "afterSeconds", false);
        handles.add(handle);
        if (handle.isCancelled()) {
            handles.remove(handle);
            return handle;
        }
        long millis = Math.max(0L, (long) (seconds * 1000.0d));
        Future<?> future = pool().schedule(() -> execute(function, handle), millis, TimeUnit.MILLISECONDS);
        handle.attachFuture(future);
        return handle;
    }

    /** Runs the callable on a background worker every {@code seconds} (wall clock). */
    public TaskHandle everySeconds(double seconds, Value function) {
        ensureOpen();
        long millis = Math.max(1L, (long) (seconds * 1000.0d));
        TaskHandle handle = new TaskHandle(this, "everySeconds", true);
        handles.add(handle);
        Future<?> future = pool().scheduleAtFixedRate(() -> execute(function, handle),
                millis, millis, TimeUnit.MILLISECONDS);
        handle.attachFuture(future);
        return handle;
    }

    /** Whether the calling thread is the platform main (game) thread. */
    public boolean isMainThread() {
        try {
            return net.luojiayuan.jython.mod.platform.PlatformHooks.get().isOnMainThread();
        } catch (Throwable t) {
            return false;
        }
    }

    /** Number of queued tick tasks plus live handles (diagnostics). */
    public int pendingTasks() {
        return tickTasks.size() + handles.size();
    }

    // ------------------------------------------------------------------
    // Internals
    // ------------------------------------------------------------------

    private TaskHandle scheduleTickTask(Value function, int delay, int interval, String label) {
        TaskHandle handle = new TaskHandle(this, label, interval > 0);
        TickTask task = new TickTask(handle, function, delay, interval);
        handle.attachTickTask(task);
        handles.add(handle);
        tickTasks.add(task);
        return handle;
    }

    private void execute(Value function, TaskHandle handle) {
        if (handle.isCancelled()) {
            onHandleFinished(handle);
            return;
        }
        try {
            function.execute();
        } catch (Throwable t) {
            logger.error("Scheduled task '{}' of module '{}' failed", handle.getLabel(), moduleId, t);
        } finally {
            if (!handle.isPeriodic()) {
                handle.finish();
                onHandleFinished(handle);
            }
        }
    }

    void removeTickTask(TickTask task) {
        tickTasks.remove(task);
    }

    void onHandleFinished(TaskHandle handle) {
        handles.remove(handle);
    }

    /** Processes due tick tasks; called from the platform tick hook on the main thread. */
    void tickOnce() {
        if (closed) {
            return;
        }
        for (TickTask task : tickTasks) {
            if (task.handle.isCancelled()) {
                tickTasks.remove(task);
                continue;
            }
            if (--task.remaining > 0) {
                continue;
            }
            execute(task.function, task.handle);
            if (task.interval > 0 && !task.handle.isCancelled()) {
                task.remaining = task.interval;
            } else {
                tickTasks.remove(task);
                task.handle.finish();
                onHandleFinished(task.handle);
            }
        }
    }

    /**
     * Advances every module scheduler by one game tick. Platforms call this from
     * their main-thread tick event; do not call it from background threads.
     */
    public static void tickAll() {
        for (ThreadScheduler scheduler : INSTANCES.values()) {
            try {
                scheduler.tickOnce();
            } catch (Throwable t) {
                scheduler.logger.error("Tick processing failed for module '{}': {}",
                        scheduler.moduleId, t.toString());
            }
        }
    }

    /** Cancels every pending task, then shuts the shared worker pool down. */
    public static void shutdownAll() {
        for (ThreadScheduler scheduler : INSTANCES.values()) {
            scheduler.shutdown();
        }
        INSTANCES.clear();

        ScheduledExecutorService current;
        synchronized (POOL_LOCK) {
            current = pool;
            pool = null;
        }
        if (current == null) {
            return;
        }
        current.shutdown();
        try {
            if (!current.awaitTermination(SHUTDOWN_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                current.shutdownNow();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            current.shutdownNow();
        }
    }

    private void shutdown() {
        closed = true;
        tickTasks.clear();
        for (TaskHandle handle : handles) {
            handle.cancel();
        }
        handles.clear();
    }

    private void ensureOpen() {
        if (closed) {
            throw new IllegalStateException("Module '" + moduleId + "' scheduler is closed");
        }
    }

    private static ScheduledExecutorService pool() {
        ScheduledExecutorService current = pool;
        if (current != null && !current.isShutdown()) {
            return current;
        }
        synchronized (POOL_LOCK) {
            if (pool == null || pool.isShutdown()) {
                pool = createPool();
            }
            return pool;
        }
    }

    private static ScheduledExecutorService createPool() {
        int workers = DEFAULT_WORKERS;
        try {
            if (net.luojiayuan.jython.mod.ModRuntime.CONFIG != null
                    && net.luojiayuan.jython.mod.ModRuntime.CONFIG.schedulerWorkers > 0) {
                workers = net.luojiayuan.jython.mod.ModRuntime.CONFIG.schedulerWorkers;
            }
        } catch (Throwable ignored) {
            // Config not ready (tests / early startup): keep the default.
        }
        ThreadFactory factory = runnable -> {
            Thread thread = new Thread(runnable, "jython-mod-worker-" + WORKER_COUNTER.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        };
        return Executors.newScheduledThreadPool(workers, factory);
    }
}
