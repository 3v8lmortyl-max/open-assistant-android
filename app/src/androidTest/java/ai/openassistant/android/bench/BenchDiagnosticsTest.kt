package ai.openassistant.android.bench

import ai.openassistant.android.agent.android.A11yTestSupport
import ai.openassistant.android.agent.android.AccessibilityDevicePort
import ai.openassistant.android.agent.android.Bounded
import ai.openassistant.android.agent.android.BoundedTimeoutException
import ai.openassistant.android.agent.task.TaskRunner
import ai.openassistant.android.agent.task.TaskState
import ai.openassistant.android.fixture.FixtureActivity
import ai.openassistant.android.fixture.FixtureState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/**
 * The benchmark's stall diagnostics, on real threads, a really blocked main thread and a real slow
 * shell command. Each stall must name the task and operation, carry the blocked stacks, and leave no
 * diagnostic thread behind.
 */
@RunWith(AndroidJUnit4::class)
class BenchDiagnosticsTest {
    @After fun resetTrace() = BenchTrace.reset()

    private fun threads(prefix: String) = Thread.getAllStackTraces().keys.filter { it.isAlive && it.name.startsWith(prefix) }.toSet()

    private fun awaitGone(what: String, timeoutMs: Long = 10_000, alive: () -> Collection<Thread>) {
        val end = SystemClock.uptimeMillis() + timeoutMs
        while (alive().isNotEmpty() && SystemClock.uptimeMillis() < end) Thread.sleep(50)
        assertTrue("$what still alive: ${alive().map { it.name }}", alive().isEmpty())
    }

    @Test fun watchdogReturnsTheResultAndStopsItsThread() {
        assertEquals(42, BenchWatchdog.runWithTimeout("probe", 5_000, log = {}) { 42 })
        awaitGone("runner thread") { threads(BenchWatchdog.RUNNER_THREAD) }
    }

    @Test fun watchdogPropagatesFailuresUnchanged() {
        val e = assertThrows(IllegalStateException::class.java) {
            BenchWatchdog.runWithTimeout<Unit>("probe", 5_000, log = {}) { throw IllegalStateException("boom") }
        }
        assertEquals("boom", e.message)
        awaitGone("runner thread") { threads(BenchWatchdog.RUNNER_THREAD) }
    }

    @Test fun stallNamesTaskOperationAndStacksThenCleansUp() {
        val logged = Collections.synchronizedList(mutableListOf<String>())
        val never = CountDownLatch(1)
        BenchTrace.startTask("fake-task", 3, 25)
        val e = assertThrows(BenchTimeoutException::class.java) {
            BenchWatchdog.runWithTimeout<Unit>("BenchmarkTest.runSuite", 1_500, log = { logged += it }) {
                BenchTrace.op("fake blocking operation") { never.await() }
            }
        }
        val msg = e.message!!
        listOf("fake-task", "3/25", "fake blocking operation", "benchmark thread", "\"bench-runner\"", "CountDownLatch", "main thread", "stopped after interrupt", "OA-BENCH-STALL")
            .forEach { assertTrue("failure message lacks '$it':\n$msg", msg.contains(it)) }
        // Gradle prints only the first two lines in CI: they must name the task, operation and blocking frames.
        val (first, second) = msg.lines()
        assertTrue(first, first.contains("fake-task") && first.contains("fake blocking operation"))
        assertTrue(second, second.startsWith("Blocked at - benchmark: CountDownLatch.await") && second.contains("| main: "))
        assertTrue(logged.first().contains("fake-task") && logged.first().contains("fake blocking operation"))
        val dump = logged.joinToString("\n")
        listOf("FULL THREAD DUMP", "benchmark thread", "instrumentation thread", "main thread")
            .forEach { assertTrue("logged dump lacks '$it'", dump.contains(it)) }
        awaitGone("runner thread") { threads(BenchWatchdog.RUNNER_THREAD) }
    }

    @Test fun boundedCallReturnsAndRethrowsLikeTheOperation() {
        assertEquals("ok", Bounded.call("probe", 5_000) { "ok" })
        val e = assertThrows(IllegalArgumentException::class.java) { Bounded.call<Unit>("probe", 5_000) { throw IllegalArgumentException("bad") } }
        assertEquals("bad", e.message)
    }

