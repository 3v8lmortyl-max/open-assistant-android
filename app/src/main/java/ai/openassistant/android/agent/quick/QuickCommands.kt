package ai.openassistant.android.agent.quick

import ai.openassistant.android.agent.action.SettingsPage

/**
 * A phone command that is done directly with one Android API or intent: no model call, no screen
 * reading. Anything that needs a contact name, an app's UI or judgement is not one of these and
 * goes to the agent instead.
 */
sealed interface QuickCommand {
    data class OpenApp(val name: String) : QuickCommand
    data class OpenSettings(val page: SettingsPage) : QuickCommand
    data class SetTimer(val seconds: Int) : QuickCommand

    /** [hour] is 0–23 when [meridiem] is null and the hour was said as 13–23 or 0; else 1–12. */
    data class SetAlarm(val hour: Int, val minute: Int, val meridiem: Meridiem?) : QuickCommand
    data class Flashlight(val on: Boolean) : QuickCommand
    data class Volume(val change: VolumeChange) : QuickCommand

    /** Opens the dialer with [number] filled in; the user presses call. */
    data class Dial(val number: String) : QuickCommand

    /** Opens the messaging app with [number] and [body] filled in; the user presses send. */
    data class Message(val number: String, val body: String?) : QuickCommand
    data class Navigate(val destination: String) : QuickCommand
    data object TellTime : QuickCommand
    data object TellDate : QuickCommand
    data object Battery : QuickCommand
}

enum class Meridiem { Am, Pm }

sealed interface VolumeChange {
    data object Up : VolumeChange
    data object Down : VolumeChange
    data object Mute : VolumeChange
    data object Unmute : VolumeChange
    data class Percent(val value: Int) : VolumeChange
}

/**
 * Recognises [QuickCommand]s. Every pattern must match the whole sentence, so "open WhatsApp and
 * text Mum" or "call Mum" are not quick commands: they need the agent.
 */
object QuickCommands {
    fun parse(text: String): QuickCommand? {
        val s = normalize(text)
        if (s.isEmpty()) return null
        return settings(s) ?: timer(s) ?: alarm(s) ?: flashlight(s) ?: volume(s) ?: dial(s) ?: message(s)
            ?: navigate(s) ?: info(s) ?: openApp(s)
    }

    // --- Settings ---

    private val settingsPages = linkedMapOf(
        "wi fi" to SettingsPage.Wifi, "wifi" to SettingsPage.Wifi, "wi-fi" to SettingsPage.Wifi, "internet" to SettingsPage.Wifi,
        "network" to SettingsPage.Wifi, "bluetooth" to SettingsPage.Bluetooth, "display" to SettingsPage.Display,
        "screen" to SettingsPage.Display, "brightness" to SettingsPage.Display, "sound" to SettingsPage.Sound,
        "volume" to SettingsPage.Sound, "battery" to SettingsPage.Battery, "app" to SettingsPage.Apps, "apps" to SettingsPage.Apps,
        "location" to SettingsPage.Location, "gps" to SettingsPage.Location, "date and time" to SettingsPage.DateTime,
        "date" to SettingsPage.DateTime, "time" to SettingsPage.DateTime, "accessibility" to SettingsPage.Accessibility,
    )
    private val settingsPattern = Regex("^(?:(?:open|show me|show|go to|take me to|launch) )?(?:the |my )?(?:(?<page>[a-z -]+?) )?settings(?: page| app| menu)?$")

    private fun settings(s: String): QuickCommand? {
        val m = settingsPattern.matchEntire(s) ?: return null
        val page = m.groups["page"]?.value?.trim() ?: return QuickCommand.OpenSettings(SettingsPage.Main)
        return settingsPages[page]?.let { QuickCommand.OpenSettings(it) }
    }

    // --- Timer ---

    private val timerPatterns = listOf(
        Regex("^(?:set|start|create|make|put on)(?: me)? (?:a |an )?timer (?:for )?(?<d>.+)$"),
        Regex("^timer (?:for )?(?<d>.+)$"),
        Regex("^(?:set |start |create |make )?(?:a |an )?(?<d>.+?) timer$"),
        Regex("^(?:remind me|tell me|let me know) in (?<d>.+)$"),
    )

