package ai.openassistant.android.voice.stt

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn

/**
 * [SpeechInput] backed by the platform [SpeechRecognizer].
 *
 * A fresh recognizer is created for every session and destroyed when the session ends.
 * Reusing one instance lets late callbacks from a cancelled session (typically
 * `ERROR_CLIENT`) leak into the next session; recreating it is the reliable option.
 * All recognizer calls happen on the main thread, as the platform requires.
 */
class AndroidSpeechInput(
    context: Context,
    /** BCP-47 language tag, or null for the device default. */
    private val languageTag: String? = null,
) : SpeechInput {
    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private var activeRecognizer: SpeechRecognizer? = null // main thread only

    override fun listen(): Flow<SpeechInputEvent> = callbackFlow {
        if (!SpeechRecognizer.isRecognitionAvailable(appContext)) {
            trySend(SpeechInputEvent.Failed(SpeechInputError.Unavailable))
            close()
            awaitClose { }
            return@callbackFlow
        }
        val recognizer = SpeechRecognizer.createSpeechRecognizer(appContext)
        activeRecognizer = recognizer
        recognizer.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                trySend(SpeechInputEvent.ReadyForSpeech)
            }

            override fun onBeginningOfSpeech() {
                trySend(SpeechInputEvent.SpeechStarted)
            }

            override fun onRmsChanged(rmsdB: Float) {
                trySend(SpeechInputEvent.LevelChanged(rmsdB))
            }

            override fun onBufferReceived(buffer: ByteArray?) = Unit

            override fun onEndOfSpeech() {
                trySend(SpeechInputEvent.SpeechEnded)
            }

            override fun onError(error: Int) {
                trySend(SpeechInputEvent.Failed(mapError(error)))
                close()
            }

            override fun onResults(results: Bundle?) {
                trySend(SpeechInputEvent.FinalResult(results.bestText()))
                close()
            }

            override fun onPartialResults(partialResults: Bundle?) {
                val text = partialResults.bestText()
                if (text.isNotBlank()) trySend(SpeechInputEvent.PartialResult(text))
            }

            override fun onEvent(eventType: Int, params: Bundle?) = Unit
        })
        recognizer.startListening(recognizerIntent())
        awaitClose {
            if (activeRecognizer === recognizer) activeRecognizer = null
            runCatching { recognizer.cancel() }
            runCatching { recognizer.destroy() }
        }
    }
        // Unlimited so a burst of level events can never displace a final result.
        .buffer(Channel.UNLIMITED)
        .flowOn(Dispatchers.Main.immediate)

    override fun finishListening() {
        mainHandler.post { activeRecognizer?.stopListening() }
    }

    override fun release() {
        mainHandler.post {
            activeRecognizer?.let {
                runCatching { it.cancel() }
                runCatching { it.destroy() }
            }
            activeRecognizer = null
        }
    }

    private fun recognizerIntent() = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, appContext.packageName)
        languageTag?.let { putExtra(RecognizerIntent.EXTRA_LANGUAGE, it) }
    }

    private fun Bundle?.bestText(): String =
        this?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()

    private fun mapError(code: Int): SpeechInputError = when (code) {
        SpeechRecognizer.ERROR_NO_MATCH -> SpeechInputError.NoMatch
        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> SpeechInputError.SpeechTimeout
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> SpeechInputError.Busy
        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> SpeechInputError.Network
        SpeechRecognizer.ERROR_SERVER, ERROR_SERVER_DISCONNECTED -> SpeechInputError.Server
        SpeechRecognizer.ERROR_CLIENT -> SpeechInputError.Client
        SpeechRecognizer.ERROR_AUDIO -> SpeechInputError.Audio
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> SpeechInputError.PermissionDenied
        ERROR_TOO_MANY_REQUESTS -> SpeechInputError.TooManyRequests
        ERROR_LANGUAGE_NOT_SUPPORTED, ERROR_LANGUAGE_UNAVAILABLE -> SpeechInputError.LanguageUnavailable
        else -> SpeechInputError.Unknown
    }

    private companion object {
        // API 31+ codes, inlined so the mapping compiles against minSdk 26 without lint noise.
        const val ERROR_TOO_MANY_REQUESTS = 10
        const val ERROR_SERVER_DISCONNECTED = 11
        const val ERROR_LANGUAGE_NOT_SUPPORTED = 12
        const val ERROR_LANGUAGE_UNAVAILABLE = 13
    }
}
