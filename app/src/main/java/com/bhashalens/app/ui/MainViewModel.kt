package com.bhashalens.app.ui

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.bhashalens.app.image.ImageLoader
import com.bhashalens.app.ocr.HindiCleanup
import com.bhashalens.app.ocr.HindiReader
import com.bhashalens.app.speech.SPEECH_RATES
import com.bhashalens.app.speech.Speaker
import com.bhashalens.app.translate.GeminiException
import com.bhashalens.app.translate.GeminiTranslator
import com.bhashalens.app.translate.HindiTranslator
import com.bhashalens.app.translate.TargetLanguage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

enum class Engine(val label: String) {
    SMART("Smart · Gemini"),
    OFFLINE("Offline"),
}

data class TranslationResult(
    val target: TargetLanguage,
    val engine: Engine,
    val text: String,
    /** Gemini's short explanation of what the text is about. */
    val meaning: String = "",
    /** Gemini's corrected reading of the Hindi, when it differs from the text box. */
    val correctedHindi: String = "",
)

data class UiState(
    val preview: Bitmap? = null,
    /** Non-null while something is running; the text says what. */
    val busy: String? = null,
    val error: String? = null,
    val info: String? = null,
    /** True once OCR has finished for the current image. */
    val hasRead: Boolean = false,
    val hindi: String = "",
    val lineByLine: Boolean = false,
    val translations: Map<TargetLanguage, TranslationResult> = emptyMap(),
    /** Read-aloud speed: 0.5x … 2x, like YouTube. */
    val speechRate: Float = 1.0f,
    val hasApiKey: Boolean = false,
    val showSettings: Boolean = false,
    /** True while the phone is reading aloud; shows the Stop reading button. */
    val speaking: Boolean = false,
    /** Who read the Hindi in the text box: the phone's reader or Gemini. */
    val readBy: String = "",
    /** Settings: read every new image with Gemini (best for handwriting / notebooks). */
    val autoGeminiRead: Boolean = false,
    /** Settings: drop non-Hindi lines (phone UI, page headers, ruled-line marks). */
    val hindiOnly: Boolean = true,
    /** Gemini's spelling check: where the writer's spelling differs from the standard word. */
    val spellingNotes: String = "",
    val showCrop: Boolean = false,
    val cropped: Boolean = false,
)

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val reader = HindiReader()
    private val offline = HindiTranslator()
    private val gemini = GeminiTranslator()
    private val speaker = Speaker(application) { speaking ->
        _state.update { it.copy(speaking = speaking) }
    }
    private val prefs = application.getSharedPreferences("settings", Context.MODE_PRIVATE)

    private val _state = MutableStateFlow(
        UiState(
            speechRate = prefs.getFloat(KEY_RATE, 1.0f).takeIf { it in SPEECH_RATES } ?: 1.0f,
            hasApiKey = apiKey().isNotBlank(),
            autoGeminiRead = prefs.getBoolean(KEY_AUTO_GEMINI_READ, true),
            hindiOnly = prefs.getBoolean(KEY_HINDI_ONLY, true),
        ),
    )
    val state: StateFlow<UiState> = _state.asStateFlow()

    private var job: Job? = null
    /** The image being read (the crop, when one is applied). */
    private var imageFile: File? = null
    /** The image as picked / shared / photographed. */
    private var originalFile: File? = null
    private var cameraFile: File? = null

    // ---- Step 0: get an image ----------------------------------------------------------

    fun newCameraUri(): Uri {
        val app = getApplication<Application>()
        val file = ImageLoader.newCameraFile(app).also { cameraFile = it }
        return FileProvider.getUriForFile(app, "${app.packageName}.fileprovider", file)
    }

    fun onCameraResult(saved: Boolean) {
        val file = cameraFile
        if (!saved || file == null || !file.exists() || file.length() == 0L) {
            showMessage("No photo was taken.")
            return
        }
        onImage(Uri.fromFile(file))
    }

    fun onImage(uri: Uri) {
        job?.cancel()
        speaker.stop()
        val previous = _state.value
        _state.value = UiState(
            busy = "Opening image…",
            lineByLine = previous.lineByLine,
            speechRate = previous.speechRate,
            hasApiKey = previous.hasApiKey,
            autoGeminiRead = previous.autoGeminiRead,
            hindiOnly = previous.hindiOnly,
        )
        job = viewModelScope.launch {
            try {
                val app = getApplication<Application>()
                val file = withContext(Dispatchers.IO) {
                    if (uri.scheme == "file") {
                        // Our own camera file: copy so a new photo does not overwrite it mid-read.
                        File(uri.path!!).copyTo(File(ImageLoader.imagesDir(app), "input"), overwrite = true)
                    } else {
                        ImageLoader.copyToCache(app, uri)
                    }
                }
                originalFile = file
                imageFile = file
                val preview = withContext(Dispatchers.IO) { ImageLoader.decodePreview(file) }
                _state.update { it.copy(preview = preview) }
                readImage(file)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                _state.update { it.copy(busy = null, error = describe("Could not open the image", e)) }
            }
        }
    }

    // ---- Step 1: read the Hindi ---------------------------------------------------------

    /** Reads with Gemini when "Always read with Gemini" is on, else with the phone. */
    private suspend fun readImage(file: File) {
        val key = apiKey()
        if (_state.value.autoGeminiRead && key.isNotBlank()) {
            try {
                readHindiWithGemini(file, key)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                // Gemini unavailable (no internet, limit reached…): fall back to the phone's reader.
                readHindi(file)
                _state.update {
                    it.copy(info = "Gemini could not read it (${e.message ?: "error"}), so the phone's reader was used.")
                }
            }
        } else {
            readHindi(file)
        }
    }

    // ---- Crop -----------------------------------------------------------------------------

    fun openCrop() {
        if (_state.value.busy == null && imageFile != null) _state.update { it.copy(showCrop = true) }
    }

    fun closeCrop() = _state.update { it.copy(showCrop = false) }

    /** Crop to the box the user drew (fractions of the image), then read again. */
    fun applyCrop(left: Float, top: Float, right: Float, bottom: Float) {
        val source = imageFile ?: return
        _state.update { it.copy(showCrop = false) }
        if (_state.value.busy != null) return
        job = viewModelScope.launch {
            _state.update { it.copy(busy = "Cropping…", error = null, info = null) }
            try {
                val app = getApplication<Application>()
                val cropped = File(ImageLoader.imagesDir(app), "cropped.jpg")
                val preview = withContext(Dispatchers.IO) {
                    ImageLoader.crop(source, cropped, left, top, right, bottom)
                    ImageLoader.decodePreview(cropped)
                }
                imageFile = cropped
                _state.update { it.copy(preview = preview, cropped = true) }
                readImage(cropped)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                _state.update { it.copy(busy = null, error = describe("Could not crop", e)) }
            }
        }
    }

    fun resetCrop() {
        val original = originalFile ?: return
        if (_state.value.busy != null) return
        job = viewModelScope.launch {
            try {
                val preview = withContext(Dispatchers.IO) { ImageLoader.decodePreview(original) }
                imageFile = original
                _state.update { it.copy(preview = preview, cropped = false) }
                readImage(original)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                _state.update { it.copy(busy = null, error = describe("Could not restore the image", e)) }
            }
        }
    }

    fun readAgain() {
        val file = imageFile ?: return
        if (_state.value.busy != null) return
        job = viewModelScope.launch {
            try {
                readHindi(file)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                _state.update { it.copy(busy = null, error = describe("Could not read the text", e)) }
            }
        }
    }

    private suspend fun readHindi(file: File) {
        _state.update {
            it.copy(busy = "Reading Hindi text…", error = null, info = null, translations = emptyMap())
        }
        val plain = withContext(Dispatchers.IO) { ImageLoader.decodeForOcr(file) }
        val first = try {
            reader.read(plain)
        } finally {
            plain.recycle()
        }
        // Also read a cleaned-up copy (helps dim, shadowed or faint pages) and keep the better reading.
        _state.update { it.copy(busy = "Reading the cleaned-up image too…") }
        val second = try {
            val enhanced = withContext(Dispatchers.IO) { ImageLoader.decodeEnhancedForOcr(file) }
            try {
                reader.read(enhanced)
            } finally {
                enhanced.recycle()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            null
        }
        val best = if (second != null && second.hindiLetters > first.hindiLetters) second else first
        val text = if (_state.value.hindiOnly) HindiCleanup.clean(best.text) else best.text
        val result = best.copy(text = text)
        val info = when {
            result.text.isBlank() ->
                "No text was found on the phone. Try Smart translate (Gemini reads the image itself), or use a sharper screenshot."
            !result.hasHindi ->
                "Text was found, but no Hindi (Devanagari) letters. Check that the image has Hindi text."
            else -> null
        }
        _state.update {
            it.copy(busy = null, hasRead = true, hindi = result.text, info = info, readBy = "Phone", spellingNotes = "")
        }
    }

    /** Button: read the exact Hindi letters with Gemini (handwriting, notebook pages, blurry text). */
    fun readWithGemini() {
        val file = imageFile ?: return
        if (_state.value.busy != null) return
        val key = apiKey()
        if (key.isBlank()) {
            _state.update {
                it.copy(showSettings = true, info = "Reading with Gemini needs your free Gemini API key. Paste it in Settings.")
            }
            return
        }
        job = viewModelScope.launch {
            try {
                readHindiWithGemini(file, key)
            } catch (e: CancellationException) {
                throw e
            } catch (e: GeminiException) {
                _state.update {
                    it.copy(busy = null, error = e.message, showSettings = e.keyProblem || it.showSettings)
                }
            } catch (e: Throwable) {
                _state.update { it.copy(busy = null, error = describe("Gemini could not read the text", e)) }
            }
        }
    }

    private suspend fun readHindiWithGemini(file: File, key: String) {
        _state.update {
            it.copy(busy = "Preparing the image for Gemini…", error = null, info = null, translations = emptyMap())
        }
        val raw = withContext(Dispatchers.IO) {
            // Original at high resolution (handwriting needs detail) + a cleaned-up copy for low light.
            val images = listOf(
                ImageLoader.encodeForUpload(file, maxSide = 3072),
                ImageLoader.encodeEnhancedForUpload(file),
            )
            gemini.readHindi(key, images, _state.value.hindiOnly) { status -> _state.update { it.copy(busy = status) } }
        }
        val text = if (_state.value.hindiOnly) HindiCleanup.clean(raw.hindi) else raw.hindi
        _state.update {
            it.copy(
                busy = null,
                hasRead = true,
                hindi = text,
                readBy = "Gemini" + if (raw.model.isNotBlank()) " (${raw.model})" else "",
                spellingNotes = raw.notes,
                info = if (text.isBlank()) "Gemini found no Hindi text in this image." else null,
            )
        }
    }

    fun setHindiOnly(value: Boolean) {
        prefs.edit().putBoolean(KEY_HINDI_ONLY, value).apply()
        _state.update { it.copy(hindiOnly = value) }
    }

    fun setAutoGeminiRead(value: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_GEMINI_READ, value).apply()
        _state.update { it.copy(autoGeminiRead = value) }
    }

    fun onHindiEdited(text: String) {
        _state.update { it.copy(hindi = text, translations = emptyMap()) }
    }

    /** Replace the text box with Gemini's corrected Hindi, keeping the translation that produced it. */
    fun useCorrectedHindi(target: TargetLanguage) {
        val corrected = _state.value.translations[target]?.correctedHindi.orEmpty()
        if (corrected.isBlank()) return
        _state.update { state ->
            state.copy(
                hindi = corrected,
                translations = state.translations.filterValues { it.target == target }
                    .mapValues { (_, value) -> value.copy(correctedHindi = "") },
            )
        }
    }

    // ---- Step 2 (optional): translate ---------------------------------------------------

    fun setLineByLine(value: Boolean) {
        _state.update { it.copy(lineByLine = value) }
    }

    /** Best quality: Gemini reads the screenshot + OCR text and translates with context. */
    fun smartTranslate(target: TargetLanguage) {
        val current = _state.value
        if (current.busy != null) return
        val key = apiKey()
        if (key.isBlank()) {
            _state.update {
                it.copy(
                    showSettings = true,
                    info = "Smart translate needs your free Gemini API key. Paste it in Settings.",
                )
            }
            return
        }
        val file = imageFile
        val hindi = current.hindi.trim()
        if (file == null && hindi.isEmpty()) return
        job = viewModelScope.launch {
            _state.update { it.copy(busy = "Preparing the image for Gemini…", error = null, info = null) }
            try {
                val result = withContext(Dispatchers.IO) {
                    val images = if (file == null) {
                        emptyList()
                    } else {
                        listOf(ImageLoader.encodeForUpload(file), ImageLoader.encodeEnhancedForUpload(file, maxSide = 2048))
                    }
                    gemini.translate(key, images, hindi, target) { status ->
                        _state.update { it.copy(busy = status) }
                    }
                }
                if (result.translation.isBlank() && result.meaning.isBlank()) {
                    throw GeminiException("Gemini found no Hindi text to translate.")
                }
                val corrected = result.correctedHindi
                    .takeIf { it.isNotBlank() && normalize(it) != normalize(hindi) }
                    .orEmpty()
                val translation = TranslationResult(
                    target = target,
                    engine = Engine.SMART,
                    text = result.translation,
                    meaning = result.meaning,
                    correctedHindi = corrected,
                )
                _state.update {
                    it.copy(
                        busy = null,
                        // If the phone's reader found nothing, show Gemini's reading in the box.
                        hindi = if (it.hindi.isBlank() && corrected.isNotBlank()) corrected else it.hindi,
                        translations = it.translations + (target to translation),
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: GeminiException) {
                _state.update {
                    it.copy(busy = null, error = e.message, showSettings = e.keyProblem || it.showSettings)
                }
            } catch (e: Throwable) {
                _state.update { it.copy(busy = null, error = describe("Smart translate failed", e)) }
            }
        }
    }

    /** Basic on-phone translation (ML Kit). Works offline after a one-time download. */
    fun offlineTranslate(target: TargetLanguage) {
        val current = _state.value
        val text = current.hindi.trim()
        if (text.isEmpty() || current.busy != null) return
        job = viewModelScope.launch {
            _state.update { it.copy(busy = "Preparing translation…", error = null, info = null) }
            try {
                val translated = offline.translate(text, target, current.lineByLine) { status ->
                    _state.update { it.copy(busy = status) }
                }
                val result = TranslationResult(target, Engine.OFFLINE, translated)
                _state.update { it.copy(busy = null, translations = it.translations + (target to result)) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                _state.update {
                    it.copy(
                        busy = null,
                        error = describe("Could not translate to ${target.label}", e) +
                            "\nThe first offline translation to each language needs internet to download its language pack (about 30 MB).",
                    )
                }
            }
        }
    }

    // ---- Settings -----------------------------------------------------------------------

    fun apiKey(): String = prefs.getString(KEY_GEMINI, "").orEmpty()

    fun openSettings() = _state.update { it.copy(showSettings = true) }

    fun closeSettings() = _state.update { it.copy(showSettings = false) }

    fun saveApiKey(key: String) {
        val clean = key.trim()
        prefs.edit().putString(KEY_GEMINI, clean).apply()
        _state.update {
            it.copy(
                hasApiKey = clean.isNotBlank(),
                showSettings = false,
                error = null,
                info = if (clean.isNotBlank()) "Gemini key saved on this phone. Smart translate is ready." else null,
            )
        }
    }

    fun removeApiKey() {
        prefs.edit().remove(KEY_GEMINI).apply()
        _state.update { it.copy(hasApiKey = false, showSettings = false, info = "Gemini key removed from this phone.") }
    }

    // ---- Read aloud ---------------------------------------------------------------------

    fun speakHindi() = speak(_state.value.hindi, Locale.forLanguageTag("hi-IN"))

    fun speakTranslation(target: TargetLanguage) {
        val result = _state.value.translations[target] ?: return
        val text = listOf(result.text, result.meaning).filter { it.isNotBlank() }.joinToString("\n\n")
        speak(text, target.locale)
    }

    private fun speak(text: String, locale: Locale) {
        val problem = speaker.speak(text, locale, _state.value.speechRate)
        if (problem != null) showMessage(problem)
    }

    fun setSpeechRate(rate: Float) {
        _state.update { it.copy(speechRate = rate) }
        prefs.edit().putFloat(KEY_RATE, rate).apply()
        val problem = speaker.changeRate(rate)
        if (problem != null) showMessage(problem)
    }

    fun stopSpeaking() = speaker.stop()

    // ---- Messages -----------------------------------------------------------------------

    fun showMessage(message: String) {
        _state.update { it.copy(info = message) }
    }

    fun dismissMessages() {
        _state.update { it.copy(info = null, error = null) }
    }

    private fun describe(prefix: String, error: Throwable): String {
        val detail = error.message?.takeIf { it.isNotBlank() } ?: error.javaClass.simpleName
        return "$prefix: $detail"
    }

    private fun normalize(text: String) = text.filterNot { it.isWhitespace() }

    private companion object {
        const val KEY_RATE = "speech_rate"
        const val KEY_GEMINI = "gemini_api_key"
        const val KEY_AUTO_GEMINI_READ = "auto_gemini_read"
        const val KEY_HINDI_ONLY = "hindi_only"
    }

    override fun onCleared() {
        job?.cancel()
        reader.close()
        offline.close()
        speaker.shutdown()
    }
}
