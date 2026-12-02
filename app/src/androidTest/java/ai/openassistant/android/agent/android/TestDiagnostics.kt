package ai.openassistant.android.agent.android

import android.os.Looper
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/** Test-only thread-dump formatting for stall diagnostics. */
object ThreadDumps {
    fun mainThread(): Thread = Looper.getMainLooper().thread

    fun format(label: String, thread: Thread, maxFrames: Int = 25): String = buildString {
        append("--- ").append(label).append(": \"").append(thread.name).append("\" state=").append(thread.state).append('\n')
        val frames = thread.stackTrace
        frames.take(maxFrames).forEach { append("    at ").append(it).append('\n') }
        if (frames.size > maxFrames) append("    ... ").append(frames.size - maxFrames).append(" more frames\n")
    }

    private val plumbing = listOf("sun.misc.Unsafe", "jdk.internal.misc.Unsafe", "java.util.concurrent.locks.", "dalvik.system.VMStack", "java.lang.Thread.getStackTrace")

    /**
     * One line: the top [count] frames that say where a thread is blocked, skipping lock/park plumbing,
     * innermost first — e.g. `CountDownLatch.await:278 < Bounded.call:50 < A11yTestSupport.shell:34`.
     * Gradle prints only the first two lines of a failure message in CI logs, so this goes there.
     */
    fun keyFrames(thread: Thread, count: Int = 5): String =
        thread.stackTrace.filterNot { f -> plumbing.any { "${f.className}.${f.methodName}".startsWith(it) } }
            .take(count)
            .joinToString(" < ") { "${it.className.substringAfterLast('.')}.${it.methodName}:${it.lineNumber}" }
            .ifEmpty { "(no frames; state=${thread.state})" }
}

/** A blocking operation did not finish in time. An AssertionError, so the test fails visibly. */
class BoundedTimeoutException(message: String) : AssertionError(message)

/**
 * Runs a blocking test operation that has no timeout of its own (e.g. `ActivityScenario.onActivity`,
 * which waits for the main thread to go idle; reading a shell command's output) on a named daemon
 * helper thread, and fails with the helper's and the main thread's stacks if it does not finish.
 *
 * The operation itself is unchanged and is not retried or replaced. On a timeout the helper is
 * interrupted; framework waits that ignore interrupts keep the daemon helper until they return, and
 * the exception says so — nothing is hidden.
 */
object Bounded {
    const val HELPER_PREFIX = "bounded-"
    private val seq = AtomicInteger()

    fun <T> call(operation: String, timeoutMs: Long, block: () -> T): T {
        val result = AtomicReference<Result<T>?>()
        val done = CountDownLatch(1)
        val helper = Thread({
            try {
                result.set(Result.success(block()))
            } catch (t: Throwable) {
                result.set(Result.failure(t))
            } finally {
                done.countDown()
            }
        }, HELPER_PREFIX + seq.incrementAndGet()).apply { isDaemon = true }
        helper.start()
        if (!done.await(timeoutMs, TimeUnit.MILLISECONDS)) {
            val message = buildString {
                append("Operation '").append(operation).append("' did not finish within ").append(timeoutMs).append(" ms; ")
                append("helper at: ").append(ThreadDumps.keyFrames(helper)).append("; main at: ").append(ThreadDumps.keyFrames(ThreadDumps.mainThread())).append('\n')
                append(ThreadDumps.format("blocked helper", helper))
                append(ThreadDumps.format("main thread", ThreadDumps.mainThread(), maxFrames = 15))
            }
            helper.interrupt()
            throw BoundedTimeoutException(message)
        }
        return result.get()!!.getOrThrow()
    }
}
