package com.bhashalens.app.translate

/** A unit to translate. Its pieces are translated separately and joined with a space. */
data class Segment(
    val pieces: List<String>,
    /** Text placed before this segment in the output: "" for the first, "\n" or "\n\n". */
    val breakBefore: String,
)

/**
 * Splits OCR text into pieces that translate well.
 *
 * OCR breaks sentences at the edge of the screen. Translating each broken line on its own
 * gives poor results, so by default lines inside a paragraph are joined into one sentence.
 * "Line by line" mode keeps every line separate (useful for lists, menus, signs).
 */
object TextChunks {
    private const val MAX_CHARS = 900
    private val paragraphBreak = Regex("\\n\\s*\\n")
    private val sentenceEnd = Regex("(?<=[।॥.?!])\\s+")

    fun plan(text: String, lineByLine: Boolean): List<Segment> {
        val paragraphs = text.trim()
            .split(paragraphBreak)
            .map { paragraph -> paragraph.lines().map { it.trim() }.filter { it.isNotEmpty() } }
            .filter { it.isNotEmpty() }

        val segments = mutableListOf<Segment>()
        for (lines in paragraphs) {
            val paragraphBreakBefore = if (segments.isEmpty()) "" else "\n\n"
            if (lineByLine) {
                lines.forEachIndexed { index, line ->
                    segments += Segment(pieces(line), if (index == 0) paragraphBreakBefore else "\n")
                }
            } else {
                segments += Segment(pieces(lines.joinToString(" ")), paragraphBreakBefore)
            }
        }
        return segments
    }

    /** Splits one long string into chunks under the translator's comfortable size. */
    fun pieces(text: String): List<String> {
        if (text.length <= MAX_CHARS) return listOf(text)
        val out = mutableListOf<String>()
        val current = StringBuilder()
        for (sentence in text.split(sentenceEnd)) {
            val parts = if (sentence.length <= MAX_CHARS) listOf(sentence) else sentence.chunked(MAX_CHARS)
            for (part in parts) {
                if (current.isNotEmpty() && current.length + part.length + 1 > MAX_CHARS) {
                    out += current.toString()
                    current.clear()
                }
                if (current.isNotEmpty()) current.append(' ')
                current.append(part)
            }
        }
        if (current.isNotEmpty()) out += current.toString()
        return out
    }
}
