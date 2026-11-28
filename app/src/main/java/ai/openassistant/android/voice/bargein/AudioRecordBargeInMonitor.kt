package ai.openassistant.android.voice.bargein

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AudioEffect
import android.media.audiofx.NoiseSuppressor
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive

/**
 * [BargeInMonitor] on a single [AudioRecord] session.
 *
 * Audio path: `VOICE_COMMUNICATION` source (enables the platform's echo canceller and noise
 * suppressor on most devices; falls back to `VOICE_RECOGNITION`, then `MIC`) → explicitly
 * attached [AcousticEchoCanceler] / [NoiseSuppressor] when the device offers them →
 * [SpeechOnsetDetector] (echo-aware thresholds while TTS is audible).
 *
 * When the output is a headset or Bluetooth device there is no acoustic echo, so detection uses
 * the relaxed quiet-room thresholds even while the assistant speaks.
 *
 * Battery: runs only while the engine is processing or speaking; 16 kHz mono, 20 ms frames, one
 * RMS per frame. The audio is never stored or sent anywhere.
 */
class AudioRecordBargeInMonitor(context: Context) : BargeInMonitor {
    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(AudioManager::class.java)

    override fun monitor(assistantAudible: StateFlow<Boolean>, strictness: Float): Flow<BargeInSignal> = flow {
        if (ContextCompat.checkSelfPermission(appContext, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            emit(BargeInSignal.Unavailable("Microphone permission not granted"))
            return@flow
        }
        val record = openWithRetry()
        if (record == null) {
            emit(BargeInSignal.Unavailable("Microphone could not be opened"))
            return@flow
        }
        val effects = attachEffects(record.audioSessionId)
        try {
            record.startRecording()
            if (record.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                emit(BargeInSignal.Unavailable("Microphone is busy"))
                return@flow
            }
            val echoFree = outputIsPrivate()
            val detector = SpeechOnsetDetector(SAMPLE_RATE)
            val frame = ShortArray(FRAME_SAMPLES)
            while (currentCoroutineContext().isActive) {
                val n = record.read(frame, 0, frame.size)
                if (n < 0) {
                    emit(BargeInSignal.Unavailable("Microphone read failed ($n)"))
                    return@flow
                }
                if (n == 0) continue
                val samples = if (n == frame.size) frame else frame.copyOf(n)
                val audible = assistantAudible.value && !echoFree
                if (detector.push(samples, audible, strictness)) {
                    emit(BargeInSignal.UserSpeech(SpeechOnsetDetector.level(samples)))
                }
            }
        } finally {
            runCatching { record.stop() }
            record.release()
            effects.forEach { runCatching { it.release() } }
        }
    }.flowOn(Dispatchers.IO)

    /** The recognizer's service may still be releasing the mic right after a hand-off. */
    private suspend fun openWithRetry(): AudioRecord? {
        repeat(OPEN_ATTEMPTS) { attempt ->
            open()?.let { return it }
            if (attempt < OPEN_ATTEMPTS - 1) delay(OPEN_RETRY_MS)
        }
        return null
    }

    @SuppressLint("MissingPermission") // Checked by the caller.
    private fun open(): AudioRecord? {
        val minBuffer = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (minBuffer <= 0) return null
        for (source in SOURCES) {
            val record = try {
                AudioRecord(source, SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(minBuffer, FRAME_SAMPLES * 2 * 4))
            } catch (e: IllegalArgumentException) {
                null
            } catch (e: SecurityException) {
                return null
            }
            if (record != null && record.state == AudioRecord.STATE_INITIALIZED) return record
            record?.release()
        }
        return null
    }

    private fun attachEffects(sessionId: Int): List<AudioEffect> = buildList {
        if (AcousticEchoCanceler.isAvailable()) {
            AcousticEchoCanceler.create(sessionId)?.let { runCatching { it.enabled = true }; add(it) }
        }
        if (NoiseSuppressor.isAvailable()) {
            NoiseSuppressor.create(sessionId)?.let { runCatching { it.enabled = true }; add(it) }
        }
    }.also { Log.d(TAG, "barge-in monitor effects: ${it.map { e -> e.javaClass.simpleName }}") }

    private fun outputIsPrivate(): Boolean {
        val devices = audioManager?.getDevices(AudioManager.GET_DEVICES_OUTPUTS) ?: return false
        return devices.any { it.type in PRIVATE_OUTPUTS }
    }

    private companion object {
        const val TAG = "BargeInMonitor"
        const val SAMPLE_RATE = 16_000
        const val FRAME_SAMPLES = SAMPLE_RATE / 50 // 20 ms
        const val OPEN_ATTEMPTS = 4
        const val OPEN_RETRY_MS = 150L
        val SOURCES = intArrayOf(
            MediaRecorder.AudioSource.VOICE_COMMUNICATION,
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            MediaRecorder.AudioSource.MIC,
        )
        val PRIVATE_OUTPUTS = setOf(
            AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
            AudioDeviceInfo.TYPE_USB_HEADSET,
            26, // AudioDeviceInfo.TYPE_BLE_HEADSET (API 31)
        )
    }
}
