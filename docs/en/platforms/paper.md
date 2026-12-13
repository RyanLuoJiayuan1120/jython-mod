# Paper platform

## Overview

Paper (Bukkit) is a **server-only** plugin platform. It differs significantly from Fabric / NeoForge:

- **No client environment**: only the `main` + `server` environments run, and `client.py` is skipped.
- **Python targets the `org.bukkit.*` API**: `net.minecraft.*` classes are not visible to plugins, so Python mods should use the Bukkit API (`org.bukkit.Bukkit`, `org.bukkit.World`, etc.).
- **No bytecode transformation**: server classes are already loaded before the plugin is enabled and there is no transformer SPI, so `BytecodeHelper` is unavailable.
- **No config GUI**: the config file is read directly with Gson.
- **Resource pack / data pack generation is skipped**.

## Entry points and load timing

- Entry class: `net.luojiayuan.jython.mod.JythonModPaper` (`JavaPlugin`)
- Load timing: during `onEnable()`, the `main` (common environment) → `server` (server environment) environments are executed in order
- Plugin metadata is in `paper-plugin.yml` (`api-version: '1.21'`).

## Built-in MC API

**`McApi` is not provided**: a Paper plugin cannot see `net.minecraft.*` classes, `PaperPlatformHooks.createMcApi()` returns `null`, and the runtime does not inject the `McApi` global. Scripts should use the native `org.bukkit.*` API instead; `McReflect` (including object proxies) can still be used to reflect on Bukkit objects (official names pass through, with no mapping needed).

## Class names and mappings

Paper uses official (Mojang) class names, and the Bukkit API needs no mapping. `usesOfficialMappings()` returns `true`, and class names pass through directly.

## Configuration

- No Cloth Config; the plugin reads `{gamedir}/config/jython-mod.json` directly with Gson (`{gamedir}` = the server root directory).
- Default values are used when the file is missing; changes require a server restart to take effect.
- The fields are the same as Fabric / NeoForge, see [config.md](../usage/config.md).

## Bytecode transformation

**Not supported.** Core classes are already loaded when the server starts, so bytecode cannot be transformed after the plugin is enabled.

## Resource packs / data packs

**Not supported.** Resource pack and data pack generation is skipped at load time.

## Build and deployment

```bash
./gradlew paperJar
```

Artifact: `build/libs/jython-mod-<version>-paper.jar` (bundles the GraalPy runtime + Cloth Config interface classes + shared resources).

Deployment:
1. Put the `-paper.jar` into the server's `plugins/` folder.
2. Put Python module ZIPs into the `plugins/jymods/` folder (the `modsPaths` config defaults to `{gamedir}/jymods`, where `{gamedir}` is the server root directory).
3. Start the server.

> The plugin is a self-contained fat jar and needs no extra dependencies.

## Example: using the Bukkit API

```python
from org.bukkit import Bukkit

def main():
    server = Bukkit.getServer()
    LOGGER.info("server=%s version=%s", server.getName(), server.getVersion())
    world = server.getWorlds().get(0)
    LOGGER.info("world=%s", world.getName())
```

> Reflective calls through `McReflect.call()` also work for `org.bukkit.*` classes, e.g.
> `McReflect.call("org.bukkit.Bukkit", "getServer", None)` (see [special-syntax.md (Chinese)](../../special-syntax.md)).
