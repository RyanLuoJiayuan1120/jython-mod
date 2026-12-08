package net.luojiayuan.jython.mod.platform;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;
import net.luojiayuan.jython.mod.builder.GeneratedPack;
import org.bukkit.World;
import org.bukkit.plugin.java.JavaPlugin;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Paper (Bukkit) implementation of {@link PlatformHooks}.
 *
 * <p>Paper is a server-only plugin platform. The game directory is the server
 * root, mod resources are read from the plugin's own classloader (the fat jar),
 * and the runtime uses official Mojang class names — but only {@code org.bukkit.*}
 * is visible to plugins, so Python mods target the Bukkit API.</p>
 */
public final class PaperPlatformHooks implements PlatformHooks {
    private static final Logger LOGGER = LoggerFactory.getLogger("jython-mod-paper");
    private final JavaPlugin plugin;

    public PaperPlatformHooks(JavaPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public Path getGameDir() {
        // Server root directory (where plugins/, world/, config/ live).
        // Fall back to the plugin data folder's parent chain when needed.
        try {
            // World container is relative to the server working directory on
            // Paper; normalize it so path comparisons (startsWith) work.
            return plugin.getServer().getWorldContainer().toPath().toAbsolutePath().normalize();
        } catch (Exception e) {
            return plugin.getDataFolder().getParentFile().getParentFile().toPath()
                    .toAbsolutePath().normalize();
        }
    }

    @Override
    public boolean isDevelopmentEnvironment() {
        return false;
    }

    @Override
    public boolean usesOfficialMappings() {
        // Paper runs official (Mojang) class names; Bukkit API needs no mapping.
        return true;
    }

    @Override
    public String getModId() {
        return "jython-mod";
    }

    @Override
    public boolean supportsConfigGui() {
        return false;
    }

    @Override
    public boolean supportsResourcePacks() {
        // Paper is a server: there is no client resource-pack system.
        return false;
    }

    @Override
    public boolean supportsDataPacks() {
        // Data packs are copied into each world's datapacks/ folder.
        return true;
    }

    @Override
    public boolean isModLoaded(String modId) {
        return plugin.getServer().getPluginManager().getPlugin(modId) != null;
    }

    @Override
    public void registerGeneratedPacks(List<GeneratedPack> packs) {
        if (packs == null || packs.isEmpty()) {
            return;
        }
        for (World world : plugin.getServer().getWorlds()) {
            Path datapacks = world.getWorldFolder().toPath().resolve("datapacks");
            try {
                Files.createDirectories(datapacks);
                // Remove previously generated packs so deleted modules do not
                // leave stale data packs behind.
                try (Stream<Path> stream = Files.list(datapacks)) {
                    stream.filter(path -> path.getFileName().toString().startsWith("jython-mod-"))
                            .forEach(PaperPlatformHooks::deleteRecursively);
                }
                for (GeneratedPack pack : packs) {
                    if (!pack.hasDataPack()) {
                        continue;
                    }
                    copyRecursively(pack.dataDir(), datapacks.resolve("jython-mod-" + pack.id()));
                    LOGGER.info("Copied data pack '{}' into {}", pack.id(), datapacks);
                }
            } catch (Exception e) {
                LOGGER.error("Failed to copy data packs into {}: {}", datapacks, e.toString());
            }
        }
        LOGGER.info("Data packs are applied when the world is loaded next time.");
    }

    private static void copyRecursively(Path source, Path target) throws IOException {
        try (Stream<Path> stream = Files.walk(source)) {
            for (Path path : stream.toArray(Path[]::new)) {
                Path destination = target.resolve(source.relativize(path).toString());
                if (Files.isDirectory(path)) {
                    Files.createDirectories(destination);
                } else {
                    Files.createDirectories(destination.getParent());
                    Files.copy(path, destination, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                }
            }
        }
    }

    private static void deleteRecursively(Path path) {
        try (Stream<Path> stream = Files.walk(path)) {
            stream.sorted(Comparator.reverseOrder()).forEach(child -> {
                try {
                    Files.deleteIfExists(child);
                } catch (IOException ignored) {
                    // Best effort.
                }
            });
        } catch (IOException ignored) {
            // Best effort.
        }
    }

    @Override
    public Object createMcApi() {
        // Paper plugins cannot see net.minecraft.* classes, so the reflective
        // McApi is unavailable; scripts use org.bukkit.* directly instead.
        return null;
    }

    @Override
    public void executeOnMainThread(Runnable task) {
        if (task == null) {
            return;
        }
        if (plugin.getServer().isPrimaryThread()) {
            task.run();
        } else {
            plugin.getServer().getScheduler().runTask(plugin, task);
        }
    }

    @Override
    public boolean isOnMainThread() {
        return plugin.getServer().isPrimaryThread();
    }

    @Override
    public InputStream findModResource(String modId, String path) {
        InputStream in = plugin.getClass().getClassLoader().getResourceAsStream(path);
        if (in != null) {
            return in;
        }
        return null;
    }
}
