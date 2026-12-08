package net.luojiayuan.jython.mod.threading;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import org.graalvm.polyglot.Context;
import org.graalvm.polyglot.Value;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.slf4j.LoggerFactory;

import net.luojiayuan.jython.mod.platform.PlatformHooks;

/** Tests for the Java-side scheduler exposed to Python modules. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ThreadSchedulerTest {

    private Context context;
    private Value increment;
    private AtomicInteger counter;
    private ThreadScheduler scheduler;

    @BeforeAll
    void setUp() {
        PlatformHooks.set(new TestHooks());
        context = Context.newBuilder("python").allowAllAccess(true).build();
        counter = new AtomicInteger();
        context.getBindings("python").putMember("COUNTER", counter);
        increment = context.eval("python", "lambda: COUNTER.incrementAndGet()");
    }

    @AfterAll
    void tearDown() {
        ThreadScheduler.shutdownAll();
        if (context != null) {
            context.close();
        }
    }

    @BeforeEach
    void reset() {
        ThreadScheduler.shutdownAll();
        counter.set(0);
        scheduler = ThreadScheduler.forModule("test", LoggerFactory.getLogger("thread-test"));
    }

    @Test
    void runAsyncExecutesOnWorker() {
        TaskHandle handle = scheduler.runAsync(increment);
        awaitTrue(() -> counter.get() >= 1, 2000);
        assertEquals(1, counter.get());
        awaitTrue(handle::isDone, 2000);
    }

    @Test
    void runOnMainThreadRunsInlineForTestHooks() {
        TaskHandle handle = scheduler.runOnMainThread(increment);
        assertEquals(1, counter.get());
        assertTrue(handle.isDone());
    }

    @Test
    void afterTicksRunsOnTick() {
        TaskHandle handle = scheduler.after(2, increment);
        ThreadScheduler.tickAll();
        assertEquals(0, counter.get());
        ThreadScheduler.tickAll();
        assertEquals(1, counter.get());
        assertTrue(handle.isDone());
    }

    @Test
    void everyTicksRepeatsUntilCancelled() {
        TaskHandle handle = scheduler.every(2, increment);
        for (int i = 0; i < 6; i++) {
            ThreadScheduler.tickAll();
        }
        assertEquals(3, counter.get());
        assertTrue(handle.cancel());
        for (int i = 0; i < 4; i++) {
            ThreadScheduler.tickAll();
        }
        assertEquals(3, counter.get());
        assertTrue(handle.isCancelled());
    }

    @Test
    void cancelBeforeTickPreventsExecution() {
        TaskHandle handle = scheduler.after(1, increment);
        assertTrue(handle.cancel());
        ThreadScheduler.tickAll();
        assertEquals(0, counter.get());
    }

    @Test
    void afterSecondsExecutes() {
        scheduler.afterSeconds(0.05, increment);
        awaitTrue(() -> counter.get() >= 1, 2000);
    }

    @Test
    void everySecondsRepeatsUntilCancelled() {
        TaskHandle handle = scheduler.everySeconds(0.05, increment);
        awaitTrue(() -> counter.get() >= 2, 2000);
        handle.cancel();
        int seen = counter.get();
        sleep(150);
        assertEquals(seen, counter.get());
    }

    @Test
    void isMainThreadUsesPlatformHook() {
        assertTrue(scheduler.isMainThread());
    }

    @Test
    void shutdownClosesSchedulerAndClearsTickTasks() {
        ThreadScheduler old = scheduler;
        old.after(1, increment);
        ThreadScheduler.shutdownAll();
        ThreadScheduler.tickAll();
        assertEquals(0, counter.get());
        assertThrows(IllegalStateException.class, () -> old.runAsync(increment));
        // The pool is recreated lazily, so a fresh module scheduler works again.
        assertTrue(ThreadScheduler.forModule("test", LoggerFactory.getLogger("thread-test"))
                .runAsync(increment) != null);
        awaitTrue(() -> counter.get() >= 1, 2000);
    }

    @Test
    void schedulerIsPerModule() {
        ThreadScheduler other = ThreadScheduler.forModule("other", LoggerFactory.getLogger("thread-test"));
        assertFalse(scheduler == other);
        assertEquals("test", scheduler.getModuleId());
        assertEquals("other", other.getModuleId());
    }

    private static void awaitTrue(BooleanSupplier condition, long timeoutMs) {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            if (condition.getAsBoolean()) {
                return;
            }
            sleep(10);
        }
        assertTrue(condition.getAsBoolean(), "condition not met within " + timeoutMs + "ms");
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static final class TestHooks implements PlatformHooks {
        private final Thread mainThread = Thread.currentThread();

        @Override
        public Path getGameDir() {
            return Paths.get(".");
        }

        @Override
        public boolean isDevelopmentEnvironment() {
            return true;
        }

        @Override
        public String getModId() {
            return "jython-mod";
        }

        @Override
        public InputStream findModResource(String modId, String path) {
            return null;
        }

        @Override
        public void executeOnMainThread(Runnable task) {
            task.run();
        }

        @Override
        public boolean isOnMainThread() {
            return Thread.currentThread() == mainThread;
        }
    }
}