    private fun timer(s: String): QuickCommand? {
        for (p in timerPatterns) {
            val m = p.matchEntire(s) ?: continue
            val seconds = parseDuration(m.groups["d"]!!.value) ?: continue
            if (seconds in 1..MAX_TIMER_SECONDS) return QuickCommand.SetTimer(seconds)
        }
        return null
    }

    private val unitSeconds = mapOf(
        "second" to 1, "seconds" to 1, "sec" to 1, "secs" to 1,
        "minute" to 60, "minutes" to 60, "min" to 60, "mins" to 60,
        "hour" to 3600, "hours" to 3600, "hr" to 3600, "hrs" to 3600,
    )

    /** "5 minutes", "1 hour and 30 minutes", "an hour and a half", "half an hour", "ten seconds". */
    internal fun parseDuration(text: String): Int? {
        var s = " ${text.trim()} ".replace("-", " ")
        if (Regex("^\\s*half an? hour\\s*$").matches(s)) return 1800
        var total = 0.0
        var found = false
        val part = Regex("\\b($NUMBER_WORDS) (seconds?|secs?|minutes?|mins?|hours?|hrs?)( and a half)?\\b")
        for (m in part.findAll(s)) {
            val n = number(m.groupValues[1]) ?: return null
            val unit = unitSeconds[m.groupValues[2]] ?: return null
            total += n * unit + if (m.groupValues[3].isNotEmpty()) unit / 2.0 else 0.0
            found = true
            s = s.replace(m.value, " ")
        }
        // Anything left besides "and" means words we did not understand: not a timer request.
        if (!found || s.replace(Regex("\\band\\b"), " ").isNotBlank()) return null
        return total.toInt()
    }

    private val smallNumbers = listOf(
        "zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten", "eleven", "twelve",
        "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen",
    )
    private val tens = mapOf("twenty" to 20, "thirty" to 30, "forty" to 40, "fifty" to 50, "sixty" to 60, "seventy" to 70, "eighty" to 80, "ninety" to 90)

    private val NUMBER_WORDS = "\\d+(?:\\.\\d+)?|(?:twenty|thirty|forty|fifty|sixty|seventy|eighty|ninety)(?: (?:one|two|three|four|five|six|seven|eight|nine))?|" +
        smallNumbers.sortedByDescending { it.length }.joinToString("|") + "|an|a"

    private fun number(word: String): Double? {
        word.toDoubleOrNull()?.let { return it }
        if (word == "a" || word == "an") return 1.0
        smallNumbers.indexOf(word).takeIf { it >= 0 }?.let { return it.toDouble() }
        tens[word]?.let { return it.toDouble() }
        val parts = word.split(' ')
        if (parts.size == 2) {
            val t = tens[parts[0]] ?: return null
            val u = smallNumbers.indexOf(parts[1]).takeIf { it in 1..9 } ?: return null
            return (t + u).toDouble()
        }
        return null
    }

    // --- Alarm ---

    private val alarmPatterns = listOf(
        Regex("^(?:set|create|make|add)(?: me)? (?:an |a )?alarm (?:for |at )?(?<t>.+)$"),
        Regex("^alarm (?:for |at )?(?<t>.+)$"),
        Regex("^wake me(?: up)? (?:at )?(?<t>.+)$"),
    )
    private val timePattern = Regex("^(?:tomorrow (?:at )?|today (?:at )?)?(?<h>\\d{1,2})(?:[:. ](?<m>\\d{2}))? ?(?<mer>a ?m|p ?m|in the morning|in the evening|at night|tonight|in the afternoon)?(?: tomorrow| today)?$")

    private fun alarm(s: String): QuickCommand? {
        for (p in alarmPatterns) {
            val raw = p.matchEntire(s)?.groups?.get("t")?.value?.trim() ?: continue
            when (raw) {
                "noon", "midday" -> return QuickCommand.SetAlarm(12, 0, null)
                "midnight" -> return QuickCommand.SetAlarm(0, 0, null)
            }
            val m = timePattern.matchEntire(raw) ?: continue
            val h = m.groups["h"]!!.value.toInt()
            val min = m.groups["m"]?.value?.toInt() ?: 0
            val mer = when (m.groups["mer"]?.value?.replace(" ", "")) {
                null -> null
                "am", "inthemorning" -> Meridiem.Am
                else -> Meridiem.Pm
            }
            if (min > 59) return null
            if (mer != null && h !in 1..12) return null
            if (h > 23) return null
            return QuickCommand.SetAlarm(h, min, mer)
        }
        return null
    }

