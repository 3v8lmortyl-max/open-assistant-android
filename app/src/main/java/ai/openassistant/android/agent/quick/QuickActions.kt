package ai.openassistant.android.agent.quick

import ai.openassistant.android.agent.action.SettingsPage
import ai.openassistant.android.agent.android.AppLookup
import ai.openassistant.android.agent.android.findApp
import ai.openassistant.android.agent.android.settingsIntentAction
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.BatteryManager
import android.provider.AlarmClock
import android.text.format.DateFormat
import java.util.Calendar
import kotlin.math.roundToInt

/** What happened to a [QuickCommand]. [reply] is spoken and shown. */
sealed interface QuickOutcome {
    data class Done(val reply: String) : QuickOutcome
    data class Failed(val reply: String) : QuickOutcome

    /** Not something this phone can do directly (e.g. no app with that name): let the assistant handle it. */
    data object NotHandled : QuickOutcome
}

fun interface QuickExecutor {
    suspend fun run(command: QuickCommand): QuickOutcome
}

/**
 * Runs [QuickCommand]s with one platform call each. Nothing here sends, pays or calls on its own:
 * calls and messages are only filled in for the user to confirm in the dialer or messaging app.
 */
class AndroidQuickActions(context: Context) : QuickExecutor {
    private val app = context.applicationContext

    override suspend fun run(command: QuickCommand): QuickOutcome = try {
        when (command) {
            is QuickCommand.OpenApp -> openApp(command.name)
            is QuickCommand.OpenSettings -> start(Intent(settingsIntentAction(command.page)), "Opening ${settingsName(command.page)}.")
            is QuickCommand.SetTimer -> start(
                Intent(AlarmClock.ACTION_SET_TIMER)
                    .putExtra(AlarmClock.EXTRA_LENGTH, command.seconds)
                    .putExtra(AlarmClock.EXTRA_SKIP_UI, true),
                "Timer set for ${spokenDuration(command.seconds)}.",
                missing = "There's no clock app that can set timers.",
            )
            is QuickCommand.SetAlarm -> setAlarm(command)
            is QuickCommand.Flashlight -> torch(command.on)
            is QuickCommand.Volume -> volume(command.change)
            is QuickCommand.Dial -> start(
                Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", command.number, null)),
                "The number is in the dialer. Tap call when you're ready.",
                missing = "There's no phone app on this device.",
            )
            is QuickCommand.Message -> start(
                Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:${command.number}")).apply { command.body?.let { putExtra("sms_body", it) } },
                if (command.body != null) "Your message is ready. Tap send when you're happy with it." else "Opening a message to that number.",
                missing = "There's no messaging app on this device.",
            )
            is QuickCommand.Navigate -> navigate(command.destination)
            QuickCommand.TellTime -> QuickOutcome.Done("It's ${DateFormat.getTimeFormat(app).format(Calendar.getInstance().time)}.")
            QuickCommand.TellDate -> QuickOutcome.Done("Today is ${DateFormat.format("EEEE, MMMM d", Calendar.getInstance())}.")
            QuickCommand.Battery -> battery()
        }
    } catch (e: SecurityException) {
        QuickOutcome.Failed("Android didn't allow that.")
    }

    private fun openApp(name: String): QuickOutcome = when (val found = findApp(app.packageManager, name)) {
        is AppLookup.Found -> start(found.intent, "Opening ${found.label}.")
        AppLookup.NotInstalled, AppLookup.NotLaunchable -> QuickOutcome.NotHandled
    }

