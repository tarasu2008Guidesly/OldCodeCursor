package com.bhashalens.app.ocr

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.devanagari.DevanagariTextRecognizerOptions
import kotlinx.coroutines.tasks.await

data class OcrResult(
    val text: String,
    val hindiLetters: Int,
) {
    val hasHindi: Boolean get() = hindiLetters >= 2
}

/**
 * Reads Hindi (and any English/numbers mixed in) from an image, fully on the phone.
 * Uses the bundled ML Kit Devanagari model, so it works offline from the first launch.
 */
class HindiReader {
    private val recognizer = TextRecognition.getClient(
        DevanagariTextRecognizerOptions.Builder().build(),
    )

    suspend fun read(bitmap: Bitmap): OcrResult {
        val result = recognizer.process(InputImage.fromBitmap(bitmap, 0)).await()
        val text = arrange(result)
        return OcrResult(text = text, hindiLetters = Devanagari.count(text))
    }

    fun close() = recognizer.close()

    private fun arrange(result: Text): String {
        val lines = result.textBlocks.flatMap { it.lines }
        val placed = lines.mapNotNull { line ->
            val box = line.boundingBox ?: return@mapNotNull null
            PlacedLine(line.text, box.left, box.top, box.bottom)
        }
        // If ML Kit did not give positions for every line, fall back to its own order.
        if (placed.size < lines.size) return result.text.trim()
        return LineLayout.arrange(placed)
    }
}