    /**
     * The 24-hour time for an alarm. Without am/pm, an hour of 1–12 is the next time it comes
     * round ("7" at 9pm means 7am), as people expect from a clock.
     */
    fun alarmHour(hour: Int, meridiem: Meridiem?, nowHour: Int, nowMinute: Int, minute: Int): Int = when {
        meridiem == Meridiem.Am -> hour % 12
        meridiem == Meridiem.Pm -> hour % 12 + 12
        hour == 0 || hour > 12 -> hour
        else -> {
            val am = hour % 12
            val pm = am + 12
            val now = nowHour * 60 + nowMinute
            val untilAm = (am * 60 + minute - now).mod(24 * 60)
            val untilPm = (pm * 60 + minute - now).mod(24 * 60)
            if (untilAm <= untilPm) am else pm
        }
    }

    // --- Flashlight ---

    private const val TORCH = "(?:the )?(?:flash ?light|torch|flash)"
    private val torchPatterns = listOf(
        Regex("^(?:turn|switch|put) (?<on>on|off) $TORCH$"),
        Regex("^(?:turn|switch|put) $TORCH (?<on>on|off)$"),
        Regex("^$TORCH (?<on>on|off)$"),
    )

    private fun flashlight(s: String): QuickCommand? {
        for (p in torchPatterns) {
            val m = p.matchEntire(s) ?: continue
            return QuickCommand.Flashlight(m.groups["on"]!!.value == "on")
        }
        return null
    }

    // --- Volume ---

    private const val VOL = "(?:the )?(?:volume|sound|media volume)"

    private fun volume(s: String): QuickCommand? {
        Regex("^(?:turn|crank|put) (?<d>up|down) $VOL$").matchEntire(s)?.let { return vol(it.groups["d"]!!.value) }
        Regex("^(?:turn|crank|put) $VOL (?<d>up|down)$").matchEntire(s)?.let { return vol(it.groups["d"]!!.value) }
        Regex("^$VOL (?<d>up|down)$").matchEntire(s)?.let { return vol(it.groups["d"]!!.value) }
        Regex("^(?:make it |a bit |a little )?(?<d>louder|quieter|softer)(?: please)?$").matchEntire(s)?.let { return vol(it.groups["d"]!!.value) }
        Regex("^(?:set |change |put |turn )?$VOL (?:to |at )?(?<p>\\d{1,3}) ?(?:%|percent)?$").matchEntire(s)?.let {
            val p = it.groups["p"]!!.value.toInt()
            return if (p in 0..100) QuickCommand.Volume(VolumeChange.Percent(p)) else null
        }
        Regex("^(?:(?:set |turn |put )?$VOL (?:to )?(?:max|maximum|full)|(?:max|maximum|full) volume)$").matchEntire(s)
            ?.let { return QuickCommand.Volume(VolumeChange.Percent(100)) }
        Regex("^(?<m>mute|unmute)(?: $VOL| (?:the )?(?:phone|media|music))?$").matchEntire(s)?.let {
            return QuickCommand.Volume(if (it.groups["m"]!!.value == "mute") VolumeChange.Mute else VolumeChange.Unmute)
        }
        return null
    }

    private fun vol(d: String) = QuickCommand.Volume(if (d == "up" || d == "louder") VolumeChange.Up else VolumeChange.Down)

    // --- Calls and messages: numbers only (names need contacts, which the agent handles) ---

    private const val NUMBER = "(?<n>\\+?[0-9][0-9 ()-]{1,24}[0-9])"

    private fun dial(s: String): QuickCommand? {
        val m = Regex("^(?:call|dial|phone|ring)(?: the number| number)? $NUMBER$").matchEntire(s) ?: return null
        return digits(m.groups["n"]!!.value)?.let { QuickCommand.Dial(it) }
    }

