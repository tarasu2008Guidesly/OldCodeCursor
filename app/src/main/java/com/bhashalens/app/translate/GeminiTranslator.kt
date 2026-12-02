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
    /** Spelling check: where the writer's spelling differs from the standard word. */
    val notes: String = "",
)

/** Gemini's reading of the Hindi on the page. */
data class GeminiReading(
    val hindi: String,
    /** Spelling check: where the writer's spelling differs from the standard word. */
    val notes: String,
    /** Which model answered, e.g. "pro-latest". */
    val model: String,
)

class GeminiException(
    message: String,
    val keyProblem: Boolean = false,
    /** The key itself is wrong (not just "this model is not allowed"). */
    val invalidKey: Boolean = false,
) : IOException(message)

/**
 * "Smart translate" with the Gemini API (free tier key from Google AI Studio).
 *
 * Gemini gets the screenshot itself plus the OCR text, so it can fix letters the on-phone
 * reader got wrong, then translates directly into natural English or Tamil and adds a
 * one-line meaning. Blocking call: run it on Dispatchers.IO.
 */
class GeminiTranslator {
    private data class Model(val name: String, val optional: Boolean = false)

    // "-latest" aliases follow Google's current models, so the app keeps working when versions change.
    // Later entries are fallbacks when one is busy, missing or not allowed on the free tier.
    private val translateModels = listOf(
        Model("gemini-flash-latest"),
        Model("gemini-flash-lite-latest"),
        Model("gemini-2.5-flash"),
    )

    // Handwriting is hard: try the strongest model first. If the free key cannot use it, fall back to Flash.
    private val readModels = listOf(
        Model("gemini-pro-latest", optional = true),
        Model("gemini-flash-latest"),
        Model("gemini-2.5-flash"),
    )

    /** [images]: the original image first, then (optionally) the enhanced copy. */
    fun translate(
        apiKey: String,
        images: List<ByteArray>,
        hindi: String,
        target: TargetLanguage,
        hindiOnly: Boolean,
        onStatus: (String) -> Unit,
    ): SmartTranslation {
        val json = generate(
            apiKey = apiKey,
            models = translateModels,
            prompt = prompt(hindi, target, images.size, hindiOnly),
            images = images,
            firstStatus = "Gemini is reading and translating to ${target.label}…",
            onStatus = onStatus,
        )
        return SmartTranslation(
            correctedHindi = json.optString("hindi").trim(),
            translation = json.optString("translation").trim(),
            meaning = json.optString("meaning").trim(),
            notes = notesOf(json),
        )
    }

    /**
     * Reads the exact Hindi letters from the image, including handwriting
     * (notebook pages, notes, forms) where the on-phone reader struggles. No translation.
     */
    fun readHindi(
        apiKey: String,
        images: List<ByteArray>,
        hindiOnly: Boolean,
        onStatus: (String) -> Unit,
    ): GeminiReading {
        var usedModel = ""
        val json = generate(
            onModel = { usedModel = it },
            apiKey = apiKey,
            models = readModels,
            prompt = readPrompt(images.size, hindiOnly),
            images = images,
            firstStatus = "Gemini Pro is reading the handwriting… (can take up to a minute)",
            onStatus = onStatus,
        )
        return GeminiReading(
            hindi = json.optString("hindi").trim(),
            notes = notesOf(json),
            model = usedModel.removePrefix("gemini-"),
        )
    }

    private fun notesOf(json: JSONObject): String {
        val array = json.optJSONArray("spelling_notes")
        val items = if (array != null) {
            (0 until array.length()).map { array.optString(it).trim() }
        } else {
            listOf(json.optString("spelling_notes").trim())
        }
        return items.filter { it.isNotBlank() }.joinToString("\n") { "• $it" }
    }

