package ai.openassistant.android.agent.android

import ai.openassistant.android.agent.routines.DemoEvent
import ai.openassistant.android.agent.routines.Target
import ai.openassistant.android.agent.screen.Bounds
import ai.openassistant.android.agent.screen.RawNode
import ai.openassistant.android.agent.screen.ScreenNormalizer
import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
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
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/** What the Teaching banner shows. */
data class TeachingBanner(val name: String, val steps: Int)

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

    private val _teaching = MutableStateFlow<TeachingBanner?>(null)
    /** Non-null while the user is teaching a task; the service shows a Teaching banner with Done. */
    val teaching: StateFlow<TeachingBanner?> = _teaching.asStateFlow()

    @Volatile var lastEventUptimeMs: Long = 0L
        internal set
    @Volatile var foregroundActivity: String? = null
        internal set

    @Volatile var onStopRequested: (() -> Unit)? = null
    @Volatile var onTakeoverRequested: (() -> Unit)? = null
    @Volatile var onTeachDone: (() -> Unit)? = null
    @Volatile var onTeachCancel: (() -> Unit)? = null

    /** Receives the user's taps and typing only while teaching; null otherwise. */
    @Volatile internal var demoListener: ((DemoEvent) -> Unit)? = null
        private set

    fun setAgentActive(active: Boolean) {
        _agentActive.value = active
    }

    /** Starts forwarding what the user does to [listener], with the Teaching banner visible. */
    fun startTeaching(name: String, listener: (DemoEvent) -> Unit) {
        demoListener = listener
        _teaching.value = TeachingBanner(name, 0)
    }

    fun updateTeaching(steps: Int) {
        _teaching.value = _teaching.value?.copy(steps = steps)
    }

    fun stopTeaching() {
        demoListener = null
        _teaching.value = null
    }

    internal fun attach(service: OpenAssistantAccessibilityService) {
        _service.value = service
    }

    internal fun detach(service: OpenAssistantAccessibilityService) {
        if (_service.value === service) _service.value = null
    }
}

/**
 * The Open Assistant accessibility service. It only reacts to the user: it reads the screen and
 * performs gestures when a task the user started asks it to, and, while the user is teaching a
 * task (Teaching banner visible), it notes which controls the user taps and what they type. It
 * shows an always-visible overlay in both cases and does nothing on its own.
 */