    private fun message(s: String): QuickCommand? {
        val m = Regex("^(?:text|sms|message|send (?:a )?(?:text|message|sms) to)(?: the number| number)? $NUMBER(?: (?:saying|that says|and say|and tell them|with the message) (?<b>.+))?$")
            .matchEntire(s) ?: return null
        return digits(m.groups["n"]!!.value)?.let { QuickCommand.Message(it, m.groups["b"]?.value?.trim()) }
    }

    private fun digits(raw: String): String? {
        val d = raw.filter { it.isDigit() || it == '+' }
        return d.takeIf { it.count(Char::isDigit) >= 3 }
    }

    // --- Navigation ---

    private val navigatePattern = Regex(
        "^(?:navigate|start navigation|get directions|give me directions|directions|show me the way|take me|drive me|guide me|route me)(?: me)?(?: to| home)(?<d> .+)?$",
    )
    private val notPlaces = Regex("\\b(?:settings?|screen|page|app|apps|menu|tab|website)\\b")

    private fun navigate(s: String): QuickCommand? {
        val m = navigatePattern.matchEntire(s) ?: return null
        val dest = m.groups["d"]?.value?.trim()
            ?: if (s.endsWith(" home")) "home" else return null
        if (dest.isEmpty() || notPlaces.containsMatchIn(dest) || dest == "the home screen") return null
        return QuickCommand.Navigate(dest.removePrefix("the ").takeIf { it.isNotBlank() } ?: dest)
    }

    // --- Things the phone knows ---

    private val timeQuestions = Regex("^(?:what(?: is|'s) the time(?: now)?|what time is it(?: now| right now)?|tell me the time|time)$")
    private val dateQuestions = Regex("^(?:what(?: is|'s) (?:the |today's )?date(?: today)?|what day is (?:it|today)(?: today)?|what(?: is|'s) today(?:'s date)?|today's date|date)$")
    private val batteryQuestions = Regex("^(?:what(?: is|'s) (?:my |the )?battery(?: level| percentage| at)?|how much battery(?: do i have| is left| have i got)?(?: left)?|battery(?: level| percentage)?)$")

    private fun info(s: String): QuickCommand? = when {
        timeQuestions.matches(s) -> QuickCommand.TellTime
        dateQuestions.matches(s) -> QuickCommand.TellDate
        batteryQuestions.matches(s) -> QuickCommand.Battery
        else -> null
    }

    // --- Open an app ---

    private val openPattern = Regex("^(?:open|launch|load)(?: up)? (?:the |my )?(?<app>.+?)(?: app| application)?$")

    /** Words that mean the sentence asks for more than opening an app ("open YouTube and play…"). */
    private val compound = Regex("\\b(?:and|then|to|with|from|in|on|for|about|that|which|where|so|after|before|a|an|new)\\b")

    private fun openApp(s: String): QuickCommand? {
        val name = openPattern.matchEntire(s)?.groups?.get("app")?.value?.trim() ?: return null
        if (name.isEmpty() || name.length > MAX_APP_NAME || compound.containsMatchIn(name)) return null
        if (name.split(' ').size > 4) return null
        return QuickCommand.OpenApp(name)
    }

    // --- Normalization ---

    private val leading = listOf(
        "hey jarvis", "ok jarvis", "okay jarvis", "jarvis", "hey assistant", "please", "can you", "could you", "would you",
        "will you", "can i", "i want to", "i'd like to", "i need to", "i want you to", "go and", "just", "now",
    )
    private val trailing = listOf("please", "for me", "now", "right now", "thanks", "thank you")

    /** Lower case, the punctuation that can carry meaning here kept (+ : . %), politeness removed. */
    internal fun normalize(text: String): String {
        var s = text.lowercase()
            .replace(Regex("[^\\p{L}\\p{N}'+:.% -]+"), " ")
            .replace(Regex("(?<![0-9])\\.|\\.(?![0-9])"), " ") // keep "7.30", drop sentence full stops
            .replace(Regex("\\s+"), " ").trim()
        var changed = true
        while (changed) {
            changed = false
            for (p in leading) if (s == p || s.startsWith("$p ")) { s = s.removePrefix(p).trim(); changed = true }
            for (p in trailing) if (s.endsWith(" $p")) { s = s.removeSuffix(p).trim(); changed = true }
        }
        return s
    }

    const val MAX_TIMER_SECONDS = 24 * 3600
    private const val MAX_APP_NAME = 40
}
