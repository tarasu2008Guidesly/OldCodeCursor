package com.bhashalens.app.ocr

/**
 * "Hindi only": keeps just the Hindi words.
 * Removes numbers (31 and ३१), English and other-language words, phone/app text
 * (clock, battery, "Share", "Edit"), page headers and ruled-line marks / stray symbols.
 * Line breaks and blank lines between paragraphs are kept. "[?]" (unreadable word) is kept.
 */
object HindiCleanup {
    private const val UNREADABLE = "[?]"

    fun clean(text: String): String {
        val out = StringBuilder()
        var pendingBreak = false
        for (raw in text.lines()) {
            val line = hindiWords(raw)
            if (line.isNotEmpty()) {
                if (out.isNotEmpty()) out.append(if (pendingBreak) "\n\n" else "\n")
                out.append(line)
                pendingBreak = false
            } else if (raw.isBlank() && out.isNotEmpty()) {
                pendingBreak = true
            }
        }
        return out.toString().trim()
    }

    /** The Hindi words of one line, joined by single spaces ("" when the line has none). */
    fun hindiWords(line: String): String {
        val words = line.split(Regex("\\s+")).mapNotNull { token ->
            if (token == UNREADABLE) return@mapNotNull token
            // Keep Devanagari letters, signs and the danda; drop digits (ASCII + Devanagari), Latin and symbols.
            val kept = token.filter { isHindiLetter(it) || it == '।' || it == '॥' }
                .trimStart('।', '॥')
            if (kept.any { isHindiBase(it) }) kept else null
        }
        // A line that is only "[?]" marks is not content.
        if (words.all { it == UNREADABLE }) return ""
        return words.joinToString(" ")
    }

    /** Devanagari block minus its digits (०-९) and dandas. */
    private fun isHindiLetter(c: Char): Boolean =
        c in 'ऀ'..'ॿ' && c !in '०'..'९' && c != '।' && c != '॥'

    /** Vowels and consonants (a word needs at least one, not just a matra or sign). */
    private fun isHindiBase(c: Char): Boolean =
        c in 'ऄ'..'ह' || c in 'क़'..'ॡ' || c in 'ॲ'..'ॿ'
}
