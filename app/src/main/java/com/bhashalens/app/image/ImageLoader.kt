package com.bhashalens.app.image

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.io.IOException
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Loads screenshots and photos for OCR.
 *
 * The old version shrank every image to 1024 px wide, which made Hindi letters too small
 * to read. This keeps the full resolution (up to ~16 MP), fixes camera rotation, and
 * enlarges small crops so the Devanagari strokes are big enough for recognition.
 */
object ImageLoader {
    private const val MAX_PIXELS = 16_000_000L
    private const val MIN_LONG_SIDE = 1400
    private const val MAX_UPSCALE = 3f

    fun imagesDir(context: Context): File = File(context.cacheDir, "images").apply { mkdirs() }

    fun newCameraFile(context: Context): File = File(imagesDir(context), "camera.jpg")

    /** Copies the picked/shared image into app cache so it stays readable after the share ends. */
    fun copyToCache(context: Context, uri: Uri): File {
        val target = File(imagesDir(context), "input")
        val input = context.contentResolver.openInputStream(uri)
            ?: throw IOException("Could not open that image.")
        input.use { stream -> target.outputStream().use { out -> stream.copyTo(out) } }
        if (target.length() == 0L) throw IOException("That image is empty.")
        return target
    }

    /** Full-quality bitmap for text recognition. */
    fun decodeForOcr(file: File): Bitmap {
        val (width, height) = bounds(file)
        var sample = 1
        while ((width.toLong() / sample) * (height.toLong() / sample) > MAX_PIXELS) sample *= 2
        val upright = upright(file, decode(file, sample))
        val longSide = max(upright.width, upright.height)
        if (longSide >= MIN_LONG_SIDE) return upright
        val factor = min(MIN_LONG_SIDE.toFloat() / longSide, MAX_UPSCALE)
        val scaled = Bitmap.createScaledBitmap(
            upright,
            (upright.width * factor).roundToInt().coerceAtLeast(1),
            (upright.height * factor).roundToInt().coerceAtLeast(1),
            true,
        )
        if (scaled !== upright) upright.recycle()
        return scaled
    }

    /** Small bitmap for showing on screen. */
    fun decodePreview(file: File, maxSide: Int = 1600): Bitmap {
        val (width, height) = bounds(file)
        var sample = 1
        while (max(width, height) / (sample * 2) >= maxSide) sample *= 2
        return upright(file, decode(file, sample))
    }

    /** Upright bitmap whose long side is at most [maxSide] (scaled down smoothly when larger). */
    fun decodeUpright(file: File, maxSide: Int): Bitmap {
        val (width, height) = bounds(file)
        var sample = 1
        while (max(width, height) / (sample * 2) >= maxSide) sample *= 2
        val upright = upright(file, decode(file, sample))
        val longSide = max(upright.width, upright.height)
        if (longSide <= maxSide) return upright
        val factor = maxSide.toFloat() / longSide
        val scaled = Bitmap.createScaledBitmap(
            upright,
            (upright.width * factor).roundToInt().coerceAtLeast(1),
            (upright.height * factor).roundToInt().coerceAtLeast(1),
            true,
        )
        if (scaled !== upright) upright.recycle()
        return scaled
    }

    /** JPEG of the original for Gemini: long side up to [maxSide] keeps handwriting sharp. */
    fun encodeForUpload(file: File, maxSide: Int = 2048): ByteArray {
        val bitmap = decodeUpright(file, maxSide)
        return try {
            jpeg(bitmap, 90)
        } finally {
            bitmap.recycle()
        }
    }

    /** Cleaned-up copy (shadows removed, contrast boosted) for dim notebook photos. */
    fun encodeEnhancedForUpload(file: File, maxSide: Int = 2400): ByteArray {
        val bitmap = decodeUpright(file, maxSide)
        val enhanced = try {
            Enhancer.enhance(bitmap)
        } finally {
            bitmap.recycle()
        }
        return try {
            jpeg(enhanced, 90)
        } finally {
            enhanced.recycle()
        }
    }

    /** Enhanced bitmap for the phone's own reader (same clean-up, kept in memory). */
    fun decodeEnhancedForOcr(file: File, maxSide: Int = 2400): Bitmap {
        val bitmap = decodeUpright(file, maxSide)
        return try {
            Enhancer.enhance(bitmap)
        } finally {
            bitmap.recycle()
        }
    }

    /**
     * Crops [source] to the fractions [left]..[right] x [top]..[bottom] (0..1 of the upright image)
     * and writes the result to [destination] as a high-quality JPEG.
     */
    fun crop(source: File, destination: File, left: Float, top: Float, right: Float, bottom: Float) {
        val bitmap = decodeUpright(source, 4096)
        try {
            val x = (left.coerceIn(0f, 1f) * bitmap.width).roundToInt().coerceIn(0, bitmap.width - 1)
            val y = (top.coerceIn(0f, 1f) * bitmap.height).roundToInt().coerceIn(0, bitmap.height - 1)
            val w = ((right - left).coerceIn(0f, 1f) * bitmap.width).roundToInt().coerceIn(1, bitmap.width - x)
            val h = ((bottom - top).coerceIn(0f, 1f) * bitmap.height).roundToInt().coerceIn(1, bitmap.height - y)
            val cropped = Bitmap.createBitmap(bitmap, x, y, w, h)
            try {
                destination.writeBytes(jpeg(cropped, 95))
            } finally {
                if (cropped !== bitmap) cropped.recycle()
            }
        } finally {
            bitmap.recycle()
        }
    }

    private fun jpeg(bitmap: Bitmap, quality: Int): ByteArray =
        java.io.ByteArrayOutputStream().use { out ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)
            out.toByteArray()
        }

    private fun bounds(file: File): Pair<Int, Int> {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, options)
        if (options.outWidth <= 0 || options.outHeight <= 0) {
            throw IOException("This file is not an image BhashaLens can open. Use a PNG or JPEG screenshot or photo.")
        }
        return options.outWidth to options.outHeight
    }

    private fun decode(file: File, sample: Int): Bitmap {
        val options = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return BitmapFactory.decodeFile(file.absolutePath, options)
            ?: throw IOException("Could not decode that image.")
    }

    private fun upright(file: File, bitmap: Bitmap): Bitmap {
        val orientation = try {
            ExifInterface(file).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL,
            )
        } catch (_: Exception) {
            ExifInterface.ORIENTATION_NORMAL
        }
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.preScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.preScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.preScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.preScale(-1f, 1f)
            }
            else -> return bitmap
        }
        val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        if (rotated !== bitmap) bitmap.recycle()
        return rotated
    }
}
