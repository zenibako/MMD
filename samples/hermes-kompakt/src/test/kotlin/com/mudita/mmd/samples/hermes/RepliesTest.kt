package com.mudita.mmd.samples.hermes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ContextBlocksTest {
    private val wire = "Yes, that one.\n\n**Context 1:**\n<!-- hermes-selected-context -->\n> Book the 9:40?\n> Or the 10:10?"

    @Test fun blocksGoAfterYourTextInTheWebUiFormat() =
        assertEquals(wire, withContextBlocks("Yes, that one.", listOf(ContextBlock("Context 1", "Book the 9:40?\nOr the 10:10?"))))

    @Test fun aSelectionOnlyReplyIsJustTheBlocks() =
        assertEquals("**Context 1:**\n$CONTEXT_MARKER\n> a\n\n**Context 2:**\n$CONTEXT_MARKER\n> b",
            withContextBlocks("  ", listOf(ContextBlock("Context 1", "a"), ContextBlock("Context 2", "b"))))

    @Test fun noBlocksLeavesTheTextAlone() = assertEquals("hi", withContextBlocks("hi", emptyList()))

    @Test fun sentMessagesSplitBackIntoTextAndBlocks() =
        assertEquals("Yes, that one." to listOf(ContextBlock("Context 1", "Book the 9:40?\nOr the 10:10?")), splitContextBlocks(wire))

    @Test fun renamedBlocksAndBlocksAloneParse() {
        val (text, blocks) = splitContextBlocks("**Budget:**\n$CONTEXT_MARKER\n> 4,200")
        assertEquals("", text)
        assertEquals(listOf(ContextBlock("Budget", "4,200")), blocks)
    }

    @Test fun boldLinesWithoutTheMarkerStayText() =
        assertEquals("**Note:**\n> plain quote" to emptyList<ContextBlock>(), splitContextBlocks("**Note:**\n> plain quote"))

    @Test fun theEarlierLeadingQuoteReadsAsOneBlock() =
        assertEquals("Sure." to listOf(ContextBlock("Reply", "Lunch?")), splitContextBlocks("> Lunch?\n\nSure."))

    @Test fun blocksAreNumberedFromOne() {
        assertEquals("Context 1", nextContextName(emptyList()))
        assertEquals("Context 2", nextContextName(listOf(ContextBlock("Context 1", "x"))))
    }

    @Test fun quotesNormalizeLineEndsAndBlankRuns() = assertEquals("> a\n> \n> b", quoteLines("a\r\n\n\n\nb"))

    @Test fun refineQuotesTheSelectionThenAsks() {
        assertEquals("> the plan\n\nRefine instruction: " to 32, refineDraft("", "the plan"))
        val (text, _) = refineDraft("First:", "x")
        assertEquals("First:\n\n> x\n\nRefine instruction: ", text)
    }

    @Test fun excerptsAreShortAtAWord() {
        val e = replyExcerpt("word ".repeat(60).trim())
        assertTrue(e.endsWith("…") && e.length <= REPLY_QUOTE_CHARS + 1)
        assertEquals("one two three", replyExcerpt("one\n\ntwo   three"))
    }

    @Test fun theComposerLineNamesTheBlock() =
        assertEquals("Context 1: Book the 9:40?", contextBlockLine(ContextBlock("Context 1", "Book the 9:40?")))
}

class ReaderSelectionTest {
    @Test fun theMenuSitsAboveTheSelectionInsideTheWindow() {
        val window = androidx.compose.ui.unit.IntSize(480, 800)
        val menu = androidx.compose.ui.unit.IntSize(300, 60)
        val sel = androidx.compose.ui.geometry.Rect(100f, 400f, 200f, 440f)
        assertEquals(androidx.compose.ui.unit.IntOffset(0, 332), menuPosition(sel, window, menu))
        val top = androidx.compose.ui.geometry.Rect(300f, 20f, 460f, 60f)
        assertEquals(androidx.compose.ui.unit.IntOffset(180, 68), menuPosition(top, window, menu))
    }
}
