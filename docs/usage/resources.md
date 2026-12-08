# 资源包与数据包

模组会把每个 Python 模块 ZIP 里的资源/数据提取为**独立的资源包和数据包**，并按平台各自的方式注册。旧版本合并生成的 `JythonModAssets.zip` 等会自动清理。

## 平台支持

| 平台 | 资源包 | 数据包 | 生效方式 |
|---|---|---|---|
| Fabric | ✅ | ✅ | 注册为内置包（`ALWAYS_ENABLED`），资源包界面隐藏 |
| NeoForge | ✅ | ✅ | 通过 `AddPackFindersEvent` 注入原版包仓库，required 置顶 |
| Paper | ❌（无客户端） | ✅ | 复制到每个存档的 `datapacks/`，**下次加载世界生效** |

> NeoForge / Paper 的实现细节见 [设计文档](../design/packs-and-manifest.md)。

## 资源包

从模块 ZIP 中提取以下内容：

**资源文件夹：**

```
assets
atlases
blockstates
equipment
font
items
lang
models
particles
post_effect
sounds
shaders
texts
textures
waypoint_style
```

**根文件：**

```
pack.png
sounds.json
gpu_warnlist.json
regional_compliancies.json
```

生成目录：`{gamedir}/jython-mod/packs/resourcepacks/<模块id>/`，附带自动生成的 `pack.mcmeta`（格式号取自当前 MC 版本）。

## 数据包

在模块 ZIP 中包含 `data/` 文件夹：

```
your_mod.zip
└── data/
    └── your_namespace/
        ├── functions/
        ├── loot_tables/
        └── ...
```

生成目录：`{gamedir}/jython-mod/packs/datapacks/<模块id>/`。

- Fabric / NeoForge：作为 required 内置数据包自动启用。
- Paper：复制为 `<世界>/datapacks/jython-mod-<模块id>/`（同名旧目录会先清理），**重启服务器后生效**。

## 说明

- 每个包都有独立 `pack.mcmeta`，描述取模块清单的 `name`。
- 资源包/数据包的命名空间必须是小写合法 id（`[a-z0-9_.-]`），否则该部分会被跳过。
- 关闭配置项 `enabled` 或删除模块 ZIP 后，对应包会在下次启动时清理。
