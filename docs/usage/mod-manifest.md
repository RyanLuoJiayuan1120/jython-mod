# 模组清单（config.json）

Python 模块 ZIP 根目录下的 `config.json` 是**模组清单**：声明名称、版本、介绍、相关链接，以及 Java 模组与 Python 包依赖。全部字段可选；缺失时使用文件名/空值兜底。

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

## 字段

| 字段 | 类型 | 说明 |
|---|---|---|
| `name` | string | 显示名称；也用于日志与生成包 id 的兜底 |
| `version` | string | 版本号（仅展示/日志，不做语义校验） |
| `description` | string | 一句话介绍 |
| `authors` | string 或 string[] | 作者列表 |
| `links` | object | 相关链接，常用键：`homepage`、`source`、`issues`（也接受任意自定义键） |
| `dependencies.java` | string[] | 依赖的 Java 模组 ID（Paper 上是插件名） |
| `dependencies.python` | string[] | 依赖的 Python 包名（可带版本约束，如 `requests>=2.31`） |

也支持把 `homepage` / `source` / `issues` 直接写在根对象上（兼容写法）。

## 依赖校验规则

启动加载每个模块时：

1. **Java 依赖**：逐个调用平台的 `isModLoaded(id)`（Fabric: `FabricLoader`；NeoForge: `ModList`；Paper: `PluginManager`）。
   - 缺失 → **该模块被跳过**（`ERROR` 日志），与模组加载器的 `depends` 语义一致。
2. **Python 依赖**：在模块自己的隔离目录 `{gamedir}/jython-mod/packages/<模块id>/` 中查找包目录或 `<包名>.py`；找不到再查共享目录（`pythonPackagesPath`，默认 `{gamedir}/graalpy/Lib`）。
   - 缺失 → **警告但继续运行**（兼容旧版/全局安装的包）。

> 依赖名中的版本约束（`>=`、`==` 等）用于说明，不会在运行时解析或安装。

## 旧格式兼容

旧版本只有 `"dependencies": ["requests", "termcolor"]`（纯数组）。该写法仍然有效，数组会被当作 **Python 包列表**；Java 依赖需要改用对象写法。

## 日志示例

```
Module "Economy" v1.2.0 — 金币、商店与交易
  authors: Alice, Bob
  links: {homepage=https://example.com/economy, source=https://github.com/example/economy}
  dependencies: java=[fabric-api, cloth-config], python=[requests, termcolor]
```

## 相关文档

- [模块结构](module.md) — ZIP 布局与入口
- [第三方 Python 包](packages.md) — 包隔离与打包方式
