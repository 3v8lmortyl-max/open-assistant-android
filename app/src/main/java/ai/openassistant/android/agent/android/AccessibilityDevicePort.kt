package ai.openassistant.android.agent.android

import ai.openassistant.android.agent.action.CommandResult
import ai.openassistant.android.agent.action.DeviceCommand
import ai.openassistant.android.agent.action.DevicePort
import ai.openassistant.android.agent.action.ScrollDirection
import ai.openassistant.android.agent.action.SettingsPage
import ai.openassistant.android.agent.screen.Bounds
import ai.openassistant.android.agent.screen.EdgeGuard
import ai.openassistant.android.agent.screen.Insets
import ai.openassistant.android.agent.screen.RawNode
import ai.openassistant.android.agent.screen.RawWindow
import ai.openassistant.android.agent.screen.ScreenNormalizer
import ai.openassistant.android.agent.screen.ScreenState
import ai.openassistant.android.agent.screen.UiElement
import ai.openassistant.android.agent.screen.WindowKind
import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

/**
 * [DevicePort] on top of [OpenAssistantAccessibilityService]: reads windows into [RawWindow]s,
 * keeps the live nodes of the latest read so elements can be acted on, and performs node
 * actions, gestures, global actions and public intents. Nothing here needs root, ADB or any
 * permission beyond the accessibility service the user enabled.
 */
