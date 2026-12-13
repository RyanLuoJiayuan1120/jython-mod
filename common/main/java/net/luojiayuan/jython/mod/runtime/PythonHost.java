package net.luojiayuan.jython.mod.runtime;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import org.graalvm.polyglot.Context;
import org.graalvm.polyglot.PolyglotException;
import org.graalvm.polyglot.Value;
import org.slf4j.Logger;

/**
 * A single long-lived GraalPy context owned by a caller-supplied id (for example
 * one datapack namespace).
 *
 * <p>This class is the public surface that other mods use to run Python code on
 * the runtime bundled with jython-mod. The implementation stays in jython-mod;
 * callers compile against this class and the class is provided at runtime by the
 * installed jython-mod jar.</p>
 */
public final class PythonHost implements AutoCloseable {

    private final String id;
    private final Logger logger;
    private final Context context;
    private final Value bindings;
    private volatile boolean closed;

    PythonHost(PythonHostOptions options) {
        this.id = options.id();
        this.logger = options.logger();

        if (System.getProperty("python.home") == null) {
            System.setProperty("python.home", options.pythonHome());
        }
        if (System.getProperty("python.path") == null) {
            System.setProperty("python.path", "");
        }

        Context.Builder builder = Context.newBuilder("python")
                .allowAllAccess(options.allowAllAccess());
        ClassLoader loader = options.hostClassLoader() != null
                ? options.hostClassLoader()
                : PythonHost.class.getClassLoader();
        if (loader != null) {
            builder.hostClassLoader(loader);
        }
        this.context = builder.build();

        Value sysModule = context.eval("python", "import sys; sys");
        Value sysPath = sysModule.getMember("path");
        for (String path : options.extraPaths()) {
            appendPath(sysPath, path);
        }

        this.bindings = context.getBindings("python");
        options.globals().forEach(bindings::putMember);
    }

    public String id() {
        return id;
    }

    public Logger logger() {
        return logger;
    }

    public boolean isClosed() {
        return closed;
    }

    /** Escape hatch for advanced users; prefer the wrapper methods below. */
    public Context context() {
        ensureOpen();
        return context;
    }

    /** Escape hatch for advanced users; prefer the wrapper methods below. */
    public Value bindings() {
        ensureOpen();
        return bindings;
    }

    public void putGlobal(String name, Object value) {
        ensureOpen();
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("global name must not be null or blank");
        }
        bindings.putMember(name, value);
    }

    public void removeGlobal(String name) {
        ensureOpen();
        if (bindings.hasMember(name)) {
            bindings.removeMember(name);
        }
    }

    /** Adds an entry to the Python sys.path. */
    public void appendPath(String path) {
        ensureOpen();
        try {
            Value sysModule = context.eval("python", "import sys; sys");
            appendPath(sysModule.getMember("path"), path);
        } catch (PolyglotException e) {
            throw wrap("appendPath(" + path + ")", e);
        }
    }

    private static void appendPath(Value sysPath, String path) {
        if (path == null || path.isBlank()) {
            return;
        }
        sysPath.getMember("append").executeVoid(path);
    }

    /** Evaluates Python source and returns the result as an opaque polyglot value. */
    public Object eval(String code) {
        ensureOpen();
        if (code == null) {
            throw new IllegalArgumentException("code must not be null");
        }
        try {
            return context.eval("python", code);
        } catch (PolyglotException e) {
            throw wrap("eval", e);
        }
    }

    /** Calls a global Python function by name. */
    public Object callGlobal(String functionName, Object... args) {
        ensureOpen();
        if (functionName == null || functionName.isBlank()) {
            throw new IllegalArgumentException("functionName must not be null or blank");
        }
        Value function = bindings.getMember(functionName);
        if (function == null || !function.canExecute()) {
            throw new PythonRuntimeException("Python global function not found: " + functionName);
        }
        try {
            return function.execute(args == null ? new Object[0] : args);
        } catch (PolyglotException e) {
            throw wrap("callGlobal(" + functionName + ")", e);
        }
    }

    /** Invokes a Python callable previously obtained from {@link #eval(String)}. */
    public Object invoke(Object callable, Object... args) {
        ensureOpen();
        if (!(callable instanceof Value value) || !value.canExecute()) {
            throw new PythonRuntimeException("Not a Python callable: " + callable);
        }
        try {
            return value.execute(args == null ? new Object[0] : args);
        } catch (PolyglotException e) {
            throw wrap("callback", e);
        }
    }

    public boolean isExecutable(Object callable) {
        return callable instanceof Value value && value.canExecute();
    }

    /** Loads a Python source string as a module and registers it in sys.modules. */
    public void loadModule(String moduleName, String source) {
        ensureOpen();
        if (moduleName == null || moduleName.isBlank()) {
            throw new IllegalArgumentException("moduleName must not be null or blank");
        }
        if (source == null) {
            throw new IllegalArgumentException("source must not be null");
        }
        String safeName = moduleName.replace("\\", "\\\\").replace("'", "\\'");
        try {
            Value module = context.eval("python",
                    "import types; types.ModuleType('" + safeName + "')");
            Value toStr = context.eval("python", "str");
            Value pyCode = toStr.execute(source);
            Value exec = context.eval("python", "exec");
            exec.execute(pyCode, module.getMember("__dict__"));
            bindings.putMember("__jython_runtime_module", module);
            context.eval("python",
                    "import sys; sys.modules['" + safeName + "'] = __jython_runtime_module");
        } catch (PolyglotException e) {
            throw wrap("loadModule(" + moduleName + ")", e);
        }
    }

    /** Loads a UTF-8 encoded Python module from a stream. */
    public void loadModule(String moduleName, InputStream source) {
        if (source == null) {
            throw new IllegalArgumentException("source must not be null");
        }
        try (InputStream in = source) {
            loadModule(moduleName, new String(in.readAllBytes(), StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new PythonRuntimeException("Failed to read Python module: " + moduleName, e);
        }
    }

    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        try {
            context.close();
        } catch (RuntimeException e) {
            logger.warn("Failed to close Python host '{}': {}", id, e.toString());
        }
    }

    private void ensureOpen() {
        if (closed) {
            throw new IllegalStateException("Python host '" + id + "' is already closed");
        }
    }

    private PythonRuntimeException wrap(String action, PolyglotException e) {
        logger.warn("Python host '{}' failed during {}: {}", id, action, e.getMessage());
        return new PythonRuntimeException("Python " + action + " failed: " + e.getMessage(), e);
    }
}
