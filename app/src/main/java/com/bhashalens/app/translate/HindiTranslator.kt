package com.bhashalens.app.translate

import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import java.util.Locale

enum class TargetLanguage(val label: String, val mlKitCode: String, val locale: Locale) {
    ENGLISH("English", TranslateLanguage.ENGLISH, Locale.forLanguageTag("en-IN")),
    TAMIL("Tamil", TranslateLanguage.TAMIL, Locale.forLanguageTag("ta-IN")),
}

/**
 * Hindi -> English / Tamil on the phone with ML Kit. No API key.
 * The first use of each language downloads its pack (~30 MB) and then works offline.
 */
class HindiTranslator {
    private val clients = mutableMapOf<TargetLanguage, Translator>()
    private val lock = Mutex()

    suspend fun translate(
        hindi: String,
        target: TargetLanguage,
        lineByLine: Boolean,
        onStatus: (String) -> Unit,
    ): String = lock.withLock {
        val client = clients.getOrPut(target) {
            Translation.getClient(
                TranslatorOptions.Builder()
                    .setSourceLanguage(TranslateLanguage.HINDI)
                    .setTargetLanguage(target.mlKitCode)
                    .build(),
            )
        }
        onStatus("Getting the Hindi → ${target.label} language pack (first time only, needs internet)…")
        client.downloadModelIfNeeded(DownloadConditions.Builder().build()).await()

        onStatus("Translating to ${target.label}…")
        val out = StringBuilder()
        for (segment in TextChunks.plan(hindi, lineByLine)) {
            out.append(segment.breakBefore)
            val translated = mutableListOf<String>()
            for (piece in segment.pieces) {
                translated += client.translate(piece).await().trim()
            }
            out.append(translated.joinToString(" "))
        }
        out.toString().trim()
    }

    fun close() {
        clients.values.forEach { it.close() }
        clients.clear()
    }
}