class AccessibilityDevicePort(
    private val normalizer: ScreenNormalizer = ScreenNormalizer(),
) : DevicePort {
    private val lock = Any()
    private var nodes: List<AccessibilityNodeInfo> = emptyList() // guarded by lock; index = RawNode.handle
    private var counter = 0L

    /** Coordinates of the last dispatched gesture after edge guarding (instrumentation tests). */
    @Volatile internal var lastGesture: List<Int> = emptyList()
        private set

    private val service: AccessibilityService? get() = AccessibilityBridge.service.value

    override fun now(): Long = SystemClock.uptimeMillis()

    override fun quietForMs(): Long = now() - AccessibilityBridge.lastEventUptimeMs

    override suspend fun readScreen(): ScreenState? = withContext(Dispatchers.Default) {
        val svc = service ?: return@withContext null
        val collected = ArrayList<AccessibilityNodeInfo>()
        val windows = runCatching { svc.windows }.getOrNull().orEmpty()
        val raw = if (windows.isNotEmpty()) {
            windows.map { w ->
                val wr = Rect().also { w.getBoundsInScreen(it) }
                RawWindow(
                    bounds = Bounds(wr.left, wr.top, wr.right, wr.bottom),
                    id = w.id,
                    kind = kindOf(w.type),
                    layer = w.layer,
                    packageName = w.root?.packageName?.toString(),
                    title = w.title?.toString(),
                    active = w.isActive,
                    root = w.root?.let { convert(it, collected, 0) },
                )
            }
        } else {
            // Some devices return no window list; fall back to the active window only.
            val root = svc.rootInActiveWindow ?: return@withContext null
            listOf(RawWindow(0, WindowKind.Application, 0, root.packageName?.toString(), null, true, convert(root, collected, 0)))
        }
        synchronized(lock) { nodes = collected }
        val (w, h) = screenSize(svc)
        normalizer.normalize(raw, w, h, "s${++counter}", now(), AccessibilityBridge.foregroundActivity, svc.resources.displayMetrics.density)
    }

    override suspend fun perform(command: DeviceCommand): CommandResult = withContext(Dispatchers.Main) {
        val svc = service ?: return@withContext CommandResult.Rejected("Accessibility service is not connected.")
        when (command) {
            is DeviceCommand.ClickElement -> nodeAction(command.element, AccessibilityNodeInfo.ACTION_CLICK)
            is DeviceCommand.LongPressElement -> {
                val r = nodeAction(command.element, AccessibilityNodeInfo.ACTION_LONG_CLICK)
                when {
                    r !is CommandResult.Rejected -> r
                    command.element.covered -> CommandResult.Rejected("The element is covered; a press there would hit another window.")
                    else -> gesture(svc, command.element.tapX, command.element.tapY, null, null, 650)
                }
            }
            is DeviceCommand.TapPoint -> gesture(svc, command.x, command.y, null, null, 60)
            is DeviceCommand.Swipe -> gesture(svc, command.fromX, command.fromY, command.toX, command.toY, command.durationMs)
            is DeviceCommand.SetText -> setText(command)
            is DeviceCommand.ScrollElement -> scroll(svc, command.element, command.direction)
            DeviceCommand.Back -> global(svc, AccessibilityService.GLOBAL_ACTION_BACK)
            DeviceCommand.Home -> global(svc, AccessibilityService.GLOBAL_ACTION_HOME)
            is DeviceCommand.LaunchApp -> launchApp(svc, command.query)
            is DeviceCommand.OpenSettings -> startIntent(svc, Intent(settingsAction(command.page)))
        }
    }

    // --- Reading ---

    private fun convert(n: AccessibilityNodeInfo, out: MutableList<AccessibilityNodeInfo>, depth: Int): RawNode {
        val handle = out.size
        out += n
        val r = Rect()
        n.getBoundsInScreen(r)
        val children = if (depth >= MAX_DEPTH || out.size >= MAX_NODES) emptyList() else buildList {
            for (i in 0 until n.childCount) {
                if (out.size >= MAX_NODES) break
                n.getChild(i)?.let { add(convert(it, out, depth + 1)) }
            }
        }
        return RawNode(
            className = n.className?.toString(),
            text = if (n.isPassword) null else n.text?.toString(),
            contentDescription = n.contentDescription?.toString(),
            hintText = n.hintText?.toString(),
            viewId = n.viewIdResourceName,
            bounds = Bounds(r.left, r.top, r.right, r.bottom),
            visible = n.isVisibleToUser,
            clickable = n.isClickable,
            longClickable = n.isLongClickable,
            editable = n.isEditable,
            scrollable = n.isScrollable,
            checkable = n.isCheckable,
            checked = n.isChecked,
            selected = n.isSelected,
            enabled = n.isEnabled,
            focused = n.isFocused,
            password = n.isPassword,
            handle = handle,
            children = children,
        )
    }

    private fun kindOf(type: Int) = when (type) {
        AccessibilityWindowInfo.TYPE_APPLICATION -> WindowKind.Application
        AccessibilityWindowInfo.TYPE_SYSTEM -> WindowKind.System
        AccessibilityWindowInfo.TYPE_INPUT_METHOD -> WindowKind.InputMethod
        AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY -> WindowKind.AccessibilityOverlay
        else -> WindowKind.Other
    }

    private fun screenSize(svc: AccessibilityService): Pair<Int, Int> = screenSizeOf(svc)

    // --- Acting ---

    private fun live(element: UiElement): AccessibilityNodeInfo? = synchronized(lock) { nodes.getOrNull(element.handle) }
        ?.takeIf { it.refresh() }

    private fun nodeAction(element: UiElement, action: Int): CommandResult {
        var node = live(element) ?: return CommandResult.Rejected("Element is no longer on screen.")
        // Text labels are often inside the clickable row: climb to the nearest actionable ancestor.
        var hops = 0
        while (!supports(node, action) && hops < 6) {
            node = node.parent ?: break
            hops++
        }
        return if (node.performAction(action)) CommandResult.Dispatched else CommandResult.Rejected("The app did not accept the action.")
    }

    private fun supports(n: AccessibilityNodeInfo, action: Int) = when (action) {
        AccessibilityNodeInfo.ACTION_CLICK -> n.isClickable
        AccessibilityNodeInfo.ACTION_LONG_CLICK -> n.isLongClickable
        else -> true
    }

    private fun setText(cmd: DeviceCommand.SetText): CommandResult {
        val node = live(cmd.element) ?: return CommandResult.Rejected("Text field is no longer on screen.")
        if (node.isPassword) return CommandResult.Rejected("Password fields are filled in by the user.")
        if (!node.isFocused) node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val args = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, cmd.text) }
        if (!node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) return CommandResult.Rejected("The field did not accept text.")
        if (cmd.submit) {
            if (Build.VERSION.SDK_INT >= 30) {
                node.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
            } else {
                return CommandResult.Rejected("Submitting from the keyboard needs Android 11; tap the send/search button instead.")
            }
        }
        return CommandResult.Dispatched
    }

    private suspend fun scroll(svc: AccessibilityService, element: UiElement, direction: ScrollDirection): CommandResult {
        val node = live(element)
        if (node != null) {
            val directional = when (direction) {
                ScrollDirection.Down -> AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_DOWN
                ScrollDirection.Up -> AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_UP
                ScrollDirection.Left -> AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_LEFT
                ScrollDirection.Right -> AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_RIGHT
            }
            if (node.actionList.any { it.id == directional.id } && node.performAction(directional.id)) return CommandResult.Dispatched
            val generic = if (direction == ScrollDirection.Down || direction == ScrollDirection.Right) {
                AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
            } else {
                AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
            }
            if (node.performAction(generic)) return CommandResult.Dispatched
        }
        // Gesture fallback inside the reachable part of the element: content moves opposite to the finger.
        if (element.covered) return CommandResult.Rejected("The list is covered; a swipe there would hit another window.")
        val b = element.tapRegion ?: element.bounds
        val (x1, y1, x2, y2) = when (direction) {
            ScrollDirection.Down -> listOf(b.centerX, b.top + b.height * 3 / 4, b.centerX, b.top + b.height / 4)
            ScrollDirection.Up -> listOf(b.centerX, b.top + b.height / 4, b.centerX, b.top + b.height * 3 / 4)
            ScrollDirection.Right -> listOf(b.left + b.width * 3 / 4, b.centerY, b.left + b.width / 4, b.centerY)
            ScrollDirection.Left -> listOf(b.left + b.width / 4, b.centerY, b.left + b.width * 3 / 4, b.centerY)
        }
        return gesture(svc, x1, y1, x2, y2, 350)
    }

    /**
     * C6: the effective system-gesture strips right now — read at every dispatch, so rotation and
     * inset changes (gesture ↔ 3-button navigation) are always current.
     */
    internal fun gestureStrips(svc: AccessibilityService): Triple<Int, Int, Insets> {
        val (w, h) = screenSize(svc)
        val reported = if (Build.VERSION.SDK_INT >= 30) {
            svc.getSystemService(android.view.WindowManager::class.java)?.currentWindowMetrics?.windowInsets
                ?.getInsets(android.view.WindowInsets.Type.systemGestures())
                ?.let { Insets(it.left, it.top, it.right, it.bottom) } ?: Insets.NONE
        } else {
            Insets.NONE // no gesture insets API: the dp minimums apply
        }
        return Triple(w, h, EdgeGuard.strips(reported, svc.resources.displayMetrics.density))
    }

    private suspend fun gesture(svc: AccessibilityService, x0: Int, y0: Int, toX0: Int?, toY0: Int?, durationMs: Long): CommandResult {
        var x = x0
        var y = y0
        var toX = toX0
        var toY = toY0
        if (toX != null && toY != null) {
            // Every injected stroke passes here: keep its start out of the Back/Home/shade strips.
            val (w, h, strips) = gestureStrips(svc)
            when (val g = EdgeGuard.guard(EdgeGuard.Stroke(x, y, toX, toY), w, h, strips)) {
                is EdgeGuard.Result.Rejected -> return CommandResult.Rejected(g.reason)
                is EdgeGuard.Result.Ok -> {
                    x = g.stroke.x1; y = g.stroke.y1; toX = g.stroke.x2; toY = g.stroke.y2
                }
            }
        }
        lastGesture = listOfNotNull(x, y, toX, toY)
        val path = Path().apply {
            moveTo(x.toFloat(), y.toFloat())
            if (toX != null && toY != null) lineTo(toX.toFloat(), toY.toFloat())
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, durationMs.coerceIn(1, 5_000)))
            .build()
        val completed = suspendCancellableCoroutine { cont ->
            val dispatched = svc.dispatchGesture(gesture, object : AccessibilityService.GestureResultCallback() {
                override fun onCompleted(gestureDescription: GestureDescription?) {
                    if (cont.isActive) cont.resume(true)
                }

                override fun onCancelled(gestureDescription: GestureDescription?) {
                    if (cont.isActive) cont.resume(false)
                }
            }, null)
            if (!dispatched && cont.isActive) cont.resume(false)
        }
        return if (completed) CommandResult.Dispatched else CommandResult.Rejected("The gesture was cancelled by the system.")
    }

    private fun global(svc: AccessibilityService, action: Int): CommandResult =
        if (svc.performGlobalAction(action)) CommandResult.Dispatched else CommandResult.Rejected("System navigation was refused.")

    private fun launchApp(svc: AccessibilityService, query: String): CommandResult =
        when (val found = findApp(svc.packageManager, query)) {
            AppLookup.NotInstalled -> CommandResult.Rejected("No installed app called \"$query\".")
            AppLookup.NotLaunchable -> CommandResult.Rejected("\"$query\" cannot be opened.")
            is AppLookup.Found -> startIntent(svc, found.intent)
        }

    private fun startIntent(svc: AccessibilityService, intent: Intent): CommandResult = try {
        svc.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        CommandResult.Dispatched
    } catch (e: ActivityNotFoundException) {
        CommandResult.Rejected("That screen is not available on this device.")
    } catch (e: SecurityException) {
        CommandResult.Rejected("Android did not allow opening that screen.")
    }

    private fun settingsAction(page: SettingsPage) = settingsIntentAction(page)

    private companion object {
        const val MAX_DEPTH = 80
        const val MAX_NODES = 2_500
    }
}

