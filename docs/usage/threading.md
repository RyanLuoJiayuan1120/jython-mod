# 线程与调度（Java 线程库）

模组内置一套 **Java 驱动的调度库**，以全局变量 `scheduler` 暴露给每个 Python 模块。推荐用它代替 `import threading`：线程池、定时、tick 调度、取消、异常与关停全部在 Java 侧管理。

> 为什么不用 Python `threading`？
> - GraalPy 每个 `Context` 有一把 GIL（`GlobalInterpreterLock`），同一模块内 Python 代码永远串行；
> - 默认 `sys.getswitchinterval()` 只有 **5 纳秒**，多个 CPU 线程会互相拖慢（实测 533ms → 单线程 45ms）；
> - Python 线程未捕获异常只打印到 stderr，不进模组日志；
> - 非 daemon 线程会让 `context.close()` 阻塞（长任务可拖住关服）；
> - `threading.get_ident()` 对宿主线程不可靠。
>
> 调度库不改变 GIL 事实：它只决定代码在哪个线程跑。CPU 密集仍建议拆分到多个模块（各自独立 context，可真并行）或交给 Java。

## API

`scheduler` 由运行时注入，每个模块一个实例（方法名为 camelCase，与 Java 一致）：

| 方法 | 执行线程 | 说明 |
|---|---|---|
| `scheduler.runAsync(fn)` | Java worker 池 | 后台执行，返回 `TaskHandle` |
| `scheduler.runOnMainThread(fn)` | 游戏主线程 | 修改世界/实体/背包必须走这里 |
| `scheduler.after(ticks, fn)` | 主线程 | N tick 后执行一次 |
| `scheduler.every(ticks, fn)` | 主线程 | 每 N tick 执行，直到取消 |
| `scheduler.afterSeconds(sec, fn)` | Java worker 池 | 墙钟延迟执行一次 |
| `scheduler.everySeconds(sec, fn)` | Java worker 池 | 墙钟周期执行，直到取消 |
| `scheduler.isMainThread()` | — | 当前是否主线程 |
| `handle.cancel()` / `handle.isCancelled()` | — | 取消 / 查询任务 |

> 回调只接受**无参函数**（用闭包捕获变量）：
> ```python
> x = 1
> scheduler.runAsync(lambda: LOGGER.info("x=" + str(x)))
> ```

## 示例

```python
def main():
    # 后台做 I/O / 计算准备，完成后回到主线程应用结果
    def work():
        data = compute_offline()          # 不要在这里碰世界/实体
        scheduler.runOnMainThread(lambda: apply_result(data))

    scheduler.runAsync(work)

    # 每 20 tick（约 1 秒）检查一次
    handle = scheduler.every(20, lambda: check_state())

    # 5 秒后停止
    scheduler.afterSeconds(5, lambda: handle.cancel())

    LOGGER.info("is_main_thread=%s", scheduler.isMainThread())
```

## 线程安全规则

1. **世界/实体/背包/注册表/客户端渲染**：只能在主线程操作 → `runOnMainThread` / `after` / `every`。
2. **网络、文件、压缩、纯计算准备**：放 `runAsync`（不阻塞 tick）。
3. **不要在后台线程里回调游戏事件或直接调用 MC API**。
4. 任务里要自己兜底异常（库会记录，但业务错误仍应显式处理）。
5. 关服时所有未完成任务会被取消——重要数据请同步落盘，不要依赖后台任务在关服时完成。

## 平台说明

| 平台 | "主线程" | tick 驱动 | 关停 |
|---|---|---|---|
| Fabric 客户端 | 客户端线程（无服务器时） | `ClientTickEvents` | 服务器停止时取消 |
| Fabric 服务端 / 单人 | 服务器线程（优先） | `ServerTickEvents` | `SERVER_STOPPED` |
| NeoForge | 服务器线程优先，否则客户端线程 | `ServerTickEvent.Post` / 客户端 tick | `ServerStoppingEvent` |
| Paper | Bukkit 主线程 | `runTaskTimer` | `onDisable` |

> 单人（集成服务器）环境下"主线程"优先指向服务器线程，因为脚本大多需要改服务端状态。

## 配置

worker 池大小由 `config/jython-mod.json` 的 `schedulerWorkers` 控制（默认 4，范围 1–32）：

```json
{ "schedulerWorkers": 4 }
```

修改后需重启生效。线程命名 `jython-mod-worker-N`，便于排查。

## GIL 与并行（实测）

- 同一模块内 Python 串行（GIL）；`runAsync` 不会让 CPU 密集代码变快。
- 不同模块是不同 `Context`，各有独立 GIL → **跨模块可真并行**（实测两个 context 并行 302ms vs 串行 548ms）。
- Python 自身阻塞（`time.sleep`、Python socket/文件）会释放 GIL；**Java 阻塞调用不释放**（`java.lang.Thread.sleep` 两线程串行）——所以后台任务里的阻塞 I/O 尽量用 Python 原生实现，或在 Java 侧异步派发。
