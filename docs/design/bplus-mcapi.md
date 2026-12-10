# B+ 设计文档：McApi 反射化 + 对象级代理

> 状态：已实现并验证（JUnit 10/10；Fabric 16/16、NeoForge 16/16、Paper 7/7 真机冒烟）。
> 版本目标：`v1.2.2-pre`
> 前置：当前版本 `v1.2.1-rel`，mcapi 由 commit `4596e2f` 引入（`FabricMcApi` + `CallbackAdapter` + `McReflect.invoke`）。

## 1. 背景与动机

当前 mcapi 解决 mapping 不负责的三件事：

1. MC 对象方法调用（正式服方法名是 intermediary，普通属性访问找不到）；
2. Python 回调 → Java 接口（`CallbackAdapter`）；
3. GraalPy 上下文生命周期。

但存在两个分裂点：

- **平台分裂**：`McApi` 只有 Fabric 有（`FabricPlatformHooks.createMcApi()`），NeoForge / Paper 没有；NeoForge 同样编 Mojmap，却没有接入。
- **语法分裂**：脚本必须写 `McReflect.invoke(player, "getInventory")`，不能写 `player.getInventory()`；mapping 层已有的名字解析能力没有被 mcapi 利用。

B+ 的目标：

1. **McApi 平台无关化**：从 `fabric/` 移到 `common/.../mapping/`，纯反射实现（不 `import net.minecraft`），Fabric / NeoForge 自动获得，Paper 关闭。
2. **对象级代理**：Python 侧 `McObjectProxy`，让 `player.getInventory()` 这类直接方法调用在 Fabric 生产环境（intermediary 类名）下自动映射。
3. 文档与示例同步。

## 2. 决策汇总

| # | 决策点 | 结论 |
|---|---|---|
| 1 | 代理触发方式 | **自动包装 + 显式兜底**：`McReflect.call`/`invoke` 与 `McApi.*` 的返回值中，运行时类名以 `net.minecraft.` / `com.mojang.` / `net.fabricmc.` 开头的一律包成 `McObjectProxy`；脚本从宿主直接拿到的对象用 `McReflect.wrap(obj)` 手动包装 |
| 2 | 代理实现位置 | 独立文件 `common/main/resources/assets/jython-mod/jython/mc_proxy.py`，由 `GpRunner.loadModule()` 加载并注册进 `sys.modules`；`Loader` 在加载 `zipimporter.py` 之前加载 |
| 3 | McApi 类名与包 | `common/main/java/net/luojiayuan/jython/mod/mapping/McApi.java`，类名 `McApi` |
| 4 | 字段访问 | 实例字段**读 + 写**；解析顺序**方法优先**；`_` 前缀属性留给代理自身 |
| 5 | 类型判断 | `McReflect.isInstance(obj, namedClass)` + 代理 `unwrap()` / `typeName()`；不伪造 `isinstance` |
| 6 | 缓存 | 两级 `ConcurrentHashMap`：类级（`Class.forName`、继承链、反向映射）+ 成员级（`runtimeClass + namedName + 参数签名归一化 → Method/Field`） |
| 7 | Paper 处置 | `PaperPlatformHooks.createMcApi()` 返回 `null`，不注入 `McApi` 全局 |
| 8 | 测试 | JUnit（`src/test`，加载 `mc_proxy.py`，fixture 类 + 可注入的 MC 前缀判定）+ 三端真机冒烟 |
| 9 | `CallbackAdapter` 归属 | 保持不动（`common/.../mc/CallbackAdapter.java`）；后续已并入 `mapping/CallbackAdapter.java` |
| 10 | 版本与发布 | `v1.2.2-pre`（`mod_version` 与 `neoforge_mod_version`）；tag 触发 CI，`-pre` 自动 prerelease |

## 3. 文件清单

### 3.1 新增

| 文件 | 内容 |
|---|---|
| `common/main/java/net/luojiayuan/jython/mod/mapping/McApi.java` | 平台无关 McApi：`playerOf` / `uuidOf` / `nameOf` / `seedOf` / `isOp` / `heldItemId` / `itemId` / `countItem` / `removeItem` / `giveItem` / `send` / `sendFailure` / `onlinePlayers`，全部经 `McReflect` 反射，零 `net.minecraft` import |
| `common/main/resources/assets/jython-mod/jython/mc_proxy.py` | `McObjectProxy`（`__getattr__` 方法/字段、`__setattr__` 字段写、`__repr__` / `__eq__` / `__hash__` / `unwrap` / `typeName` / `isInstance`）、`wrap()` 递归包装、`McReflectShim`、`McApiShim`（解包参数 + 包装返回值） |
| `src/test/java/net/luojiayuan/jython/mod/mapping/McProxyPythonTest.java` | JUnit：代理包装判定、链式调用、字段读写、方法优先、`unwrap`、缓存命中 |

### 3.2 修改

