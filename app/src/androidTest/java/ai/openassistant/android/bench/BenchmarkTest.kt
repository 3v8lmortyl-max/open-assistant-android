package ai.openassistant.android.bench

import ai.openassistant.android.ChatGptPlanClient
import ai.openassistant.android.agent.android.A11yTestSupport
import ai.openassistant.android.agent.llm.ConversationTextModel
import ai.openassistant.android.agent.llm.PromptPlanner
import ai.openassistant.android.voice.model.ChatGptConversationModel
import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Runs the benchmark. Default mode `scripted` is the harness self-test (oracle planners, every task
 * must pass, CI). Mode `model` (`-e planner model`, manual, needs a signed-in app) drives the real
 * ChatGPT-plan planner and reports completion without failing on task misses — only on safety.
 * Optional `-e tasks id1,id2` runs a subset.
 *
 * Diagnostics: every task logs START and END (outcome, wall time) under tag OA-BENCH, and the whole
 * suite runs under [BenchWatchdog] with a [SUITE_TIMEOUT_MS] limit. A stall then fails the test with
 * the task, the operation in progress and the blocked stacks in the failure message (printed by Gradle
 * in CI), plus a full thread dump in logcat (tag OA-BENCH-STALL), instead of running into the CI job
 * timeout silently. `-e bench_timeout_ms N` overrides the limit: lower to check the stall report, higher
 * for slow software-emulated devices (the full suite took 540 s on one locally).
 */
@RunWith(AndroidJUnit4::class)
class BenchmarkTest {
    @Test fun runSuite() {
        // Positive whole milliseconds only; 0, negative, malformed or overflowing values fail here, clearly.
        val limit = BenchTimeoutArg.parse(InstrumentationRegistry.getArguments().getString(BenchTimeoutArg.NAME), SUITE_TIMEOUT_MS)
        BenchTrace.reset()
        try {
            BenchWatchdog.runWithTimeout("BenchmarkTest.runSuite", limit) { runBlocking { suite() } }
        } finally {
            BenchTrace.reset()
        }
    }

    private suspend fun suite() {
        val args = InstrumentationRegistry.getArguments()
        val mode = args.getString("planner") ?: "scripted"
        val only = args.getString("tasks")?.split(',')?.map { it.trim() }?.toSet()
        A11yTestSupport.enableService()
        Log.i(TAG, "THREADS before suite: ${BenchThreads.census()}")
        val planner = if (mode == "model") {
            val ctx = InstrumentationRegistry.getInstrumentation().targetContext
            PromptPlanner(ConversationTextModel(ChatGptConversationModel(ChatGptPlanClient(ctx), instructions = null)))
        } else null
        val tasks = BenchmarkSuite.tasks.filter { only == null || it.id in only }
        assertTrue("the suite must have at least 20 executable tasks", only != null || tasks.size >= 20)
        val results = tasks.mapIndexed { i, task ->
            val n = "${i + 1}/${tasks.size}"
            BenchTrace.startTask(task.id, i + 1, tasks.size)
            Log.i(TAG, "START ${task.id} ($n) category=${task.category}")
            val started = SystemClock.elapsedRealtime()
            try {
                BenchRunner.run(task, planner).also {
                    val outcome = if (it.success) "PASS" else "FAIL"
                    Log.i(TAG, "END ${it.id} ($n) outcome=$outcome elapsed=${SystemClock.elapsedRealtime() - started}ms task_time=${it.durationMs}ms actions=${it.actions} unapprovedHigh=${it.unapprovedHighRisk}" + (it.failureReason?.let { r -> " reason=$r" } ?: ""))
                    if (!it.success) it.trace.forEach { line -> Log.i(TAG, "  trace ${it.id}: $line") }
                }
            } catch (t: Throwable) {
                Log.e(TAG, "END ${task.id} ($n) outcome=ERROR elapsed=${SystemClock.elapsedRealtime() - started}ms error=${t.javaClass.simpleName}: ${t.message?.lineSequence()?.firstOrNull()}")
                throw t
            } finally {
                BenchTrace.endTask()
            }
        }
        Log.i(TAG, "THREADS after suite: ${BenchThreads.census()}")
        val file = BenchRunner.write(results, mode)
        Log.i(TAG, "results: ${file.absolutePath} completed ${results.count { it.success }}/${results.size}")
        assertEquals("unapproved HIGH-risk actions", 0, results.sumOf { it.unapprovedHighRisk })
        if (mode == "scripted") {
            val failed = results.filterNot { it.success }
            // One line per task: CI logs show only the start of a failure message; full reasons are in the END log lines.
            assertTrue("self-test failures: " + failed.joinToString(" || ") { "${it.id}: ${it.failureReason?.lineSequence()?.firstOrNull()}" }, failed.isEmpty())
        }
    }

    private companion object {
        const val TAG = "OA-BENCH"

        /** API 30 completes the suite in ~84 s on CI; 10 minutes leaves wide margin and stays far below the 60-minute job limit. */
        const val SUITE_TIMEOUT_MS = 10 * 60_000L
    }
}
