package net.luojiayuan.jython.mod.runtime;

import java.util.Objects;
import org.slf4j.Logger;

/**
 * Entry point of the jython-mod runtime API.
 *
 * <p>Other mods call {@link #createHost(PythonHostOptions)} to obtain a
 * long-lived GraalPy context. The context uses the runtime bundled with the
 * installed jython-mod, so callers must declare a dependency on jython-mod and
 * omit GraalPy from their own jar.</p>
 */
public final class PythonRuntime {

    /** Version of the exposed runtime API; bump when the contract changes. */
    public static final String API_VERSION = "0.1";

    private PythonRuntime() {
    }

    public static PythonHost createHost(PythonHostOptions options) {
        return new PythonHost(Objects.requireNonNull(options, "options"));
    }

    public static PythonHost createHost(String id, Logger logger) {
        return createHost(PythonHostOptions.builder(id).logger(logger).build());
    }
}