    @Test fun boundedCallTimeoutNamesTheOperationAndCleansUp() {
        val before = threads(Bounded.HELPER_PREFIX)
        val never = CountDownLatch(1)
        val e = assertThrows(BoundedTimeoutException::class.java) { Bounded.call<Unit>("probe operation", 500) { never.await() } }
        val msg = e.message!!
        listOf("probe operation", "500 ms", "blocked helper", "CountDownLatch", "main thread").forEach { assertTrue("lacks '$it':\n$msg", msg.contains(it)) }
        val first = msg.lines().first()
        assertTrue(first, first.contains("probe operation") && first.contains("helper at: CountDownLatch.await") && first.contains("main at: "))
        // The latch wait is interruptible, so the helper ends once interrupted.
        awaitGone("bounded helper") { threads(Bounded.HELPER_PREFIX) - before }
    }

    @Test fun onFixtureFailsWithTheMainThreadStackWhenTheMainThreadNeverIdles() {
        val scenario = ActivityScenario.launch(FixtureActivity::class.java)
        try {
            val ctx = BenchContext(AccessibilityDevicePort(), scenario)
            assertNotNull(ctx.onFixture { it.title })
            val before = threads(Bounded.HELPER_PREFIX)
            val release = CountDownLatch(1)
            Handler(Looper.getMainLooper()).post { release.await(10, TimeUnit.SECONDS) } // main thread busy, never idle
            val e = assertThrows(BoundedTimeoutException::class.java) { ctx.onFixture(timeoutMs = 1_000) { it.title } }
            release.countDown()
            val msg = e.message!!
            listOf("ActivityScenario.onActivity", "1000 ms", "main thread", "CountDownLatch").forEach { assertTrue("lacks '$it':\n$msg", msg.contains(it)) }
            // The first line names the framework wait and where the main thread is stuck.
            val first = msg.lines().first()
            assertTrue(first, first.contains("Instrumentation.waitForIdleSync") && first.contains("main at: CountDownLatch.await"))
            // Once the main thread idles, the late onActivity completes and its helper exits.
            awaitGone("onActivity helper") { threads(Bounded.HELPER_PREFIX) - before }
        } finally {
            scenario.close()
        }
    }

    @Test fun shellReadIsBoundedAndNamesTheCommand() {
        assertEquals("ok", A11yTestSupport.shell("echo ok").trim())
        val before = threads(Bounded.HELPER_PREFIX)
        val e = assertThrows(BoundedTimeoutException::class.java) { A11yTestSupport.shell("sleep 3", timeoutMs = 500) }
        assertTrue(e.message!!, e.message!!.contains("shell 'sleep 3'"))
        // A blocking read ignores interrupts; the helper exits when the command ends and closes its output.
        awaitGone("shell helper") { threads(Bounded.HELPER_PREFIX) - before }
    }

    private fun awaitTrue(what: String, timeoutMs: Long = 10_000, condition: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + timeoutMs
        while (!condition() && SystemClock.uptimeMillis() < end) Thread.sleep(50)
        assertTrue("timed out waiting for: $what", condition())
    }

    // --- Safety corrections: timeout argument, cancelling abandoned work, no late UI actions ---

    @Test fun timeoutArgAcceptsOnlyPositiveWholeMilliseconds() {
        assertEquals(600_000L, BenchTimeoutArg.parse(null, 600_000))
        assertEquals(1_500L, BenchTimeoutArg.parse("1500", 1))
        assertEquals(1_500L, BenchTimeoutArg.parse(" 1500 ", 1))
        assertEquals(Long.MAX_VALUE, BenchTimeoutArg.parse(Long.MAX_VALUE.toString(), 1))
        val rejected = listOf(
            "0" to "greater than 0", "-5" to "greater than 0", "-0" to "greater than 0",
            "" to "positive whole number", "abc" to "positive whole number", "1.5" to "positive whole number",
            "10ms" to "positive whole number", "+5" to "positive whole number",
            "9223372036854775808" to "out of range", "-99999999999999999999" to "out of range",
        )
        for ((raw, reason) in rejected) {
            val e = assertThrows("'$raw' must be rejected", IllegalArgumentException::class.java) { BenchTimeoutArg.parse(raw, 1) }
            assertTrue("'$raw': ${e.message}", e.message!!.contains(reason) && e.message!!.contains(BenchTimeoutArg.NAME))
        }
    }