class OpenAssistantAccessibilityService : AccessibilityService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val normalizer = ScreenNormalizer()
    private var overlay: View? = null
    private var overlayKind: String? = null
    private var teachingText: TextView? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        AccessibilityBridge.attach(this)
        scope.launch {
            combine(AccessibilityBridge.agentActive, AccessibilityBridge.teaching) { active, teaching -> active to teaching }
                .collect { (active, teaching) ->
                    when {
                        active -> showAgentOverlay()
                        teaching != null -> showTeachingOverlay(teaching)
                        else -> hideOverlay()
                    }
                }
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
        val listener = AccessibilityBridge.demoListener
        if (listener != null) runCatching { demoEvent(event) }.getOrNull()?.let(listener)
    }

    // --- Teach mode: what the user did, as platform-neutral events ---

    private fun demoEvent(e: AccessibilityEvent): DemoEvent? {
        val pkg = e.packageName?.toString()
        // Our own banner and screens, and the keyboard's key presses, are not part of the task.
        if (pkg == packageName || (pkg != null && pkg == keyboardPackage())) return null
        val now = SystemClock.uptimeMillis()
        return when (e.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> DemoEvent.ScreenChanged(pkg, now)
            AccessibilityEvent.TYPE_VIEW_CLICKED, AccessibilityEvent.TYPE_VIEW_LONG_CLICKED -> {
                // The event itself carries the tapped view's text, even when its node is already gone.
                val text = if (e.isPassword) "" else e.text.orEmpty()
                    .mapNotNull { it?.toString()?.trim()?.takeIf(String::isNotEmpty) }.joinToString(", ")
                    .ifEmpty { e.contentDescription?.toString()?.trim().orEmpty() }
                val source = e.source
                var target = if (source != null) {
                    targetOf(source) ?: return null
                } else {
                    // The tap opened a new page and the tapped view is already gone. Keep the tap, from
                    // the event's own text, instead of losing a step of the task.
                    if (text.isEmpty()) {
                        Log.w(TAG, "teach: click without node or text dropped")
                        return null
                    }
                    Log.w(TAG, "teach: click without node; recorded from event text")
                    val id = normalizer.identify(RawNode(className = e.className?.toString(), text = text, bounds = Bounds(0, 0, 0, 0), clickable = true))
                    Target(role = id.role, label = id.label.take(MAX_LABEL), resourceId = null, x = 500, y = 500)
                }
                if (target.label.isBlank() && text.isNotEmpty()) target = target.copy(label = text.take(MAX_LABEL))
                DemoEvent.Tapped(target, pkg, now, long = e.eventType == AccessibilityEvent.TYPE_VIEW_LONG_CLICKED)
            }
            AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED -> {
                val source = e.source ?: return null
                val target = targetOf(source) ?: return null
                val secret = e.isPassword || source.isPassword
                // A password's text is never read, not even into memory.
                val text = if (secret || source.isShowingHintText) null else source.text?.toString()
                DemoEvent.Typed(target, text, secret, pkg)
            }
            else -> null
        }
    }

    private fun targetOf(node: AccessibilityNodeInfo): Target? {
        val raw = toRawNode(node, 0, intArrayOf(0))
        val id = normalizer.identify(raw)
        val (w, h) = screenSizeOf(this)
        if (w <= 0 || h <= 0) return null
        return Target(
            role = id.role,
            label = id.label.take(MAX_LABEL),
            resourceId = id.resourceId,
            x = (raw.bounds.centerX.toLong() * 1000 / w).toInt().coerceIn(0, 1000),
            y = (raw.bounds.centerY.toLong() * 1000 / h).toInt().coerceIn(0, 1000),
            editable = raw.editable,
        )
    }

    /** The node and a few levels of children (a row's label is often on its children). */
    private fun toRawNode(n: AccessibilityNodeInfo, depth: Int, count: IntArray): RawNode {
        count[0]++
        val r = Rect().also(n::getBoundsInScreen)
        val children = if (depth >= LABEL_DEPTH) emptyList() else buildList {
            for (i in 0 until n.childCount) {
                if (count[0] >= LABEL_NODES) break
                n.getChild(i)?.let { add(toRawNode(it, depth + 1, count)) }
            }
        }
        return RawNode(
            className = n.className?.toString(),
            text = if (n.isPassword) null else n.text?.toString(),
            contentDescription = n.contentDescription?.toString(),
            hintText = n.hintText?.toString(),
            viewId = n.viewIdResourceName,
            bounds = Bounds(r.left, r.top, r.right, r.bottom),
            // The user just tapped it: it was visible, even if the next screen is already sliding in.
            visible = true,
            clickable = n.isClickable,
            longClickable = n.isLongClickable,
            editable = n.isEditable,
            scrollable = n.isScrollable,
            checkable = n.isCheckable,
            checked = n.isChecked,
            password = n.isPassword,
            children = children,
        )
    }

    private fun keyboardPackage(): String? =
        Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)?.substringBefore('/')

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
        // A task must never keep running without its visible indicator, nor teaching keep recording.
        AccessibilityBridge.onStopRequested?.invoke()
        AccessibilityBridge.onTeachCancel?.invoke()
        scope.cancel()
    }

    // --- Overlays ---

    private fun showAgentOverlay() {
        if (overlayKind == KIND_AGENT) return
        hideOverlay()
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
        add(bar, params, KIND_AGENT)
    }

    /**
     * A compact pill rather than a full-width bar, so the user can still reach the app's own top
     * bar while demonstrating. It can be dragged up or down out of the way.
     */
    @SuppressLint("ClickableViewAccessibility")
    private fun showTeachingOverlay(banner: TeachingBanner) {
        if (overlayKind == KIND_TEACHING) {
            teachingText?.text = teachingLabel(banner)
            return
        }
        hideOverlay()
        val density = resources.displayMetrics.density
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = (screenSizeOf(this@OpenAssistantAccessibilityService).second * 0.42).toInt()
        }
        val screenWidth = screenSizeOf(this).first
        val label = TextView(this).apply {
            text = teachingLabel(banner)
            setTextColor(Color.WHITE)
            textSize = 13f
            // One line, so Cancel and Done always stay on screen, even on a narrow phone.
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            maxWidth = (screenWidth * 0.85).toInt()
            val pad = (6 * density).toInt()
            setPadding(pad, pad, pad, pad)
            var startY = 0f
            var startParamY = 0
            // Drag the pill by its label.
            setOnTouchListener { _, ev ->
                when (ev.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        startY = ev.rawY
                        startParamY = params.y
                        true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        params.y = (startParamY + (ev.rawY - startY)).toInt().coerceAtLeast(0)
                        this@OpenAssistantAccessibilityService.overlay?.let { v -> runCatching { getSystemService(WindowManager::class.java)?.updateViewLayout(v, params) } }
                        true
                    }
                    else -> false
                }
            }
        }
        teachingText = label
        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            addView(Button(context).apply {
                setText(ai.openassistant.android.R.string.teach_overlay_cancel)
                isSingleLine = true
                setOnClickListener { AccessibilityBridge.onTeachCancel?.invoke() }
            })
            addView(Button(context).apply {
                setText(ai.openassistant.android.R.string.teach_overlay_done)
                isSingleLine = true
                setOnClickListener { AccessibilityBridge.onTeachDone?.invoke() }
            })
        }
        val pill = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.argb(235, 150, 20, 30))
            val pad = (6 * density).toInt()
            setPadding(pad * 2, pad, pad, pad / 2)
            addView(label)
            addView(buttons, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        }
        add(pill, params, KIND_TEACHING)
    }

    private fun teachingLabel(b: TeachingBanner) =
        getString(ai.openassistant.android.R.string.teach_overlay_label, b.name.take(32), b.steps)

    private fun add(view: View, params: WindowManager.LayoutParams, kind: String) {
        val wm = getSystemService(WindowManager::class.java) ?: return
        runCatching { wm.addView(view, params) }.onSuccess {
            overlay = view
            overlayKind = kind
        }
    }

    private fun hideOverlay() {
        val view = overlay ?: return
        overlay = null
        overlayKind = null
        teachingText = null
        runCatching { getSystemService(WindowManager::class.java)?.removeView(view) }
    }

    private companion object {
        const val KIND_AGENT = "agent"
        const val KIND_TEACHING = "teaching"
        const val LABEL_DEPTH = 6
        const val LABEL_NODES = 60
        const val MAX_LABEL = 120
        const val TAG = "OpenAssistantA11y"
    }
}
