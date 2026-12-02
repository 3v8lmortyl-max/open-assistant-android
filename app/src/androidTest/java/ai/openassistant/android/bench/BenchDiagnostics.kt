package ai.openassistant.android.bench

import ai.openassistant.android.agent.android.Bounded
import ai.openassistant.android.agent.android.ThreadDumps
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedDeque
import java.util.concurrent.atomic.AtomicReference

/**
 * Where the benchmark is right now: the current task and the stack of named operations in progress
 * (with the thread running each). Read by [BenchWatchdog] when the suite stalls.
 */
object BenchTrace {
    private class Op(val name: String, val thread: String, val startedMs: Long)

    @Volatile var task: String? = null
        private set
    @Volatile var taskIndex: Int = 0
        private set
    @Volatile var taskCount: Int = 0
        private set
    @Volatile var taskStartedMs: Long = 0
        private set
    private val ops = ConcurrentLinkedDeque<Op>()

    /** Coroutine scopes running agent work for the current task; cancelled by the watchdog on a stall. */
    private val activeWork = ConcurrentHashMap.newKeySet<CoroutineScope>()

    fun registerWork(scope: CoroutineScope) {
        activeWork += scope
    }

    fun unregisterWork(scope: CoroutineScope) {
        activeWork -= scope
    }

    fun activeWorkCount(): Int = activeWork.size

    /**
     * Cancels all registered agent work. Needed because a benchmark thread blocked in a call that
     * ignores interrupts never reaches the `finally` that would cancel its task's scope.
     */
    fun cancelActiveWork(reason: String): Int {
        val scopes = activeWork.toList()
        scopes.forEach { it.cancel(CancellationException(reason)) }
        activeWork.removeAll(scopes.toSet())
        return scopes.size
    }

    fun startTask(id: String, index: Int, count: Int) {
        task = id
        taskIndex = index
        taskCount = count
        taskStartedMs = SystemClock.elapsedRealtime()
        ops.clear()
    }

    fun endTask() {
        task = null
        ops.clear()
    }

    fun reset() {
        endTask()
        taskIndex = 0
        taskCount = 0
        activeWork.clear()
    }

    /** Runs [block] as a named operation (also around suspend calls: the function is inline). */
    inline fun <T> op(name: String, block: () -> T): T {
        val handle = enter(name)
        try {
            return block()
        } finally {
            exit(handle)
        }
    }

    @PublishedApi internal fun enter(name: String): Any =
        Op(name, Thread.currentThread().name, SystemClock.elapsedRealtime()).also { ops.addLast(it) }

    @PublishedApi internal fun exit(handle: Any) {
        ops.remove(handle)
    }

    /** One line: task, its position, and the operations in progress, innermost last. */
    fun describe(now: Long = SystemClock.elapsedRealtime()): String {
        val t = task ?: return "no benchmark task in progress"
        val current = ops.toList().joinToString(" > ") { "${it.name} [${it.thread}, ${now - it.startedMs} ms]" }.ifEmpty { "(between operations)" }
        return "task '$t' ($taskIndex/$taskCount, running ${now - taskStartedMs} ms), operation: $current"
    }
}

/**
 * Parses the `bench_timeout_ms` instrumentation argument. Only a positive whole number of
 * milliseconds is accepted; anything else fails the test before the benchmark starts. In particular 0
 * is rejected: `Thread.join(0)` would wait forever, i.e. disable the limit.
 */
object BenchTimeoutArg {
    const val NAME = "bench_timeout_ms"

    fun parse(raw: String?, default: Long): Long {
        if (raw == null) return default
        val text = raw.trim()
        require(Regex("-?\\d+").matches(text)) { "$NAME must be a positive whole number of milliseconds, got '$raw'" }
        val value = text.toLongOrNull() ?: throw IllegalArgumentException("$NAME is out of range (larger than ${Long.MAX_VALUE}): '$raw'")
        require(value > 0) { "$NAME must be greater than 0 (0 would disable the limit), got $value" }
        return value
    }
}

/** Counts of threads the benchmark machinery can leave behind (measurement only). */
object BenchThreads {
    fun census(): String {
        val live = Thread.getAllStackTraces().keys.filter { it.isAlive }
        val helpers = live.count { it.name.startsWith(Bounded.HELPER_PREFIX) }
        val runners = live.count { it.name == BenchWatchdog.RUNNER_THREAD }
        val workers = live.count { it.name.startsWith("DefaultDispatcher") }
        val nonDaemon = live.filter { !it.isDaemon }.map { it.name }.sorted()
        return "threads=${live.size} bounded-helpers=$helpers bench-runner=$runners coroutine-workers=$workers active-task-scopes=${BenchTrace.activeWorkCount()} non-daemon=$nonDaemon"
    }
}

/** The benchmark exceeded its time limit. Carries the task, operation and stacks in its message. */
class BenchTimeoutException(message: String) : AssertionError(message)

