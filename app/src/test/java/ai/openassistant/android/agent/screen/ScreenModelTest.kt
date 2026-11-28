package ai.openassistant.android.agent.screen

import ai.openassistant.android.agent.H
import ai.openassistant.android.agent.Screens
import ai.openassistant.android.agent.W
import ai.openassistant.android.agent.button
import ai.openassistant.android.agent.field
import ai.openassistant.android.agent.list
import ai.openassistant.android.agent.row
import ai.openassistant.android.agent.screen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenModelTest {
    private val normalizer = ScreenNormalizer()

    @Test
    fun normalisesSettingsScreenIntoLabelledInteractiveElements() {
        val s = Screens.settingsHome()
        assertEquals("com.android.settings", s.packageName)
        val labels = s.interactiveElements.map { it.label }
        assertTrue(labels.toString(), "Network & internet, Wi-Fi, mobile data" in labels)
        assertEquals(TreeQuality.Good, s.quality)
        assertTrue(s.screenDescription.startsWith("Settings"))
        // Refs are sequential and unique.
        assertEquals(s.elements.size, s.elements.map { it.ref }.toSet().size)
        val list = s.elements.first { it.role == "list" }
        assertTrue(list.scrollable)
    }

    @Test
    fun keyboardAndOverlaysAreNotPartOfTheApp() {
        val s = screen("app", "Search", true, field(0, "Search", focused = true))
        assertTrue(s.keyboardVisible)
        assertEquals(listOf("app"), s.windows.map { it.packageName })
    }

    @Test
    fun passwordFieldsNeverExposeTheirText() {
        val s = screen("app", "Login", false, field(0, "Password", value = "hunter2", password = true), field(1, "Email", value = "me@example.com", id = "email"))
        val pwd = s.elements.first { it.secret }
        assertEquals("password field", pwd.label)
        assertNull(pwd.value)
        assertFalse(s.visibleText.any { "hunter2" in it })
        assertEquals("me@example.com", s.elements.first { it.resourceId == "email" }.value)
    }

    @Test
    fun invisibleTinyAndDuplicateNodesAreDropped() {
        val tiny = RawNode(className = "android.widget.Button", text = "x", bounds = Bounds(0, 0, 3, 3), clickable = true)
        val hidden = RawNode(className = "android.widget.Button", text = "Hidden", bounds = Bounds(0, 500, 400, 600), clickable = true, visible = false)
        val dup = button(0, "OK")
        val s = screen("app", null, false, tiny, hidden, dup, dup.copy())
        assertEquals(listOf("OK"), s.interactiveElements.map { it.label })
    }

    @Test
    fun offscreenBoundsAreClipped() {
        val s = screen("app", null, false, RawNode(className = "android.widget.Button", text = "Wide", bounds = Bounds(-50, 100, W + 300, 300), clickable = true))
        assertEquals(Bounds(0, 100, W, 300), s.elements.single { it.label == "Wide" }.bounds)
    }

    @Test
    fun fingerprintTracksStateChangesOnly() {
        val a = screen("app", null, false, row(0, "Airplane mode", checkable = true, checked = false))
        val b = screen("app", null, false, row(0, "Airplane mode", checkable = true, checked = false))
        val c = screen("app", null, false, row(0, "Airplane mode", checkable = true, checked = true))
        assertEquals(a.fingerprint, b.fingerprint)
        assertNotEquals(a.fingerprint, c.fingerprint)
    }

    @Test
    fun treeQualityFlagsSparseAndEmptyScreens() {
        val sparse = screen("game", null, false, RawNode(className = "android.view.View", bounds = Bounds(0, 0, W, H), clickable = true))
        assertEquals(TreeQuality.Sparse, sparse.quality)
        val empty = normalizer.normalize(listOf(RawWindow(1, WindowKind.Application, 1, "x", root = null)), W, H, "s0", 0)
        assertEquals(TreeQuality.Empty, empty.quality)
    }

    @Test
    fun serializerIsCompactAndBounded() {
        val s = Screens.wifi()
        val text = ScreenSerializer().serialize(s)
        assertTrue(text, text.startsWith("screen ${s.snapshotId}: com.android.settings"))
        assertTrue(text, Regex("""\[e\d+] switch "Use Wi-Fi" @\d+,\d+ \(tap,on\)""").containsMatchIn(text))
        assertTrue(text, text.contains("\"HomeNet, Connected\""))
        val many = screen("app", null, false, list(*Array(200) { row(it % 10, "Item $it") }))
        val bounded = ScreenSerializer(maxElements = 20).serialize(many)
        assertTrue(bounded.lines().size < 30)
        assertTrue(bounded.contains("more elements"))
    }

    @Test
    fun resolverFollowsRefsOnlyWhenIdentityIsCertain() {
        val old = Screens.network()
        val wifi = old.elements.first { it.label.startsWith("Wi-Fi") }
        assertTrue(ElementResolver.resolve(wifi.ref, old.snapshotId, old, old) is Resolution.Current)

        val newer = Screens.network()
        val relocated = ElementResolver.resolve(wifi.ref, old.snapshotId, old, newer)
        assertTrue(relocated is Resolution.Relocated)
        assertEquals(wifi.label, (relocated as Resolution.Relocated).element.label)

        val elsewhere = Screens.settingsHome()
        assertEquals(Resolution.Stale(StaleCause.RefRetired), ElementResolver.resolve(wifi.ref, old.snapshotId, old, elsewhere))
        assertEquals(Resolution.Stale(StaleCause.SnapshotUnknown), ElementResolver.resolve(wifi.ref, "s9999", old, elsewhere))
        assertEquals(Resolution.Stale(StaleCause.RefRetired), ElementResolver.resolve("e999", newer.snapshotId, old, newer))
    }
}
