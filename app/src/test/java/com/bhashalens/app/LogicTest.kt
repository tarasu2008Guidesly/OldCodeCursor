package com.bhashalens.app

import com.bhashalens.app.ocr.Devanagari
import com.bhashalens.app.ocr.LineLayout
import com.bhashalens.app.ocr.PlacedLine
import com.bhashalens.app.speech.SPEECH_RATES
import com.bhashalens.app.speech.rateLabel
import com.bhashalens.app.translate.GeminiText
import com.bhashalens.app.translate.TextChunks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LogicTest {
    @Test
    fun linesComeBackInReadingOrder() {
        val lines = listOf(
            PlacedLine("दूसरी पंक्ति", left = 10, top = 60, bottom = 90),
            PlacedLine("दाएँ", left = 300, top = 12, bottom = 40),
            PlacedLine("पहली", left = 10, top = 10, bottom = 40),
            PlacedLine("नया अनुच्छेद", left = 10, top = 200, bottom = 230),
        )
        assertEquals("पहली  दाएँ\nदूसरी पंक्ति\n\nनया अनुच्छेद", LineLayout.arrange(lines))
    }

    @Test
    fun emptyInputGivesEmptyText() {
        assertEquals("", LineLayout.arrange(emptyList()))
    }

    @Test
    fun countsDevanagari() {
        assertEquals(6, Devanagari.count("नमस्ते"))
        assertEquals(0, Devanagari.count("hello 123"))
    }

    @Test
    fun paragraphModeJoinsBrokenLines() {
        val plan = TextChunks.plan("यह एक\nवाक्य है।\n\nदूसरा", lineByLine = false)
        assertEquals(2, plan.size)
        assertEquals(listOf("यह एक वाक्य है।"), plan[0].pieces)
        assertEquals("", plan[0].breakBefore)
        assertEquals("\n\n", plan[1].breakBefore)
    }

    @Test
    fun lineModeKeepsEveryLine() {
        val plan = TextChunks.plan("चाय\nकॉफ़ी\n\nपानी", lineByLine = true)
        assertEquals(listOf("", "\n", "\n\n"), plan.map { it.breakBefore })
        assertEquals(listOf("चाय", "कॉफ़ी", "पानी"), plan.map { it.pieces.single() })
    }

    @Test
    fun longTextIsSplitUnderLimit() {
        val long = List(200) { "यह वाक्य है।" }.joinToString(" ")
        val pieces = TextChunks.pieces(long)
        assertTrue(pieces.size > 1)
        assertTrue(pieces.all { it.length <= 900 })
    }

    @Test
    fun speedLabelsLookLikeYouTube() {
        assertEquals(listOf("0.5x", "0.75x", "1x", "1.25x", "1.5x", "2x"), SPEECH_RATES.map(::rateLabel))
    }

    @Test
    fun geminiJsonIsExtractedFromFencedReply() {
        val reply = "```json\n{\"hindi\": \"नमस्ते\", \"translation\": \"Hello\"}\n```"
        assertEquals("{\"hindi\": \"नमस्ते\", \"translation\": \"Hello\"}", GeminiText.extractJson(reply))
        assertEquals("{\"a\":1}", GeminiText.extractJson("Here you go: {\"a\":1} done"))
    }
}
