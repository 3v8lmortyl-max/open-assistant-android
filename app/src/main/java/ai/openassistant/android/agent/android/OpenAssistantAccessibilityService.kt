package ai.openassistant.android.agent.android

import android.accessibilityservice.AccessibilityService
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Process-wide link between the accessibility service (created by the system once the user
 * enables it in Settings) and the agent. Holds no screen content.
 */
object AccessibilityBridge {
    private val _service = MutableStateFlow<OpenAssistantAccessibilityService?>(null)
    val service: StateFlow<OpenAssistantAccessibilityService?> = _service.asStateFlow()

    private val _agentActive = MutableStateFlow(false)
    /** True while an autonomous task runs; the service shows a visible overlay with Stop. */
    val agentActive: StateFlow<Boolean> = _agentActive.asStateFlow()

    @Volatile var lastEventUptimeMs: Long = 0L
        internal set
    @Volatile var foregroundActivity: String? = null
        internal set

    @Volatile var onStopRequested: (() -> Unit)? = null
    @Volatile var onTakeoverRequested: (() -> Unit)? = null

    fun setAgentActive(active: Boolean) {
        _agentActive.value = active
    }

    internal fun attach(service: OpenAssistantAccessibilityService) {
        _service.value = service
    }

    internal fun detach(service: OpenAssistantAccessibilityService) {
        if (_service.value === service) _service.value = null
    }
}

/**
 * The Open Assistant accessibility service. It only reacts to the agent: it reads the screen
 * and performs gestures when a task the user started asks it to, and it shows an always-visible
 * overlay with Stop / Take over while a task is running. It does nothing on its own.
 */
class OpenAssistantAccessibilityService : AccessibilityService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var overlay: View? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        AccessibilityBridge.attach(this)
        scope.launch {
            AccessibilityBridge.agentActive.collect { active -> if (active) showOverlay() else hideOverlay() }
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        event ?: return
        AccessibilityBridge.lastEventUptimeMs = SystemClock.uptimeMillis()
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            val cls = event.className?.toString()
            if (cls != null && !cls.startsWith("android.widget.") && !cls.startsWith("android.view.")) {
                AccessibilityBridge.foregroundActivity = cls
            }
        }
    }

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        cleanup()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        cleanup()
        super.onDestroy()
    }

    private fun cleanup() {
        hideOverlay()
        AccessibilityBridge.detach(this)
        // A task must never keep running without its visible indicator.
        AccessibilityBridge.onStopRequested?.invoke()
        scope.cancel()
    }

    private fun showOverlay() {
        if (overlay != null) return
        val wm = getSystemService(WindowManager::class.java) ?: return
        val density = resources.displayMetrics.density
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.argb(235, 25, 25, 35))
            val pad = (8 * density).toInt()
            setPadding(pad * 2, pad, pad, pad)
            addView(TextView(context).apply {
                setText(ai.openassistant.android.R.string.agent_overlay_active)
                setTextColor(Color.WHITE)
                textSize = 13f
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(Button(context).apply {
                setText(ai.openassistant.android.R.string.agent_overlay_take_over)
                setOnClickListener { AccessibilityBridge.onTakeoverRequested?.invoke() }
            })
            addView(Button(context).apply {
                setText(ai.openassistant.android.R.string.agent_overlay_stop)
                setOnClickListener { AccessibilityBridge.onStopRequested?.invoke() }
            })
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply { gravity = Gravity.TOP }
        runCatching { wm.addView(bar, params) }.onSuccess { overlay = bar }
    }

    private fun hideOverlay() {
        val view = overlay ?: return
        overlay = null
        runCatching { getSystemService(WindowManager::class.java)?.removeView(view) }
    }
}
