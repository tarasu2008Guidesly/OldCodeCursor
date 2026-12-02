package com.bhashalens.app

import com.bhashalens.app.image.Enhancer
import com.bhashalens.app.ocr.Devanagari
import com.bhashalens.app.ocr.HindiCleanup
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

    @Test
    fun cleanupKeepsOnlyHindiContent() {
        val raw = listOf(
            "10:42 AM  85%",
            "Notes",
            "|| __ ~~",
            "| मेरा नाम राम है। |",
            "आज सोमवार है --",
            "12/05/2026",
            "",
            "___ ||| ___",
            "(१) पानी पीना [?] ज़रूरी है",
            "Share   Edit   Delete",
            "Page 3",
        ).joinToString("\n")
        assertEquals(
            "मेरा नाम राम है।\nआज सोमवार है\n\nपानी पीना [?] ज़रूरी है",
            HindiCleanup.clean(raw),
        )
    }

    @Test
    fun notebookCountingPageKeepsOnlyHindiWords() {
        val page = "गिनती ginthee Numerals\n31  इकतीस  ३१\n36  छत्तीस  ३६\n39  उनतालीस  ३९"
        assertEquals("गिनती\nइकतीस\nछत्तीस\nउनतालीस", HindiCleanup.clean(page))
    }

    @Test
    fun enhancerWhitensDarkShadowedPaperAndKeepsInk() {
        val w = 600
        val h = 400
        val px = IntArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            var v = 60 + 80 * x / w - (if (y in 150..250) 25 else 0)
            if (x in 100..500 && (y in 100..104 || y in 300..304)) v -= 35
            px[y * w + x] = (0xFF shl 24) or (v shl 16) or (v shl 8) or v
        }
        Enhancer.enhancePixels(px, w, h)
        fun gray(x: Int, y: Int) = px[y * w + x] and 0xFF
        assertTrue("paper in shadow becomes light", gray(300, 210) > 200)
        assertTrue("dark paper becomes light", gray(20, 50) > 200)
        assertTrue("ink stays dark", gray(480, 302) < 60)
    }

    @Test
    fun cropBoxStaysInsideImage() {
        val box = androidx.compose.ui.geometry.Rect(0.1f, 0.1f, 0.9f, 0.9f)
        val moved = com.bhashalens.app.ui.moveBox(box, 4, 0.5f, -0.5f)
        assertEquals(1f, moved.right, 0.0001f)
        assertEquals(0f, moved.top, 0.0001f)
        val corner = com.bhashalens.app.ui.moveBox(box, 0, 0.95f, 0f)
        assertTrue(corner.left < corner.right)
    }
}
