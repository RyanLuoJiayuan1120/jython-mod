# 设计：Java 线程调度库（`scheduler`）

> 状态：已实现，JUnit 10/10 通过；三端真机冒烟见验证小节。

## 1. 背景

GraalPy 的线程模型有三个硬事实（详见下方实测）：

1. 每个 `Context` 有一把 `GlobalInterpreterLock`（`PythonContext$GlobalInterpreterLock extends ReentrantLock`），同一 context 内 Python 代码串行；不同 context 各自独立，可并行。
2. `sys.getswitchinterval()` 默认 **5e-09**（5 纳秒），同 context 多线程 CPU 任务会因频繁交接受拖慢。
3. Python `threading` 的异常只到 stderr；非 daemon 线程会阻塞 `context.close()`。

因此脚本直接 `import threading` 体验差、风险高。更好的做法是**线程完全由 Java 管理**：Python 只提供回调，Java 负责池化、定时、tick、异常、关停与主线程回投。

## 2. 实测数据（GraalPy 25.1.3 / JDK 21，interpreter-only）

| 实验 | 结果 | 结论 |
|---|---|---|
| Java 线程执行已保存的 `Value` | `lambda: 40+2` → 42 | 可从宿主线程回调 Python |
| 同一 `Value` 两线程并发执行 | 正常（GIL 串行） | 值可跨线程使用 |
| 两 Python 线程 CPU 密集 | 533ms（单线程 45ms） | GIL + 5ns 切换开销 |
| 两线程 `time.sleep(0.3)` | 319ms | Python 阻塞释放 GIL |
| 两线程 `java.lang.Thread.sleep(300)` | 512ms | Java 阻塞不释放 GIL |
| 单 context 两宿主线程 CPU | 630ms | 同 context 串行 |
| 两 context 并行 CPU（sum 20M ×2） | 302ms（串行 548ms） | 跨 context 真并行 |
| `context.close()` + 非 daemon 线程 | 等待线程结束（2s sleep → 2.9s） | 关服阻塞风险 |
| `context.close()` + daemon 线程 | 429ms 返回 | daemon 不阻塞 |
| Python 线程异常 | 仅 stderr traceback | 日志不可见 |

## 3. 架构

```
Python 脚本                         Java common（threading 包）
scheduler.runAsync(fn)        →   共享 ScheduledExecutorService（daemon，命名 jython-mod-worker-N）
scheduler.runOnMainThread(fn) →   PlatformHooks.executeOnMainThread（捕获的主线程执行器）
scheduler.after/every(ticks)  →   ThreadScheduler.tickAll()（平台 tick 事件驱动）
scheduler.afterSeconds/everySeconds → 共享定时执行器
handle.cancel()               →   Future.cancel / 从 tick 队列移除
scheduler.isMainThread()      →   PlatformHooks.isOnMainThread()
```

要点：

- **每个模块一个 `ThreadScheduler`**（`forModule(moduleId)`），任务队列/句柄隔离；共享一个 worker 池，大小由 `schedulerWorkers` 配置（默认 4）。
- **主线程执行器由平台在生命周期事件中捕获**：Fabric 客户端用 `client::execute`、服务端用 `server::execute`；NeoForge 客户端用反射调用 `Minecraft.getInstance().execute`（客户端类不在该 source set 编译路径）、服务端 `server::execute`；Paper 用 `BukkitScheduler.runTask`。
- **主线程优先服务器线程**：单人/集成服务器下，服务端线程是脚本改游戏状态的目标线程。
- **tick 驱动**：Fabric `ServerTickEvents`/`ClientTickEvents`；NeoForge `ServerTickEvent.Post`/`ClientTickEvent.Post`；Paper `runTaskTimer`。
- **异常统一收口**：`Value.execute()` 外层 try/catch → `LOGGER.error(模块, 任务标签, 堆栈)`。
- **关停**：平台停止事件调用 `ThreadScheduler.shutdownAll()`（取消句柄、清空 tick 队列、`shutdown` + 5s `awaitTermination`），随后 `Loader.closeAll()` 关闭 context。worker 池在下次使用时惰性重建（Paper `/reload` 可用）。
- **早期调用**：主线程执行器尚未捕获时，`runOnMainThread` 的任务进入平台待执行队列，捕获后立即排空。

## 4. API