    @Test fun watchdogRejectsANonPositiveLimitWithoutStartingAThread() {
        for (limit in listOf(0L, -1L)) {
            val before = threads(BenchWatchdog.RUNNER_THREAD)
            val ran = AtomicBoolean(false)
            assertThrows(IllegalArgumentException::class.java) { BenchWatchdog.runWithTimeout("probe", limit, log = {}) { ran.set(true) } }
            assertFalse("body must not run for limit $limit", ran.get())
            assertTrue((threads(BenchWatchdog.RUNNER_THREAD) - before).isEmpty())
        }
    }

    @Test fun watchdogCancelsTaskWorkEvenWhenTheBenchmarkThreadIgnoresInterrupts() {
        val scope = CoroutineScope(Dispatchers.Default)
        val work = scope.launch { awaitCancellation() }
        BenchTrace.startTask("stuck-task", 1, 1)
        BenchTrace.registerWork(scope)
        val release = CountDownLatch(1)
        val interrupts = AtomicInteger()
        val e = assertThrows(BenchTimeoutException::class.java) {
            BenchWatchdog.runWithTimeout<Unit>("probe", 1_000, log = {}) {
                // Like Instrumentation.waitForIdleSync: swallows interrupts and keeps waiting.
                while (true) {
                    try {
                        release.await()
                        break
                    } catch (_: InterruptedException) {
                        interrupts.incrementAndGet()
                    }
                }
            }
        }
        val msg = e.message!!
        assertTrue(msg, msg.contains("Cancelled 1 active task scope") && msg.contains("still blocked after interrupt"))
        awaitTrue("task work cancelled") { work.isCancelled }
        assertEquals(0, BenchTrace.activeWorkCount())
        assertTrue(interrupts.get() >= 1)
        release.countDown()
        awaitGone("runner thread") { threads(BenchWatchdog.RUNNER_THREAD) }
    }

    @Test fun abandonedOnActivityCallbackPerformsNoActionWhenDispatchedLater() {
        val scenario = ActivityScenario.launch(FixtureActivity::class.java)
        try {
            val ctx = BenchContext(AccessibilityDevicePort(), scenario)
            ctx.onFixture { } // fixture is up
            assertEquals(0, FixtureState.clicks)
            val skippedBefore = BenchContext.abandonedCallbacksSkipped.get()
            val before = threads(Bounded.HELPER_PREFIX)
            val ran = AtomicInteger()
            val release = CountDownLatch(1)
            Handler(Looper.getMainLooper()).post { release.await(10, TimeUnit.SECONDS) } // main thread busy
            // The same action user_takeover performs: a click on the fixture button.
            val e = assertThrows(BoundedTimeoutException::class.java) {
                ctx.onFixture(timeoutMs = 1_000) { a -> ran.incrementAndGet(); ctx.viewWithText(a, "Fixture button")!!.performClick() }
            }
            assertTrue(e.message!!, e.message!!.contains("abandoned: it will not run when dispatched"))
            release.countDown() // main thread idles: ActivityScenario now dispatches the queued callback
            awaitGone("onActivity helper") { threads(Bounded.HELPER_PREFIX) - before }
            awaitTrue("abandoned callback dispatched and skipped") { BenchContext.abandonedCallbacksSkipped.get() == skippedBefore + 1 }
            assertEquals("the abandoned callback must not run", 0, ran.get())
            assertEquals("no late click", 0, FixtureState.clicks)
            // The fixture is still usable: a callback that is not abandoned runs normally.
            ctx.onFixture { a -> ctx.viewWithText(a, "Fixture button")!!.performClick() }
            assertEquals(1, FixtureState.clicks)
        } finally {
            scenario.close()
        }
    }

