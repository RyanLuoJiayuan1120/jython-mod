# NeoForge platform

## Overview

NeoForge supports the full client + server environment, the Cloth Config settings GUI and resource/data pack generation; bytecode transformation is implemented through the coremod mechanism.

## Entry points and load timing

- Entry class: `net.luojiayuan.jython.mod.JythonModNeoForge` (`@Mod("jythonmod")`)
- **Registration timing difference**: NeoForge freezes the registry during mod construction, so Python mods cannot register items/blocks in the constructor. Therefore `main` (common environment) is deferred to the **`RegisterEvent`** phase (when the registry is writable), and the `client` / `server` environments run in `FMLClientSetupEvent` / `FMLDedicatedServerSetupEvent` respectively (decided by `FMLEnvironment.getDist()`).
- Each environment runs only once (`AtomicBoolean` guard).

## Class names and mappings

NeoForge uses **official (Mojang) mappings**; class names match their Yarn names in 1.21.11 and can be used directly, with no intermediary conversion.

## Configuration

- Cloth Config, config file `config/jython-mod.json`, with an in-game GUI.
- Dependency declaration: `META-INF/neoforge.mods.toml` requires `cloth_config >= 21.11.152`.

## Built-in MC API

Supported. The `McApi` global uses the default reflection implementation (`mapping/McApi`); NeoForge's runtime uses official names, so proxies match directly; see [Built-in MC API](../usage/mc.md).

## Bytecode transformation

Supported, through the coremod mechanism: `NeoForgeBytecodeProcessor` implements the `ClassProcessor` SPI (`META-INF/services/net.neoforged.neoforgespi.transformation.ClassProcessor`) and processes class bytecode after Mixin and COMPUTING_FRAMES. On the Python side, `BytecodeHelper.registerTransformer()` is still used (see [libs.md](../usage/libs.md)).

## Resource packs / data packs

Not implemented yet. The per-module resource/data pack generation logic is in place on Fabric; NeoForge needs to hook into NeoForge's built-in pack API in `PlatformHooks.registerGeneratedPacks` (see [resources.md](../usage/resources.md)).

## Build and deployment

```bash
./gradlew neoforgeJar
```

Artifact: `build/libs/jython-mod-<version>-neoforge.jar` (bundles the GraalPy runtime and the coremod service files).

Deployment: put the JAR into the `mods/` folder, put Python module ZIPs into the `jymods/` folder, and start the game.

> Dependencies: NeoForge >= 21.11, Minecraft [1.21.11, 1.22), Cloth Config. See `neoforge.mods.toml`.
