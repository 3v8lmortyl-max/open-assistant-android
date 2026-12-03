package ai.openassistant.android.agent.routines

/** What a spoken (or typed) sentence asks for. */
sealed interface VoiceCommand {
    /** "Jarvis, turn on teach mode" — [name] is what to call the task, when it was said. */
    data class StartTeaching(val name: String?) : VoiceCommand
    data object FinishTeaching : VoiceCommand
    data object CancelTeaching : VoiceCommand
    data class Task(val text: String) : VoiceCommand
}

/**
 * Recognises teach-mode commands locally, with no model call, so they are instant and never
 * misread as a phone task. Anything else is a task. Matching is on whole phrases, after removing
 * the wake word ("Jarvis") and politeness.
 */
object VoiceCommands {
    private const val KIND = "(?:teach|teaching|learn|learning|training|recording)"
    private const val TURN_ON = "(?:turn on|switch on|start|enable|activate|begin|enter|open|go into|use)"

    // Each pattern needs words that only make sense as a teaching request: "record a video" or
    // "watch this video" stay tasks.
    private val startPatterns = listOf(
        Regex("^(?:$TURN_ON )?(?:the )?$KIND mode(?: on)?(?:(?: for| to| called| named)? (?<name>.+))?$"),
        Regex("^$TURN_ON (?:teaching|learning)$"),
        Regex("^(?:i'?ll |i will |i want to |i wanna |let me )(?:show|teach) you(?: how to| how i| to)?(?: (?<name>.+))?$"),
        Regex("^watch (?:me|and learn|how i do (?:it|this)|what i do)$"),
        Regex("^watch (?:me|how i) (?<name>.+)$"),
        Regex("^(?:learn|remember|memorize|memorise) (?:this|that|what i do)$"),
        Regex("^(?:learn|memorize|memorise) how (?:to |i )(?<name>.+)$"),
        Regex("^remember how i (?<name>.+)$"),
    )

    private val finishPatterns = listOf(
        Regex("^(?:i'?m |i am )?(?:done|finished)(?: teaching| learning| recording| now)?$"),
        Regex("^(?:stop|end|finish|turn off|switch off|exit|leave|save)(?: the)? (?:teaching|learning|recording|$KIND mode|it|that|this)$"),
        Regex("^(?:that'?s it|that is it|that'?s all|that is all|save it|got it)$"),
    )

    private val cancelPatterns = listOf(
        Regex("^(?:cancel|abort|discard)(?: the)?(?: (?:teaching|learning|recording|$KIND mode|it|that|this))?$"),
        Regex("^(?:never ?mind|forget it|forget that|scrap (?:it|that))$"),
    )

    fun parse(text: String, teaching: Boolean): VoiceCommand {
        val s = PhraseMatcher.normalize(text)
        if (teaching) {
            if (finishPatterns.any { it.matches(s) }) return VoiceCommand.FinishTeaching
            if (cancelPatterns.any { it.matches(s) }) return VoiceCommand.CancelTeaching
        }
        for (p in startPatterns) {
            val m = p.matchEntire(s) ?: continue
            val name = if ("<name>" in p.pattern) m.groups["name"]?.value else null
            return VoiceCommand.StartTeaching(name?.let(::cleanName)?.takeIf { it.isNotEmpty() })
        }
        return VoiceCommand.Task(text.trim())
    }

    /** "call it open my whatsapp" → "open my whatsapp". */
    fun cleanName(text: String): String = PhraseMatcher.normalize(text)
        .replace(Regex("^(?:(?:you can |please )?(?:call|name) it|it(?:'s| is)(?: called)?|the name is|called|named) "), "")
        .replace(Regex("^(?:how to|how i) "), "")
        .trim()
        .take(MAX_NAME)

    private const val MAX_NAME = 80
}
