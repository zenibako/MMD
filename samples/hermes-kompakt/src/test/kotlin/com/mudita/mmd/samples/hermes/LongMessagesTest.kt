package com.mudita.mmd.samples.hermes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LongMessagesTest {
    private fun para(n: Int, len: Int) = ("P$n " + "word ".repeat(len / 5)).trim()

    @Test fun shortMessagesStayWhole() {
        assertEquals(MessagePreview("Short reply.", false), messagePreview("Short reply.", 100))
    }

    @Test fun cutsOnlyAtParagraphBreaks() {
        val text = listOf(para(1, 40), para(2, 40), para(3, 40)).joinToString("\n\n")
        val p = messagePreview(text, 100)
        assertTrue(p.truncated)
        assertEquals(listOf(para(1, 40), para(2, 40)).joinToString("\n\n"), p.text)
    }

    @Test fun aFirstParagraphJustOverTheLimitIsCutToo() {
        val text = para(1, 120) + "\n\n" + para(2, 10)
        val p = messagePreview(text, 100)
        assertTrue(p.truncated)
        assertTrue(p.text.endsWith("…"))
        assertTrue(p.text.length <= 101)
    }

    @Test fun anyReplyOverTheLimitIsCut() {
        val one = "word ".repeat(130).trim() // one paragraph, ~650 characters
        val p = messagePreview(one)
        assertTrue(p.truncated)
        assertTrue(displayWeight(p.text, 30) <= PREVIEW_CHARS)
    }

    @Test fun listsAreCutBetweenItems() {
        val list = (1..30).joinToString("\n") { "- item $it" }
        val p = messagePreview("Intro.\n\n$list")
        assertTrue(p.truncated)
        val shown = p.text.lines()
        assertEquals("Intro.", shown.first())
        assertTrue(shown.drop(2).all { Regex("- item \\d+").matches(it) })
        assertTrue(shown.size in 10..PREVIEW_LINES)
    }

    @Test fun codeBlocksAfterTheStartAreNotSplit() {
        val code = "```\n" + (1..30).joinToString("\n") { "line $it" } + "\n```"
        val p = messagePreview("Intro.\n\n$code")
        assertEquals(MessagePreview("Intro.", true), p)
    }

    @Test fun aHugeFirstParagraphIsCutAtASentenceOrWord() {
        val text = "First sentence here. " + "word ".repeat(100)
        val p = messagePreview(text, 100)
        assertTrue(p.text.endsWith("…"))
        assertTrue(p.text.length <= 101)
        assertTrue(p.truncated)
    }

    @Test fun codeBlocksStayWholeParagraphs() {
        assertEquals(listOf("Intro.", "```\na\n\nb\n```", "End."), splitParagraphs("Intro.\n\n```\na\n\nb\n```\n\nEnd."))
    }

    @Test fun pagesStartWithAWholeParagraph() {
        assertTrue(pageStartFor(offsetPx = -40, sizePx = 200, viewportPx = 600))
        assertFalse(pageStartFor(offsetPx = 0, sizePx = 200, viewportPx = 600))
        assertFalse(pageStartFor(offsetPx = -40, sizePx = 900, viewportPx = 600)) // taller than a page
    }

    @Test fun budgetShrinksWithLargerText() {
        assertEquals(PREVIEW_CHARS, previewBudget(1f))
        assertTrue(previewBudget(1.33f) < PREVIEW_CHARS)
    }

    @Test fun aLongListOfShortLinesGetsReadMore() {
        // 30 items of ~10 characters: 330 characters, but 30 lines, far over 18.
        val list = (1..30).joinToString("\n") { "- item $it" }
        val text = "Here are the steps:\n\n$list"
        val p = messagePreview(text)
        assertTrue(p.truncated)
        assertTrue(p.text.startsWith("Here are the steps:"))
        assertTrue(p.text.lines().size <= PREVIEW_LINES)
    }

    @Test fun aTallOnlyParagraphIsCutAtALine() {
        val list = (1..40).joinToString("\n") { "- item $it" }
        val p = messagePreview(list)
        assertTrue(p.truncated)
        assertTrue(p.text.startsWith("- item 1\n- item 2"))
        assertTrue(p.text.lines().last().matches(Regex("- item \\d+")))
        assertTrue(p.text.lines().size <= PREVIEW_LINES)
    }

    @Test fun aFewShortLinesStayWhole() {
        val text = (1..10).joinToString("\n") { "- item $it" }
        assertEquals(MessagePreview(text, false), messagePreview(text))
    }

    @Test fun weightChargesAWholeLinePerLine() {
        assertEquals(60, displayWeight("a\nb", 30))
        assertEquals(60, displayWeight("x".repeat(31), 30))
    }
}
