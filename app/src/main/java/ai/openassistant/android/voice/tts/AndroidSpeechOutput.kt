package ai.openassistant.android.voice.tts

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

/**
 * [SpeechOutput] backed by the platform [TextToSpeech].
 *
 * Initialisation starts immediately on construction so the engine is warm before the first
 * reply. Pending utterances are tracked by id rather than by count, so late callbacks for
 * utterances discarded by [stop] are harmless. Transient audio focus (ducking other audio)
 * is held only while something is queued.
 */
class AndroidSpeechOutput(context: Context) : SpeechOutput {
    private val audioManager = context.applicationContext.getSystemService(AudioManager::class.java)
    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANT)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()
    private val focusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
        .setAudioAttributes(attributes)
        .build()

    private val ready = CompletableDeferred<Boolean>()
    private val lock = Any()
    private val pending = LinkedHashMap<String, String>() // id -> text, insertion-ordered; guarded by lock
    private var failure: String? = null // guarded by lock
    private val pendingCount = MutableStateFlow(0)
    private val speaking = MutableStateFlow(false)
    override val isSpeaking: StateFlow<Boolean> = speaking.asStateFlow()
    private val ids = AtomicLong()
    @Volatile private var shutDown = false

    private val tts: TextToSpeech = TextToSpeech(context.applicationContext) { status ->
        ready.complete(status == TextToSpeech.SUCCESS && configure())
    }

    private fun configure(): Boolean {
        tts.setAudioAttributes(attributes)
        val locale = Locale.getDefault()
        val result = tts.setLanguage(locale)
        if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
            tts.setLanguage(Locale.US)
        }
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) = Unit
            override fun onDone(utteranceId: String?) = finished(utteranceId, null)
            override fun onStop(utteranceId: String?, interrupted: Boolean) = finished(utteranceId, null)

            @Suppress("OVERRIDE_DEPRECATION") // Still invoked by engines on older platform versions.
            override fun onError(utteranceId: String?) = finished(utteranceId, "Text-to-speech failed.")
            override fun onError(utteranceId: String?, errorCode: Int) =
                finished(utteranceId, "Text-to-speech failed (code $errorCode).")
        })
        return true
    }

    override suspend fun awaitReady(): Boolean =
        !shutDown && (withTimeoutOrNull(INIT_TIMEOUT_MS) { ready.await() } ?: false)

    override fun enqueue(text: String) {
        if (shutDown) throw SpeechOutputException("Text-to-speech has been shut down.")
        val id = "oa-${ids.incrementAndGet()}"
        val first = synchronized(lock) {
            val wasEmpty = pending.isEmpty()
            if (wasEmpty) failure = null
            pending[id] = text
            publish()
            wasEmpty
        }
        if (first) audioManager?.requestAudioFocus(focusRequest)
        val result = tts.speak(text, TextToSpeech.QUEUE_ADD, null, id)
        if (result != TextToSpeech.SUCCESS) {
            finished(id, null)
            throw SpeechOutputException("Text-to-speech rejected the utterance.")
        }
    }

    override suspend fun awaitDrained() {
        pendingCount.first { it == 0 }
        synchronized(lock) { failure }?.let { throw SpeechOutputException(it) }
    }

    override fun stop() {
        interrupt()
    }

    override fun interrupt(): List<String> {
        val unfinished = synchronized(lock) {
            pending.values.toList().also {
                pending.clear()
                publish()
            }
        }
        if (!shutDown) runCatching { tts.stop() }
        audioManager?.abandonAudioFocusRequest(focusRequest)
        return unfinished
    }

    private fun publish() { // guarded by lock
        pendingCount.value = pending.size
        speaking.value = pending.isNotEmpty()
    }

    override fun shutdown() {
        if (shutDown) return
        shutDown = true
        stop()
        runCatching { tts.shutdown() }
        ready.complete(false)
    }

    private fun finished(id: String?, error: String?) {
        val drained = synchronized(lock) {
            if (id == null || pending.remove(id) == null) return
            if (error != null) failure = error
            publish()
            pending.isEmpty()
        }
        if (drained) audioManager?.abandonAudioFocusRequest(focusRequest)
    }

    private companion object {
        const val INIT_TIMEOUT_MS = 5_000L
    }
}