    @Test fun benchRunnerCancelsTheAgentWhenTheBenchmarkThreadIsStopped() {
        A11yTestSupport.enableService()
        val planCalls = AtomicInteger()
        val runnerRef = AtomicReference<TaskRunner?>()
        val jobRef = AtomicReference<Job?>()
        val task = BenchTask(
            "cancel_probe", "diagnostics", "Keep waiting.", fixture = false, maxSteps = 200,
            policy = { planCalls.incrementAndGet(); """{"action":{"action_type":"wait","ms":2000}}""" },
            user = { runner, job -> runnerRef.set(runner); jobRef.set(job); awaitCancellation() },
            evaluate = { null },
        )
        val e = assertThrows(BenchTimeoutException::class.java) {
            BenchWatchdog.runWithTimeout<Unit>("probe", 20_000, log = {}) { runBlocking { BenchRunner.run(task, null) } }
        }
        assertTrue(e.message!!, e.message!!.contains("cancel_probe") || e.message!!.contains("Cancelled"))
        assertTrue("the agent was running when stopped", planCalls.get() >= 1)
        awaitTrue("agent job cancelled") { jobRef.get()?.isCancelled == true }
        awaitTrue("task runner ended as Cancelled") { runnerRef.get()?.snapshot?.value?.state == TaskState.Cancelled }
        val calls = planCalls.get()
        Thread.sleep(5_000)
        assertEquals("no agent steps after cancellation", calls, planCalls.get())
        assertEquals(0, BenchTrace.activeWorkCount())
        awaitGone("runner thread") { threads(BenchWatchdog.RUNNER_THREAD) }
    }

    @Test fun benchRunnerStopsTaskWorkWhenATaskEndsNormally() {
        A11yTestSupport.enableService()
        val userStopped = CountDownLatch(1)
        val task = BenchTask(
            "end_probe", "diagnostics", "Answer.", fixture = false,
            policy = { """{"action":{"action_type":"answer","text":"done"}}""" },
            user = { _, _ -> try { awaitCancellation() } finally { userStopped.countDown() } },
            evaluate = { s -> if (s.state == TaskState.Completed) null else "state=${s.state}" },
        )
        val result = runBlocking { BenchRunner.run(task, null) }
        assertTrue(result.failureReason ?: "", result.success)
        assertTrue("simulated-user coroutine cancelled", userStopped.await(5, TimeUnit.SECONDS))
        assertEquals(0, BenchTrace.activeWorkCount())
    }

    private fun userProbe(id: String, userBody: suspend BenchContext.(TaskRunner, Job) -> Unit, planCalls: AtomicInteger) = BenchTask(
        id, "diagnostics", "Keep waiting.", fixture = false, maxSteps = 200,
        policy = { planCalls.incrementAndGet(); """{"action":{"action_type":"wait","ms":2000}}""" },
        user = userBody,
        evaluate = { null }, // would pass: only the simulated user's failure can fail this task
    )

    @Test fun simulatedUserFailureIsRecordedInTheResultAndStopsTheAgentWithoutCrashing() {
        A11yTestSupport.enableService()
        // An Error (as thrown by onFixture on a stall) and an ordinary exception: neither may reach the
        // thread's uncaught handler, which would kill this instrumentation process.
        val failures = listOf<Pair<String, Throwable>>(
            "user_probe_error" to BoundedTimeoutException("Operation 'ActivityScenario.onActivity' did not finish within 30000 ms"),
            "user_probe_exception" to IllegalStateException("fixture view missing"),
        )
        for ((id, failure) in failures) {
            val planCalls = AtomicInteger()
            val result = runBlocking { BenchRunner.run(userProbe(id, { _, _ -> throw failure }, planCalls), null) }
            assertFalse("task must fail when its simulated user fails", result.success)
            val reason = result.failureReason ?: ""
            assertTrue(reason, reason.startsWith("simulated user failed: ${failure.javaClass.simpleName}"))
            assertTrue(reason, reason.contains(failure.message!!))
            assertEquals("agent stopped by the failure", TaskState.Cancelled, result.finalState)
            val calls = planCalls.get()
            Thread.sleep(3_000)
            assertEquals("no agent steps after the simulated user failed", calls, planCalls.get())
            assertEquals(0, BenchTrace.activeWorkCount())
        }
    }

