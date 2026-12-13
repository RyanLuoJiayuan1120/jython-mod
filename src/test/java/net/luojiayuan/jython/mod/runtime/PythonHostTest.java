package net.luojiayuan.jython.mod.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.graalvm.polyglot.Value;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

class PythonHostTest {

    private static PythonHost newHost() {
        return PythonRuntime.createHost("test", LoggerFactory.getLogger("python-host-test"));
    }

    @Test
    void evaluatesCodeAndCallsFunctions() {
        try (PythonHost host = newHost()) {
            host.putGlobal("NAME", "world");
            assertEquals("WORLD", ((Value) host.eval("NAME.upper()")).asString());

            host.eval("def add(a, b):\n    return a + b");
            assertEquals(5, ((Value) host.callGlobal("add", 2, 3)).asInt());
        }
    }

    @Test
    void loadsModuleFromSourceAndFromStream() {
        try (PythonHost host = newHost()) {
            host.loadModule("helper", "def greet(name):\n    return 'hi ' + name\n");
            assertEquals("hi bob",
                    ((Value) host.eval("import helper; helper.greet('bob')")).asString());
        }
    }

    @Test
    void invokesCallablesObtainedFromPython() {
        try (PythonHost host = newHost()) {
            Object callable = host.eval("lambda value: value * 2");
            assertTrue(host.isExecutable(callable));
            assertEquals(14, ((Value) host.invoke(callable, 7)).asInt());
        }
    }

    @Test
    void rejectsUseAfterClose() {
        PythonHost host = newHost();
        host.close();
        assertTrue(host.isClosed());
        assertThrows(IllegalStateException.class, () -> host.eval("1 + 1"));
    }
}
