package com.bhashalens.app.translate

import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException

/** What Gemini sends back. */
data class SmartTranslation(
    val correctedHindi: String,
    val translation: String,
    val meaning: String,
)

class GeminiException(message: String, val keyProblem: Boolean = false) : IOException(message)

/**
 * "Smart translate" with the Gemini API (free tier key from Google AI Studio).
 *
 * Gemini gets the screenshot itself plus the OCR text, so it can fix letters the on-phone
 * reader got wrong, then translates directly into natural English or Tamil and adds a
 * one-line meaning. Blocking call: run it on Dispatchers.IO.
 */
class GeminiTranslator {
    // "-latest" aliases follow Google's current Flash models, so the app keeps working
    // when model versions change. Later entries are fallbacks when one is busy or missing.
    private val models = listOf("gemini-flash-latest", "gemini-flash-lite-latest", "gemini-2.5-flash")

    fun translate(
        apiKey: String,
        imageJpeg: ByteArray?,
        hindi: String,
        target: TargetLanguage,
        onStatus: (String) -> Unit,
    ): SmartTranslation {
        val json = generate(
            apiKey = apiKey,
            prompt = prompt(hindi, target, imageJpeg != null),
            imageJpeg = imageJpeg,
            firstStatus = "Gemini is reading and translating to ${target.label}…",
            onStatus = onStatus,
        )
        return SmartTranslation(
            correctedHindi = json.optString("hindi").trim(),
            translation = json.optString("translation").trim(),
            meaning = json.optString("meaning").trim(),
        )
    }

    /**
     * Reads the exact Hindi letters from the image, including handwriting
     * (notebook pages, notes, forms) where the on-phone reader struggles. No translation.
     */
    fun readHindi(apiKey: String, imageJpeg: ByteArray, onStatus: (String) -> Unit): String {
        val json = generate(
            apiKey = apiKey,
            prompt = READ_PROMPT,
            imageJpeg = imageJpeg,
            firstStatus = "Gemini is reading the Hindi letters…",
            onStatus = onStatus,
        )
        return json.optString("hindi").trim()
    }

    private fun generate(
        apiKey: String,
        prompt: String,
        imageJpeg: ByteArray?,
        firstStatus: String,
        onStatus: (String) -> Unit,
    ): JSONObject {
        val body = requestBody(prompt, imageJpeg).toString()
        var lastError: GeminiException? = null
        for ((index, model) in models.withIndex()) {
            onStatus(if (index == 0) firstStatus else "Trying another Gemini model…")
            try {
                return parse(call(apiKey, model, body))
            } catch (e: RetryableException) {
                lastError = GeminiException(e.message ?: "Gemini is busy.")
            }
        }
        throw lastError ?: GeminiException("Gemini did not answer.")
    }

    private class RetryableException(message: String) : Exception(message)

    private fun call(apiKey: String, model: String, body: String): String {
        val url = URL("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent")
        val connection = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 20_000
            readTimeout = 120_000
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("x-goog-api-key", apiKey.trim())
        }
        try {
            connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code in 200..299) return text

