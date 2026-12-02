package com.bhashalens.app.speech

import android.content.Context
import android.speech.tts.TextToSpeech
import java.util.Locale

/** Reads Hindi, English or Tamil aloud with the phone's own text-to-speech voices. */
class Speaker(context: Context) {
    private var ready = false
    private val tts: TextToSpeech = TextToSpeech(context.applicationContext) { status ->
        ready = status == TextToSpeech.SUCCESS
    }

    /** Returns a message for the user when it cannot speak, or null when speech started. */
    fun speak(text: String, locale: Locale): String? {
        if (text.isBlank()) return "There is no text to read aloud."
        if (!ready) return "Text-to-speech is not ready on this phone yet. Try again in a moment."
        val result = tts.setLanguage(locale)
        if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
            return "No ${locale.getDisplayLanguage(Locale.ENGLISH)} voice is installed. " +
                "Add it in Settings → Text-to-speech output → Install voice data."
        }
        val limit = (TextToSpeech.getMaxSpeechInputLength() - 1).coerceAtLeast(100)
        text.chunked(limit).forEachIndexed { index, part ->
            val mode = if (index == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
            tts.speak(part, mode, null, "bhashalens-$index")
        }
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
