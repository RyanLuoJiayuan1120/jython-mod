# 第三方 Python 包

模块 ZIP 的 `Lib/` 目录用于内置纯 Python 依赖。加载时每个模块的 `Lib/` 会被解压到**独立目录**，不同模块之间的包互不干扰。

## 包隔离

```
{gamedir}/jython-mod/packages/<模块id>/
    requests/
    termcolor.py
```

- 模块 id 由清单 `name`（或 ZIP 文件名）生成，只保留 `a-z0-9_.-`，重名自动加后缀。
- 每次启动都会**重建**该目录，升级/删包后不会残留旧版本。
- 加载该模块时，只有它自己的目录（以及可选的共享目录）会加入 Python `sys.path`，因此两个模块可以各自固定不同版本的同一个包。
- 需要共享的公共包仍可放到 `pythonPackagesPath`（默认 `{gamedir}/graalpy/Lib`），但**模块私有目录优先**。

## 模组 ZIP 结构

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

## 声明依赖

在 `config.json` 中声明（用于日志与缺失检查）：

```json
{
  "name": "My Mod",
  "dependencies": {
    "python": ["requests", "termcolor>=2.0"]
  }
}
```

启动时会在模块隔离目录（回退共享目录）中检查包是否存在；缺失只警告，不阻止加载。完整字段见 [模组清单](mod-manifest.md)。

## 打包第三方包

在本地使用任意 Python 运行：

```bash
pip install --target ./Lib requests termcolor
```

然后将 `Lib/` 目录与 `config.json` 一起打包进 ZIP。只要包是纯 Python 代码，就能跨平台运行，且玩家端无需联网。

## 配置项

可在配置文件中修改共享包目录（默认 `{gamedir}/graalpy/Lib`）：

```json
{
  "pythonPackagesPath": "{gamedir}/graalpy/Lib"
}
```

修改后需重启游戏生效。字段说明见 [config.md](config.md)。

## 注意事项

- 目前仅支持随模组 ZIP 内置包，不支持运行时从 PyPI 下载。
- 含 C 扩展的包需要为 GraalPy 重新编译，不建议通过此机制分发。
- 两个模块携带同一包的不同版本时会各自使用自己的副本（隔离后不再“先加载的赢”）。
