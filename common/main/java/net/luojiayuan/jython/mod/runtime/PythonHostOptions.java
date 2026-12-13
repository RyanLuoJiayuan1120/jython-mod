package net.luojiayuan.jython.mod.runtime;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Options for {@link PythonRuntime#createHost(PythonHostOptions)}.
 */
public final class PythonHostOptions {

    private final String id;
    private final Logger logger;
    private final List<String> extraPaths;
    private final Map<String, Object> globals;
    private final ClassLoader hostClassLoader;
    private final boolean allowAllAccess;
    private final String pythonHome;

    private PythonHostOptions(Builder builder) {
        this.id = builder.id;
        this.logger = builder.logger;
        this.extraPaths = List.copyOf(builder.extraPaths);
        this.globals = Map.copyOf(builder.globals);
        this.hostClassLoader = builder.hostClassLoader;
        this.allowAllAccess = builder.allowAllAccess;
        this.pythonHome = builder.pythonHome;
    }

    public static Builder builder(String id) {
        return new Builder(id);
    }

    public String id() {
        return id;
    }

    public Logger logger() {
        return logger;
    }

    public List<String> extraPaths() {
        return extraPaths;
    }

    public Map<String, Object> globals() {
        return globals;
    }

    public ClassLoader hostClassLoader() {
        return hostClassLoader;
    }

    public boolean allowAllAccess() {
        return allowAllAccess;
    }

    public String pythonHome() {
        return pythonHome;
    }

    public static final class Builder {
        private final String id;
        private Logger logger = LoggerFactory.getLogger("jython-mod-runtime");
        private final List<String> extraPaths = new ArrayList<>();
        private final Map<String, Object> globals = new LinkedHashMap<>();
        private ClassLoader hostClassLoader;
        private boolean allowAllAccess = true;
        private String pythonHome = "/";

        private Builder(String id) {
            if (id == null || id.isBlank()) {
                throw new IllegalArgumentException("id must not be null or blank");
            }
            this.id = id;
        }

        public Builder logger(Logger logger) {
            this.logger = Objects.requireNonNull(logger, "logger");
            return this;
        }

        /** Adds an entry to the Python host's sys.path. */
        public Builder addPath(String path) {
            if (path != null && !path.isBlank()) {
                extraPaths.add(path);
            }
            return this;
        }

        /** Injects a global variable into the Python host before any module is loaded. */
        public Builder putGlobal(String name, Object value) {
            if (name == null || name.isBlank()) {
                throw new IllegalArgumentException("global name must not be null or blank");
            }
            globals.put(name, value);
            return this;
        }

        public Builder hostClassLoader(ClassLoader hostClassLoader) {
            this.hostClassLoader = hostClassLoader;
            return this;
        }

        public Builder allowAllAccess(boolean allowAllAccess) {
            this.allowAllAccess = allowAllAccess;
            return this;
        }

        public Builder pythonHome(String pythonHome) {
            this.pythonHome = pythonHome;
            return this;
        }

        public PythonHostOptions build() {
            return new PythonHostOptions(this);
        }
    }
}