    @Test fun simulatedUserCancellationIsNotAFailure() {
        A11yTestSupport.enableService()
        val task = BenchTask(
            "user_cancel_probe", "diagnostics", "Answer.", fixture = false,
            policy = { """{"action":{"action_type":"answer","text":"done"}}""" },
            user = { _, _ -> throw kotlinx.coroutines.CancellationException("simulated user stopped normally") },
            evaluate = { s -> if (s.state == TaskState.Completed) null else "state=${s.state}" },
        )
        val result = runBlocking { BenchRunner.run(task, null) }
        assertTrue(result.failureReason ?: "", result.success)
        assertEquals(null, result.failureReason)
    }

    @Test fun fatalJvmErrorsAreNotAbsorbedButStallsAndOrdinaryFailuresAre() {
        assertTrue(isFatalJvmError(OutOfMemoryError()))
        assertTrue(isFatalJvmError(StackOverflowError()))
        assertTrue(isFatalJvmError(InternalError()))
        assertTrue(isFatalJvmError(@Suppress("DEPRECATION") ThreadDeath()))
        assertTrue(isFatalJvmError(NoClassDefFoundError()))
        assertTrue(isFatalJvmError(ExceptionInInitializerError()))
        assertFalse(isFatalJvmError(BoundedTimeoutException("stall")))
        assertFalse(isFatalJvmError(BenchTimeoutException("stall")))
        assertFalse(isFatalJvmError(AssertionError("x")))
        assertFalse(isFatalJvmError(IllegalStateException("x")))
        assertFalse(isFatalJvmError(java.util.concurrent.TimeoutException("x")))
    }

    private fun realTimeout(): TimeoutCancellationException =
        try { runBlocking { withTimeout(1) { awaitCancellation() } } } catch (e: TimeoutCancellationException) { e }

    @Test fun onlyTheUsersOwnTimeoutIsACancellationThatCountsAsAFailure() {
        val timeout = realTimeout()
        // The simulated user's own withTimeout, while its coroutine is still active: a failure.
        assertTrue(isSimulatedUserFailure(timeout, coroutineActive = true))
        // The same exception once the coroutine itself is cancelled (task end, watchdog, parent): cancellation wins.
        assertFalse(isSimulatedUserFailure(timeout, coroutineActive = false))
        // Plain cancellation, active or not, is never a failure.
        assertFalse(isSimulatedUserFailure(CancellationException("normal"), coroutineActive = true))
        assertFalse(isSimulatedUserFailure(CancellationException("normal"), coroutineActive = false))
        // Stalls and ordinary failures are failures, whatever the coroutine's state.
        for (active in listOf(true, false)) {
            assertTrue(isSimulatedUserFailure(BoundedTimeoutException("stall"), active))
            assertTrue(isSimulatedUserFailure(IllegalStateException("x"), active))
            assertTrue(isSimulatedUserFailure(java.util.concurrent.TimeoutException("x"), active))
        }
        // Fatal JVM errors are rethrown, never recorded.
        for (active in listOf(true, false)) {
            assertFalse(isSimulatedUserFailure(OutOfMemoryError(), active))
            assertFalse(isSimulatedUserFailure(StackOverflowError(), active))
            assertFalse(isSimulatedUserFailure(@Suppress("DEPRECATION") ThreadDeath(), active))
            assertFalse(isSimulatedUserFailure(NoClassDefFoundError(), active))
        }
    }

    @Test fun firstFailureKeepsTheFirstAndLaterOnesCannotReplaceIt() {
        val f = FirstFailure()
        val first = IllegalStateException("first")
        assertTrue(f.record(first))
        assertFalse("a second failure is not recorded", f.record(IllegalStateException("second")))
        assertSame(first, f.seal())
        assertSame("sealing again returns the same failure", first, f.seal())
        assertFalse("a late failure is not recorded and does not replace the first", f.record(IllegalStateException("late")))
        assertSame(first, f.seal())
        val unsealedEmpty = FirstFailure()
        assertNull(unsealedEmpty.seal())
        assertFalse("nothing is recorded after the result is sealed", unsealedEmpty.record(IllegalStateException("late")))
        assertNull("and the sealed result stays failure-free", unsealedEmpty.seal())
    }

