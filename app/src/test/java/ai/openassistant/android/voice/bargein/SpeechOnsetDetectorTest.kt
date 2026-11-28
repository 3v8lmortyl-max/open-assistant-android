package ai.openassistant.android.voice.bargein

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

class SpeechOnsetDetectorTest {
    private val frameSamples = 320 // 20 ms at 16 kHz

    /** A 20 ms frame of a 220 Hz tone at RMS [rms] (0..1). */
    private fun tone(rms: Float, phase: Int = 0): ShortArray {
        val amplitude = rms * 32767f * 1.41421f
        return ShortArray(frameSamples) { i ->
            (amplitude * sin(2 * PI * 220 * (phase * frameSamples + i) / 16_000)).toInt().coerceIn(-32768, 32767).toShort()
        }
    }

    /** Feeds [frames] frames and returns the index of the first detection, or -1. */
    private fun SpeechOnsetDetector.feed(frames: Int, rms: Float, audible: Boolean, strictness: Float = 1f): Int {
        for (i in 0 until frames) if (push(tone(rms, i), audible, strictness)) return i
        return -1
    }

    @Test
    fun levelIsRms() {
        assertEquals(0.1f, SpeechOnsetDetector.level(tone(0.1f)), 0.005f)
        assertEquals(0f, SpeechOnsetDetector.level(ShortArray(0)))
    }

    @Test
    fun quietRoomOnsetNeedsAbout120msOfSpeech() {
        val d = SpeechOnsetDetector()
        assertEquals(-1, d.feed(50, rms = 0.002f, audible = false))
        val at = d.feed(20, rms = 0.08f, audible = false)
        assertEquals(5, at) // 6 frames × 20 ms = 120 ms
    }

    @Test
    fun shortClicksDoNotTrigger() {
        val d = SpeechOnsetDetector()
        d.feed(50, 0.002f, audible = false)
        repeat(10) {
            assertEquals(-1, d.feed(3, 0.2f, audible = false))
            assertEquals(-1, d.feed(5, 0.002f, audible = false))
        }
    }

    @Test
    fun assistantEchoIsLearnedAndIgnored() {
        val d = SpeechOnsetDetector()
        d.feed(50, 0.002f, audible = false)
        // The assistant talks: steady residual echo at 0.05 RMS for 5 seconds.
        assertEquals(-1, d.feed(250, rms = 0.05f, audible = true))
        assertTrue("echo floor follows the echo", d.echoFloor > 0.02f)
    }

    @Test
    fun loudFirstSyllableDuringCalibrationIsIgnored() {
        val d = SpeechOnsetDetector()
        d.feed(50, 0.002f, audible = false)
        assertEquals(-1, d.feed(20, rms = 0.3f, audible = true)) // 400 ms calibration window
    }

    @Test
    fun userTalkingClearlyOverTheEchoTriggersAfter360ms() {
        val d = SpeechOnsetDetector()
        d.feed(50, 0.002f, audible = false)
        d.feed(100, rms = 0.01f, audible = true) // calibrate on modest echo
        val at = d.feed(40, rms = 0.4f, audible = true)
        assertEquals(17, at) // 18 × 20 ms = 360 ms
    }

    @Test
    fun strictnessRaisesTheBar() {
        fun calibrated() = SpeechOnsetDetector().apply {
            feed(50, 0.002f, audible = false)
            feed(100, rms = 0.01f, audible = true)
        }
        assertTrue(calibrated().feed(40, rms = 0.1f, audible = true, strictness = 1f) >= 0)
        assertEquals(-1, calibrated().feed(40, rms = 0.1f, audible = true, strictness = 2.5f))
    }

    @Test
    fun resetForgetsTheRunButKeepsFloors() {
        val d = SpeechOnsetDetector()
        d.feed(50, 0.002f, audible = false)
        val floor = d.quietFloor
        d.feed(4, 0.2f, audible = false)
        d.reset()
        assertEquals(floor, d.quietFloor)
        assertEquals(5, d.feed(20, 0.2f, audible = false)) // needs a full fresh run
    }

    @Test
    fun interruptionTextRules() {
        assertTrue(InterruptionText.isOnlyStopPhrase("Stop!"))
        assertTrue(InterruptionText.isOnlyStopPhrase("okay, stop"))
        assertFalse(InterruptionText.isOnlyStopPhrase("Stop. What is 5 plus 5?"))
        val reply = "The capital of France is Paris."
        assertTrue(InterruptionText.isLikelyEcho("capital of France", reply))
        assertFalse(InterruptionText.isGenuine("capital of france", reply))
        assertTrue(InterruptionText.isGenuine("stop", reply))
        assertTrue(InterruptionText.isGenuine("what about Berlin", reply))
        assertFalse(InterruptionText.isGenuine("uh", reply))
        assertFalse(InterruptionText.isGenuine("", reply))
    }
}
