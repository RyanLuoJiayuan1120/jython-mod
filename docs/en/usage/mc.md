# Built-in MC API (no bridge mod needed anymore)

jython-mod ships a lightweight MC adapter that Python modules can call directly, with no extra "bridge" mod installed.

It solves the things mapping itself does not handle:

1. **Calling MC object methods**: production method names are intermediary and plain attribute access cannot find them. The object proxy (`McObjectProxy`) maps calls such as `player.getInventory()` automatically; underneath you can also use `McReflect.invoke(obj, "getInventory")` directly.
2. **Python callbacks → Java interfaces**: Fabric events are strongly typed listener arrays, and passing a Python function directly raises `ArrayStoreException`. Use `CallbackAdapter.adapt(fn, Interface)`.
3. **Context lifecycle**: the loader keeps GraalPy contexts until the server stops, and then releases them all.

## Platform availability

| Capability | Fabric | NeoForge | Paper |
|---|---|---|---|
| `McApi` global | ✅ | ✅ | ❌ (no `net.minecraft.*`) |
| Object proxy / `McReflect` | ✅ | ✅ | ✅ (`org.bukkit.*` passes through) |
| `CallbackAdapter` | ✅ | ✅ | ✅ |

> Paper has no `McApi`; scripts should use the native `org.bukkit.*` API instead, or reflect on Bukkit objects with `McReflect.invoke`.

## 1. The `McApi` global

At runtime `McApi` is injected into the Python module namespace (a `mc_proxy.McApiShim` wrapping the platform object; return values are proxied automatically):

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

Methods (implemented in `net.luojiayuan.jython.mod.mapping.McApi`, all through `McReflect` reflection, with no compile-time dependency on Minecraft types):

| Method | Description |
|---|---|
| `McApi.playerOf(source)` | Command source → `ServerPlayer`; returns `None` for the console |
| `McApi.uuidOf(player)` / `nameOf(player)` | Player UUID / name |
| `McApi.seedOf(server)` | Overworld map seed |
| `McApi.isOp(source)` | Whether it has moderator permission |
| `McApi.heldItemId(player)` | Main-hand item ID; returns `""` for an empty hand |
| `McApi.itemId(stack)` | `ItemStack` → item ID |
| `McApi.countItem(player, id)` | Total count of that item in the inventory |
| `McApi.removeItem(player, id, n)` | Removes at most n, returns the number actually removed |
| `McApi.giveItem(player, id, n)` | Gives items, returns the number actually added |
| `McApi.send(source, text)` / `sendFailure(...)` | Chat feedback |
| `McApi.onlinePlayers(server)` | Number of online players |

Arguments may be proxy objects (`McObjectProxy`); `McApiShim` unwraps them automatically.

## 2. Object proxies (`McObjectProxy`)

Minecraft objects obtained from `McReflect` / `McApi` are wrapped as proxies automatically, so Java-style calls can be written directly:

```python
from net.luojiayuan.jython.mod.mapping import McReflect

ident = McReflect.call("net.minecraft.resources.Identifier",
                       "fromNamespaceAndPath", None, "mymod", "thing")
print(ident.getNamespace())   # mymod      ← 方法自动映射
print(ident.getPath())        # thing
print(ident.toString())       # mymod:thing（含 java.lang.Object 方法）
print(ident.typeName())       # 运行时类名（Fabric 生产环境为 net.minecraft.class_xxx）
```

Chained calls work as well:

```python
stack = McReflect.call("net.minecraft.world.item.ItemStack", "<init>", None, apple, 3)
count = stack.getCount()
inv = McReflect.invoke(player, "getInventory")
size = inv.getContainerSize()
```

- **Fields**: `obj.field` reads, `obj.field = value` writes (when a method and a field share a name, **the method wins**; the `_` prefix is for the proxy's own attributes).
- **Explicit wrapping**: objects obtained directly from the host (e.g. those you construct yourself with `java.type(...)`) are not wrapped automatically; use `McReflect.wrap(obj)`.
- **Getting the original object**: `proxy.unwrap()`.
- **Type checks**: `McReflect.isInstance(obj, "net.minecraft.server.level.ServerPlayer")` or `proxy.isInstance("...")`; `isinstance()` does not work with proxies.
- **Objects that are not wrapped**: `String`, numbers, enums, and collections themselves; elements inside collections are not wrapped recursively (call `wrap()` on them when needed).

> Performance: every proxy call goes through reflection + resolution caching. In hot loops, prefer `unwrap()` first to get the original object, or use the `McApi` wrapper methods directly.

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

Event listeners work the same way. The adapter uses the JDK `Proxy`; the Python function only enters the corresponding GraalPy context when it is called, so the `PolyglotMapAndFunction` type errors do not occur.

## 4. `McReflect.invoke`

For calling MC methods that `McApi` does not wrap (equivalent to a method call on a proxy object):

```python
from net.luojiayuan.jython.mod.mapping import McReflect

world = McReflect.invoke(server, "overworld")
seed = McReflect.invoke(world, "getSeed")      # 自动从 WorldGenLevel 找到
inventory = McReflect.invoke(player, "getInventory")
```

`invoke` will:
- walk the target class's superclasses and interfaces (unmapped JDK/library classes pass through by their original names, e.g. `toString`);
- reverse-map the runtime method name to the named name;
- pick the matching overload and call it; when there is no method and no arguments, fall back to reading a field with the same name.

Therefore you do not need to know that `getSeed` is declared on `WorldGenLevel` rather than `ServerLevel`, and you do not need to hard-code `method_xxx`.

## 5. Other `McReflect` methods

| Method | Description |
|---|---|
| `McReflect.getClassName(name)` | named name → runtime class name |
| `McReflect.getClass(name)` | Get the Java `Class` |
| `McReflect.isInstance(obj, name)` | Type check (unwraps proxies automatically) |
| `McReflect.runtimeClassName(obj)` | Runtime class name |
| `McReflect.hasMethod(obj, name)` / `hasField(obj, name)` | Member probing |
| `McReflect.getField(obj, name)` / `setField(obj, name, value)` | Instance field reads/writes |
| `McReflect.wrap(obj)` | Explicitly wrap as a proxy |

> Implementation details are in the [design document (Chinese)](../../design/bplus-mcapi.md).
