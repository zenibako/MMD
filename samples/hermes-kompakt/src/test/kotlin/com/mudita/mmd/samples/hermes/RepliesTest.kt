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
