# Public API (JythonModApi + jython_api)

This mod provides a set of **bidirectional integration points**: other Java mods register their own API classes / instances here, and Python scripts running inside this mod can call them in two ways.

```
┌────────────────────┐   register()   ┌──────────────────────┐
│  其它 Java 模组      │ ──────────────▶ │  JythonModApi 注册表   │
│  (Fabric/NeoForge/  │                │  modId → apiName →  │
│   Paper)            │                │  Object              │
└────────────────────┘                └──────────┬───────────┘
                                                 │ 活引用（只读视图）
                                                 ▼
┌────────────────────┐                ┌──────────────────────┐
│  Python 脚本        │ ◀────────────── │  API 全局 / jython_api │
│  (main.py / ...)   │   API[...] 或    │  import 钩子          │
└────────────────────┘   from ... import
```

## 1. Java side: registering APIs

### Dependency declaration

Other mods depend on this mod at compile time (`compileOnly` / `modCompileOnly`); at runtime this mod's jar exists alongside them in `mods/` (Fabric/NeoForge) or `plugins/` (Paper).

- **Maven coordinates**: `net.luojiayuan.jython.mod:jython-mod-api:<version>`.
  The repository address and integration example are in [maven.md](maven.md) (`jython-mod-api` is an API-only artifact, used at compile time only);
- **Fabric**: declare `"depends": { "jython-mod": "*" }` in `fabric.mod.json`;
  in code, `import net.luojiayuan.jython.mod.api.JythonModApi;`
- **NeoForge**: declare a dependency on `jythonmod` in `neoforge.mods.toml`;
- **Paper**: `depend: [jython-mod]` in `paper-plugin.yml`.

### Registering

```java
import net.luojiayuan.jython.mod.api.JythonModApi;

// 1) 注册实例：key 自动取类简单名（"TradeApi"）
JythonModApi.register("mymod", new TradeApi());

// 2) 注册 Class 对象：key 自动取类简单名（"Calculator"），Python 侧可调静态方法/构造
JythonModApi.register("mymod", Calculator.class);

// 3) 自定义 key
JythonModApi.register("mymod", "trade", new TradeApi());
```

**When to call**: register during the **earliest** initialization phase of each platform, so that it happens before this mod runs Python scripts:

| Platform | Recommended registration point | Notes |
|------|-----------|------|
| Fabric | `preLaunch` entrypoint | Earlier than any `main` entrypoint, therefore always before Python |
| NeoForge | `@Mod` constructor | Python runs in the `RegisterEvent` phase, after construction |
| Paper | `onLoad()` | Python runs in `onEnable()`, so `onLoad` is always earlier |

> **Timing constraint (important)**: this mod executes Python scripts synchronously during initialization. If your mod declares a dependency on this mod through `depends` (Fabric/NeoForge `depends` makes your mod initialize **after** this mod), registration happens **after** the Python scripts have run — Python scripts that need "late-registered" APIs should delay reading them (e.g. register an event callback, or read them in a later server-start event). The registry is a live reference: **data registered at any time can be read by Python at any time afterwards**.

### Full method surface

| Method | Description |
|------|------|
| `register(String modId, Object api)` | Registers; key is taken automatically from the class simple name |
| `register(String modId, String apiName, Object api)` | Registers with a custom key; may overwrite |
| `get(String modId, String apiName)` | Gets; throws `IllegalArgumentException` if absent |
| `getAll(String modId)` | Read-only Map of all APIs of that mod; empty Map if absent |
| `has(String modId, String apiName)` | Whether it exists |
| `modIds()` | Set of registered mod IDs |
| `unregister(String modId)` | Unregisters an entire mod |
| `unregister(String modId, String apiName)` | Unregisters a single API |

## 2. Python side: calling APIs

When a script runs, the global `API` is injected (a dict-like read-only view); there is also a `jython_api` import hook.

### Option 1: direct access through the global `API`

```python
# 实例：直接调用方法
api = API["mymod"]["TradeApi"]
api.greet("Python")

# Class 对象：静态方法 / 静态字段 / 构造
calc = API["mymod"]["Calculator"]
calc.add(1, 2)          # 静态方法
calc.PI                 # 静态字段

# Class 对象：构造实例（注册的是类）
cls = API["mymod"]["TradeApiClass"]
inst = cls("参数")

# 嵌套类 + 链式 Builder
b = calc.Builder()
b.set(21).build()
```

### Option 2: import hook

```python
# 直取式：import 的即对象
from jython_api.mymod import TradeApi
TradeApi.greet("import")

# 模块式：先拿模组命名空间，再取 API
from jython_api import mymod
mymod.Calculator.add(3, 4)
```

### Interface surface

| Operation | Description |
|------|------|
| `API["modId"]` | Gets the mod namespace; throws `KeyError` if absent |
| `API["modId"]["apiName"]` | Gets the API; throws `KeyError` if absent |
| `"modId" in API` / `"apiName" in API["modId"]` | Membership test |
| `API.get("modId")` / `API["modId"].get("apiName", default)` | Lenient access |
| `API.keys()` / `API["modId"].keys()` | Lists outer mod IDs / inner API names |
| `API.items()` / `values()` / `len(API)` | Standard dict style |

### Value wrapping rules

- Registering an **instance**: the host object is returned directly; method calls are instance method calls;
- Registering a **Class object**: it is wrapped as a callable reference —
  - attribute access → nested classes first, then static fields, then static methods;
  - `class(...)` → constructs an instance;
  - if the return value is a Class, it keeps being wrapped (supports chained Builders).

### Error handling

```python
try:
    API["不存在的模组"]
except KeyError as e:
    pass

try:
    from jython_api.不存在的模组 import X
except ImportError as e:
    pass
```

### Calling between Python modules

The registry can also be used for Python modules to export / call functions and classes from one another:

```python
# 模块 A
from net.luojiayuan.jython.mod.api import JythonModApi

def add(a, b):
    return a + b

JythonModApi.register("modA", "add", add)

# 模块 B
from net.luojiayuan.jython.mod.api import JythonModApi

add = JythonModApi.get("modA", "add")
add(1, 2)      # 3
```

Constraints (measured with GraalPy across Contexts):

- Only **positional arguments** are supported (keyword arguments raise `TypeError`; default parameters work);
- The called function executes in the **defining Context**; the caller blocks while waiting;
- **Bidirectional synchronous calls are forbidden** (A calling B while B calls A deadlocks); use asynchronous events for mutual calls;
- Cross-Context exceptions are wrapped as `ForeignException` (the message contains the original type); prefer expressing errors through return values;
- Objects become invalid when the defining Context closes (clean up registry entries before shutdown/reload).

## 3. Examples

- Full example mod on the Java side: `examples/api-demo-mod/` (Fabric/NeoForge/Paper entry points + `ApiDemoCore.register()`), build task `./gradlew demoJars`;
- Python-side example: `examples/api-demo-python/main.py` (demonstrates direct access, the import hook, Class wrapping, chaining and error handling), build task `./gradlew demoPythonZip`.

Smoke test: put `build/libs/*-demo-*.jar` into the mods/plugins directory of the matching platform, put `build/libs/api-demo-python.zip` into the `jymods/` directory, start the game and look for the `JythonModApi demo` output in the logs.

## Related documentation

- Module structure and available variables: [module.md](module.md)
- Java interop (McReflect etc.): [special-syntax.md (Chinese)](../../special-syntax.md)
