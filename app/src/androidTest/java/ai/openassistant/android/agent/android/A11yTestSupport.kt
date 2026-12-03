package ai.openassistant.android.agent.android

import ai.openassistant.android.agent.screen.ScreenState
import android.app.UiAutomation
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Test-only helpers. Shell commands go through the instrumentation's UiAutomation (the
 * equivalent of `adb shell`), which exists only in test runs — the app itself never uses them.
 */
object A11yTestSupport {
    const val COMPONENT = "ai.openassistant.android/ai.openassistant.android.agent.android.OpenAssistantAccessibilityService"

    /** Must keep other accessibility services (ours) running while UiAutomation is connected. */
    val automation: UiAutomation by lazy {
        InstrumentationRegistry.getInstrumentation().getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
    }

    /** Default limit for one shell command; every command used by the tests finishes in well under a second. */
    const val SHELL_TIMEOUT_MS = 30_000L

    /**
     * Runs [command] and returns its output. Reading the output blocks until the command closes it, so
     * the read is bounded: past [timeoutMs] this fails with the command and the blocked stacks. The
     * helper thread owns the stream (AutoCloseInputStream) and closes it itself, so there is no
     * cross-thread close of a file descriptor that may be in use.
     */
    fun shell(command: String, timeoutMs: Long = SHELL_TIMEOUT_MS): String {
        val pfd: ParcelFileDescriptor = automation.executeShellCommand(command)
        return Bounded.call("shell '$command'", timeoutMs) {
            ParcelFileDescriptor.AutoCloseInputStream(pfd).use { it.readBytes().toString(Charsets.UTF_8) }
        }
    }

    fun enableService(timeoutMs: Long = 60_000) {
        if (AccessibilityBridge.service.value != null) return
        // A service whose process died (reinstall, new instrumentation run) is marked "crashed" and is only
        // rebound when the setting changes, so switch it off first.
        shell("settings delete secure enabled_accessibility_services")
        Thread.sleep(500)
        shell("settings put secure enabled_accessibility_services $COMPONENT")
        shell("settings put secure accessibility_enabled 1")
        waitUntil(timeoutMs, "accessibility service connected") { AccessibilityBridge.service.value != null }
    }

    fun disableService(timeoutMs: Long = 20_000) {
        shell("settings delete secure enabled_accessibility_services")
        waitUntil(timeoutMs, "accessibility service disconnected") { AccessibilityBridge.service.value == null }
    }

    /** [details] describes the state at the timeout, so a failure says what was seen instead. */
    fun waitUntil(timeoutMs: Long, what: String, details: (() -> String)? = null, condition: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + timeoutMs
        while (SystemClock.uptimeMillis() < end) {
            if (condition()) return
            Thread.sleep(100)
        }
        val seen = details?.let { d -> runCatching { d() }.getOrElse { "details unavailable: $it" } }
        throw AssertionError("Timed out waiting for $what" + (seen?.let { "; $it" } ?: ""))
    }

    /** Reads until [condition] holds (the UI and the accessibility tree settle asynchronously). */
    suspend fun AccessibilityDevicePort.screenWhere(timeoutMs: Long = 30_000, condition: (ScreenState) -> Boolean): ScreenState =
        withTimeoutOrNull(timeoutMs) {
            var s = readScreen()
            while (s == null || !condition(s)) {
                delay(150)
                s = readScreen()
            }
            s
        } ?: throw AssertionError("Screen condition not met within $timeoutMs ms; last: ${readScreen()?.elements?.map { it.label }}")
}
