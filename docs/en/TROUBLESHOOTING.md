# Troubleshooting

## Debug mode

Enable debug mode to get detailed logs:

1. Open `config/jython-mod.json`
2. Set `debugMode` to `true`
3. Restart the game / server

## Common issues

### The module fails to load

1. Check that the ZIP file contains `main.py` (or a `main/` folder containing `__init__.py`)
2. Make sure the ZIP file is in the `jymods/` directory (`plugins/jymods/` for Paper)
3. Check the logs (`logs/latest.log`) for the detailed error

### Method / constructor not found

If `McReflect.call()` reports `找不到方法：<init>` (method not found: `<init>`) or a similar error:

- Constructors must use `"<init>"` as the method name
- Make sure the argument count and types match the target method
- Nested class names use the `$` form (e.g. `BlockBehaviour$Properties`)
- Check the mapping information in the logs to confirm the class name resolves correctly

### `from net.minecraft.xxx import Yyy` fails

If importing a Minecraft class directly fails:

1. Confirm the class name is spelled correctly (nested classes may use `.` or `$`)
2. Check whether the logs contain `McReflect import hook registered`
3. In production, class mapping is handled automatically by `McReflect`; if it still fails, use `McReflect.call()` or `McReflect.getClassName()` to diagnose
4. **Paper platform**: `net.minecraft.*` is not visible to plugins; use the `org.bukkit.*` API instead (see [platforms/paper.md](platforms/paper.md))

### The plugin class reports `'JavaPackage' object is not callable` (Paper)

GraalPy's host class loader returns a JavaPackage instead of a host class when it cannot see the plugin's own classes. Make sure you are using the latest plugin jar (the hostClassLoader issue is fixed); if it still happens, check whether the class names in `java.type()` / import statements are complete.

## About bytecode transformation (Mixin / Coremod)

> Traditionally, Mixin / coremod changes to game code can only be written in Java.

This project does **not** support writing Mixin classes directly in Python, but it provides the `BytecodeHelper` bytecode transformation mechanism: you can register a custom transformer in GraalPy and keep modifying class bytecode after Mixin transformation, achieving a similar code-injection effect.

Platform differences:
- **Fabric**: takes effect through the post-Mixin transformation hook (`BytecodeHook`, registered in preLaunch)
- **NeoForge**: takes effect through the coremod mechanism (`NeoForgeBytecodeProcessor`, the `ClassProcessor` SPI)
- **Paper**: bytecode transformation is **not supported** (server classes are already loaded before the plugin is enabled, and there is no transformer SPI)

See the BytecodeHelper section of [usage/libs.md](usage/libs.md) and each platform document under [platforms](platforms/).
