package net.luojiayuan.jython.mod.platform;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Executor;
import net.neoforged.fml.ModList;
import net.neoforged.fml.loading.FMLLoader;
import net.neoforged.neoforgespi.language.IModFileInfo;

public final class NeoForgePlatformHooks implements PlatformHooks {
    private static final String MOD_ID = "jythonmod";
    private static final org.slf4j.Logger LOGGER =
            org.slf4j.LoggerFactory.getLogger("jythonmod");

    /** Main-thread executors captured from the client / dedicated server lifecycle. */
    private final Queue<Runnable> pendingMainThreadTasks = new ConcurrentLinkedQueue<>();
    private volatile Executor serverExecutor;
    private volatile Thread serverThread;
    private volatile Executor clientExecutor;

    @Override
    public Path getGameDir() {
        return FMLLoader.getCurrent().getGameDir();
    }

    @Override
    public boolean isDevelopmentEnvironment() {
        return !FMLLoader.getCurrent().isProduction();
    }

    @Override
    public boolean usesOfficialMappings() {
        return true;
    }

    @Override
    public boolean supportsResourcePacks() {
        return true;
    }

    @Override
    public boolean supportsDataPacks() {
        return true;
    }

    @Override
    public void registerGeneratedPacks(java.util.List<net.luojiayuan.jython.mod.builder.GeneratedPack> packs) {
        // Packs are registered lazily by NeoForgePackFinder on AddPackFindersEvent,
        // which fires after Loader built them (RegisterEvent phase).
    }

    @Override
    public int resourcePackFormatMajor() {
        return net.minecraft.SharedConstants.getCurrentVersion()
                .packVersion(net.minecraft.server.packs.PackType.CLIENT_RESOURCES).major();
    }

    @Override
    public int resourcePackFormatMinor() {
        return net.minecraft.SharedConstants.getCurrentVersion()
                .packVersion(net.minecraft.server.packs.PackType.CLIENT_RESOURCES).minor();
    }

    @Override
    public int dataPackFormatMajor() {
        return net.minecraft.SharedConstants.getCurrentVersion()
                .packVersion(net.minecraft.server.packs.PackType.SERVER_DATA).major();
    }

    @Override
    public int dataPackFormatMinor() {
        return net.minecraft.SharedConstants.getCurrentVersion()
                .packVersion(net.minecraft.server.packs.PackType.SERVER_DATA).minor();
    }

    @Override
    public boolean isModLoaded(String modId) {
        return ModList.get().isLoaded(modId);
    }

    /** Captures the dedicated/integrated server thread. */
    public void installServerThread(Executor executor) {
        this.serverExecutor = executor;
        this.serverThread = Thread.currentThread();
        drainPendingMainThreadTasks();
    }

    /**
     * Captures the client (render) thread. The client jars are not part of this
     * source set's compile classpath, so the executor is built reflectively.
     */
    public void installClientThread() {
        this.clientExecutor = task -> {
            try {
                Class<?> minecraft = Class.forName("net.minecraft.client.Minecraft");
                Object instance = minecraft.getMethod("getInstance").invoke(null);
                minecraft.getMethod("execute", Runnable.class).invoke(instance, task);
            } catch (Throwable t) {
                LOGGER.error("Failed to dispatch a client main-thread task: {}", t.toString());
            }
        };
        drainPendingMainThreadTasks();
    }

    private Executor activeExecutor() {
        return serverExecutor != null ? serverExecutor : clientExecutor;
    }

    private Thread activeThread() {
        return serverThread;
    }

    private void drainPendingMainThreadTasks() {
        Executor executor = activeExecutor();
        if (executor == null) {
            return;
        }
        Runnable task;
        while ((task = pendingMainThreadTasks.poll()) != null) {
            try {
                executor.execute(task);
            } catch (Throwable t) {
                LOGGER.error("Failed to dispatch a pending main-thread task: {}", t.toString());
            }
        }
    }

    @Override
    public void executeOnMainThread(Runnable task) {
        if (task == null) {
            return;
        }
        if (Thread.currentThread() == activeThread()) {
            task.run();
            return;
        }
        Executor executor = activeExecutor();
        if (executor != null) {
            executor.execute(task);
        } else {
            pendingMainThreadTasks.add(task);
        }
    }

    @Override
    public boolean isOnMainThread() {
        Thread server = serverThread;
        if (server != null) {
            return Thread.currentThread() == server;
        }
        if (clientExecutor != null) {
            // The client main thread is the render thread; FMLClientSetupEvent
            // may run on a different thread, so ask Minecraft directly.
            try {
                Class<?> minecraft = Class.forName("net.minecraft.client.Minecraft");
                Object instance = minecraft.getMethod("getInstance").invoke(null);
                return (Boolean) minecraft.getMethod("isSameThread").invoke(instance);
            } catch (Throwable t) {
                return false;
            }
        }
        return false;
    }

    @Override
    public String getModId() {
        return MOD_ID;
    }

    @Override
    public InputStream findModResource(String modId, String path) {
        IModFileInfo info = ModList.get().getModFileById(modId);
        if (info == null) {
            return null;
        }
        try {
            return info.getFile().getContents().openFile(path);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
