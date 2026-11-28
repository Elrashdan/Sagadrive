package com.protonsaga.headunit.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

sealed class CarVoiceAction {
    data object NavigateHome : CarVoiceAction()
    data object OpenSpotify : CarVoiceAction()
    data object OpenYouTubeMusic : CarVoiceAction()
    data object OpenYouTube : CarVoiceAction()
    data object OpenClimate : CarVoiceAction()
    data class SetTemperature(val tempC: Int) : CarVoiceAction()
    data object ReportRadar : CarVoiceAction()
    data object OpenTripHistory : CarVoiceAction()
    data object CallHome : CarVoiceAction()
    data object NextTrack : CarVoiceAction()
    data object PlayPause : CarVoiceAction()
    data object ToggleTheme : CarVoiceAction()
    data class Unknown(val transcript: String) : CarVoiceAction()
}

/**
 * Hands-free Arabic (ar-EG) & English (en-US) automotive voice command controller
 * powered by Android's native SpeechRecognizer.
 */
class CarVoiceCommandManager(
    private val context: Context,
    private val onResult: (String, CarVoiceAction) -> Unit,
    private val onError: (String) -> Unit
) {
    private var recognizer: SpeechRecognizer? = null

    fun startListening(isArabic: Boolean) {
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            onError(if (isArabic) "التعرف الصوتي غير متاح" else "Speech recognition unavailable")
            return
        }
        recognizer?.destroy()
        recognizer = SpeechRecognizer.createSpeechRecognizer(context).apply {
            setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) = Unit
                override fun onBeginningOfSpeech() = Unit
                override fun onRmsChanged(rmsdB: Float) = Unit
                override fun onBufferReceived(buffer: ByteArray?) = Unit
                override fun onEndOfSpeech() = Unit
                override fun onPartialResults(partialResults: Bundle?) = Unit
                override fun onEvent(eventType: Int, params: Bundle?) = Unit

                override fun onError(error: Int) {
                    onError("Speech error code: $error")
                }

                override fun onResults(results: Bundle?) {
                    val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    val spoken = matches?.firstOrNull().orEmpty().trim()
                    if (spoken.isNotEmpty()) {
                        onResult(spoken, parseCommand(spoken))
                    }
                }
            })
        }

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, if (isArabic) "ar-EG" else "en-US")
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }
        recognizer?.startListening(intent)
    }

    fun parseCommand(raw: String): CarVoiceAction {
        val text = raw.lowercase()
        val tempMatch = Regex("(1[6-9]|2[0-8])").find(text)
        return when {
            text.contains("spotify") || text.contains("سبوتيفاي") -> CarVoiceAction.OpenSpotify
            text.contains("youtube music") || text.contains("يوتيوب ميوزك") -> CarVoiceAction.OpenYouTubeMusic
            text.contains("youtube") || text.contains("يوتيوب") -> CarVoiceAction.OpenYouTube
            (text.contains("temp") || text.contains("درجة") || text.contains("حرارة") || text.contains("تكييف")) && tempMatch != null ->
                CarVoiceAction.SetTemperature(tempMatch.value.toInt())
            text.contains("climate") || text.contains("ac") || text.contains("تكييف") -> CarVoiceAction.OpenClimate
            text.contains("radar") || text.contains("رادار") -> CarVoiceAction.ReportRadar
            text.contains("trip") || text.contains("رحل") -> CarVoiceAction.OpenTripHistory
            text.contains("call") || text.contains("اتصل") -> CarVoiceAction.CallHome
            text.contains("home") || text.contains("المنزل") || text.contains("البيت") -> CarVoiceAction.NavigateHome
            text.contains("next") || text.contains("التالي") -> CarVoiceAction.NextTrack
            text.contains("pause") || text.contains("play") || text.contains("إيقاف") || text.contains("شغل") -> CarVoiceAction.PlayPause
            text.contains("dark") || text.contains("night") || text.contains("light") || text.contains("ليلي") || text.contains("نهاري") -> CarVoiceAction.ToggleTheme
            else -> CarVoiceAction.Unknown(raw)
        }
    }

    fun release() {
        recognizer?.destroy()
        recognizer = null
    }
}