Python（全局 `scheduler`，方法 camelCase）：

| 方法 | 线程 | 返回 |
|---|---|---|
| `runAsync(fn)` | worker 池 | `TaskHandle` |
| `runOnMainThread(fn)` | 主线程 | `TaskHandle` |
| `after(ticks, fn)` | 主线程 | `TaskHandle` |
| `every(ticks, fn)` | 主线程 | `TaskHandle` |
| `afterSeconds(sec, fn)` | worker 池 | `TaskHandle` |
| `everySeconds(sec, fn)` | worker 池 | `TaskHandle` |
| `isMainThread()` | — | bool |
| `handle.cancel()` / `isCancelled()` | — | bool |

回调只接受无参函数（闭包捕获变量），避免跨线程参数转换问题。

## 5. 文件改动

| 文件 | 内容 |
|---|---|
| `common/.../threading/ThreadScheduler.java` | 新增：调度核心（共享池、per-module 队列、tick、关停） |
| `common/.../threading/TaskHandle.java` | 新增：取消/状态 |
| `common/.../threading/TickTask.java` | 新增：tick 任务 |
| `common/.../platform/PlatformHooks.java` | 新增 `executeOnMainThread` / `isOnMainThread` 默认实现 |
| `common/.../config/ModConfig.java` | 新增 `schedulerWorkers`（默认 4） |
| `common/.../engine/graalpy/GpRunner.java` | 注入 `scheduler` 全局 |
| `common/.../loader/Loader.java` | 传模块 id 给 GpRunner |
| `fabric/.../Jythonmod.java`、`JythonModClient.java`、`JythonModServer.java`、`FabricPlatformHooks.java` | 主线程捕获、tick、关停 |
| `neoforge/.../JythonModNeoForge.java`、`NeoForgePlatformHooks.java` | 同上（客户端执行器反射实现） |
| `paper/.../JythonModPaper.java`、`PaperPlatformHooks.java` | Bukkit 调度器 + 关停 |
| `src/test/.../threading/ThreadSchedulerTest.java` | 新增：10 项单测 |

## 6. 验证

- `ThreadSchedulerTest`：`runAsync`、`runOnMainThread`、`after`、`every`、`afterSeconds`、`everySeconds`、取消、`isMainThread`、关停、per-module 隔离 —— **10/10 通过**。
- 三端编译（main/client/neoforge/paper）通过。
- 三端真机冒烟：见提交说明（Fabric/NeoForge/Paper 各跑一次异步 + 主线程 + tick 用例）。

## 7. 限制

- 同一模块内 GIL 串行，`runAsync` 不加速 CPU 密集 Python。
- `cancel()` 不中断已在执行的任务（`Future.cancel(false)`）。
- 关服时未完成任务被取消，需自行持久化。
- 客户端"主线程"在单人环境优先是服务器线程；纯客户端渲染任务应通过客户端事件完成。

## 8. 真机验证（v1.2.3-pre）

测试模块 `test_scheduler.zip`：异步、主线程、`after(2)`、`every(5)`、`afterSeconds(0.5)`、取消。

| 平台 | 结果 |
|---|---|
| Paper 服务器 | `start isMain=True`；`main ran isMain=True`（Server thread）；`async ran` 在 `jython-mod-worker-1`；`afterSeconds` 在 `jython-mod-worker-2`；`after2` 与 `every5` 在 Server thread；0 ERROR |
| NeoForge 客户端 | `start isMain=False`（modloading 线程，符合预期）；`main ran isMain=True`（Render thread）；`after2`/`every5` 在 Render thread；无崩溃 |
| Fabric 客户端 | 早期 `runOnMainThread` 入队，`CLIENT_STARTED` 捕获后立即执行（`main ran isMain=True`，Render thread）；tick 任务正常；无崩溃 |

期间修复的三个问题：

1. `scheduler` 未加入 `zipimporter` 的 `_INJECTED_GLOBALS`，模块内 `NameError`。
2. Fabric 客户端入口重复 `PlatformHooks.set(new FabricPlatformHooks())`，导致早期排队的主线程任务随旧实例丢失；改为 `isInitialized()` 后复用实例。
3. NeoForge `FMLClientSetupEvent` 不在 Render thread 上触发，捕获的线程不是客户端主线程；改用反射调用 `Minecraft.isSameThread()` 判断。
