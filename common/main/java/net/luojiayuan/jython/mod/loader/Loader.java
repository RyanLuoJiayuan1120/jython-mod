package net.luojiayuan.jython.mod.loader;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.Vector;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import net.luojiayuan.jython.mod.ModRuntime;
import net.luojiayuan.jython.mod.platform.PlatformHooks;
import net.luojiayuan.jython.mod.utils.GameDirHelper;
import net.luojiayuan.jython.mod.builder.*;
import net.luojiayuan.jython.mod.engine.graalpy.GpRunner;
import net.luojiayuan.jython.mod.engine.RunnerMain;

public class Loader {
    public Vector<File> dirs = new Vector<File>();
    public Vector<String> mods = new Vector<String>();
    /**
     * Keep GraalPy contexts alive for the server lifetime. The upstream loader
     * closes each context immediately after main() — that makes any Python
     * callback registered with a Fabric event invalid ("Context is already
     * closed"). The economy module needs long-lived command/tick listeners, so
     * contexts are retained until process exit.
     */
    private static final Vector<RunnerMain> ACTIVE_RUNNERS = new Vector<RunnerMain>();

    /** Called on server stop so persistent GraalPy contexts do not leak. */
    public static synchronized void closeAll() {
        for (RunnerMain runner : ACTIVE_RUNNERS) {
            try {
                runner.close();
            } catch (Throwable t) {
                ModRuntime.LOGGER.warn("Failed to close Python context: {}", t.toString());
            }
        }
        ACTIVE_RUNNERS.clear();
    }

    private final String gameDir;
    private final String pythonPackagesPath;
    private final Path modulePackagesRoot;

    /** One loadable Python module with its parsed manifest and isolated package dir. */
    private static final class ModEntry {
        final File zip;
        final ModManifest manifest;
        final String id;
        final Path packagesDir;

        ModEntry(File zip, ModManifest manifest, String id, Path packagesDir) {
            this.zip = zip;
            this.manifest = manifest;
            this.id = id;
            this.packagesDir = packagesDir;
        }
    }

    public Loader(String env_type){
        this.gameDir = GameDirHelper.getGameDirPath();
        this.pythonPackagesPath = ModRuntime.CONFIG.pythonPackagesPath.replace("{gamedir}", gameDir);
        // Per-module package isolation: every module gets its own Lib/ directory
        // so two modules can pin different versions of the same Python package.
        this.modulePackagesRoot = Paths.get(gameDir, "jython-mod", "packages")
                .toAbsolutePath().normalize();
        Scanner();
        ModLoader(env_type);
        if (PlatformHooks.get().supportsResourcePacks() || PlatformHooks.get().supportsDataPacks()) {
            try {
                PacksPacker();
            } catch (Exception e) {
                ModRuntime.LOGGER.error(e.toString());
            }
        }
    }

    private void Scanner(){
        String modsPath = ModRuntime.CONFIG.modsPaths;
        String resolvedPath = modsPath.replace("{gamedir}", gameDir);
        String[] resolvedPaths = resolvedPath.split(";"); // NOTE: paths must not contain semicolons
        
        for (String path : resolvedPaths){
            File folder = new File(path);
            if (!folder.exists()) {
                ModRuntime.LOGGER.debug("Creating dir: {}", path);
                try {
                    folder.mkdirs();
                    ModRuntime.LOGGER.debug("Created dir: {}", path);
                } catch (Exception e){
                    ModRuntime.LOGGER.error("Failed to create dir \"{}\": {}", path, e.toString());
                }
            }
            dirs.add(new File(path));
        }
    }

