package ai.openassistant.android.agent.quick

import ai.openassistant.android.agent.action.SettingsPage
import ai.openassistant.android.agent.android.A11yTestSupport.shell
import ai.openassistant.android.agent.android.A11yTestSupport.waitUntil
import ai.openassistant.android.voice.brain.AssistantBrain
import ai.openassistant.android.voice.model.ChatMessage
import ai.openassistant.android.voice.model.ConversationModel
import android.media.AudioManager
import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Quick commands against the real platform: one Android call each, no model, no screen reading. */
@RunWith(AndroidJUnit4::class)
class QuickActionsDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val quick = AndroidQuickActions(context)

    /** Fails the test if the brain asks the model anything. */
    private object NoModel : ConversationModel {
        override fun streamReply(messages: List<ChatMessage>): Flow<String> = flow { throw AssertionError("quick commands must not call the model") }
    }

    private fun resumedActivity(): String =
        Regex("(?:mResumedActivity|topResumedActivity)[=:]? ?ActivityRecord\\{\\S+ \\S+ (\\S+)").find(shell("dumpsys activity activities"))
            ?.groupValues?.get(1).orEmpty()

    @After
    fun home() {
        shell("input keyevent KEYCODE_HOME")
    }

    @Test
    fun volumeIsSetDirectly() = runBlocking<Unit> {
        val audio = context.getSystemService(AudioManager::class.java)
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        val done = quick.run(QuickCommand.Volume(VolumeChange.Percent(40)))
        assertTrue(done.toString(), done is QuickOutcome.Done)
        assertEquals(Math.round(max * 0.4f), audio.getStreamVolume(AudioManager.STREAM_MUSIC))
        val before = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
        quick.run(QuickCommand.Volume(VolumeChange.Up))
        assertTrue(audio.getStreamVolume(AudioManager.STREAM_MUSIC) > before)
    }

    @Test
    fun settingsPagesAndAppsOpenInOneCall() = runBlocking<Unit> {
        val wifi = quick.run(QuickCommand.OpenSettings(SettingsPage.Wifi))
        assertEquals(QuickOutcome.Done("Opening Wi-Fi settings."), wifi)
        waitUntil(15_000, "Settings in front", { resumedActivity() }) { resumedActivity().startsWith("com.android.settings/") }

        shell("input keyevent KEYCODE_HOME")
        val app = quick.run(QuickCommand.OpenApp("settings"))
        assertTrue(app.toString(), app is QuickOutcome.Done && app.reply == "Opening Settings.")
        waitUntil(15_000, "Settings in front again", { resumedActivity() }) { resumedActivity().startsWith("com.android.settings/") }

        // Not installed: left to the agent or the model instead of failing.
        assertEquals(QuickOutcome.NotHandled, quick.run(QuickCommand.OpenApp("no such app xyz")))
    }

    @Test
    fun thingsThePhoneKnowsAreAnsweredLocally() = runBlocking<Unit> {
        val battery = quick.run(QuickCommand.Battery)
        assertTrue(battery.toString(), battery is QuickOutcome.Done && battery.reply.startsWith("Battery is at "))
        assertTrue((quick.run(QuickCommand.TellTime) as QuickOutcome.Done).reply.startsWith("It's "))
        assertTrue((quick.run(QuickCommand.TellDate) as QuickOutcome.Done).reply.startsWith("Today is "))
    }

    @Test
    fun timerAndFlashlightReportWhatHappened() = runBlocking<Unit> {
        // Emulator images differ (clock app, camera flash): either outcome is a spoken answer, never a crash.
        val timer = quick.run(QuickCommand.SetTimer(60))
        assertTrue(timer.toString(), timer is QuickOutcome.Done || timer is QuickOutcome.Failed)
        Log.i("OA.Timing", "device timer outcome: $timer")
        val torch = quick.run(QuickCommand.Flashlight(true))
        assertTrue(torch.toString(), torch is QuickOutcome.Done || torch is QuickOutcome.Failed)
        if (torch is QuickOutcome.Done) quick.run(QuickCommand.Flashlight(false))
        Log.i("OA.Timing", "device flashlight outcome: $torch")
    }

    @Test
    fun theBrainRunsSpokenCommandsWithoutTheModelAndReportsLatency() = runBlocking<Unit> {
        val brain = AssistantBrain(NoModel, quick)
        for (said in listOf("set the volume to 30 percent", "what's my battery level", "open wifi settings")) {
            val start = SystemClock.elapsedRealtime()
            val reply = brain.streamReply(listOf(ChatMessage(ChatMessage.Role.User, said))).toList().joinToString("")
            val ms = SystemClock.elapsedRealtime() - start
            Log.i("OA.Timing", "device quick \"$said\" -> \"$reply\" in ${ms}ms")
            assertTrue(reply, reply.isNotBlank())
            shell("input keyevent KEYCODE_HOME")
        }
    }
}