    private fun setAlarm(c: QuickCommand.SetAlarm): QuickOutcome {
        val now = Calendar.getInstance()
        val hour = QuickCommands.alarmHour(c.hour, c.meridiem, now.get(Calendar.HOUR_OF_DAY), now.get(Calendar.MINUTE), c.minute)
        val at = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, hour); set(Calendar.MINUTE, c.minute) }
        return start(
            Intent(AlarmClock.ACTION_SET_ALARM)
                .putExtra(AlarmClock.EXTRA_HOUR, hour)
                .putExtra(AlarmClock.EXTRA_MINUTES, c.minute)
                .putExtra(AlarmClock.EXTRA_SKIP_UI, true),
            "Alarm set for ${DateFormat.getTimeFormat(app).format(at.time)}.",
            missing = "There's no clock app that can set alarms.",
        )
    }

    private fun torch(on: Boolean): QuickOutcome {
        val cameras = app.getSystemService(CameraManager::class.java) ?: return QuickOutcome.Failed("This phone has no flashlight.")
        val id = cameras.cameraIdList.firstOrNull {
            cameras.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        } ?: return QuickOutcome.Failed("This phone has no flashlight.")
        return try {
            cameras.setTorchMode(id, on)
            QuickOutcome.Done(if (on) "Flashlight on." else "Flashlight off.")
        } catch (e: Exception) {
            QuickOutcome.Failed("The flashlight is busy. Close the camera app and try again.")
        }
    }

    private fun volume(change: VolumeChange): QuickOutcome {
        val audio = app.getSystemService(AudioManager::class.java) ?: return QuickOutcome.Failed("I can't change the volume.")
        val stream = AudioManager.STREAM_MUSIC
        val ui = AudioManager.FLAG_SHOW_UI
        when (change) {
            VolumeChange.Up -> audio.adjustStreamVolume(stream, AudioManager.ADJUST_RAISE, ui)
            VolumeChange.Down -> audio.adjustStreamVolume(stream, AudioManager.ADJUST_LOWER, ui)
            VolumeChange.Mute -> audio.adjustStreamVolume(stream, AudioManager.ADJUST_MUTE, ui)
            VolumeChange.Unmute -> audio.adjustStreamVolume(stream, AudioManager.ADJUST_UNMUTE, ui)
            is VolumeChange.Percent -> {
                val max = audio.getStreamMaxVolume(stream)
                audio.setStreamVolume(stream, (max * change.value / 100f).roundToInt().coerceIn(0, max), ui)
            }
        }
        return QuickOutcome.Done(
            when (change) {
                VolumeChange.Mute -> "Muted."
                VolumeChange.Unmute -> "Sound is back on."
                else -> "Volume ${percent(audio, stream)} percent."
            },
        )
    }

    private fun percent(audio: AudioManager, stream: Int): Int {
        val max = audio.getStreamMaxVolume(stream).coerceAtLeast(1)
        return (audio.getStreamVolume(stream) * 100f / max).roundToInt()
    }

    private fun navigate(destination: String): QuickOutcome {
        val q = Uri.encode(destination)
        val turnByTurn = start(Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=$q")), "Starting directions to $destination.", missing = null)
        if (turnByTurn !is QuickOutcome.NotHandled) return turnByTurn
        return start(Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=$q")), "Here's $destination on the map.", missing = "There's no maps app on this device.")
    }

    private fun battery(): QuickOutcome {
        val manager = app.getSystemService(BatteryManager::class.java)
        val level = manager?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)?.takeIf { it in 0..100 }
            ?: return QuickOutcome.Failed("I can't read the battery level.")
        // A sticky broadcast: reading it registers nothing.
        val status = runCatching { app.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) }.getOrNull()
            ?.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
        return QuickOutcome.Done("Battery is at $level percent${if (charging) " and charging" else ""}.")
    }

    /** Starts [intent]. With [missing] null, a missing handler is [QuickOutcome.NotHandled] so the caller can try another way. */
    private fun start(intent: Intent, reply: String, missing: String? = "That isn't available on this device."): QuickOutcome = try {
        app.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        QuickOutcome.Done(reply)
    } catch (e: ActivityNotFoundException) {
        missing?.let { QuickOutcome.Failed(it) } ?: QuickOutcome.NotHandled
    }

    private fun settingsName(page: SettingsPage) = when (page) {
        SettingsPage.Main -> "Settings"
        SettingsPage.Wifi -> "Wi-Fi settings"
        SettingsPage.Bluetooth -> "Bluetooth settings"
        SettingsPage.Display -> "display settings"
        SettingsPage.Sound -> "sound settings"
        SettingsPage.Battery -> "battery settings"
        SettingsPage.Apps -> "app settings"
        SettingsPage.Location -> "location settings"
        SettingsPage.DateTime -> "date and time settings"
        SettingsPage.Accessibility -> "accessibility settings"
    }

    companion object {
        /** "1 hour and 30 minutes", "5 minutes", "45 seconds". */
        fun spokenDuration(seconds: Int): String {
            val h = seconds / 3600
            val m = seconds % 3600 / 60
            val s = seconds % 60
            val parts = buildList {
                if (h > 0) add("$h hour${if (h == 1) "" else "s"}")
                if (m > 0) add("$m minute${if (m == 1) "" else "s"}")
                if (s > 0) add("$s second${if (s == 1) "" else "s"}")
            }
            return parts.joinToString(" and ")
        }
    }
}
