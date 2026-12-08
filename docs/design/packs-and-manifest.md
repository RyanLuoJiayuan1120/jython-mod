# 设计：模组清单、Python 包隔离与资源/数据包加载

> 状态：已实现（v1.2.2-pre 之后的改动），构建与单元测试通过。

## 1. 模组清单（config.json）

**问题**：原 `config.json` 只有 `name` / `version` / `dependencies`（Python 包名数组），无法表达 Java 模组依赖、介绍、链接。

**方案**：把 `config.json` 升级为模块清单（`loader/ModManifest.java`）：

- 新增 `description`、`authors`、`links`（homepage/source/issues，允许自定义键）；
- `dependencies` 支持对象形式 `{ "java": [...], "python": [...] }`；
- 兼容旧数组写法（视为 Python 包列表）；
- 解析失败不阻塞加载，回退空清单并告警。

**校验语义**：

| 依赖类型 | 缺失时 | 原因 |
|---|---|---|
| Java 模组（`isModLoaded`） | 跳过模块 + ERROR | 与模组加载器 `depends` 一致：缺依赖不应半加载 |
| Python 包 | 告警 + 继续 | 旧版本无隔离时用户可能全局安装，保持兼容 |

版本约束字符串只用于文档/日志，不在运行时解析（避免自行实现包管理器）。

## 2. Python 包隔离

**原问题**：所有模块的 `Lib/` 都解压到同一个共享目录 `{gamedir}/graalpy/Lib` 并加进 `sys.path`，导致：

- 两个模块依赖同一包的不同版本时，“先加载的赢”，后加载的模块行为不可预期；
- 删除/升级模块后旧包残留，继续被别的模块看到；
- 共享目录越滚越大，难以排查。

**方案**：

- 每个模块的 `Lib/` 解压到 `{gamedir}/jython-mod/packages/<模块id>/`，每次启动重建（`Loader#installEmbeddedPackages`）；
- 每个模块有独立的 GraalPy `Context`，`GpRunner` 按 **私有目录 → 共享目录** 的顺序加入 `sys.path`；
- 共享目录（`pythonPackagesPath`）保留，用于放公共依赖；私有目录优先，因此仍可覆盖版本；
- 模块 id 由清单 `name`（回退 ZIP 文件名）规范化，重名自动加 `-2` 后缀。

**取舍**：磁盘占用略增（每个模块一份依赖），换来确定性与可升级性；对纯 Python 包体积很小。

## 3. 资源包 / 数据包加载：方案比较

### 现状（改动前）

- 模块 ZIP → 提取到 `{gamedir}/jython-mod/packs/{resourcepacks,datapacks}/<id>/`；
- 只有 Fabric 注册（`ResourceLoader.registerBuiltinPack`，`ALWAYS_ENABLED`，界面隐藏）；
- NeoForge / Paper 直接跳过（`supportsResourcePacks()` 默认 false）。

### 备选方案

| 方案 | 做法 | 优点 | 缺点 |
|---|---|---|---|
| A. 写入 `resourcepacks/` + 改 `options.txt` | 生成 pack zip 放入用户可见目录，强制启用 | 实现简单、三端通用 | 用户可见可禁；`options.txt` 格式脆弱；存档 `enabled_packs.json` 需同步；卸载残留 |
| B. 运行时拼装 `PackResources` 直读 ZIP | 不落盘，`PackResources` 直接读模块 ZIP | 零解压、无残留 | 需实现完整 `PackResources`（资源遍历/元数据/overlay），跨平台工作量大 |
| C. 平台原生注入（**采用**） | Fabric 内置包；NeoForge `AddPackFindersEvent` + `PathPackResources`；Paper 复制数据包到世界 | 不污染用户界面、行为与原生包一致、各端机制正规 | 三端各写一份注册代码；Paper 只能“下次加载生效” |
| D. 混合：C + 包缓存 | C 的基础上把提取目录缓存化 | 启动更快 | 增加缓存失效逻辑，收益有限 |

**结论**：选 C。保留“提取到磁盘”这一步（便于用户检查包内容、实现简单），但把注册交给各平台原生机制：

