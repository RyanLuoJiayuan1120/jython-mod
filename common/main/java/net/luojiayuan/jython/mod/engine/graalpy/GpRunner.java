package net.luojiayuan.jython.mod.engine.graalpy;

import java.io.File;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import org.graalvm.polyglot.*;

import net.luojiayuan.jython.mod.PythonLogger;
import net.luojiayuan.jython.mod.api.JythonModApi;
import net.luojiayuan.jython.mod.platform.PlatformHooks;
import net.luojiayuan.jython.mod.engine.RunnerMain;
import org.slf4j.Logger;

public class GpRunner extends RunnerMain {
    private Context context;
    private Value pythonBindings;
    private final Logger logger;

    public GpRunner(String env_type, String Mod, Logger logger, String gameDir,
                    String modulePackagesPath, String sharedPackagesPath, String moduleId) {
        this.logger = logger;
        this.context = Context.newBuilder("python")
                .allowAllAccess(true)
                // Ensure host classes are visible to java.type()/imports:
                // the default host class loader (thread context class loader,
                // e.g. the Paper server loader) cannot see plugin/mod classes
                // loaded by a dedicated class loader (PluginClassLoader).
                // This loader's parent chain still covers java.*, org.bukkit.*
                // and the game's own classes.
                .hostClassLoader(GpRunner.class.getClassLoader())
                .build();

        // 设置 Python 路径（与 GpIniter 保持一致）
        Value sysModule = context.eval("python", "import sys; sys");
        Value syspath = sysModule.getMember("path");
        syspath.getMember("append").executeVoid("Lib");
        syspath.getMember("append").executeVoid("/assets/jython-mod/jython");

        // Python 包隔离：先加本模块私有的 Lib/ 目录，再加全局共享目录。
        // 同一模块的依赖不会被其它模块覆盖（sys.path 中靠前的目录优先）。
        appendPackagesPath(syspath, modulePackagesPath, true);
        appendPackagesPath(syspath, sharedPackagesPath, false);

        this.pythonBindings = context.getBindings("python");
        
        pythonBindings.putMember("LOGGER", new PythonLogger(logger));
        pythonBindings.putMember("ENV_TYPE", env_type);
        pythonBindings.putMember("GAME_DIR", gameDir);
        pythonBindings.putMember("Script", Mod);
        // Java-side scheduler (no Python threading): background/main-thread/tick tasks.
        pythonBindings.putMember("scheduler",
                net.luojiayuan.jython.mod.threading.ThreadScheduler.forModule(moduleId, logger));
        // 对外 API 注册表（只读活视图）：Java 模组注册 -> Python 脚本读取。
        // 脚本侧经 zipimporter 包装为 ApiView / jython_api 导入钩子。
        pythonBindings.putMember("API", JythonModApi.readOnlyView());
        try {
            Object mcApi = PlatformHooks.get().createMcApi();
            if (mcApi != null) {
                pythonBindings.putMember("McApi", mcApi);
            }
        } catch (Throwable t) {
            logger.warn("Could not expose McApi: {}", t.toString());
        }
    }

    private void appendPackagesPath(Value syspath, String path, boolean create) {
        if (path == null || path.isEmpty()) {
            return;
        }
        File dir = new File(path);
        if (!dir.exists()) {
            if (create && dir.mkdirs()) {
                logger.debug("Created python packages directory: {}", path);
            } else if (create) {
                logger.warn("Failed to create python packages directory: {}", path);
            }
        }
        syspath.getMember("append").executeVoid(path);
    }

    public void runScript(InputStream script) {
        try {
            String code = new String(script.readAllBytes(), StandardCharsets.UTF_8);
            context.eval("python", code);
        } catch (Exception e) {
            logger.error("Error running script", e);
        }
    }

    /**
     * Loads a Python module from a classpath resource and registers it in
     * {@code sys.modules}, so scripts (and the import hooks) can
     * {@code import} it. Used for the bundled runtime helpers such as
     * {@code mc_proxy}.
     */
    public void loadModule(String name, InputStream source) {
        if (source == null) {
            logger.warn("Python module resource not found: {}", name);
            return;
        }
        try {
            String code = new String(source.readAllBytes(), StandardCharsets.UTF_8);
            String safeName = name.replace("\\", "\\\\").replace("'", "\\'");
            Value module = context.eval("python", "import types; types.ModuleType('" + safeName + "')");
            // Convert the Java string into a real Python str so exec() accepts it.
            Value toStr = context.eval("python", "str");
            Value pyCode = toStr.execute(code);
            Value exec = context.eval("python", "exec");
            exec.execute(pyCode, module.getMember("__dict__"));
            // Register through the Python dict (Value.putMember cannot write
            // script-dict keys such as sys.modules entries).
            pythonBindings.putMember("__jython_loaded_module", module);
            context.eval("python",
                    "import sys; sys.modules['" + safeName + "'] = __jython_loaded_module");
        } catch (Exception e) {
            logger.error("Error loading Python module {}: {}", name, e.toString());
        }
    }

    public void exec(String code) {
        context.eval("python", code);
    }

    public void close() {
        context.close();
    }
}
