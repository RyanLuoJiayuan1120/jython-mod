# Mod manifest (config.json)

The `config.json` in the root of a Python module ZIP is the **mod manifest**: it declares the name, version, description, related links, and Java mod / Python package dependencies. All fields are optional; when missing, the file name / empty values are used as fallbacks.

```json
{
  "name": "Economy",
  "version": "1.2.0",
  "description": "金币、商店与交易",
  "authors": ["Alice", "Bob"],
  "links": {
    "homepage": "https://example.com/economy",
    "source": "https://github.com/example/economy",
    "issues": "https://github.com/example/economy/issues"
  },
  "dependencies": {
    "java": ["fabric-api", "cloth-config"],
    "python": ["requests", "termcolor"]
  }
}
```

## Fields

| Field | Type | Description |
|---|---|---|
| `name` | string | Display name; also used as the fallback for logs and the generated pack id |
| `version` | string | Version number (display/log only, no semantic validation) |
| `description` | string | One-line description |
| `authors` | string or string[] | Author list |
| `links` | object | Related links; common keys: `homepage`, `source`, `issues` (any custom key is also accepted) |
| `dependencies.java` | string[] | Java mod IDs this mod depends on (plugin names on Paper) |
| `dependencies.python` | string[] | Python package names this mod depends on (version constraints allowed, e.g. `requests>=2.31`) |

Writing `homepage` / `source` / `issues` directly on the root object is also supported (compatibility form).

## Dependency validation rules

When each module is loaded at startup:

1. **Java dependencies**: the platform's `isModLoaded(id)` is called for each one (Fabric: `FabricLoader`; NeoForge: `ModList`; Paper: `PluginManager`).
   - Missing → **the module is skipped** (`ERROR` log), consistent with the mod loader's `depends` semantics.
2. **Python dependencies**: the package directory or `<package-name>.py` is looked up in the module's own isolated directory `{gamedir}/jython-mod/packages/<module-id>/`; if not found, the shared directory is checked (`pythonPackagesPath`, default `{gamedir}/graalpy/Lib`).
   - Missing → **a warning is logged but execution continues** (for compatibility with older/globally installed packages).

> Version constraints in dependency names (`>=`, `==`, etc.) are documentation only; they are not resolved or installed at runtime.

## Old format compatibility

Older versions only had `"dependencies": ["requests", "termcolor"]` (a plain array). That form is still valid: the array is treated as a **Python package list**; Java dependencies require the object form.

## Log example

```
Module "Economy" v1.2.0 — 金币、商店与交易
  authors: Alice, Bob
  links: {homepage=https://example.com/economy, source=https://github.com/example/economy}
  dependencies: java=[fabric-api, cloth-config], python=[requests, termcolor]
```

## Related documentation

- [Module structure](module.md) — ZIP layout and entries
- [Third-party Python packages](packages.md) — package isolation and bundling