            val error = runCatching { JSONObject(text).getJSONObject("error") }.getOrNull()
            val message = error?.optString("message").orEmpty()
            val status = error?.optString("status").orEmpty()
            throw when {
                code == 400 && (message.contains("API key", ignoreCase = true) || status == "INVALID_ARGUMENT" && message.contains("key", true)) ->
                    GeminiException(
                        "The Gemini API key isn't valid. Open Settings and paste the key again from aistudio.google.com/apikey.",
                        keyProblem = true,
                    )
                code == 401 || code == 403 ->
                    GeminiException(
                        "Gemini refused this API key ($status). Check the key in Settings, or create a new one at aistudio.google.com/apikey.",
                        keyProblem = true,
                    )
                code == 404 -> RetryableException("Model $model is not available.")
                code == 429 -> RetryableException(
                    "The free Gemini limit is used up for now. Wait a minute (or until tomorrow for the daily limit) and try again, or use Offline / Google Translate.",
                )
                code >= 500 -> RetryableException("Gemini is busy right now ($code). Try again in a moment.")
                else -> GeminiException("Gemini error $code: ${message.ifBlank { status.ifBlank { "unknown" } }}")
            }
        } catch (e: UnknownHostException) {
            throw GeminiException("No internet connection. Smart translate needs internet.")
        } catch (e: SocketTimeoutException) {
            throw RetryableException("Gemini took too long to answer.")
        } finally {
            connection.disconnect()
        }
    }

    private fun requestBody(prompt: String, imageJpeg: ByteArray?): JSONObject {
        val parts = JSONArray().put(JSONObject().put("text", prompt))
        if (imageJpeg != null) {
            parts.put(
                JSONObject().put(
                    "inlineData",
                    JSONObject()
                        .put("mimeType", "image/jpeg")
                        .put("data", Base64.encodeToString(imageJpeg, Base64.NO_WRAP)),
                ),
            )
        }
        return JSONObject()
            .put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", parts)))
            .put(
                "generationConfig",
                JSONObject()
                    .put("temperature", 0.2)
                    .put("responseMimeType", "application/json"),
            )
    }

    private fun parse(response: String): JSONObject {
        val root = JSONObject(response)
        val candidates = root.optJSONArray("candidates")
        if (candidates == null || candidates.length() == 0) {
            val blocked = root.optJSONObject("promptFeedback")?.optString("blockReason").orEmpty()
            throw GeminiException(
                if (blocked.isNotBlank()) "Gemini would not process this image ($blocked)." else "Gemini returned no answer.",
            )
        }
        val candidate = candidates.getJSONObject(0)
        val parts = candidate.optJSONObject("content")?.optJSONArray("parts")
        val text = buildString {
            if (parts != null) {
                for (i in 0 until parts.length()) {
                    val part = parts.getJSONObject(i)
                    if (!part.optBoolean("thought", false)) append(part.optString("text"))
                }
            }
        }
        if (text.isBlank()) {
            val reason = candidate.optString("finishReason")
            throw GeminiException("Gemini returned an empty answer${if (reason.isNotBlank()) " ($reason)" else ""}.")
        }
        return try {
            JSONObject(GeminiText.extractJson(text))
        } catch (e: Exception) {
            // Not JSON: keep whatever it wrote rather than failing.
            JSONObject().put("hindi", text.trim()).put("translation", text.trim())
        }
    }

    private fun prompt(hindi: String, target: TargetLanguage, hasImage: Boolean): String {
        val language = when (target) {
            TargetLanguage.ENGLISH -> "English"
            TargetLanguage.TAMIL -> "Tamil (தமிழ், written in Tamil script)"
        }
        val source = if (hasImage) {
            "The attached image is a phone screenshot or photo containing Hindi text (printed or handwritten). " +
                "Below is the text an on-phone OCR read from it. The OCR may have mistakes; the user may also have corrected it."
        } else {
            "Below is Hindi text read from a phone screenshot by OCR. It may contain recognition mistakes."
        }
        return """
            You help a person in India understand Hindi text.
            $source

            OCR TEXT:
            <<<
            ${hindi.ifBlank { "(empty — read the text from the image)" }}
            >>>

            Do these three things:
            1. "hindi": the Hindi text as it really appears${if (hasImage) " in the image" else ""}, with OCR mistakes fixed. Keep the line breaks and order. Keep numbers, dates, amounts, names and any English words exactly. Leave out phone UI such as the clock, battery and app buttons.
            2. "translation": a faithful, natural translation of that whole Hindi text into $language. Translate meaning, not word by word, and keep the same line and paragraph structure. Keep numbers, dates, amounts and names exactly. Do not add or leave out information.${if (target == TargetLanguage.TAMIL) " Translate directly from Hindi to Tamil; do not go through English." else ""}
            3. "meaning": in $language, one or two short sentences saying what this text is about and what (if anything) it asks the reader to do. If it is about medicine, health, law, police, banking or government, also say to confirm it with a pharmacist, doctor, the bank or the issuing office.

            If there is no Hindi text, set "hindi" and "translation" to "" and explain in "meaning".
            Reply with only this JSON object and nothing else:
            {"hindi": "...", "translation": "...", "meaning": "..."}
        """.trimIndent()
    }
}

private val READ_PROMPT = """
    The attached image is a photo or screenshot that contains Hindi (Devanagari) text.
    It may be HANDWRITTEN, for example a notebook page, notes, a letter or a form, or it may be printed.

    Transcribe the Hindi text exactly, letter by letter:
    - Write exactly what is written. Do not translate, summarise, correct grammar or "improve" spelling.
    - Get every matra, halant (्), nukta (़), anusvara (ं), chandrabindu (ँ) and conjunct right.
    - Keep the original line breaks and reading order (top to bottom, left to right). Put a blank line between separate paragraphs, notes or columns.
    - Keep numbers, dates, amounts, names and any English words exactly as written.
    - Leave out phone UI such as the clock, battery and app buttons, and ruled lines or doodles.
    - If a word cannot be read at all, write [?] in its place. Do not guess whole sentences.

    Reply with only this JSON object and nothing else:
    {"hindi": "..."}
""".trimIndent()

/** Pure helpers (unit-tested). */
object GeminiText {
    /** Pulls the JSON object out of a reply that may be wrapped in ```json fences or extra words. */
    fun extractJson(reply: String): String {
        val trimmed = reply.trim()
            .removePrefix("```json").removePrefix("```JSON").removePrefix("```")
            .removeSuffix("```")
            .trim()
        val start = trimmed.indexOf('{')
        val end = trimmed.lastIndexOf('}')
        return if (start >= 0 && end > start) trimmed.substring(start, end + 1) else trimmed
    }
}