    private fun generate(
        onModel: (String) -> Unit = {},
        apiKey: String,
        models: List<Model>,
        prompt: String,
        images: List<ByteArray>,
        firstStatus: String,
        onStatus: (String) -> Unit,
    ): JSONObject {
        val body = requestBody(prompt, images).toString()
        var lastError: GeminiException? = null
        for ((index, model) in models.withIndex()) {
            onStatus(if (index == 0) firstStatus else "Trying Gemini ${model.name.removePrefix("gemini-")}…")
            try {
                val result = parse(call(apiKey, model.name, body))
                onModel(model.name)
                return result
            } catch (e: RetryableException) {
                lastError = GeminiException(e.message ?: "Gemini is busy.")
            } catch (e: GeminiException) {
                // A stronger model may not be allowed on the free tier: just use the next one.
                if (!model.optional || e.invalidKey) throw e
                lastError = e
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
            readTimeout = 180_000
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
                        invalidKey = true,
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

    private fun requestBody(prompt: String, images: List<ByteArray>): JSONObject {
        val parts = JSONArray().put(JSONObject().put("text", prompt))
        for (imageJpeg in images) {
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

    private fun prompt(hindi: String, target: TargetLanguage, imageCount: Int, hindiOnly: Boolean): String {
        val hindiRule = if (hindiOnly) {
            " Write ONLY Hindi words: leave out all numbers (31 and ३१), English and other languages. " +
                "For a table or list, put the Hindi word(s) of each row on its own line."
        } else {
            " Keep numbers, dates and names exactly; for a table or list keep one row per line."
        }
        val language = when (target) {
            TargetLanguage.ENGLISH -> "English"
            TargetLanguage.TAMIL -> "Tamil (தமிழ், written in Tamil script)"
        }
        val source = when {
            imageCount >= 2 ->
                "Image 1 is a phone screenshot or photo with Hindi text (printed or handwritten, possibly a dim notebook page). " +
                    "Image 2 is the same picture cleaned up (shadows removed, contrast increased) to make faint handwriting easier to read. " +
                    "Use both. Below is what an on-phone OCR read; it may be wrong or the user may have corrected it."
            imageCount == 1 ->
                "The attached image is a phone screenshot or photo with Hindi text (printed or handwritten). " +
                    "Below is what an on-phone OCR read; it may be wrong or the user may have corrected it."
            else -> "Below is Hindi text read from a phone screenshot by OCR. It may contain recognition mistakes."
        }
        return """
            You help a person in India understand Hindi text.
            $source

            OCR TEXT:
            <<<
            ${hindi.ifBlank { "(empty — read the text from the image)" }}
            >>>

            ONLY the Hindi message itself counts. IGNORE and never include:
            phone status bar (time, battery, network), app buttons and menus (Share, Edit, Delete, Back…),
            notebook printing (Date ____, Page No., brand names, ruled lines, margins), page numbers,
            doodles, watermarks and stray marks. A teacher's red ticks, crosses or circles are marks, not deletions:
            keep the writing under them. Drop only words the writer scribbled out themselves.
            The page may be a school notebook (for example a गिनती / numbers list or a word list) written by a child:
            read tables row by row and use the standard Hindi words the writer meant.

            Do these three things:
            1. "hindi": the Hindi text as it really appears${if (imageCount > 0) " in the image" else ""}, with OCR mistakes fixed, in standard spelling. Keep the line breaks and order.$hindiRule For unclear handwriting, choose the real Hindi word that fits the context (in a counting list, the correct number word for that row); write [?] only if a word truly cannot be read.
            2. "translation": a faithful, natural translation of that Hindi text into $language. Translate meaning, not word by word, and keep the same line and paragraph structure. Keep numbers, dates, amounts and names exactly. Do not add or leave out information. Do not translate or mention the ignored content.${if (target == TargetLanguage.TAMIL) " Translate directly from Hindi to Tamil; do not go through English." else ""}
            3. "meaning": in $language, one or two short sentences saying what this text is about and what (if anything) it asks the reader to do. If it is about medicine, health, law, police, banking or government, also say to confirm it with a pharmacist, doctor, the bank or the issuing office.

            If there is no Hindi text, set "hindi" and "translation" to "" and explain in "meaning".
            4. "spelling_notes": for each word where the writer's spelling on the page differs from the standard word you wrote in "hindi", one short item "लिखा: <as written> → सही: <standard>". Empty list if none.

            Reply with only this JSON object and nothing else:
            {"hindi": "...", "translation": "...", "meaning": "...", "spelling_notes": ["..."]}
        """.trimIndent()
    }
}

private fun readPrompt(imageCount: Int, hindiOnly: Boolean): String {
    val wordsRule = if (hindiOnly) {
        "- Output ONLY Hindi words. Leave out ALL numbers (both 31 and ३१), English and any other language, " +
            "and serial numbers. For a table or list, write just the Hindi word(s) of each row on its own line."
    } else {
        "- If the page is a table or list, keep ONE ROW PER LINE with the columns in the same order, separated by " +
            "two spaces (for example: \"31  इकतीस  ३१\"). Keep numbers in the form they are written (31 or ३१)."
    }
    val images = if (imageCount >= 2) {
        "Image 1 is the original photo or screenshot. Image 2 is the SAME page cleaned up (shadows removed, " +
            "contrast boosted) so faint or low-light pencil and pen strokes are easier to see. Compare both images for every word."
    } else {
        "The attached image is a photo or screenshot."
    }
    return """
        You are an expert at reading Hindi (Devanagari) handwriting, including children's school notebooks.
        $images
        It is usually a HANDWRITTEN notebook page, often photographed in low light with shadows, but it may also be printed text.

        How to read it:
        - First work out what the page is (for example: a गिनती / counting list with numbers in words and digits,
          a word list, a vowel/consonant practice page, a story, notes, a letter). Use that to resolve unclear handwriting.
        - Read line by line, top to bottom.
        $wordsRule
        - The writer may be a child who is still learning: letters can be wobbly, matras misplaced and words misspelled.
          Write the standard Hindi word the writer clearly MEANT (for a counting list, the correct number word for that row),
          with every matra, halant (्), nukta (़), anusvara (ं), chandrabindu (ँ) and conjunct correct.
        - Keep Hindi headings such as "गिनती".
        - A teacher's red ticks, crosses, circles or underlines are marks, NOT deletions: keep the writing under them.
          Leave out only words the writer scribbled out and rewrote.
        - IGNORE and never output: the phone status bar (time, battery, network), app buttons and menus,
          printed notebook parts (Date ____, Page No., brand names, ruled lines, margin lines), page numbers,
          shadows, doodles, watermarks and stray marks or symbols.
        - If a word truly cannot be read even with context, write [?] in its place. Never invent extra lines.

        Also fill "spelling_notes": for each word where the writer's spelling differs from the standard word you wrote,
        add one short item in the form "लिखा: <as written> → सही: <standard>". Use an empty list if there are none.

        Reply with only this JSON object and nothing else:
        {"hindi": "...", "spelling_notes": ["..."]}
    """.trimIndent()
}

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
