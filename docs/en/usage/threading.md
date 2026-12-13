# Threads and scheduling (Java threading library)

The mod bundles a **Java-driven scheduling library**, exposed to each Python module as the global `scheduler`. It is recommended over `import threading`: thread pool, timers, tick scheduling, cancellation, exceptions and shutdown are all managed on the Java side.

> Why not Python `threading`?
> - Every GraalPy `Context` has one GIL (`GlobalInterpreterLock`), so Python code within a module is always serial;
> - The default `sys.getswitchinterval()` is only **5 nanoseconds**, so multiple CPU threads slow each other down (measured 533ms → 45ms single-threaded);
> - Uncaught exceptions in Python threads are only printed to stderr and do not reach the mod logs;
> - Non-daemon threads make `context.close()` block (long tasks can delay shutdown);
> - `threading.get_ident()` is unreliable for host threads.
>
> The scheduling library does not change the GIL fact: it only decides which thread code runs on. For CPU-heavy work, still prefer splitting it across modules (each has its own context and can truly run in parallel) or handing it to Java.

## API

`scheduler` is injected by the runtime, one instance per module (method names are camelCase, as in Java):

| Method | Executing thread | Description |
|---|---|---|
| `scheduler.runAsync(fn)` | Java worker pool | Runs in the background, returns a `TaskHandle` |
| `scheduler.runOnMainThread(fn)` | Game main thread | Modifying worlds/entities/inventories must go through here |
| `scheduler.after(ticks, fn)` | Main thread | Runs once after N ticks |
| `scheduler.every(ticks, fn)` | Main thread | Runs every N ticks until cancelled |
| `scheduler.afterSeconds(sec, fn)` | Java worker pool | Runs once after a wall-clock delay |
| `scheduler.everySeconds(sec, fn)` | Java worker pool | Runs periodically on the wall clock until cancelled |
| `scheduler.isMainThread()` | — | Whether the current thread is the main thread |
| `handle.cancel()` / `handle.isCancelled()` | — | Cancel / query a task |

> Callbacks accept **no-argument functions** only (capture variables with closures):
> ```python
> x = 1
> scheduler.runAsync(lambda: LOGGER.info("x=" + str(x)))
> ```

## Example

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

## Thread safety rules

1. **Worlds/entities/inventories/registries/client rendering**: may only be touched on the main thread → `runOnMainThread` / `after` / `every`.
2. **Network, files, compression, pure computation preparation**: use `runAsync` (does not block ticks).
3. **Do not call back into game events or call the MC API directly from a background thread**.
4. Handle exceptions yourself inside tasks (the library logs them, but business errors should still be handled explicitly).
5. All unfinished tasks are cancelled on shutdown — persist important data synchronously; do not rely on background tasks completing at shutdown.

## Platform notes

| Platform | "Main thread" | Tick driver | Shutdown |
|---|---|---|---|
| Fabric client | Client thread (when there is no server) | `ClientTickEvents` | Cancelled when the server stops |
| Fabric server / single player | Server thread (preferred) | `ServerTickEvents` | `SERVER_STOPPED` |
| NeoForge | Server thread if available, otherwise client thread | `ServerTickEvent.Post` / client tick | `ServerStoppingEvent` |
| Paper | Bukkit main thread | `runTaskTimer` | `onDisable` |

> In single-player (integrated server) mode, "main thread" prefers the server thread, because scripts mostly need to change server-side state.

## Configuration

The worker pool size is controlled by `schedulerWorkers` in `config/jython-mod.json` (default 4, range 1–32):

```json
{ "schedulerWorkers": 4 }
```

A restart is required for changes to take effect. Threads are named `jython-mod-worker-N` for easier diagnosis.

## GIL and parallelism (measured)

- Python within the same module is serial (GIL); `runAsync` does not make CPU-heavy code faster.
- Different modules are different `Context`s, each with its own GIL → **true parallelism across modules** (measured: two contexts in parallel 302ms vs serial 548ms).
- Python-native blocking (`time.sleep`, Python sockets/files) releases the GIL; **Java blocking calls do not** (`java.lang.Thread.sleep` runs the two threads serially) — so blocking I/O in background tasks should preferably use Python-native implementations, or be dispatched asynchronously on the Java side.
