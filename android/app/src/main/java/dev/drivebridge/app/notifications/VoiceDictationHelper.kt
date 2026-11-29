package dev.drivebridge.app.notifications

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.core.content.ContextCompat

/**
 * Main-thread wrapper around Android's built-in [SpeechRecognizer] for hands-free voice
 * dictation directly into notification replies on the car display.
 */
class VoiceDictationHelper(private val context: Context) {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null

    fun canDictate(): Boolean {
        val micGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        return micGranted && SpeechRecognizer.isRecognitionAvailable(context)
    }

    fun startListening(
        arabicLocale: Boolean,
        onListeningChanged: (Boolean) -> Unit,
        onPartialResult: (String) -> Unit,
        onFinalResult: (String) -> Unit,
        onError: (String) -> Unit,
    ) {
        mainHandler.post {
            if (!canDictate()) {
                onError(
                    if (arabicLocale) "يلزم منح صلاحية الميكروفون أو تفعيل التعرف الصوتي على الهاتف"
                    else "Microphone permission or Speech Recognition service is unavailable",
                )
                return@post
            }
            stopInternal()
            val sr = runCatching { SpeechRecognizer.createSpeechRecognizer(context.applicationContext) }
                .getOrNull()
            if (sr == null) {
                onError(if (arabicLocale) "تعذر تشغيل التعرف الصوتي" else "Unable to start speech recognizer")
                return@post
            }
            recognizer = sr
            sr.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) = onListeningChanged(true)
                override fun onBeginningOfSpeech() = Unit
                override fun onRmsChanged(rmsdB: Float) = Unit
                override fun onBufferReceived(buffer: ByteArray?) = Unit
                override fun onEndOfSpeech() = onListeningChanged(false)

                override fun onError(error: Int) {
                    onListeningChanged(false)
                    val msg = if (arabicLocale) "لم يتم التقاط الصوت (رمز $error)" else "Speech error ($error)"
                    onError(msg)
                    stopInternal()
                }

                override fun onResults(results: Bundle?) {
                    onListeningChanged(false)
                    val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                        ?.trim()
                        .orEmpty()
                    if (text.isNotEmpty()) {
                        onFinalResult(text)
                    } else {
                        onError(if (arabicLocale) "لم يتم التعرف على كلام" else "No speech detected")
                    }
                    stopInternal()
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    val partial = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                        ?.trim()
                        .orEmpty()
                    if (partial.isNotEmpty()) onPartialResult(partial)
                }

                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            })

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, if (arabicLocale) "ar-EG" else "en-US")
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            }
            runCatching { sr.startListening(intent) }.onFailure { err ->
                onListeningChanged(false)
                onError(err.message ?: "Speech error")
                stopInternal()
            }
        }
    }

    fun stop() {
        mainHandler.post { stopInternal() }
    }

    private fun stopInternal() {
        runCatching { recognizer?.stopListening() }
        runCatching { recognizer?.cancel() }
        runCatching { recognizer?.destroy() }
        recognizer = null
    }
}
