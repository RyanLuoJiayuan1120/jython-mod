package net.luojiayuan.jython.mod.platform;

import java.io.InputStream;
import java.nio.file.Path;
import java.util.List;
import net.luojiayuan.jython.mod.builder.GeneratedPack;

/**
 * Loader-specific operations used by common code.
 *
 * <p>A concrete implementation must be registered by the active mod loader
 * entrypoint before any common bootstrap code runs.</p>
 */
public interface PlatformHooks {
    Path getGameDir();

    boolean isDevelopmentEnvironment();

    /**
     * Whether the production runtime uses official (Mojang) class names directly.
     *
     * <p>Fabric remaps production classes to intermediary names, so the shared
     * code must translate Yarn names via the mapping bridge. NeoForge runs on
     * official (Mojang) names at runtime, which on modern versions (1.21.11)
     * already match the Yarn names used by the Python API, so no translation is
     * needed there.</p>
     *
     * @return {@code true} when runtime class names are official Mojang names
     */
    default boolean usesOfficialMappings() {
        return false;
    }

    /**
     * Whether this platform can load the Cloth Config configuration GUI
     * (AutoConfig). Fabric and NeoForge ship Cloth Config; Paper does not,
     * so the shared bootstrap falls back to a plain JSON config file.
     *
     * @return {@code true} when AutoConfig is available
     */
    default boolean supportsConfigGui() {
        return true;
    }

    /**
     * Whether this platform supports Minecraft resource-pack / datapack
     * generation. The generated packs are registered as Fabric built-in packs;
     * Paper does not have a client resource pack system and NeoForge support is
     * still pending, so the default is {@code false}.
     *
     * @return {@code true} when per-module pack generation is supported
     */
    default boolean supportsResourcePacks() {
        return false;
    }

    /**
     * Registers the generated per-module packs with the platform, marking them
     * as required and enabled by default.
     *
     * <p>Fabric implements this with its built-in pack API. A platform without
     * support can leave the default no-op; {@link #supportsResourcePacks()}
     * should then return {@code false}.</p>
     *
     * @param packs generated packs, one per Python module
     */
    default void registerGeneratedPacks(List<GeneratedPack> packs) {
    }

    /**
     * Pack format numbers for the running Minecraft version. Fabric/NeoForge
     * read them from {@code SharedConstants}; the defaults below are the
     * formats of the version this mod targets (1.21.11) and are used by
     * platforms that cannot see Minecraft classes (Paper).
     */
    default int resourcePackFormatMajor() {
        return 75;
    }

    default int resourcePackFormatMinor() {
        return 0;
    }

    default int dataPackFormatMajor() {
        return 94;
    }

    default int dataPackFormatMinor() {
        return 1;
    }

    /**
     * Runs the task on the platform main (game) thread. Implementations should
     * queue the task when called from another thread; the default runs inline,
     * which is only correct for tests or single-threaded platforms.
     */
    default void executeOnMainThread(Runnable task) {
        task.run();
    }

    /** Whether the calling thread is the platform main (game) thread. */
    default boolean isOnMainThread() {
        return true;
    }

    /**
     * Whether another mod (or plugin on Paper) with the given id is present.
     * Used to validate Python module manifest dependencies.
     */
    default boolean isModLoaded(String modId) {
        return true;
    }

    /**
     * Whether the platform can load generated data packs. Fabric/NeoForge
     * register them natively; Paper copies them into each world's
     * {@code datapacks/} folder (applied on the next world load).
     */
    default boolean supportsDataPacks() {
        return supportsResourcePacks();
    }

    /**
     * Returns the mod id used by the active mod loader for this mod.
     *
     * <p>Fabric and NeoForge use different id rules: Fabric accepts {@code jython-mod}
     * while NeoForge requires ids without hyphens, so the id is loader-specific.</p>
     */
    String getModId();

    /**
     * Opens a resource inside the given mod's file.
     *
     * @param modId the mod id
     * @param path  resource path relative to the mod file root
     * @return the resource stream, or {@code null} if it is not present
     */
    InputStream findModResource(String modId, String path);

    /**
     * Platform-native MC helpers exposed to Python as the global {@code McApi}
     * object.
     *
     * <p>The default implementation is the platform-neutral reflective
     * {@link net.luojiayuan.jython.mod.mapping.McApi}, which works on any
     * platform exposing {@code net.minecraft.*} classes (Fabric, NeoForge).
     * Platforms without Minecraft classes (Paper) override this to return
     * {@code null}; scripts then fall back to {@code McReflect} / the Bukkit
     * API.</p>
     */
    default Object createMcApi() {
        return new net.luojiayuan.jython.mod.mapping.McApi();
    }

    final class Holder {
        private Holder() {
        }

        static volatile PlatformHooks INSTANCE;
    }

    static boolean isInitialized() {
        return Holder.INSTANCE != null;
    }

    static void set(PlatformHooks hooks) {
        if (hooks == null) {
            throw new IllegalArgumentException("PlatformHooks must not be null");
        }
        Holder.INSTANCE = hooks;
    }

    static PlatformHooks get() {
        if (Holder.INSTANCE == null) {
            throw new IllegalStateException("PlatformHooks has not been initialized");
        }
        return Holder.INSTANCE;
    }
}
