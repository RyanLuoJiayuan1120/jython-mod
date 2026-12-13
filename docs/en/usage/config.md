# Configuration

## Config file location

| Platform | Path | Read by |
|------|------|----------|
| Fabric | `config/jython-mod.json` | Cloth Config (with in-game GUI) |
| NeoForge | `config/jython-mod.json` | Cloth Config (with in-game GUI) |
| Paper | `{gamedir}/config/jython-mod.json` | Read directly with Gson (no GUI) |

- Fabric / NeoForge are managed by Cloth Config: the default config is generated on first start and can be edited from the in-game Mod settings screen.
- Paper has no Cloth Config; the plugin reads the same field names directly with Gson. Default values are used when the file is missing, and changes require a server restart to take effect.
- Field names and default values are identical on all three platforms, so the same config can be reused across platforms.

## Opening the settings screen (Cloth Config GUI)

The settings screen is **generated automatically** by Cloth Config's AutoConfig; no hand-written screen is needed:

| Platform | How to open |
|---|---|
| Fabric | Press `J` in game (`key.jython-mod.open_config`, rebindable under "Controls → Miscellaneous"); with **Mod Menu** installed you can also click **Config** in the mod list |
| NeoForge | The **Config** button for this mod in the "Mods" list (an `IConfigScreenFactory` is registered) |
| Paper | No GUI; edit `{gamedir}/config/jython-mod.json` directly |

> The fields in the screen correspond one-to-one with the field table below (generated from the `@Config` / `@ConfigEntry` annotations).

## Field reference

```json
{
  "enabled": true,
  "debugMode": false,
  "scriptPath": "/assets/jython-mod/jython/main.py",
  "showPythonOutput": true,
  "pythonPath": "",
  "modsPaths": "{gamedir}/jymods",
  "pythonPackagesPath": "{gamedir}/graalpy/Lib",
  "schedulerWorkers": 4
}
```

| Field | Description | Default |
|------|------|--------|
| `enabled` | Whether the mod is enabled | `true` |
| `debugMode` | Debug mode, emits detailed logs | `false` |
| `scriptPath` | Main script path (unused in the current implementation, kept for compatibility) | `/assets/jython-mod/jython/main.py` |
| `showPythonOutput` | Whether to show Python output in the console | `true` |
| `pythonPath` | Additional Python system paths (comma-separated) | `""` |
| `modsPaths` | Module search paths; multiple paths can be separated with `;` | `{gamedir}/jymods` |
| `pythonPackagesPath` | Deployment directory for third-party Python packages | `{gamedir}/graalpy/Lib` |
| `schedulerWorkers` | Worker thread count for the Java scheduling library (1–32) | `4` |

> The `{gamedir}` placeholder is replaced with the game/server root directory of the current platform.
>
> The `autoReload` and `scriptTimeout` config entries from older versions have been removed; do not use them anymore.

## Related documentation

- Platform differences (GUI support, path resolution): [platforms](../platforms/)
- Third-party package deployment directory: [packages.md](packages.md)
