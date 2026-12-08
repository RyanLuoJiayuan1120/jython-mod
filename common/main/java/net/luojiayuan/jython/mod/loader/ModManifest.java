package net.luojiayuan.jython.mod.loader;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Parsed {@code config.json} of a Python module ZIP (the module manifest).
 *
 * <p>Schema (all fields optional):</p>
 * <pre>{@code
 * {
 *   "name": "My Mod",
 *   "version": "1.0.0",
 *   "description": "One-line summary",
 *   "authors": ["Alice", "Bob"],
 *   "links": { "homepage": "...", "source": "...", "issues": "..." },
 *   "dependencies": {
 *     "java":   ["fabric-api", "cloth-config"],
 *     "python": ["requests", "termcolor"]
 *   }
 * }
 * }</pre>
 *
 * <p>Backwards compatibility: a legacy {@code "dependencies": ["a", "b"]} array
 * is treated as the Python package list (that was the only dependency kind
 * before the manifest was extended).</p>
 */
public final class ModManifest {

    public final String name;
    public final String version;
    public final String description;
    public final List<String> authors;
    public final Map<String, String> links;
    public final List<String> javaDependencies;
    public final List<String> pythonDependencies;

    private ModManifest(String name, String version, String description,
                        List<String> authors, Map<String, String> links,
                        List<String> javaDependencies, List<String> pythonDependencies) {
        this.name = name;
        this.version = version;
        this.description = description;
        this.authors = authors;
        this.links = links;
        this.javaDependencies = javaDependencies;
        this.pythonDependencies = pythonDependencies;
    }

    public static ModManifest empty() {
        return new ModManifest(null, null, null,
                List.of(), Map.of(), List.of(), List.of());
    }

    /** Human readable name, falling back to the given module file name. */
    public String displayName(String fallback) {
        return name == null || name.isBlank() ? fallback : name;
    }

    /**
     * Parses a manifest. Invalid or missing JSON yields an empty manifest
     * instead of failing the whole module load; the loader logs the problem.
     */
    public static ModManifest parse(String json) {
        if (json == null || json.isBlank()) {
            return empty();
        }
        try {
            JsonElement root = JsonParser.parseString(json);
            if (!root.isJsonObject()) {
                return empty();
            }
            JsonObject object = root.getAsJsonObject();

            String name = string(object, "name");
            String version = string(object, "version");
            String description = string(object, "description");

            List<String> authors = new ArrayList<>();
            JsonElement authorsEl = object.get("authors");
            if (authorsEl != null) {
                if (authorsEl.isJsonArray()) {
                    for (JsonElement element : authorsEl.getAsJsonArray()) {
                        String value = asString(element);
                        if (value != null && !value.isBlank()) {
                            authors.add(value);
                        }
                    }
                } else {
                    String value = asString(authorsEl);
                    if (value != null && !value.isBlank()) {
                        authors.add(value);
                    }
                }
            }

            Map<String, String> links = new LinkedHashMap<>();
            JsonElement linksEl = object.get("links");
            if (linksEl != null && linksEl.isJsonObject()) {
                for (Map.Entry<String, JsonElement> entry : linksEl.getAsJsonObject().entrySet()) {
                    String value = asString(entry.getValue());
                    if (value != null && !value.isBlank()) {
                        links.put(entry.getKey(), value);
                    }
                }
            }
            // Tolerate a flat "homepage"/"source"/"issues" layout too.
            for (String key : new String[]{"homepage", "source", "issues"}) {
                if (!links.containsKey(key)) {
                    String value = string(object, key);
                    if (value != null && !value.isBlank()) {
                        links.put(key, value);
                    }
                }
            }

            List<String> javaDependencies = new ArrayList<>();
            List<String> pythonDependencies = new ArrayList<>();
            JsonElement depsEl = object.get("dependencies");
            if (depsEl != null) {
                if (depsEl.isJsonArray()) {
                    // Legacy: a plain array listed Python packages.
                    addStrings(depsEl.getAsJsonArray(), pythonDependencies);
                } else if (depsEl.isJsonObject()) {
                    JsonObject deps = depsEl.getAsJsonObject();
                    JsonElement javaEl = deps.get("java");
                    if (javaEl instanceof JsonArray array) {
                        addStrings(array, javaDependencies);
                    }
                    JsonElement pythonEl = deps.get("python");
                    if (pythonEl instanceof JsonArray array) {
                        addStrings(array, pythonDependencies);
                    }
                }
            }

            return new ModManifest(
                    blankToNull(name),
                    blankToNull(version),
                    blankToNull(description),
                    List.copyOf(authors),
                    Map.copyOf(links),
                    List.copyOf(javaDependencies),
                    List.copyOf(pythonDependencies)
            );
        } catch (Exception e) {
            return empty();
        }
    }

    private static void addStrings(JsonArray array, List<String> target) {
        for (JsonElement element : array) {
            String value = asString(element);
            if (value != null && !value.isBlank()) {
                target.add(value);
            }
        }
    }

    private static String string(JsonObject object, String key) {
        return object.has(key) ? asString(object.get(key)) : null;
    }

    private static String asString(JsonElement element) {
        if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isString()) {
            return null;
        }
        return element.getAsString();
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }
}
