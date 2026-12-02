package com.bhashalens.app.ocr

/**
 * Removes the unwanted content that comes with screenshots and notebook photos:
 * phone/app text (clock, battery, "Share", "Edit"), ruled-line marks such as "| | _ ~",
 * page headers in English, and stray symbols. Keeps every line that has Hindi letters,
 * plus number-only lines (dates, amounts) that sit between Hindi lines.
 */
object HindiCleanup {
    private val edgeJunk = Regex("^[\\s|_~=*•·.,:;'\"`^°!?\\-–—<>/\\\\]+|[\\s|_~=*•·,:;'\"`^°\\-–—<>/\\\\]+$")
    private val innerJunk = Regex("[|_~=•·`^°]{2,}")
    private val spaces = Regex("[ \\t]{2,}")

    fun clean(text: String): String {
        val lines = text.lines().map { tidy(it) }
        val keep = BooleanArray(lines.size) { i -> Devanagari.count(lines[i]) >= 2 }

        // Keep number lines (dates, amounts) only when Hindi is right above or below them.
        for (i in lines.indices) {
            if (!keep[i] && isNumberLine(lines[i])) {
                val above = (i - 1 downTo 0).firstOrNull { lines[it].isNotBlank() }
                val below = (i + 1 until lines.size).firstOrNull { lines[it].isNotBlank() }
                if ((above != null && keep[above]) || (below != null && keep[below])) keep[i] = true
            }
        }

        // Rebuild, keeping single blank lines between paragraphs.
        val out = StringBuilder()
        var pendingBreak = false
        lines.forEachIndexed { i, line ->
            if (keep[i]) {
                if (out.isNotEmpty()) out.append(if (pendingBreak) "\n\n" else "\n")
                out.append(line)
                pendingBreak = false
            } else if (line.isBlank() && out.isNotEmpty()) {
                pendingBreak = true
            }
        }
        return out.toString().trim()
    }

    private fun tidy(line: String): String =
        line.replace(innerJunk, " ")
            .replace(edgeJunk, "")
            .replace(spaces, " ")
            .trim()

    private fun isNumberLine(line: String): Boolean =
        line.any { it.isDigit() || it in '०'..'९' } &&
            line.all { it.isDigit() || it in '०'..'९' || it.isWhitespace() || it in "./-:,₹%()" }
}
