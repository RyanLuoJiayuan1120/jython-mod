package net.luojiayuan.jython.mod.runtime;

/**
 * Raised when a Python runtime operation fails.
 */
public class PythonRuntimeException extends RuntimeException {

    public PythonRuntimeException(String message) {
        super(message);
    }

    public PythonRuntimeException(String message, Throwable cause) {
        super(message, cause);
    }
}
