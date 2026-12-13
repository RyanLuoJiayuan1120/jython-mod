# Fabric platform

## Overview

Fabric is the mod's primary target platform. It supports the full client + server environment, the Cloth Config settings GUI, resource/data pack generation and bytecode transformation.

## Entry points and load timing

- Entry class: `net.luojiayuan.jython.mod.Jythonmod` (`ModInitializer`)
- Load timing:
  - `main` (common environment): executed during `onInitialize()`
  - `client` (client environment): executed by `JythonModClient` (`ClientModInitializer`)
  - `server` (server environment): executed by `JythonModServer` (`DedicatedServerModInitializer`)
- Entry registrations are listed under `entrypoints` in `fabric.mod.json`.

## Class names and mappings

In production, Minecraft class names are **intermediary** (e.g. `class_1792`). The mod ships an McReflect import hook, so `from net.minecraft.xxx import Yyy` is mapped to the runtime class name automatically, with no manual work.

- The development environment (`runClient` / `runServer`) uses Yarn names and passes through directly.
- Production is converted automatically through `mappings.tiny` (mojmap→intermediary).

## Configuration

- Cloth Config, config file `config/jython-mod.json`, with an in-game GUI.
- Dependency declaration: `depends` in `fabric.mod.json` requires `cloth-config >= 21.11.153`.

## Built-in MC API

Supported. The `McApi` global is implemented by default in `PlatformHooks` (`mapping/McApi`, via `McReflect` reflection), and return values are wrapped automatically as `McObjectProxy`. In production the class names are intermediary and proxies are mapped automatically; see [Built-in MC API](../usage/mc.md).

## Bytecode transformation

Supported. Transformers registered through `BytecodeHelper.registerTransformer()` run after Mixin transformation (see the BytecodeHelper section of [libs.md](../usage/libs.md)).

## Resource packs / data packs

Supported. The mod generates a resource pack/data pack for each module ZIP; they are enabled by default through Fabric's built-in pack API and hidden in the client selection screen (see [resources.md](../usage/resources.md)).

## Build and deployment

```bash
./gradlew build
```

Artifact: `build/libs/jython-mod-<version>.jar` (bundles the GraalPy runtime, about 56MB).

Deployment: put the JAR into the `mods/` folder, put Python module ZIPs into the `jymods/` folder, and start the game.

> Dependencies: Fabric Loader >= 0.18.4, Fabric API, Cloth Config. See `depends` in `fabric.mod.json`.