- **Fabric**：`ResourceLoaderImpl.registerBuiltinPack`（原有实现，隐藏且强制启用）。
- **NeoForge**：`platform/NeoForgePackFinder` 监听 `AddPackFindersEvent`，用 `PathPackResources` 包装生成目录，`PackSelectionConfig(required=true, TOP)` 注入包仓库；资源包与数据包分别注册（`PackType` 区分）。
- **Paper**：`PaperPlatformHooks.registerGeneratedPacks` 把数据包目录复制到每个世界的 `datapacks/jython-mod-<id>/`，并清理上一轮生成目录；资源包不支持（服务端无客户端资源系统）。
  - 限制：插件在 `onEnable` 才运行，而世界已加载，因此**下次加载世界/重启服务器生效**（文档已注明）。

### 跨平台包格式号

原 `ModPackBuilder` 直接调用 `SharedConstants.getCurrentVersion().packVersion(...)`，但 Paper 插件看不到 `net.minecraft.*` 类。为此把格式号下沉到 `PlatformHooks`：

- Fabric / NeoForge：从 `SharedConstants` 读取（跟随游戏版本自动变化）；
- 默认值（Paper 使用）：`resource 75.0`、`data 94.1`（当前目标版本 1.21.11，见 `version.json`）。

这样 `ModPackBuilder` 不再 import 任何 Minecraft 类，可以在 Paper 上运行。

## 4. 涉及文件

| 文件 | 改动 |
|---|---|
| `common/.../loader/ModManifest.java` | 新增：清单解析（新格式 + 旧数组兼容） |
| `common/.../loader/Loader.java` | 清单日志、依赖校验、按模块隔离解压 `Lib/`、失败跳过 |
| `common/.../engine/graalpy/GpRunner.java` | 私有包目录 + 共享目录加入 `sys.path` |
| `common/.../builder/ModPackBuilder.java` | 去除 MC 依赖、记录生成的包、格式号走 PlatformHooks |
| `common/.../platform/PlatformHooks.java` | `isModLoaded`、`supportsDataPacks`、包格式号钩子 |
| `fabric/.../platform/FabricPlatformHooks.java` | `isModLoaded`、格式号 |
| `neoforge/.../platform/NeoForgePlatformHooks.java` | 支持资源/数据包、格式号、`isModLoaded` |
| `neoforge/.../platform/NeoForgePackFinder.java` | 新增：`AddPackFindersEvent` 注册包 |
| `neoforge/.../JythonModNeoForge.java` | 注册 pack finder |
| `paper/.../platform/PaperPlatformHooks.java` | 数据包复制到世界、`isModLoaded` |

## 5. 测试

- JUnit：`ModManifestTest`（新格式、旧数组、单作者、扁平链接、非法 JSON、displayName 回退）。
- 构建：三端 source set 编译通过。
- 真机冒烟见 [`bplus-mcapi.md`](bplus-mcapi.md) 相同的三端流程；包相关验证覆盖：
  - Fabric / NeoForge：带 `assets/`+`data/` 的模块被注册为 required 包；
  - Paper：数据包出现在 `<世界>/datapacks/jython-mod-<id>/`，下次启动生效。

## 6. 验证结果

| 验证项 | 结果 |
|---|---|
| JUnit `ModManifestTest`（5 项）+ 既有测试 | 全部通过 |
| 三端编译（main / neoforge / paper） | 通过 |
| Fabric 真机 | 清单日志、`Isolated Python packages`（isoa/isob 各自 `A`/`B`）、缺 Java 依赖模块被跳过、资源+数据包注册为 hidden built-in |
| NeoForge 真机 | 同上 + `Registered resource pack 'jython-mod/test_packs'`（数据包在实际开档/服务端时同样经 `AddPackFindersEvent` 注册） |
| Paper 服务器 | 隔离目录在 `jython-mod/packages/<id>`、`IsoTest A/B` 各自正确、数据包复制到 `world{, _nether, _the_end}/datapacks/jython-mod-test_packs`，0 ERROR |

### 期间修复的问题

Paper 的 `getServer().getWorldContainer()` 返回**相对路径**（`./`），而 `Path.startsWith` 是词法比较：
`./jython-mod/...` 与规范化后的 `jython-mod/...` 不匹配，导致提取循环被跳过（包隔离与资源包提取同时失效）。修复：

- `PaperPlatformHooks.getGameDir()` 返回 `toAbsolutePath().normalize()`；
- `Loader` 的 `modulePackagesRoot` 与 `ModPackBuilder.packsRoot` 也做绝对化+规范化；
- 复测 Paper 后隔离与数据包均正常。
