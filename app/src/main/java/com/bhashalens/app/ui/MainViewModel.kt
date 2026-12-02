package com.bhashalens.app.ui

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.bhashalens.app.image.ImageLoader
import com.bhashalens.app.ocr.HindiReader
import com.bhashalens.app.speech.SPEECH_RATES
import com.bhashalens.app.speech.Speaker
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
    val translations: Map<TargetLanguage, String> = emptyMap(),
    /** Read-aloud speed: 0.5x … 2x, like YouTube. */
    val speechRate: Float = 1.0f,
)

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val reader = HindiReader()
    private val translator = HindiTranslator()
    private val speaker = Speaker(application)

    private val prefs = application.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(
        UiState(speechRate = prefs.getFloat(KEY_RATE, 1.0f).takeIf { it in SPEECH_RATES } ?: 1.0f),
    )
    val state: StateFlow<UiState> = _state.asStateFlow()

    private var job: Job? = null
    private var imageFile: File? = null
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
                imageFile = file
                val preview = withContext(Dispatchers.IO) { ImageLoader.decodePreview(file) }
                _state.update { it.copy(preview = preview) }
                readHindi(file)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                _state.update { it.copy(busy = null, error = describe("Could not open the image", e)) }
            }
        }
    }

    // ---- Step 1: read the Hindi ---------------------------------------------------------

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
        val bitmap = withContext(Dispatchers.IO) { ImageLoader.decodeForOcr(file) }
        val result = try {
            reader.read(bitmap)
        } finally {
            bitmap.recycle()
        }
        val info = when {
            result.text.isBlank() ->
                "No text was found. Use a sharper screenshot, or crop it to the Hindi part, and try again."
            !result.hasHindi ->
                "Text was found, but no Hindi (Devanagari) letters. Check that the image has Hindi text."
            else -> null
        }
        _state.update { it.copy(busy = null, hasRead = true, hindi = result.text, info = info) }
    }

    fun onHindiEdited(text: String) {
        _state.update { it.copy(hindi = text, translations = emptyMap()) }
    }

    // ---- Step 2 (optional): translate ---------------------------------------------------

    fun setLineByLine(value: Boolean) {
        _state.update { it.copy(lineByLine = value, translations = emptyMap()) }
    }

    fun translate(target: TargetLanguage) {
        val current = _state.value
        val text = current.hindi.trim()
        if (text.isEmpty() || current.busy != null) return
        job = viewModelScope.launch {
            _state.update { it.copy(busy = "Preparing translation…", error = null, info = null) }
            try {
                val translated = translator.translate(text, target, current.lineByLine) { status ->
                    _state.update { it.copy(busy = status) }
                }
                _state.update { it.copy(busy = null, translations = it.translations + (target to translated)) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                _state.update {
                    it.copy(
                        busy = null,
                        error = describe("Could not translate to ${target.label}", e) +
                            "\nThe first translation to each language needs internet to download its language pack (about 30 MB).",
                    )
                }
            }
        }
    }

    // ---- Extras ---------------------------------------------------------------------------

    fun speakHindi() = speak(_state.value.hindi, Locale.forLanguageTag("hi-IN"))

    fun speakTranslation(target: TargetLanguage) =
        speak(_state.value.translations[target].orEmpty(), target.locale)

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

    private companion object {
        const val KEY_RATE = "speech_rate"
    }

    override fun onCleared() {
        job?.cancel()
        reader.close()
        translator.close()
        speaker.shutdown()
    }
}
