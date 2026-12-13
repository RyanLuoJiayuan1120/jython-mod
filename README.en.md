[中文](README.md)

# Paper is experimental only!!!!!

# Jython Mod

[![Build and Release](https://github.com/RyanLuoJiayuan1120/jython-mod/actions/workflows/build.yml/badge.svg)](https://github.com/RyanLuoJiayuan1120/jython-mod/actions)
[![Discord](https://img.shields.io/badge/Discord-Join-5865F2?logo=discord&logoColor=white)](https://discord.gg/FfkFkdhb)
[![QQ群](https://img.shields.io/badge/QQ群-1094507536-blue)](https://qm.qq.com/q/1094507536)

A Minecraft mod based on GraalPy that lets you write mod features in Python 3. Supports **Fabric / NeoForge / Paper**.

## Features

- 🐍 **GraalPy engine**: runs Python 3 scripts
- 🎮 **Multi-platform**: Fabric, NeoForge, Paper (platform differences are documented)
- ⚙️ **Bytecode transformer**: register custom class transformation logic after Mixin via `BytecodeHelper` (Fabric / NeoForge; not supported on Paper)
- 🧷 **Object proxies**: Java-style calls such as `player.getInventory()` are mapped automatically in Fabric production (intermediary); `McApi` / `McReflect` are available on all three platforms (Paper has no `McApi`)
- 🧩 **Modular**: Python modules are ZIP files dropped into `jymods/`, plug and play

## Requirements

- Minecraft: 1.21.11
- Java: >= 21

Platform-specific dependencies are described in each platform document.

## Installation

1. Download the Jython Mod file for your platform (a mod JAR for Fabric/NeoForge, a plugin JAR for Paper)
2. Fabric / NeoForge: put the JAR into the `mods/` folder; Paper: put it into the `plugins/` folder
3. Put Python module ZIPs into the `jymods/` folder (`plugins/jymods/` for Paper)
4. Start the game / server

## Quick start

Create a ZIP file:

```
your_mod.zip
├── main.py          # 公共环境入口
├── client.py        # 客户端代码（可选）
└── server.py        # 服务端代码（可选）
```

`main.py` example:

```python
def main():
    LOGGER.info("Hello from Python!")
```

## Documentation

- **Usage guide**
  - [Configuration](docs/en/usage/config.md) — configuration file and field reference
  - [Module structure](docs/en/usage/module.md) — ZIP layout, entry conventions, available variables
  - [Mod manifest](docs/en/usage/mod-manifest.md) — config.json: name/version/description/links/dependencies
  - [Helper library API](docs/en/usage/libs.md) — item / block / MinecraftClasses / BytecodeHelper
  - [Public API](docs/en/usage/api.md) — other Java mods exposing APIs to Python (JythonModApi / jython_api)
- [Built-in MC API](docs/en/usage/mc.md) — McApi / CallbackAdapter / McReflect.invoke, no bridge mod needed
  - [Maven dependency repository](docs/en/usage/maven.md) — publish jython-mod-api through Cloudflare Pages for mods to depend on
  - [Resource packs and data packs](docs/en/usage/resources.md)
  - [Third-party Python packages](docs/en/usage/packages.md)
  - [Threads and scheduling](docs/en/usage/threading.md) — Java threading library `scheduler` (async/main thread/tick)
- **Platforms**
  - [Fabric](docs/en/platforms/fabric.md)
  - [NeoForge](docs/en/platforms/neoforge.md)
  - [Paper](docs/en/platforms/paper.md)
- [Special syntax and features (Chinese)](docs/special-syntax.md) — Java interop, reflective calls
- [Troubleshooting](docs/en/TROUBLESHOOTING.md)

## Development

```bash
git clone https://github.com/RyanLuoJiayuan1120/jython-mod.git
cd jython-mod
./gradlew build          # Fabric
./gradlew neoforgeJar    # NeoForge
./gradlew paperJar       # Paper
```

The built JARs are in `build/libs/`.

## License

This project is licensed under the [MIT](LICENSE) license.

**Disclaimer: I accept no responsibility for any consequences caused by installing improper jython mods.**

---

- [FabricMC](https://fabricmc.net/)
- [Source code](https://github.com/RyanLuoJiayuan1120/jython-mod)
- [MCMod](https://www.mcmod.cn/class/25999.html)
- Discord: [https://discord.gg/FfkFkdhb](https://discord.gg/FfkFkdhb)