    private void ModLoader(String env_type){
        ensurePythonPackagesDir();

        List<ModEntry> entries = new ArrayList<>();
        Set<String> usedIds = new HashSet<>();
        for (File folder : dirs) {
            try {
                File[] files = folder.listFiles();
                if (files == null) continue;
                for (File file : files) {
                    if (!file.isFile() || !file.getName().toLowerCase(Locale.ROOT).endsWith(".zip")) {
                        continue;
                    }
                    try {
                        ModManifest manifest = readManifest(file);
                        String baseName = stripZipSuffix(file.getName());
                        String id = uniqueId(manifest.displayName(baseName), usedIds);
                        Path packagesDir = installEmbeddedPackages(file, id);
                        logManifest(file, manifest, id);

                        if (!checkJavaDependencies(file, manifest)) {
                            ModRuntime.LOGGER.error("Skip module \"{}\": missing Java dependencies", file.getName());
                            continue;
                        }
                        checkPythonDependencies(file, manifest, packagesDir);

                        mods.add(file.getAbsolutePath());
                        entries.add(new ModEntry(file, manifest, id, packagesDir));
                    } catch (Exception e){
                        ModRuntime.LOGGER.error("Failed to prepare module \"{}\": {}", file, e.toString());
                    }
                }
            } catch (Exception e) {
                ModRuntime.LOGGER.error("Failed to get dir list: {}", e.toString());
            }
        }

        for (ModEntry entry : entries) {
            try {
                ModRuntime.LOGGER.info("Running mod \"{}\"", entry.zip);
                RunnerMain runner = new GpRunner(
                        env_type,
                        entry.zip.getAbsolutePath(),
                        ModRuntime.LOGGER,
                        gameDir,
                        entry.packagesDir == null ? null : entry.packagesDir.toString(),
                        pythonPackagesPath,
                        entry.id);
                ACTIVE_RUNNERS.add(runner);

                // Load the Python-side object proxy before the import hooks so
                // scripts (and zipimporter) can resolve "McReflect" through it.
                InputStream proxyModule = getClass().getResourceAsStream("/assets/jython-mod/jython/mc_proxy.py");
                ((GpRunner) runner).loadModule("mc_proxy", proxyModule);

                InputStream pythonScript = getClass().getResourceAsStream("/assets/jython-mod/jython/zipimporter.py");
                runner.runScript(pythonScript);
                runner.exec("importer = ModImporter(ENV_TYPE, Script) \n"+
                            "importer.Load()"
                );
                // Intentionally not closed: Python callbacks stay live.
                ModRuntime.LOGGER.info("Successfully ran mod \"{}\"", entry.zip);
            } catch (Exception e) {
                ModRuntime.LOGGER.error("Failed to run mod \"{}\": {}", entry.zip, e.toString(), e);
            }
        }
    }

    private void ensurePythonPackagesDir() {
        File dir = new File(pythonPackagesPath);
        if (!dir.exists()) {
            if (dir.mkdirs()) {
                ModRuntime.LOGGER.debug("Created python packages directory: {}", pythonPackagesPath);
            } else {
                ModRuntime.LOGGER.warn("Failed to create python packages directory: {}", pythonPackagesPath);
            }
        }
    }

    // ------------------------------------------------------------------
    // Manifest handling
    // ------------------------------------------------------------------

    private ModManifest readManifest(File zipFile) {
        try (ZipFile zip = new ZipFile(zipFile)) {
            ZipEntry entry = zip.getEntry("config.json");
            if (entry == null) {
                return ModManifest.empty();
            }
            try (InputStream in = zip.getInputStream(entry)) {
                String json = new String(in.readAllBytes(), StandardCharsets.UTF_8);
                return ModManifest.parse(json);
            }
        } catch (Exception e) {
            ModRuntime.LOGGER.warn("Failed to read manifest from \"{}\": {}", zipFile.getName(), e.toString());
            return ModManifest.empty();
        }
    }

    private void logManifest(File zipFile, ModManifest manifest, String id) {
        String name = manifest.displayName(stripZipSuffix(zipFile.getName()));
        String version = manifest.version == null ? "?" : manifest.version;
        if (manifest.description != null) {
            ModRuntime.LOGGER.info("Module \"{}\" v{} — {}", name, version, manifest.description);
        } else {
            ModRuntime.LOGGER.info("Module \"{}\" v{} (id: {})", name, version, id);
        }
        if (!manifest.authors.isEmpty()) {
            ModRuntime.LOGGER.info("  authors: {}", String.join(", ", manifest.authors));
        }
        if (!manifest.links.isEmpty()) {
            ModRuntime.LOGGER.info("  links: {}", manifest.links);
        }
        ModRuntime.LOGGER.info("  dependencies: java={}, python={}",
                manifest.javaDependencies, manifest.pythonDependencies);
    }

    /** @return {@code false} when a required Java mod/plugin is missing (skip the module). */
    private boolean checkJavaDependencies(File zipFile, ModManifest manifest) {
        boolean ok = true;
        for (String dependency : manifest.javaDependencies) {
            if (!PlatformHooks.get().isModLoaded(dependency)) {
                ModRuntime.LOGGER.error("Module \"{}\" requires Java dependency \"{}\" which is not installed",
                        zipFile.getName(), dependency);
                ok = false;
            }
        }
        return ok;
    }

