package ai.openassistant.android.agent.quick

import ai.openassistant.android.agent.action.SettingsPage
import ai.openassistant.android.agent.quick.QuickCommand.Battery
import ai.openassistant.android.agent.quick.QuickCommand.Dial
import ai.openassistant.android.agent.quick.QuickCommand.Flashlight
import ai.openassistant.android.agent.quick.QuickCommand.Message
import ai.openassistant.android.agent.quick.QuickCommand.Navigate
import ai.openassistant.android.agent.quick.QuickCommand.OpenApp
import ai.openassistant.android.agent.quick.QuickCommand.OpenSettings
import ai.openassistant.android.agent.quick.QuickCommand.SetAlarm
import ai.openassistant.android.agent.quick.QuickCommand.SetTimer
import ai.openassistant.android.agent.quick.QuickCommand.TellDate
import ai.openassistant.android.agent.quick.QuickCommand.TellTime
import ai.openassistant.android.agent.quick.QuickCommand.Volume
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class QuickCommandsTest {
    private fun p(s: String) = QuickCommands.parse(s)

    @Test
    fun recognisesEverydayPhoneCommands() {
        val cases = mapOf(
            "Open WhatsApp" to OpenApp("whatsapp"),
            "Hey Jarvis, launch Google Maps please." to OpenApp("google maps"),
            "open the camera app" to OpenApp("camera"),
            "Open settings" to OpenSettings(SettingsPage.Main),
            "settings" to OpenSettings(SettingsPage.Main),
            "open wifi settings" to OpenSettings(SettingsPage.Wifi),
            "Open Wi-Fi settings" to OpenSettings(SettingsPage.Wifi),
            "take me to bluetooth settings" to OpenSettings(SettingsPage.Bluetooth),
            "show me the battery settings" to OpenSettings(SettingsPage.Battery),
            "Set a timer for 5 minutes" to SetTimer(300),
            "set a 10 minute timer" to SetTimer(600),
            "timer for 1 hour and 30 minutes" to SetTimer(5400),
            "set a timer for an hour and a half" to SetTimer(5400),
            "set a timer for half an hour" to SetTimer(1800),
            "set a timer for twenty five seconds" to SetTimer(25),
            "remind me in 15 minutes" to SetTimer(900),
            "Set an alarm for 7 am" to SetAlarm(7, 0, Meridiem.Am),
            "set alarm at 6:30 p.m." to SetAlarm(6, 30, Meridiem.Pm),
            "wake me up at 7" to SetAlarm(7, 0, null),
            "wake me up tomorrow at 6.45 am" to SetAlarm(6, 45, Meridiem.Am),
            "set an alarm for 18:15" to SetAlarm(18, 15, null),
            "set an alarm for noon" to SetAlarm(12, 0, null),
            "Turn on the flashlight" to Flashlight(true),
            "torch off" to Flashlight(false),
            "turn the flashlight off" to Flashlight(false),
            "turn up the volume" to Volume(VolumeChange.Up),
            "volume down" to Volume(VolumeChange.Down),
            "louder" to Volume(VolumeChange.Up),
            "set volume to 50%" to Volume(VolumeChange.Percent(50)),
            "volume 30 percent" to Volume(VolumeChange.Percent(30)),
            "max volume" to Volume(VolumeChange.Percent(100)),
            "mute" to Volume(VolumeChange.Mute),
            "unmute the sound" to Volume(VolumeChange.Unmute),
            "call 555 123 4567" to Dial("5551234567"),
            "dial +44 20 7946 0958" to Dial("+442079460958"),
            "text 5551234 saying running late" to Message("5551234", "running late"),
            "send a message to 555 1234" to Message("5551234", null),
            "navigate to the airport" to Navigate("airport"),
            "directions to Central Park" to Navigate("central park"),
            "take me home" to Navigate("home"),
            "what time is it" to TellTime,
            "What's the time?" to TellTime,
            "what's the date today" to TellDate,
            "what day is it" to TellDate,
            "what's my battery level" to Battery,
            "how much battery do i have left" to Battery,
        )
        for ((said, expected) in cases) assertEquals(said, expected, p(said))
    }

    @Test
    fun leavesAnythingMoreThanOneStepToTheAgentOrChat() {
        listOf(
            "open WhatsApp and text Mum I'm late",
            "open youtube and play lofi",
            "call mum", // a name needs contacts: the agent does it
            "text dad saying hi",
            "turn on wifi", // toggling needs the agent (no direct API since Android 10)
            "turn on bluetooth",
            "what is the capital of France",
            "set a timer", // no duration
            "remind me in 10 minutes to call mum",
            "take me to the home screen",
            "open app settings for whatsapp",
            "start teaching",
            "open a new tab",
            "tell me a joke",
            "how do I set an alarm",
            "play some music",
        ).forEach { assertNull(it, p(it)) }
    }

    @Test
    fun alarmWithoutAmOrPmMeansTheNextTimeItComesRound() {
        // At 21:00, "7" means 7am; at 06:00, "7" means 7am; at 08:00, "7" means 7pm.
        assertEquals(7, QuickCommands.alarmHour(7, null, nowHour = 21, nowMinute = 0, minute = 0))
        assertEquals(7, QuickCommands.alarmHour(7, null, nowHour = 6, nowMinute = 0, minute = 0))
        assertEquals(19, QuickCommands.alarmHour(7, null, nowHour = 8, nowMinute = 0, minute = 0))
        assertEquals(0, QuickCommands.alarmHour(12, Meridiem.Am, 10, 0, 0))
        assertEquals(12, QuickCommands.alarmHour(12, Meridiem.Pm, 10, 0, 0))
        assertEquals(18, QuickCommands.alarmHour(18, null, 10, 0, 15))
    }

    @Test
    fun spokenDurations() {
        assertEquals("5 minutes", AndroidQuickActions.spokenDuration(300))
        assertEquals("1 hour and 30 minutes", AndroidQuickActions.spokenDuration(5400))
        assertEquals("1 minute and 5 seconds", AndroidQuickActions.spokenDuration(65))
    }
}
