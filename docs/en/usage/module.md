# Module structure

A Python module is a ZIP file. Once placed in the configured `modsPaths` (default `{gamedir}/jymods`), the mod loads it automatically.

## ZIP structure

```
your_mod.zip
├── config.json          # 模组元信息（可选）
├── main.py              # 公共环境入口（必需）
├── client.py            # 客户端入口（可选）
├── server.py            # 服务端入口（可选）
└── Lib/                 # 内置第三方纯 Python 包（可选，加载后按模块隔离）
    ├── requests/
    └── termcolor.py
```

> A folder containing `__init__.py` can also be used instead of a `.py` file.

## Entry conventions

Each entry file must define a `main()` function, which is called automatically on load:

```python
def main():
    LOGGER.info("Hello from Python!")
```

| Entry | Environment | Description |
|------|------|------|
| `main.py` | Common environment | Runs on both sides, required |
| `client.py` | Client environment | Runs on the client only (Fabric / NeoForge) |
| `server.py` | Server environment | Runs on the server only |

> **The Paper platform has no client environment**: only `main.py` and `server.py` are executed, and `client.py` is skipped. See [platforms/paper.md](../platforms/paper.md).

## Available variables

The following variables are injected when a script runs:

| Variable | Type | Description |
|------|------|------|
| `LOGGER` | Logger | Logger (SLF4J) supporting `info` / `warn` / `error` / `debug` |
| `ENV_TYPE` | str | Environment type: `"common"` / `"client"` / `"server"` |
| `GAME_DIR` | str | Game/server root directory path |
| `Script` | str | Absolute path of the current module ZIP |
| `API` | ApiView | Read-only view of the public API registry (APIs registered by other Java mods), see [Public API](api.md) |
| `McApi` | McApiShim | Built-in MC helper (Fabric/NeoForge; absent on Paper): players/inventory/seed/messages; see [Built-in MC API](mc.md) |

```python
def main():
    LOGGER.info("ENV=%s GAME_DIR=%s", ENV_TYPE, GAME_DIR)
    LOGGER.debug("module path: %s", Script)
    # 调用其它 Java 模组注册的 API（见 docs/usage/api.md）
    api = API["mymod"]["TradeApi"]
    api.greet("Python")
```

> Note: `LOGGER` and other method calls accept SLF4J-style `{}` placeholders as well as Python `%`-formatting.

## Mod manifest (config.json)

Optional. Declares the name, version, description, authors and links, plus Java mod / Python package dependencies; the full field list is in [Mod manifest](mod-manifest.md):

```json
{
  "name": "My Mod",
  "version": "1.0.0",
  "dependencies": ["termcolor"]
}
```

- `name` / `version`: display name and version (logs, generated pack id).
- `dependencies`: supports `{ "java": [...], "python": [...] }`; the old array form is equivalent to a Python package list.

Dependency validation semantics are described in [Mod manifest](mod-manifest.md); Python package isolation is described in [Third-party Python packages](packages.md).

## Related documentation

- Helper library API: [libs.md](libs.md)
- Bundling third-party packages: [packages.md](packages.md)