    private void checkPythonDependencies(File zipFile, ModManifest manifest, Path packagesDir) {
        for (String dependency : manifest.pythonDependencies) {
            if (hasPythonPackage(packagesDir, dependency)) {
                continue;
            }
            Path shared = Paths.get(pythonPackagesPath);
            if (!dependency.equals(pythonPackagesPath) && hasPythonPackage(shared, dependency)) {
                continue;
            }
            ModRuntime.LOGGER.warn("Module \"{}\" declares Python package \"{}\" but it was not found "
                            + "in its Lib/ directory or the shared python packages path",
                    zipFile.getName(), dependency);
        }
    }

    private static boolean hasPythonPackage(Path root, String name) {
        if (root == null || name == null || name.isBlank()) {
            return false;
        }
        // Allow "pkg", "pkg==1.0", "pkg>=1.0", "pkg~=1.0" alike; the version part
        // is documentation for package managers and is not enforced here.
        String bare = name.split("[<>=!~\\s]", 2)[0];
        if (bare.isBlank()) {
            return false;
        }
        return Files.isDirectory(root.resolve(bare.replace('.', '/')))
                || Files.isRegularFile(root.resolve(bare + ".py"));
    }

    /**
     * Extracts the module ZIP's {@code Lib/} tree into its own directory under
     * {@code {gamedir}/jython-mod/packages/<id>/}. The directory is replaced on
     * every start so deleted/updated packages do not linger.
     *
     * @return the module package directory, or {@code null} when the ZIP has no
     *         {@code Lib/} content
     */
    private Path installEmbeddedPackages(File zipFile, String id) {
        Path target = modulePackagesRoot.resolve(id);
        boolean hasPackages = false;
        try (ZipFile zip = new ZipFile(zipFile)) {
            for (ZipEntry entry : zip.stream().toArray(ZipEntry[]::new)) {
                String name = entry.getName();
                if (!name.startsWith("Lib/") || entry.isDirectory()) {
                    continue;
                }
                String relative = name.substring(4); // strip "Lib/"
                if (relative.isEmpty() || relative.contains("../") || relative.startsWith("/")) {
                    continue;
                }
                Path destination = target.resolve(relative).normalize();
                if (!destination.startsWith(target)) {
                    continue;
                }
                Files.createDirectories(destination.getParent());
                try (InputStream in = zip.getInputStream(entry)) {
                    Files.copy(in, destination, StandardCopyOption.REPLACE_EXISTING);
                }
                hasPackages = true;
            }
        } catch (Exception e) {
            ModRuntime.LOGGER.error("Failed to install embedded packages from \"{}\": {}", zipFile.getName(), e.toString());
            return null;
        }

        if (!hasPackages) {
            deleteRecursively(target);
            return null;
        }
        ModRuntime.LOGGER.info("Isolated Python packages for module \"{}\" at {}", zipFile.getName(), target);
        return target;
    }

    private static String stripZipSuffix(String fileName) {
        return fileName.toLowerCase(Locale.ROOT).endsWith(".zip")
                ? fileName.substring(0, fileName.length() - 4)
                : fileName;
    }

    private static String uniqueId(String baseName, Set<String> usedIds) {
        String sanitized = baseName.toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9_.-]", "_")
                .replaceAll("^[_.-]+|[_.-]+$", "");
        if (sanitized.isEmpty()) {
            sanitized = "module";
        }
        if (sanitized.length() > 40) {
            sanitized = sanitized.substring(0, 40);
        }
        String candidate = sanitized;
        int suffix = 2;
        while (!usedIds.add(candidate)) {
            candidate = sanitized + "-" + suffix++;
        }
        return candidate;
    }

    private static void deleteRecursively(Path path) {
        if (path == null || !Files.exists(path)) {
            return;
        }
        try (Stream<Path> walk = Files.walk(path)) {
            walk.sorted(Comparator.reverseOrder()).forEach(child -> {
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

    private void PacksPacker() {
        String[] modPaths = ModRuntime.CONFIG.modsPaths
        .replace("{gamedir}", gameDir)
        .split(";");
        ModPackBuilder.build(modPaths);
    }
}
