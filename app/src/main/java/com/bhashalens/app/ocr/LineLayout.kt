package com.bhashalens.app.ocr

import kotlin.math.abs

/** One recognized line with its position on the image. */
data class PlacedLine(
    val text: String,
    val left: Int,
    val top: Int,
    val bottom: Int,
) {
    val height: Int get() = (bottom - top).coerceAtLeast(1)
    val centerY: Float get() = (top + bottom) / 2f
}

/**
 * Puts recognized lines back in reading order: top to bottom, left to right,
 * with a blank line where the image has a clear vertical gap (new paragraph, new chat bubble).
 */
object LineLayout {
    fun arrange(lines: List<PlacedLine>): String {
        val usable = lines.filter { it.text.isNotBlank() }
        if (usable.isEmpty()) return ""

        val rows = mutableListOf<MutableList<PlacedLine>>()
        for (line in usable.sortedBy { it.centerY }) {
            val row = rows.lastOrNull()
            if (row != null) {
                val rowCenter = row.map { it.centerY }.average()
                val rowHeight = row.map { it.height }.average()
                if (abs(line.centerY - rowCenter) < rowHeight * 0.5) {
                    row += line
                    continue
                }
            }
            rows += mutableListOf(line)
        }

        val heights = usable.map { it.height }.sorted()
        val typicalHeight = heights[heights.size / 2]
        val out = StringBuilder()
        var previousBottom: Int? = null
        for (row in rows) {
            val top = row.minOf { it.top }
            if (previousBottom != null) {
                out.append('\n')
                if (top - previousBottom > typicalHeight) out.append('\n')
            }
            out.append(row.sortedBy { it.left }.joinToString("  ") { it.text.trim() })
            previousBottom = row.maxOf { it.bottom }
        }
        return out.toString().trim()
    }
}

object Devanagari {
    fun count(text: String): Int = text.count { it in 'ऀ'..'ॿ' }
}
