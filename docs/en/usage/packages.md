# Third-party Python packages

The `Lib/` directory of a module ZIP is used to bundle pure-Python dependencies. On load, each module's `Lib/` is extracted to an **isolated directory**, so packages of different modules do not interfere with each other.

## Package isolation

```
{gamedir}/jython-mod/packages/<模块id>/
    requests/
    termcolor.py
```

- The module id is generated from the manifest `name` (or the ZIP file name), keeping only `a-z0-9_.-`; duplicate names get a suffix automatically.
- The directory is **rebuilt** on every start, so no old versions remain after an upgrade or package removal.
- When the module is loaded, only its own directory (and optionally the shared directory) is added to the Python `sys.path`, so two modules can each pin a different version of the same package.
- Packages that should be shared can still be placed in `pythonPackagesPath` (default `{gamedir}/graalpy/Lib`), but **module-private directories take precedence**.

## Mod ZIP structure

```
your_mod.zip
├── config.json          # 模组清单（可选，见 mod-manifest.md）
├── main.py              # 公共环境入口
├── client.py            # 客户端入口（可选）
├── server.py            # 服务端入口（可选）
└── Lib/                 # 第三方纯 Python 包（可选）
    ├── requests/
    └── termcolor.py
```

## Declaring dependencies

Declare them in `config.json` (used for logging and missing-package checks):

```json
{
  "name": "My Mod",
  "dependencies": {
    "python": ["requests", "termcolor>=2.0"]
  }
}
```

At startup the mod checks whether the packages exist in the module's isolated directory (falling back to the shared directory); a missing package only produces a warning and does not block loading. The full field list is in [Mod manifest](mod-manifest.md).

## Bundling third-party packages

Run this locally with any Python:

```bash
pip install --target ./Lib requests termcolor
```

Then pack the `Lib/` directory together with `config.json` into the ZIP. As long as the packages are pure Python code, they run across platforms and players do not need network access.

## Configuration

The shared package directory (default `{gamedir}/graalpy/Lib`) can be changed in the config file:

```json
{
  "pythonPackagesPath": "{gamedir}/graalpy/Lib"
}
```

A restart is required for the change to take effect. See [config.md](config.md) for the field description.

## Notes

- Currently only packages bundled inside the mod ZIP are supported; downloading from PyPI at runtime is not supported.
- Packages containing C extensions need to be recompiled for GraalPy and are not recommended for distribution through this mechanism.
- When two modules carry different versions of the same package, each uses its own copy (after isolation it is no longer "first loaded wins").
