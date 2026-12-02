package com.bhashalens.app.speech

import android.content.Context
import android.speech.tts.TextToSpeech
import java.util.Locale

/** Read-aloud speeds, shown like YouTube's playback speed. 1.0 = normal. */
val SPEECH_RATES: List<Float> = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f)

fun rateLabel(rate: Float): String {
    val text = if (rate % 1f == 0f) rate.toInt().toString() else rate.toString().trimEnd('0')
    return "${text}x"
}

/** Reads Hindi, English or Tamil aloud with the phone's own text-to-speech voices. */
class Speaker(context: Context) {
    private var ready = false
    private val tts: TextToSpeech = TextToSpeech(context.applicationContext) { status ->
        ready = status == TextToSpeech.SUCCESS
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
        text.chunked(limit).forEachIndexed { index, part ->
            val mode = if (index == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
            tts.speak(part, mode, null, "bhashalens-$index")
        }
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
        tts.stop()
    }

    fun shutdown() {
        tts.stop()
        tts.shutdown()
    }
}