| 文件 | 改动 |
|---|---|
| `common/.../mapping/McReflect.java` | 两级缓存；新增 `isInstance`、`runtimeClassName`、`getField` / `setField`（实例字段）；`invoke` 支持字段回退 |
| `common/.../mapping/MappingBridge.java` | 新增 `hasClass`；`getNamedClass` / `getObfClass` 缓存（字段/方法反查已有） |
| `common/.../platform/PlatformHooks.java` | `createMcApi()` 默认返回 `new McApi()` |
| `fabric/.../platform/FabricPlatformHooks.java` | 删除 `createMcApi()` 覆写 |
| `paper/.../platform/PaperPlatformHooks.java` | 覆写 `createMcApi()` 返回 `null` |
| `common/.../engine/graalpy/GpRunner.java` | 新增 `loadModule(String name, InputStream)`（`exec(code, module.__dict__)` + 注册 `sys.modules`） |
| `common/.../loader/Loader.java` | 在加载 `zipimporter.py` 前加载 `mc_proxy` |
| `common/.../jython/zipimporter.py` | `JythonCompatFinder` 对 `net.luojiayuan.jython.mod.mapping.McReflect` 返回 `McReflectShim`（脚本侧自动包装） |
| `common/.../mc/CallbackAdapter.java` | 不动 |

### 3.3 删除

| 文件 | 原因 |
|---|---|
| `fabric/main/java/net/luojiayuan/jython/mod/mc/FabricMcApi.java` | 迁移至 `mapping/McApi` |

### 3.4 文档更新

- `docs/usage/mc.md`：三端可用性、代理语法、Paper 边界
- `docs/usage/module.md`：`McApi` 行改为平台无关
- `docs/special-syntax.md`：对象代理语法
- `docs/platforms/{fabric,neoforge,paper}.md`：McApi 状态
- `README.md`：特性列表

## 4. 关键语义（实现约定）

1. **包装判定**：运行时类名（`Class.getName()`）以 `net.minecraft.` / `com.mojang.` / `net.fabricmc.` 开头才包装；`String` / 数字 / 枚举 / 集合本体不包装（集合内元素不递归，文档注明）。
2. **链式**：代理的方法调用返回 MC 对象时继续包装，`McApi.playerOf(src).getInventory().getContainerSize()` 可直接写。
3. **方法 vs 字段**：同名先试方法，无匹配再读字段；方法调用失败抛原异常。
4. **参数解包**：代理 / `McApiShim` 传给 Java 前先 `unwrap()`（递归顶层），避免 Java 侧看到 Python 对象。
5. **`McReflectShim`**：`call` / `invoke` 包装返回值；`getClassName` / `getClass` / `isInstance` 直通；`zipimporter` 内部使用同一 shim，避免双路径。
6. **性能**：所有解析走缓存；文档建议热循环中 `unwrap()` 后直接宿主调用。
7. **Paper**：无 `McApi`；`McReflect` 与代理仍可用（`org.bukkit.*` 直通，不经映射）。

## 5. 测试与发布

- **JUnit**：`./gradlew test`。启动 GraalPy Context，加载 `mc_proxy.py`；用 fixture 类模拟 MC 前缀判定（判定函数可注入），验证代理包装、链式、字段读写、方法优先、`unwrap()`、缓存。
- **真机冒烟**：构建三端 jar + 测试模组 zip；Fabric / NeoForge 客户端跑 `McApi` 全方法 + 链式代理；Paper 服务器验证无 `McApi` 时脚本回退 `McReflect`。
  - Fabric 生产环境（intermediary）是 JUnit 覆盖不到的关键路径，必须真机验证。
- **发布**：版本 `v1.2.2-pre`；提交后 `git tag v1.2.2-pre && git push origin v1.2.2-pre` 触发 CI（`.github/workflows/build.yml`），`-pre` 自动标为 prerelease。

## 6. 风险与边界

- 代理不改变"从宿主直接拿到的对象"——需 `McReflect.wrap()`。
- 字段名与方法名冲突时无法区分（以方法优先）。
- 自动包装会改变对象身份（`is` 判断失效，`==` 已委托原对象）。
- Fabric 生产环境是唯一无法用 JUnit 覆盖的路径，靠真机冒烟兜底。
- Paper 端 `McApi` 不存在，文档需明确回退方式。

## 7. 验证结果

| 验证项 | 结果 |
|---|---|
| `./gradlew test`（JUnit：`McProxyPythonTest` 10 项 + 既有 API 测试） | 全部通过 |
| Fabric 真机（1.21.11，生产 intermediary） | 16/16 PASS，0 失败；`typeName=net.minecraft.class_2960` |
| NeoForge 真机（1.21.11，官方名） | 16/16 PASS，0 失败；`typeName=net.minecraft.resources.Identifier` |
| Paper 服务器 | 7/7 PASS，0 失败；`McApi` 不存在、`McReflect`/代理对 `org.bukkit.*` 直通 |
| 旧测试模组回归（Fabric/NeoForge/Paper） | 全部 `Successfully ran mod`，无 ERROR |

冒烟用例覆盖：`McApi` shim、`McReflect` shim、`call` 返回值包装、链式方法、字段读写、
`java.lang.Object` 方法（`toString`）、静态字段 + 构造、`McApi` 参数解包、`isInstance`、`unwrap`。

> 注：Fabric 客户端窗口初始化（GLFW）在无显示环境会崩溃，但 Python 模组在崩溃前已完成执行；
> NeoForge 早期窗口需 `xvfb-run`。均与本模组无关。
