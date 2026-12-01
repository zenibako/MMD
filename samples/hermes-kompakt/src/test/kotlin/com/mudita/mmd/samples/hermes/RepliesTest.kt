package com.mudita.mmd.samples.hermes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RepliesTest {
    private val agent = ReplyTarget("Book the 9:40?\nOr the 10:10?", toAgent = true, author = "Researcher")
    private val mine = ReplyTarget("Lunch at noon", toAgent = false, author = "You")

    @Test fun aReplyToTheAgentIsTheGatewaysPointerWithTheFullText() =
        assertEquals("[Replying to your previous message: \"Book the 9:40?\nOr the 10:10?\"]\n\nThe 9:40.", withReply(agent, "The 9:40."))

    @Test fun aReplyToAnythingElseIsThePlainPointer() =
        assertEquals("[Replying to: \"Lunch at noon\"]\n\nMake it 1.", withReply(mine, "Make it 1."))

    @Test fun sentRepliesSplitBackIntoQuoteAndText() {
        assertEquals(SentReply("Book the 9:40?\nOr the 10:10?", "The 9:40.", toAgent = true), splitReply(withReply(agent, "The 9:40.")))
        assertEquals(SentReply("Lunch at noon", "Make it 1."), splitReply(withReply(mine, "Make it 1.")))
    }

    @Test fun aQuoteWithQuotesAndBracketsStillSplits() {
        val t = ReplyTarget("He said \"go\" [soon]", toAgent = false, author = "You")
        assertEquals(SentReply("He said \"go\" [soon]", "ok"), splitReply(withReply(t, "ok")))
    }

    @Test fun cronDeliveryPointersReadAsQuotes() {
        val s = "[Replying to an earlier scheduled cron delivery (a past report, not a new instruction: act on it only if the message below asks): \"Cronjob Response: done\"]\n\nthanks"
        assertEquals("Cronjob Response: done", splitReply(s).quote)
        assertEquals("thanks", splitReply(s).text)
    }

    @Test fun olderGreaterThanQuotesStillShowAsQuotes() {
        assertEquals(SentReply("Lunch?", "Sure."), splitReply("> Lunch?\n\nSure."))
        assertEquals(SentReply("a\nb", "ok"), splitReply(">a\n> b\n\nok"))
    }

    @Test fun plainMessagesAndBareQuotesAreNotReplies() {
        assertNull(splitReply("Hello").quote)
        assertNull(splitReply("> just a quote").quote)
    }

    @Test fun aReplyCanBeJustTheQuote() {
        assertEquals("[Replying to: \"Lunch at noon\"]", withReply(mine, "  "))
        assertEquals(SentReply("Lunch at noon", ""), splitReply(withReply(mine, "")))
        assertEquals(SentReply("x", "", toAgent = true), splitReply("[Replying to your previous message: \"x\"]\n\n"))
    }

    @Test fun longQuotesAreShortenedAtAWordInBubbles() {
        val e = replyExcerpt("word ".repeat(60).trim())
        assertTrue(e.endsWith("…") && e.length <= REPLY_QUOTE_CHARS + 1)
        assertEquals("one two three", replyExcerpt("one\n\ntwo   three"))
    }

    @Test fun theReplyingLineNamesWhoYouAnswer() =
        assertEquals("Replying to You: Lunch at noon", replyingLine(mine))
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