/**
 * Runs the benchmark body on a dedicated "bench-runner" thread with a hard time limit. JUnit 4.13's
 * own Timeout rule records only the test thread's stack; a stall here can be on the main thread
 * (ActivityScenario waits for it to go idle) or in a helper, so on expiry this:
 *
 * 1. logs a full dump — benchmark, instrumentation, main, bounded-helper and busy coroutine threads —
 *    to logcat (tag [STALL_TAG]);
 * 2. fails with a message that names the task, the operation in progress and the top frames of the
 *    benchmark and main threads, which Gradle prints in the CI log;
 * 3. interrupts the runner thread and reports whether it is still blocked afterwards.
 *
 * The runner thread is a daemon and is always interrupted if still alive when this returns.
 */
object BenchWatchdog {
    const val RUNNER_THREAD = "bench-runner"
    const val STALL_TAG = "OA-BENCH-STALL"
    private const val INTERRUPT_GRACE_MS = 5_000L

    fun <T> runWithTimeout(
        label: String,
        timeoutMs: Long,
        log: (String) -> Unit = { line -> Log.e(STALL_TAG, line) },
        body: () -> T,
    ): T {
        // Thread.join(0) waits forever and a negative limit throws only after the thread started.
        require(timeoutMs > 0) { "$label: timeout must be > 0 ms, got $timeoutMs" }
        val result = AtomicReference<Result<T>?>()
        val runner = Thread({
            result.set(runCatching(body))
        }, RUNNER_THREAD).apply { isDaemon = true }
        val instrumentation = Thread.currentThread()
        runner.start()
        try {
            runner.join(timeoutMs)
            if (runner.isAlive) {
                // Capture everything before interrupting: the interrupt may end the blocked thread.
                val where = BenchTrace.describe()
                val dump = fullDump(runner, instrumentation)
                // Line 2 of the failure message: Gradle prints only the first two lines in CI logs.
                val blockedAt = buildString {
                    append("Blocked at - benchmark: ").append(ThreadDumps.keyFrames(runner))
                    helpers().forEach { append(" | ").append(it.name).append(": ").append(ThreadDumps.keyFrames(it)) }
                    append(" | main: ").append(ThreadDumps.keyFrames(ThreadDumps.mainThread()))
                }
                val stacks = buildString {
                    append(ThreadDumps.format("benchmark thread", runner, maxFrames = 20))
                    append(ThreadDumps.format("main thread", ThreadDumps.mainThread(), maxFrames = 15))
                    helpers().forEach { append(ThreadDumps.format("bounded helper", it, maxFrames = 10)) }
                }
                log("$label exceeded $timeoutMs ms — $where")
                log(blockedAt)
                dump.chunked(3_500).forEach(log)
                // Stop agent work first: the runner may be blocked where its own `finally` never runs.
                val cancelled = BenchTrace.cancelActiveWork("$label exceeded $timeoutMs ms")
                log("cancelled $cancelled active task scope(s)")
                runner.interrupt()
                runner.join(INTERRUPT_GRACE_MS)
                throw BenchTimeoutException(buildString {
                    append(label).append(" exceeded its ").append(timeoutMs).append(" ms limit in ").append(where).append('\n')
                    append(blockedAt).append('\n')
                    append(stacks)
                    append("Cancelled ").append(cancelled).append(" active task scope(s).\n")
                    append(if (runner.isAlive) "Benchmark thread is still blocked after interrupt (non-interruptible wait).\n" else "Benchmark thread stopped after interrupt.\n")
                    append("Full thread dump: logcat tag ").append(STALL_TAG).append('.')
                })
            }
            return result.get()!!.getOrThrow()
        } finally {
            if (runner.isAlive) runner.interrupt()
        }
    }

    private fun helpers(): List<Thread> =
        Thread.getAllStackTraces().keys.filter { it.isAlive && it.name.startsWith(Bounded.HELPER_PREFIX) }

    private fun fullDump(runner: Thread, instrumentation: Thread): String = buildString {
        append("=== FULL THREAD DUMP (relevant threads) ===\n")
        append(ThreadDumps.format("benchmark thread", runner, maxFrames = 60))
        append(ThreadDumps.format("instrumentation thread", instrumentation, maxFrames = 30))
        append(ThreadDumps.format("main thread", ThreadDumps.mainThread(), maxFrames = 60))
        helpers().forEach { append(ThreadDumps.format("bounded helper", it, maxFrames = 40)) }
        // Coroutine workers that are running our code (idle workers only show the scheduler's park).
        Thread.getAllStackTraces().filter { (t, frames) ->
            t.name.startsWith("DefaultDispatcher") && frames.any { it.className.startsWith("ai.openassistant") }
        }.keys.forEach { append(ThreadDumps.format("coroutine worker", it, maxFrames = 40)) }
    }
}
