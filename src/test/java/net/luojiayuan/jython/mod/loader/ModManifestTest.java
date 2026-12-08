package net.luojiayuan.jython.mod.loader;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class ModManifestTest {

    @Test
    void parsesFullManifest() {
        ModManifest manifest = ModManifest.parse("""
                {
                  "name": "Economy",
                  "version": "1.2.0",
                  "description": "Money and trades",
                  "authors": ["Alice", "Bob"],
                  "links": {"homepage": "https://example.com", "source": "https://github.com/a/b"},
                  "dependencies": {"java": ["fabric-api", "cloth-config"], "python": ["termcolor"]}
                }
                """);

        assertEquals("Economy", manifest.name);
        assertEquals("1.2.0", manifest.version);
        assertEquals("Money and trades", manifest.description);
        assertEquals(2, manifest.authors.size());
        assertEquals("https://example.com", manifest.links.get("homepage"));
        assertEquals(2, manifest.javaDependencies.size());
        assertEquals("fabric-api", manifest.javaDependencies.get(0));
        assertEquals(1, manifest.pythonDependencies.size());
        assertEquals("termcolor", manifest.pythonDependencies.get(0));
    }

    @Test
    void treatsLegacyArrayAsPythonDependencies() {
        ModManifest manifest = ModManifest.parse("""
                {"name": "Legacy", "dependencies": ["requests", "termcolor"]}
                """);

        assertEquals("Legacy", manifest.name);
        assertTrue(manifest.javaDependencies.isEmpty());
        assertEquals(2, manifest.pythonDependencies.size());
        assertEquals("requests", manifest.pythonDependencies.get(0));
    }

    @Test
    void acceptsSingleAuthorAndFlatLinks() {
        ModManifest manifest = ModManifest.parse("""
                {"name": "X", "authors": "Alice", "homepage": "https://example.com",
                 "source": "https://github.com/x", "issues": "https://github.com/x/issues"}
                """);

        assertEquals(1, manifest.authors.size());
        assertEquals("Alice", manifest.authors.get(0));
        assertEquals("https://example.com", manifest.links.get("homepage"));
        assertEquals("https://github.com/x", manifest.links.get("source"));
        assertEquals("https://github.com/x/issues", manifest.links.get("issues"));
    }

    @Test
    void missingOrInvalidJsonYieldsEmptyManifest() {
        assertNull(ModManifest.parse("").name);
        assertNull(ModManifest.parse(null).name);
        assertNull(ModManifest.parse("not json").name);
        assertTrue(ModManifest.empty().javaDependencies.isEmpty());
    }

    @Test
    void displayNameFallsBackToFileName() {
        assertEquals("file", ModManifest.empty().displayName("file"));
        assertEquals("Real", ModManifest.parse("{\"name\":\"Real\"}").displayName("file"));
    }
}
