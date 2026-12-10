# 内置 MC API（不再需要 bridge 模组）

jython-mod 自带一层轻量的 MC 适配，Python 模块可以直接调用，不需要额外安装“bridge”模组。

它解决 mapping 本身不负责的事：

1. **MC 对象方法调用**：正式服方法名是 intermediary，普通属性访问找不到。对象代理（`McObjectProxy`）让 `player.getInventory()` 这种写法自动映射；底层也可直接用 `McReflect.invoke(obj, "getInventory")`。
2. **Python 回调 → Java 接口**：Fabric 事件是强类型监听器数组，直接传 Python 函数会 `ArrayStoreException`。用 `CallbackAdapter.adapt(fn, Interface)`。
3. **上下文生命周期**：Loader 保留 GraalPy context，直到服务器停止才统一释放。

## 平台可用性

| 能力 | Fabric | NeoForge | Paper |
|---|---|---|---|
| `McApi` 全局 | ✅ | ✅ | ❌（无 `net.minecraft.*`） |
| 对象代理 / `McReflect` | ✅ | ✅ | ✅（`org.bukkit.*` 直通） |
| `CallbackAdapter` | ✅ | ✅ | ✅ |

> Paper 端没有 `McApi`；脚本改用 `org.bukkit.*` 原生 API，或用 `McReflect.invoke` 反射 Bukkit 对象。

## 1. `McApi` 全局

运行时在 Python 模块命名空间中注入 `McApi`（`mc_proxy.McApiShim` 包装的平台对象，返回值自动代理）：

```python
def main():
    def on_start(server):
        LOGGER.info("seed={}", McApi.seedOf(server))
        LOGGER.info("online={}", McApi.onlinePlayers(server))

    from net.fabricmc.fabric.api.event.lifecycle.v1 import ServerLifecycleEvents
    from net.luojiayuan.jython.mod.mapping import CallbackAdapter
    ServerStarted = java.type("net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents$ServerStarted")
    ServerLifecycleEvents.SERVER_STARTED.register(
        CallbackAdapter.adapt(on_start, ServerStarted))
```

方法（实现位于 `net.luojiayuan.jython.mod.mapping.McApi`，全部经 `McReflect` 反射，不依赖编译期 Minecraft 类型）：

| 方法 | 说明 |
|---|---|
| `McApi.playerOf(source)` | 命令源 → `ServerPlayer`，控制台返回 `None` |
| `McApi.uuidOf(player)` / `nameOf(player)` | 玩家 UUID / 名字 |
| `McApi.seedOf(server)` | 主世界地图种子 |
| `McApi.isOp(source)` | 是否有 moderator 权限 |
| `McApi.heldItemId(player)` | 主手物品 ID，空手返回 `""` |
| `McApi.itemId(stack)` | `ItemStack` → 物品 ID |
| `McApi.countItem(player, id)` | 背包内该物品总数 |
| `McApi.removeItem(player, id, n)` | 最多移除 n 个，返回实际移除数 |
| `McApi.giveItem(player, id, n)` | 给予物品，返回实际放入数 |
| `McApi.send(source, text)` / `sendFailure(...)` | 聊天栏反馈 |
| `McApi.onlinePlayers(server)` | 在线玩家数 |

参数可以是代理对象（`McObjectProxy`），`McApiShim` 会自动解包。

## 2. 对象代理（`McObjectProxy`）

脚本里从 `McReflect` / `McApi` 得到的 Minecraft 对象会自动包装成代理，于是可以直接写 Java 风格调用：

```python
from net.luojiayuan.jython.mod.mapping import McReflect

ident = McReflect.call("net.minecraft.resources.Identifier",
                       "fromNamespaceAndPath", None, "mymod", "thing")
print(ident.getNamespace())   # mymod      ← 方法自动映射
print(ident.getPath())        # thing
print(ident.toString())       # mymod:thing（含 java.lang.Object 方法）
print(ident.typeName())       # 运行时类名（Fabric 生产环境为 net.minecraft.class_xxx）
```

链式调用同样生效：

```python
stack = McReflect.call("net.minecraft.world.item.ItemStack", "<init>", None, apple, 3)
count = stack.getCount()
inv = McReflect.invoke(player, "getInventory")
size = inv.getContainerSize()
```

- **字段**：`obj.field` 读取、`obj.field = value` 写入（方法与字段同名时**方法优先**；`_` 前缀是代理自身属性）。
- **显式包裹**：从宿主直接拿到的对象（例如自己 `java.type(...)` 构造的）不会自动包装，用 `McReflect.wrap(obj)`。
- **取回原始对象**：`proxy.unwrap()`。
- **类型判断**：`McReflect.isInstance(obj, "net.minecraft.server.level.ServerPlayer")` 或 `proxy.isInstance("...")`；`isinstance()` 不适用于代理。
- **不包装的对象**：`String`、数字、枚举、集合本体；集合内元素也不递归包装（需要时对元素再 `wrap()`）。

> 性能：代理每次调用都经过反射 + 解析缓存。热循环里建议先 `unwrap()` 拿原始对象，或直接使用 `McApi` 封装方法。

## 3. `CallbackAdapter`

```python
import java
from net.luojiayuan.jython.mod.mapping import CallbackAdapter

Command = java.type("com.mojang.brigadier.Command")

def run(ctx):
    McApi.send(ctx.getSource(), "hello")
    return 1

node.executes(CallbackAdapter.adapt(run, Command))
```

事件监听器同理。适配器使用 JDK `Proxy`，Python 函数只在被调用时进入对应 GraalPy context，因此不会出现 `PolyglotMapAndFunction` 的类型错误。

## 4. `McReflect.invoke`

当需要调用 `McApi` 没有封装的 MC 方法时（等价于对代理对象的方法调用）：

```python
from net.luojiayuan.jython.mod.mapping import McReflect

world = McReflect.invoke(server, "overworld")
seed = McReflect.invoke(world, "getSeed")      # 自动从 WorldGenLevel 找到
inventory = McReflect.invoke(player, "getInventory")
```

`invoke` 会：
- 遍历目标类的父类与接口（未映射的 JDK/库类按原名直通，如 `toString`）；
- 把 runtime 方法名反向映射成 named 名；
- 选择参数匹配的重载并调用；无方法且无参数时回退读取同名字段。

因此不需要知道 `getSeed` 声明在 `WorldGenLevel` 而不是 `ServerLevel`，也不需要硬编码 `method_xxx`。

## 5. `McReflect` 其他方法

| 方法 | 说明 |
|---|---|
| `McReflect.getClassName(name)` | named 名 → 运行时类名 |
| `McReflect.getClass(name)` | 取得 Java `Class` |
| `McReflect.isInstance(obj, name)` | 类型判断（自动解包代理） |
| `McReflect.runtimeClassName(obj)` | 运行时类名 |
| `McReflect.hasMethod(obj, name)` / `hasField(obj, name)` | 成员探测 |
| `McReflect.getField(obj, name)` / `setField(obj, name, value)` | 实例字段读写 |
| `McReflect.wrap(obj)` | 显式包装为代理 |

> 实现细节见 [设计文档](../design/bplus-mcapi.md)。
