package ai.openassistant.android.voice.bargein

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/**
 * Listens for the user starting to talk while the assistant is thinking or speaking.
 *
 * [monitor] is cold: collecting it opens exactly one microphone capture session, and cancelling
 * the collector must release the microphone before the cancellation completes. The engine relies
 * on that to guarantee the monitor and the speech recognizer never hold the mic at the same time.
 */
interface BargeInMonitor {
    /**
     * @param assistantAudible true while text-to-speech is producing sound; detection is stricter
     *   and calibrated against the echo while it is.
     * @param strictness ≥ 1; raised by the engine after false triggers.
     */
    fun monitor(assistantAudible: StateFlow<Boolean>, strictness: Float): Flow<BargeInSignal>
}

sealed interface BargeInSignal {
    /** Sustained speech above the (echo-aware) threshold. [level] is RMS in 0..1. */
    data class UserSpeech(val level: Float) : BargeInSignal

    /** The monitor cannot capture audio (permission, busy microphone, unsupported device). */
    data class Unavailable(val reason: String) : BargeInSignal
}

/** Text rules for deciding what a barge-in transcript means. */
object InterruptionText {
    private val nonWord = Regex("""[^\p{L}\p{N}\s]""")
    private val spaces = Regex("""\s+""")

    /** Utterances that only mean "stop talking"; they cancel the reply but start no new request. */
    val STOP_ONLY = setOf(
        "stop", "stop it", "stop talking", "stop please", "please stop", "ok stop", "okay stop",
        "wait", "hold on", "cancel", "never mind", "nevermind", "be quiet", "quiet", "shut up",
        "enough", "pause", "thats enough", "that s enough", "no stop",
        "停", "停止", "别说了", "等一下", "取消",
    )

    /** Words that confirm an interruption even when the transcript is tiny. */
    private val STOP_WORDS = setOf("stop", "wait", "cancel", "hold", "enough", "quiet", "pause", "停", "停止", "等等")

    fun normalize(text: String): String =
        text.lowercase().replace(nonWord, " ").replace(spaces, " ").trim()

    fun isOnlyStopPhrase(text: String): Boolean = normalize(text) in STOP_ONLY

    /**
     * True when the recognizer text looks like the assistant's own voice coming back: it is
     * contained in what the assistant was saying. (Re-implements the echo check in OpenClaw's
     * Android TalkModeManager.shouldInterrupt.)
     */
    fun isLikelyEcho(transcript: String, assistantText: String): Boolean {
        val t = normalize(transcript)
        if (t.isEmpty()) return false
        if (t.split(' ').any { it in STOP_WORDS }) return false
        return normalize(assistantText).contains(t)
    }

    /** Whether a (partial) transcript is real user speech that should cancel the reply. */
    fun isGenuine(transcript: String, assistantText: String, minChars: Int = 3): Boolean {
        val t = normalize(transcript)
        if (t.isEmpty()) return false
        if (t.split(' ').any { it in STOP_WORDS }) return true
        if (isLikelyEcho(transcript, assistantText)) return false
        return t.replace(" ", "").length >= minChars
    }
}
