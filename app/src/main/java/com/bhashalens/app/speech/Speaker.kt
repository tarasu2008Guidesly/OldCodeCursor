package com.bhashalens.app.speech

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale

/** Read-aloud speeds, shown like YouTube's playback speed. 1.0 = normal. */
val SPEECH_RATES: List<Float> = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f)

fun rateLabel(rate: Float): String {
    val text = if (rate % 1f == 0f) rate.toInt().toString() else rate.toString().trimEnd('0')
    return "${text}x"
}

/**
 * Reads Hindi, English or Tamil aloud with the phone's own text-to-speech voices.
 * [onSpeakingChanged] tells the screen when reading starts and stops, to show "Stop reading".
 */
class Speaker(context: Context, private val onSpeakingChanged: (Boolean) -> Unit = {}) {
    private var ready = false
    @Volatile private var lastUtteranceId: String? = null
    private var session = 0

    private val tts: TextToSpeech = TextToSpeech(context.applicationContext) { status ->
        ready = status == TextToSpeech.SUCCESS
    }.apply {
        setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) = onSpeakingChanged(true)

            override fun onDone(utteranceId: String?) {
                if (utteranceId == lastUtteranceId) onSpeakingChanged(false)
            }

            override fun onStop(utteranceId: String?, interrupted: Boolean) {
                if (utteranceId == lastUtteranceId) onSpeakingChanged(false)
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                if (utteranceId == lastUtteranceId) onSpeakingChanged(false)
            }

            override fun onError(utteranceId: String?, errorCode: Int) {
                if (utteranceId == lastUtteranceId) onSpeakingChanged(false)
            }
        })
    }

    private var lastText: String? = null
    private var lastLocale: Locale? = null

    val isSpeaking: Boolean get() = ready && tts.isSpeaking

    /** Returns a message for the user when it cannot speak, or null when speech started. */
    fun speak(text: String, locale: Locale, rate: Float): String? {
        if (text.isBlank()) return "There is no text to read aloud."
        if (!ready) return "Text-to-speech is not ready on this phone yet. Try again in a moment."
        val result = tts.setLanguage(locale)
        if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
            return "No ${locale.getDisplayLanguage(Locale.ENGLISH)} voice is installed. " +
                "Add it in Settings → Text-to-speech output → Install voice data."
        }
        tts.setSpeechRate(rate)
        lastText = text
        lastLocale = locale
        val limit = (TextToSpeech.getMaxSpeechInputLength() - 1).coerceAtLeast(100)
        val parts = text.chunked(limit)
        session += 1
        lastUtteranceId = "bhashalens-$session-${parts.size - 1}"
        parts.forEachIndexed { index, part ->
            val mode = if (index == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
            tts.speak(part, mode, null, "bhashalens-$session-$index")
        }
        onSpeakingChanged(true)
        return null
    }

    /** Changing speed while reading restarts the same text at the new speed. */
    fun changeRate(rate: Float): String? {
        tts.setSpeechRate(rate)
        val text = lastText
        val locale = lastLocale
        if (isSpeaking && text != null && locale != null) return speak(text, locale, rate)
        return null
    }

    fun stop() {
        lastUtteranceId = null
        tts.stop()
        onSpeakingChanged(false)
    }

    fun shutdown() {
        lastUtteranceId = null
        tts.stop()
        tts.shutdown()
    }
}