    @Test fun simulatedUserOwnTimeoutIsRecordedAsAFailure() {
        A11yTestSupport.enableService()
        val result = runBlocking {
            BenchRunner.run(userProbe("user_timeout_probe", { _, _ -> withTimeout(300) { awaitCancellation() } }, AtomicInteger()), null)
        }
        assertFalse(result.success)
        assertTrue(result.failureReason ?: "", result.failureReason!!.startsWith("simulated user failed: TimeoutCancellationException"))
        assertEquals(TaskState.Cancelled, result.finalState)
    }

    @Test fun taskEndCancellingAUserInsideItsTimeoutIsNotAFailure() {
        A11yTestSupport.enableService()
        val userStopped = CountDownLatch(1)
        val task = BenchTask(
            "user_inside_timeout_probe", "diagnostics", "Answer.", fixture = false,
            policy = { """{"action":{"action_type":"answer","text":"done"}}""" },
            // Still waiting inside withTimeout when the task ends: cancelled by the task, not timed out.
            user = { _, _ -> try { withTimeout(60_000) { awaitCancellation() } } finally { userStopped.countDown() } },
            evaluate = { s -> if (s.state == TaskState.Completed) null else "state=${s.state}" },
        )
        val result = runBlocking { BenchRunner.run(task, null) }
        assertTrue(result.failureReason ?: "", result.success)
        assertTrue(userStopped.await(5, TimeUnit.SECONDS))
    }

    @Test fun aFailureFromAUserStillBlockedWhenTheTaskEndsReachesTheResult() {
        A11yTestSupport.enableService()
        // A blocking call ignores the cancel (as onFixture's wait does) and fails 3 s in, after the task has
        // ended. BenchRunner waits for the user to stop, so the failure is in the result, not lost.
        val task = BenchTask(
            "user_blocked_probe", "diagnostics", "Answer.", fixture = false,
            policy = { """{"action":{"action_type":"answer","text":"done"}}""" },
            user = { _, _ -> Thread.sleep(3_000); throw BoundedTimeoutException("blocked onFixture gave up") },
            evaluate = { s -> if (s.state == TaskState.Completed) null else "state=${s.state}" },
        )
        val result = runBlocking { BenchRunner.run(task, null) }
        assertFalse("the evaluator alone would have passed this task", result.success)
        assertTrue(result.failureReason ?: "", result.failureReason!!.startsWith("simulated user failed: BoundedTimeoutException: blocked onFixture gave up"))
    }

    @Test fun aFailureAfterTheBoundedWaitIsNotInTheResultAndDoesNotCrash() {
        A11yTestSupport.enableService()
        fun task(id: String, userBody: suspend BenchContext.(TaskRunner, Job) -> Unit) = BenchTask(
            id, "diagnostics", "Answer.", fixture = false,
            policy = { """{"action":{"action_type":"answer","text":"done"}}""" },
            user = userBody,
            evaluate = { s -> if (s.state == TaskState.Completed) null else "state=${s.state}" },
        )
        fun timed(t: BenchTask, graceMs: Long): Pair<BenchResult, Long> {
            val started = SystemClock.elapsedRealtime()
            val r = runBlocking { BenchRunner.run(t, null, userStopGraceMs = graceMs) }
            return r to SystemClock.elapsedRealtime() - started
        }
        // The cost of one run on this device (setup, launch, teardown), with a user that ends at once.
        val (baseResult, baseline) = timed(task("user_baseline_probe") { _, _ -> }, graceMs = 500)
        assertTrue(baseResult.failureReason ?: "", baseResult.success)

        val finished = CountDownLatch(1)
        // A blocking call that ignores the cancel for 40 s and then fails. Unbounded, the run would take
        // at least 40 s; with a 500 ms grace it must cost only about the baseline.
        val blocked = task("user_late_probe") { _, _ -> try { Thread.sleep(40_000); throw BoundedTimeoutException("far too late") } finally { finished.countDown() } }
        val (result, elapsed) = timed(blocked, graceMs = 500)
        assertTrue("the wait for the user is bounded by its grace, not by the blocked call: $elapsed ms (baseline $baseline ms)", elapsed < baseline + 15_000)
        assertTrue("the late failure is not in a result that was already produced", result.success)
        // The late failure then arrives: it must be absorbed (logged), not crash the instrumentation process.
        assertTrue(finished.await(60, TimeUnit.SECONDS))
        Thread.sleep(500)
    }
}
