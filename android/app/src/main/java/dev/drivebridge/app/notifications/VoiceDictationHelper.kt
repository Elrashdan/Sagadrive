package dev.drivebridge.app.notifications

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.core.content.ContextCompat
import dev.drivebridge.app.service.UsbLinkForegroundService

/**
 * Main-thread wrapper around Android's built-in [SpeechRecognizer] for hands-free voice
 * dictation directly into notification replies on the car display.
 */
class VoiceDictationHelper(private val context: Context) {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var focus: AudioFocusRequest? = null

    /** Music from the car speakers was being transcribed: pause it while listening. */
    private fun quietTheCar() {
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build(),
            )
            .setOnAudioFocusChangeListener { }
            .build()
        if (runCatching { audio.requestAudioFocus(request) }.getOrNull() == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) focus = request
    }

    fun canDictate(): Boolean {
        val micGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        return micGranted && SpeechRecognizer.isRecognitionAvailable(context)
    }

    /**
     * [arabicLocale] = the interface language, only for our own messages. The speech language is its own setting
     * (owner 2026-12-09, item 38): [speechArabic] from the keyboard's AR/EN key, remembered; null = the remembered one.
     */
    fun startListening(
        arabicLocale: Boolean,
        onListeningChanged: (Boolean) -> Unit,
        onPartialResult: (String) -> Unit,
        onFinalResult: (String) -> Unit,
        onError: (String) -> Unit,
        speechArabic: Boolean? = null,
    ) {
        if (speechArabic != null) prefs.edit().putBoolean(KEY_AR, speechArabic).apply()
        listen(arabicLocale, onListeningChanged, onPartialResult, onFinalResult, onError, firstTry = true, again = false)
    }

    private val prefs get() = context.getSharedPreferences("dictation", Context.MODE_PRIVATE)
    /** The keyboard's AR/EN key pressed by the driver: the speech language for every mic from now on. */
    fun rememberSpeechArabic(arabic: Boolean) { prefs.edit().putBoolean(KEY_AR, arabic).apply() }

    /** Arabic (ar-EG) or English (en-US) first; the engine may switch between the two on its own (Android 14+). */
    private val speechAr: Boolean get() = prefs.getBoolean(KEY_AR, true)

    /** Which recogniser, and where the sound can come from (item 39): logged at every attempt. */
    private fun inputsLine(): String {
        val engine = runCatching { android.provider.Settings.Secure.getString(context.contentResolver, "voice_recognition_service") }.getOrNull() ?: "default"
        val ins = runCatching { audio.getDevices(android.media.AudioManager.GET_DEVICES_INPUTS).joinToString { "${it.productName}/${it.type}" } }.getOrDefault("?")
        val comm = if (android.os.Build.VERSION.SDK_INT >= 31) runCatching { audio.communicationDevice?.let { "${it.productName}/${it.type}" } }.getOrNull() else null
        return "engine $engine, on-device ${if (android.os.Build.VERSION.SDK_INT >= 31) SpeechRecognizer.isOnDeviceRecognitionAvailable(context) else "?"}, " +
            "language ${if (speechAr) "ar-EG" else "en-US"} (+switch), inputs [$ins], call device ${comm ?: "-"}, sound mode ${audio.mode}"
    }

    private fun log(s: String) = (context.applicationContext as? dev.drivebridge.app.DriveBridgeApp)?.logger?.i("Microphone", "Dashboard: $s")

    private fun listen(
        arabicLocale: Boolean,
        onListeningChanged: (Boolean) -> Unit,
        onPartialResult: (String) -> Unit,
        onFinalResult: (String) -> Unit,
        onError: (String) -> Unit,
        firstTry: Boolean,
        again: Boolean,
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
            val wasPlaying = audio.isMusicActive
            quietTheCar()
            // Owner 2026-12-07 (log 19:59:52, 20:00:12): the first try "heard speech" under a second in, while the
            // music was still fading, then ended with no match. Listen once the car is quiet.
            val ticket = ++session
            if (wasPlaying && !again) {
                mainHandler.postDelayed({ if (ticket == session) begin(arabicLocale, onListeningChanged, onPartialResult, onFinalResult, onError, firstTry, again) }, 600L)
            } else begin(arabicLocale, onListeningChanged, onPartialResult, onFinalResult, onError, firstTry, again)
        }
    }

    private fun begin(
        arabicLocale: Boolean,
        onListeningChanged: (Boolean) -> Unit,
        onPartialResult: (String) -> Unit,
        onFinalResult: (String) -> Unit,
        onError: (String) -> Unit,
        firstTry: Boolean,
        again: Boolean,
    ) {
        run {
            val startedAt = System.currentTimeMillis()
            val sr = runCatching { SpeechRecognizer.createSpeechRecognizer(context.applicationContext) }
                .getOrNull()
            if (sr == null) {
                onError(if (arabicLocale) "تعذر تشغيل التعرف الصوتي" else "Unable to start speech recognizer")
                return
            }
            recognizer = sr
            sr.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) = onListeningChanged(true)
                override fun onBeginningOfSpeech() { log("speech heard") }
                override fun onRmsChanged(rmsdB: Float) {
                    loudest = maxOf(loudest, rmsdB)
                }
                override fun onBufferReceived(buffer: ByteArray?) = Unit
                override fun onEndOfSpeech() = onListeningChanged(false)

                private var heard = ""
                private var loudest = -100f

                override fun onError(error: Int) {
                    if (recognizer !== sr) return // an older attempt reporting late
                    log("error $error, loudest=${loudest.toInt()} dB, allowed=${UsbLinkForegroundService.micReady}, plain=${!firstTry}; ${inputsLine()}")
                    onListeningChanged(false)
                    stopInternal()
                    // Nothing more came, but words were already recognised: use them instead of failing.
                    if (heard.isNotEmpty()) {
                        onFinalResult(heard)
                        return
                    }
                    // Busy for a moment, or this phone's recogniser refuses the extra options: once more, plainly.
                    if (firstTry && error in RETRY) {
                        mainHandler.postDelayed({ listen(arabicLocale, onListeningChanged, onPartialResult, onFinalResult, onError, firstTry = false, again = again) }, 400L)
                        return
                    }
                    // Ended with nothing within the first seconds: listen once more by itself instead of failing.
                    if (!again && error in EARLY_END && System.currentTimeMillis() - startedAt < 5_000L) {
                        log("ended early with nothing, listening again")
                        mainHandler.postDelayed({ listen(arabicLocale, onListeningChanged, onPartialResult, onFinalResult, onError, firstTry, again = true) }, 150L)
                        return
                    }
                    if (!UsbLinkForegroundService.micReady && error !in NETWORK) {
                        onError(
                            if (arabicLocale) "الميكروفون متوقف لأن التطبيق في الخلفية. افتح التطبيق على الهاتف مرة واحدة ثم حاول"
                            else "The microphone is off because the app is in the background. Open the app on the phone once, then try again",
                        )
                        return
                    }
                    onError(
                        when (error) {
                            // Item 39: the recogniser's own level stayed near silence: say so instead of "didn't understand".
                            SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> if (loudest < QUIET_DB)
                                (if (arabicLocale) "لا يصل صوت إلى الميكروفون" else "No sound is reaching the microphone")
                            else if (arabicLocale) "لم أسمع شيئًا. اضغط على الميكروفون وحاول مرة أخرى" else "Didn't hear anything. Tap the microphone and try again"
                            in NETWORK ->
                                if (arabicLocale) "الإملاء الصوتي يحتاج إلى الإنترنت" else "Voice typing needs the internet"
                            SpeechRecognizer.ERROR_RECOGNIZER_BUSY ->
                                if (arabicLocale) "الميكروفون مشغول الآن، حاول بعد لحظات" else "The microphone is busy, try again in a moment"
                            else -> if (arabicLocale) "تعذر الإملاء الصوتي (رمز $error)" else "Voice typing failed ($error)"
                        },
                    )
                }

                override fun onResults(results: Bundle?) {
                    if (recognizer !== sr) return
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
                    if (partial.isNotEmpty()) {
                        heard = partial
                        onPartialResult(partial)
                    }
                }

                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            })

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, if (speechAr) "ar-EG" else "en-US")
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, if (speechAr) "ar-EG" else "en-US")
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                if (!firstTry) return@apply
                // A driver pauses between words; the default cut sentences in half.
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 2_500L)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 2_000L)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 3_000L)
                // Drivers mix English names and words into Arabic speech (Android 14+).
                putExtra(RecognizerIntent.EXTRA_ENABLE_LANGUAGE_SWITCH, RecognizerIntent.LANGUAGE_SWITCH_BALANCED)
                putStringArrayListExtra(RecognizerIntent.EXTRA_LANGUAGE_SWITCH_ALLOWED_LANGUAGES, arrayListOf("ar-EG", "en-US"))
                putExtra(RecognizerIntent.EXTRA_ENABLE_FORMATTING, RecognizerIntent.FORMATTING_OPTIMIZE_QUALITY)
            }
            log("listening, allowed=${UsbLinkForegroundService.micReady}; ${inputsLine()}")
            runCatching { sr.startListening(intent) }.onFailure { err ->
                onListeningChanged(false)
                onError(err.message ?: "Speech error")
                stopInternal()
            }
        }
    }

    /** Bumped by every new start and by stop(): a start still waiting for the music to fade is dropped. */
    private var session = 0

    fun stop() {
        mainHandler.post { session++; stopInternal() }
    }

    private companion object {
        private const val KEY_AR = "speech_ar"
        /** Google's level for a quiet room is about -2..2 dB; speech is 5-10. */
        private const val QUIET_DB = 3f
        val EARLY_END = setOf(SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT)
        val NETWORK = setOf(SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT, SpeechRecognizer.ERROR_SERVER)
        val RETRY = setOf(
            SpeechRecognizer.ERROR_CLIENT, SpeechRecognizer.ERROR_AUDIO, SpeechRecognizer.ERROR_RECOGNIZER_BUSY,
            SpeechRecognizer.ERROR_SERVER_DISCONNECTED, SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED, SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE,
        )
    }

    private fun stopInternal() {
        runCatching { recognizer?.stopListening() }
        runCatching { recognizer?.cancel() }
        runCatching { recognizer?.destroy() }
        recognizer = null
        focus?.let { f -> runCatching { audio.abandonAudioFocusRequest(f) } }
        focus = null
    }
}
