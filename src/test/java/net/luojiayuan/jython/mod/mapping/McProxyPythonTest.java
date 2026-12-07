package net.luojiayuan.jython.mod.mapping;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.nio.file.Paths;

import org.graalvm.polyglot.Context;
import org.graalvm.polyglot.Value;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;

import net.luojiayuan.jython.mod.platform.PlatformHooks;

/**
 * B+ tests for the Python object proxy ({@code mc_proxy.py}).
 *
 * <p>No Minecraft is required: a dev {@link PlatformHooks} makes
 * {@link McReflect} resolve names directly, and the fixture classes stand in
 * for MC objects (the wrap-prefix predicate is pointed at their package).</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class McProxyPythonTest {

    /** Stand-in for a Minecraft object: methods + instance fields. */
    public static class Fixture {
        public int value = 7;
        public String label = "fixture";

        public String greet(String name) {
            return "hi " + name;
        }

        public Fixture self() {
            return this;
        }

        public int add(int a, int b) {
            return a + b;
        }
    }

    /** Has both a field and a method with the same name (method must win). */
    public static class FieldAndMethod {
        public int mixed = 1;

        public int mixed() {
            return 2;
        }
    }

    /** Fake McApi whose methods return objects that should be wrapped. */
    public static class FakeMcApi {
        public Fixture playerOf(Object source) {
            return new Fixture();
        }

        public String text() {
            return "ok";
        }
    }

    private static final String PREFIX = "net.luojiayuan.jython.mod.mapping.McProxyPythonTest";

    private Context context;
    private Fixture fixture;

    @BeforeAll
    void setUp() throws Exception {
        PlatformHooks.set(new PlatformHooks() {
            @Override
            public Path getGameDir() {
                return Paths.get(".");
            }

            @Override
            public boolean isDevelopmentEnvironment() {
                return true;
            }

            @Override
            public String getModId() {
                return "jython-mod";
            }

            @Override
            public InputStream findModResource(String modId, String path) {
                return null;
            }
        });

        context = Context.newBuilder("python")
                .allowAllAccess(true)
                .hostClassLoader(getClass().getClassLoader())
                .build();

        loadModule("mc_proxy", "/assets/jython-mod/jython/mc_proxy.py");
        context.eval("python", "import mc_proxy; mc_proxy.set_wrap_prefixes(('" + PREFIX + "',))");

        fixture = new Fixture();
        fixture.value = 7;
        context.getBindings("python").putMember("FIXTURE", fixture);
        context.getBindings("python").putMember("FIELD_AND_METHOD", new FieldAndMethod());
        context.getBindings("python").putMember("FAKE_API", new FakeMcApi());
    }

    @AfterAll
    void tearDown() {
        if (context != null) {
            context.close();
        }
    }

    @Test
    void wrapsMcObjectsAndCallsMethods() {
        Value result = context.eval("python",
                "import mc_proxy\n"
                        + "p = mc_proxy.wrap(FIXTURE)\n"
                        + "assert isinstance(p, mc_proxy.McObjectProxy)\n"
                        + "p.greet('bob')");
        assertEquals("hi bob", result.asString());
    }

    @Test
    void chainsProxyThroughReturnValues() {
        Value result = context.eval("python",
                "import mc_proxy\n"
                        + "p = mc_proxy.wrap(FIXTURE)\n"
                        + "child = p.self()\n"
                        + "assert isinstance(child, mc_proxy.McObjectProxy)\n"
                        + "child.value");
        assertEquals(7, result.asInt());
    }

    @Test
    void readsAndWritesInstanceFields() {
        assertEquals(7, context.eval("python",
                "import mc_proxy\n"
                        + "p = mc_proxy.wrap(FIXTURE)\n"
                        + "p.value").asInt());

        context.eval("python", "p.value = 42");
        assertEquals(42, fixture.value, "field write must reach the Java object");
        assertEquals(42, context.eval("python",
                "import mc_proxy\n"
                        + "mc_proxy.wrap(FIXTURE).value").asInt());
    }

    @Test
    void prefersMethodsOverFields() {
        Value isCallable = context.eval("python",
                "import mc_proxy\n"
                        + "callable(mc_proxy.wrap(FIELD_AND_METHOD).mixed)");
        assertTrue(isCallable.asBoolean(), "method must win over same-named field");
        assertEquals(2, context.eval("python",
                "import mc_proxy\n"
                        + "mc_proxy.wrap(FIELD_AND_METHOD).mixed()").asInt());
    }

    @Test
    void unwrapReturnsTheJavaObject() {
        Value raw = context.eval("python", "import mc_proxy; mc_proxy.wrap(FIXTURE).unwrap()");
        assertTrue(raw.isHostObject());
        assertSame(fixture, raw.asHostObject());
    }

    @Test
    void wrapIsIdempotent() {
        Value same = context.eval("python",
                "import mc_proxy\n"
                        + "p = mc_proxy.wrap(FIXTURE)\n"
                        + "mc_proxy.wrap(p) is p");
        assertTrue(same.asBoolean());
    }

    @Test
    void reflectShimWrapsCallAndInvokeResults() {
        Value wrapped = context.eval("python",
                "import mc_proxy\n"
                        + "from mc_proxy import McReflectShim\n"
                        + "isinstance(McReflectShim.call('" + PREFIX + "$Fixture', '<init>', None), mc_proxy.McObjectProxy)");
        assertTrue(wrapped.asBoolean(), "McReflectShim.call must wrap returned MC objects");

        Value invoked = context.eval("python",
                "import mc_proxy\n"
                        + "from mc_proxy import McReflectShim\n"
                        + "isinstance(McReflectShim.invoke(FIXTURE, 'self'), mc_proxy.McObjectProxy)");
        assertTrue(invoked.asBoolean(), "McReflectShim.invoke must wrap returned MC objects");
    }

    @Test
    void mcApiShimWrapsReturnValues() {
        Value wrapped = context.eval("python",
                "import mc_proxy\n"
                        + "api = mc_proxy.McApiShim(FAKE_API)\n"
                        + "isinstance(api.playerOf(None), mc_proxy.McObjectProxy)");
        assertTrue(wrapped.asBoolean(), "McApiShim must wrap MC objects returned by McApi");

        Value text = context.eval("python",
                "import mc_proxy\n"
                        + "mc_proxy.McApiShim(FAKE_API).text()");
        assertEquals("ok", text.asString());
    }

    @Test
    void importHookResolvesMcReflectToShim() throws Exception {
        try (InputStream is = getClass().getResourceAsStream("/assets/jython-mod/jython/zipimporter.py")) {
            assertNotNull(is, "zipimporter.py not on test classpath");
            context.eval("python", new String(is.readAllBytes(), StandardCharsets.UTF_8));
        }
        Value ok = context.eval("python",
                "from net.luojiayuan.jython.mod.mapping import McReflect\n"
                        + "hasattr(McReflect, 'wrap') and hasattr(McReflect, 'invoke') and McReflect.runtimeClassName(FIXTURE).startswith('" + PREFIX + "')");
        assertTrue(ok.asBoolean(), "import hook must expose the McReflect shim");
    }

    @Test
    void nonMcObjectsStayRaw() {
        Value raw = context.eval("python",
                "import mc_proxy\n"
                        + "import java\n"
                        + "s = java.type('java.lang.String')('hello')\n"
                        + "mc_proxy.wrap(s) is s");
        assertTrue(raw.asBoolean(), "non-MC objects must not be wrapped");
    }

    private void loadModule(String name, String resource) throws Exception {
        try (InputStream is = getClass().getResourceAsStream(resource)) {
            assertNotNull(is, resource + " not on test classpath");
            String code = new String(is.readAllBytes(), StandardCharsets.UTF_8);
            Value module = context.eval("python", "import types; types.ModuleType('" + name + "')");
            Value toStr = context.eval("python", "str");
            Value pyCode = toStr.execute(code);
            Value exec = context.eval("python", "exec");
            exec.execute(pyCode, module.getMember("__dict__"));
            context.getBindings("python").putMember("__loaded_module", module);
            context.eval("python",
                    "import sys; sys.modules['" + name + "'] = __loaded_module");
        }
    }
}
