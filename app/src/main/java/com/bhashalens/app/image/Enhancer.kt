package com.bhashalens.app.image

import android.graphics.Bitmap
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Makes dim, shadowed notebook photos readable ("scanner" look):
 *  1. grayscale
 *  2. shadow / uneven-light removal: estimate the paper brightness everywhere (text removed by a
 *     max filter on a small copy) and divide by it, so the page becomes evenly white
 *  3. contrast stretch between the 1st and 99th brightness percentiles
 *  4. slight gamma so faint pen strokes get darker
 * Ruled lines get much lighter as well, because they are close to the paper colour.
 */
object Enhancer {
    fun enhance(source: Bitmap): Bitmap {
        val width = source.width
        val height = source.height
        val pixels = IntArray(width * height)
        source.getPixels(pixels, 0, width, 0, 0, width, height)
        enhancePixels(pixels, width, height)
        return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
    }

    /** Pure version (unit-tested): rewrites [pixels] (ARGB) in place as an enhanced gray image. */
    fun enhancePixels(pixels: IntArray, width: Int, height: Int) {

        // 1. Grayscale (luma).
        val gray = IntArray(pixels.size)
        for (i in pixels.indices) {
            val c = pixels[i]
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            gray[i] = (r * 299 + g * 587 + b * 114) / 1000
        }

        // 2. Paper background estimate on a small grid.
        val cell = max(8, max(width, height) / 96)
        val gw = (width + cell - 1) / cell
        val gh = (height + cell - 1) / cell
        var grid = IntArray(gw * gh)
        for (gy in 0 until gh) {
            for (gx in 0 until gw) {
                // Brightest-ish value in the cell (95th percentile via max of a sample keeps text out).
                var best = 0
                val y0 = gy * cell
                val x0 = gx * cell
                val y1 = min(height, y0 + cell)
                val x1 = min(width, x0 + cell)
                var y = y0
                while (y < y1) {
                    var x = x0
                    val row = y * width
                    while (x < x1) {
                        val v = gray[row + x]
                        if (v > best) best = v
                        x += 2
                    }
                    y += 2
                }
                grid[gy * gw + gx] = best
            }
        }
        // Spread the paper colour over pen strokes (dilate), then smooth (box blur).
        repeat(2) { grid = maxFilter(grid, gw, gh) }
        repeat(3) { grid = boxBlur(grid, gw, gh) }

        // Divide by the background (bilinear upsampling of the grid). Done in place to save memory.
        val flat = gray
        for (y in 0 until height) {
            val fy = ((y + 0.5f) / cell - 0.5f).coerceIn(0f, (gh - 1).toFloat())
            val y0 = fy.toInt()
            val y1 = min(gh - 1, y0 + 1)
            val ty = fy - y0
            for (x in 0 until width) {
                val fx = ((x + 0.5f) / cell - 0.5f).coerceIn(0f, (gw - 1).toFloat())
                val x0 = fx.toInt()
                val x1 = min(gw - 1, x0 + 1)
                val tx = fx - x0
                val top = grid[y0 * gw + x0] * (1 - tx) + grid[y0 * gw + x1] * tx
                val bottom = grid[y1 * gw + x0] * (1 - tx) + grid[y1 * gw + x1] * tx
                val background = max(16f, top * (1 - ty) + bottom * ty)
                flat[y * width + x] = min(255, (gray[y * width + x] * 255f / background).roundToInt())
            }
        }

        // 3. Contrast stretch (1st..99th percentile) and 4. gamma.
        val histogram = IntArray(256)
        for (v in flat) histogram[v]++
        val low = percentile(histogram, flat.size, 0.01)
        val high = max(low + 1, percentile(histogram, flat.size, 0.99))
        val lut = IntArray(256) { v ->
            val t = ((v - low).toFloat() / (high - low)).coerceIn(0f, 1f)
            (255f * t.toDouble().pow(1.6).toFloat()).roundToInt().coerceIn(0, 255)
        }
        for (i in flat.indices) {
            val v = lut[flat[i]]
            pixels[i] = (0xFF shl 24) or (v shl 16) or (v shl 8) or v
        }
    }

    private fun percentile(histogram: IntArray, total: Int, fraction: Double): Int {
        val target = (total * fraction).toLong()
        var count = 0L
        for (v in 0..255) {
            count += histogram[v]
            if (count > target) return v
        }
        return 255
    }

    private fun maxFilter(grid: IntArray, w: Int, h: Int): IntArray {
        val out = IntArray(grid.size)
        for (y in 0 until h) for (x in 0 until w) {
            var best = 0
            for (dy in -1..1) for (dx in -1..1) {
                val nx = (x + dx).coerceIn(0, w - 1)
                val ny = (y + dy).coerceIn(0, h - 1)
                best = max(best, grid[ny * w + nx])
            }
            out[y * w + x] = best
        }
        return out
    }

    private fun boxBlur(grid: IntArray, w: Int, h: Int): IntArray {
        val out = IntArray(grid.size)
        for (y in 0 until h) for (x in 0 until w) {
            var sum = 0
            var n = 0
            for (dy in -1..1) for (dx in -1..1) {
                val nx = (x + dx).coerceIn(0, w - 1)
                val ny = (y + dy).coerceIn(0, h - 1)
                sum += grid[ny * w + nx]
                n++
            }
            out[y * w + x] = sum / n
        }
        return out
    }
}