/** The intent action that opens [page]. */
fun settingsIntentAction(page: SettingsPage): String = when (page) {
    SettingsPage.Main -> Settings.ACTION_SETTINGS
    SettingsPage.Wifi -> Settings.ACTION_WIFI_SETTINGS
    SettingsPage.Bluetooth -> Settings.ACTION_BLUETOOTH_SETTINGS
    SettingsPage.Display -> Settings.ACTION_DISPLAY_SETTINGS
    SettingsPage.Sound -> Settings.ACTION_SOUND_SETTINGS
    SettingsPage.Battery -> Intent.ACTION_POWER_USAGE_SUMMARY
    SettingsPage.Apps -> Settings.ACTION_APPLICATION_SETTINGS
    SettingsPage.Location -> Settings.ACTION_LOCATION_SOURCE_SETTINGS
    SettingsPage.DateTime -> Settings.ACTION_DATE_SETTINGS
    SettingsPage.Accessibility -> Settings.ACTION_ACCESSIBILITY_SETTINGS
}

sealed interface AppLookup {
    data class Found(val intent: Intent, val label: String) : AppLookup
    data object NotInstalled : AppLookup
    data object NotLaunchable : AppLookup
}

/** Finds an installed launcher app by package name or label: exact label first, then a label containing [query]. */
fun findApp(pm: PackageManager, query: String): AppLookup {
    query.takeIf { '.' in it && ' ' !in it }?.let { pkg ->
        pm.getLaunchIntentForPackage(pkg)?.let { return AppLookup.Found(it, pkg) }
    }
    val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    val apps = pm.queryIntentActivities(launcher, PackageManager.MATCH_DEFAULT_ONLY)
    val q = query.trim().lowercase()
    val match = apps.firstOrNull { it.loadLabel(pm).toString().lowercase() == q }
        ?: apps.firstOrNull { it.loadLabel(pm).toString().lowercase().contains(q) }
        ?: return AppLookup.NotInstalled
    val intent = pm.getLaunchIntentForPackage(match.activityInfo.packageName) ?: return AppLookup.NotLaunchable
    return AppLookup.Found(intent, match.loadLabel(pm).toString())
}

/** Packages of the installed home screen (launcher) apps. */
fun homePackages(pm: PackageManager): Set<String> = runCatching {
    pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)
        .mapNotNull { it.activityInfo?.packageName }
        .toSet()
}.getOrDefault(emptySet())

/** Full screen size in pixels, the space accessibility bounds are in. */
@Suppress("DEPRECATION")
internal fun screenSizeOf(svc: AccessibilityService): Pair<Int, Int> {
    val wm = svc.getSystemService(android.view.WindowManager::class.java)
    return if (Build.VERSION.SDK_INT >= 30 && wm != null) {
        val b = wm.currentWindowMetrics.bounds
        b.width() to b.height()
    } else {
        val m = svc.resources.displayMetrics
        m.widthPixels to m.heightPixels
    }
}
