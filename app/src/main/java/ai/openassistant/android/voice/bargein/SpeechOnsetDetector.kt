/*
 * Portions adapted from Mika (https://github.com/wangzan101/Mika),
 * app/src/main/java/com/wangzan101/mika/voice/cascade/UtteranceDetector.kt and
 * app/src/main/java/com/wangzan101/mika/voice/Pcm16.kt, Copyright 2026 wangzan101,
 * licensed under the Apache License, Version 2.0. See NOTICE.
 *
 * Changes from the original: onset-only (no utterance end / pre-roll), separate noise floors for
 * "quiet room" and "assistant audible" (echo) conditions, an echo calibration window when the
 * assistant starts speaking, and a caller-supplied strictness multiplier that grows after false
 * triggers.
 */
package ai.openassistant.android.voice.bargein

import kotlin.math.sqrt

/**
 * Detects the onset of user speech in a stream of 16-bit mono PCM frames, by loudness.
 *
 * Two adaptive floors are tracked: one for the quiet room and one for the room while the
 * assistant's own voice is coming out of the speaker (residual echo after the platform AEC).
 * While [push] is called with `assistantAudible = true`, the echo floor is used, the start
 * threshold is multiplied by [STRICT_RATIO] × strictness, and speech must be sustained for
 * [bargeInSpeechMs] instead of [minSpeechMs]. The first [calibrationMs] of every audible
 * stretch only learn the echo level and never trigger, so the first loud syllable of the
 * assistant is not mistaken for the user.
 *
 * Pure Kotlin, not thread-safe: one caller feeds frames in order.
 */
class SpeechOnsetDetector(
    private val sampleRate: Int = 16_000,
    private val minSpeechMs: Int = 120,
    private val bargeInSpeechMs: Int = 360,
    private val calibrationMs: Int = 400,
) {
    var quietFloor = INITIAL_FLOOR
        private set
    var echoFloor = INITIAL_ECHO_FLOOR
        private set

    private var voicedMs = 0
    private var wasAudible = false
    private var calibrationLeftMs = 0

    /**
     * Feeds one frame. Returns true exactly when a speech onset is detected; the detector then
     * resets its run so the next onset needs fresh sustained speech.
     */
    fun push(frame: ShortArray, assistantAudible: Boolean, strictness: Float = 1f): Boolean {
        if (frame.isEmpty()) return false
        val ms = frame.size * 1000 / sampleRate
        val level = level(frame)

        if (assistantAudible && !wasAudible) {
            calibrationLeftMs = calibrationMs
            voicedMs = 0
        }
        wasAudible = assistantAudible

        if (assistantAudible && calibrationLeftMs > 0) {
            calibrationLeftMs -= ms
            // Learn the echo level quickly in both directions while calibrating.
            echoFloor = (echoFloor * 0.8f + level * 0.2f).coerceIn(MIN_FLOOR, MAX_ECHO_FLOOR)
            return false
        }

        val floor = if (assistantAudible) echoFloor else quietFloor
        val start = if (assistantAudible) {
            maxOf(floor * START_RATIO, MIN_START) * STRICT_RATIO * strictness.coerceAtLeast(1f)
        } else {
            maxOf(floor * START_RATIO, MIN_START)
        }

        if (level > start) {
            voicedMs += ms
        } else {
            voicedMs = 0
            // Track the room: fall fast, rise slowly, only while nobody is talking.
            val updated = if (level < floor) floor * 0.9f + level * 0.1f else floor * 0.995f + level * 0.005f
            if (assistantAudible) {
                echoFloor = updated.coerceIn(MIN_FLOOR, MAX_ECHO_FLOOR)
            } else {
                quietFloor = updated.coerceIn(MIN_FLOOR, MAX_FLOOR)
            }
        }

        val needed = if (assistantAudible) bargeInSpeechMs else minSpeechMs
        if (voicedMs >= needed) {
            voicedMs = 0
            return true
        }
        return false
    }

    /** Forgets the current speech run; keeps the learned floors. */
    fun reset() {
        voicedMs = 0
        wasAudible = false
        calibrationLeftMs = 0
    }

    companion object {
        const val INITIAL_FLOOR = 0.003f
        const val INITIAL_ECHO_FLOOR = 0.01f
        const val MIN_FLOOR = 0.0005f
        const val MAX_FLOOR = 0.05f
        const val MAX_ECHO_FLOOR = 0.2f
        const val START_RATIO = 3.5f
        const val STRICT_RATIO = 2f
        const val MIN_START = 0.012f

        /** RMS of [samples] scaled to 0..1. */
        fun level(samples: ShortArray, count: Int = samples.size): Float {
            if (count == 0) return 0f
            var sum = 0.0
            for (i in 0 until count) sum += samples[i].toDouble() * samples[i]
            return (sqrt(sum / count) / 32768.0).toFloat()
        }
    }
}
