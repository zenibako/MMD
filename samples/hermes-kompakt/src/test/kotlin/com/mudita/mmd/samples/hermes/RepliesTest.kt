package com.mudita.mmd.samples.hermes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RepliesTest {
    @Test fun aReplyQuotesTheMessageAboveYours() =
        assertEquals("> Book the 9:40 train?\n\nYes, the 9:40.", withReply("Book the 9:40 train?", "Yes, the 9:40."))

    @Test fun longMessagesAreQuotedShortAtAWord() {
        val e = replyExcerpt("word ".repeat(60).trim())
        assertTrue(e.endsWith("…"))
        assertTrue(e.length <= REPLY_QUOTE_CHARS + 1)
        assertTrue(!e.dropLast(1).endsWith(" "))
    }

    @Test fun excerptsFlattenLinesAndDropAnEarlierQuote() {
        assertEquals("one two three", replyExcerpt("one\n\ntwo   three"))
        assertEquals("Sure.", replyExcerpt("> Lunch?\n\nSure."))
    }

    @Test fun aSentReplySplitsIntoQuoteAndText() {
        assertEquals("Lunch at noon?" to "Sure.", splitReply("> Lunch at noon?\n\nSure."))
        assertEquals("a b" to "ok", splitReply(">a\n> b\n\nok"))
    }

    @Test fun plainMessagesAndBareQuotesAreNotReplies() {
        assertNull(splitReply("Hello").first)
        assertNull(splitReply("> just a quote").first)
        assertEquals("> just a quote", splitReply("> just a quote").second)
    }

    @Test fun theReplyingLineIsShort() =
        assertEquals("Replying to You: Book the 9:40 train?", replyingLine("You", "Book the 9:40 train?"))
}

class ReaderSelectionTest {
    @Test fun addToChatFillsAnEmptyField() = assertEquals("the plan" to 8, addToDraft("", 0, " the plan "))

    @Test fun addToChatGoesOnItsOwnLineAfterWhatYouTyped() =
        assertEquals("Look at:\nthe plan" to 17, addToDraft("Look at:", 8, "the plan"))

    @Test fun addToChatInTheMiddleKeepsTheRestBelow() =
        assertEquals("a\nX\nb" to 3, addToDraft("ab", 1, "X"))

    @Test fun theMenuSitsAboveTheSelectionInsideTheWindow() {
        val window = androidx.compose.ui.unit.IntSize(480, 800)
        val menu = androidx.compose.ui.unit.IntSize(300, 60)
        val sel = androidx.compose.ui.geometry.Rect(100f, 400f, 200f, 440f)
        assertEquals(androidx.compose.ui.unit.IntOffset(0, 332), menuPosition(sel, window, menu))
        // No room above: below it.
        val top = androidx.compose.ui.geometry.Rect(300f, 20f, 460f, 60f)
        assertEquals(androidx.compose.ui.unit.IntOffset(180, 68), menuPosition(top, window, menu))
    }
}
