package com.mudita.mmd.samples.hermes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The collapsed cross-agent row: the thread shows who wrote in, and the exchange itself is one
 * tap away. These cover the parsing that decides a row is an exchange, and the two labels the
 * row draws, because those are what a change here would break.
 */
class AgentExchangeRowTest {
    @Test fun theCollapsedRowNamesTheSenderAndNotTheBody() {
        assertEquals("Message from System Admin", agentExchangeHeader("System Admin"))
    }

    @Test fun theActionSaysWhatTheTapDoes() {
        assertEquals("View conversation", agentExchangeAction(false))
        assertEquals("Hide conversation", agentExchangeAction(true))
    }

    @Test fun aStampedDeliveryBecomesOneAgentRow() {
        val rows = historyEntries("user", "Message from 🤖 Lead Dev (@lead-dev): line one\nline two", 7L)
        assertEquals(1, rows.size)
        val m = rows.single()
        assertEquals(AGENT_ROLE, m.role)
        assertEquals("Lead Dev", m.sender)
        assertEquals("lead-dev", m.senderHandle)
        assertEquals("line one\nline two", m.text)
        assertEquals(MessageKind.CONVERSATION, m.kind)
    }

    @Test fun aLookalikeYouTypedStaysYourOwnMessage() {
        // No 🤖 stamp and no (@handle): Hermes never wrote this, so it must not fold.
        val m = historyEntries("user", "Message from Lead Dev: not a delivery", 7L).single()
        assertEquals("user", m.role)
        assertNull(m.sender)
    }

    @Test fun twoExchangesFromOneAgentStayTwoRows() {
        val first = historyEntries("user", "Message from 🤖 Lead Dev (@lead-dev): first", 1L).single()
        val second = historyEntries("user", "Message from 🤖 Lead Dev (@lead-dev): second", 2L).single()
        assertEquals("first", first.text)
        assertEquals("second", second.text)
        assertEquals(first.sender, second.sender)
    }

    @Test fun aRelayedReplyIsAnExchangeEvenWithoutItsRequest() {
        // Only the reply is in the session: the row still reads, and nothing is invented.
        val content = "[IMPORTANT: Background process p completed (exit code 0).\n" +
            "Command: py bot_mode_dm.py --run-delivery query-file /tmp/x -p system-admin chat\n" +
            "Output:\nDone.]"
        val m = parseAgentReply(content)!!
        assertEquals("System Admin", m.sender)
        assertEquals("Done.", m.text)
    }

    @Test fun aDeliveryPrintsJsonAndOnlyItsReplyIsShown() {
        // What bot_mode_dm.py --run-delivery actually prints, as delivered in this session.
        val content = "[IMPORTANT: Background process proc_1 completed normally (exit code 0).\n" +
            "Command: py bot_mode_dm.py --run-delivery --author '{\"id\":\"bot:lead-dev\"}' query-file /tmp/x " +
            "--profile-home /home/hermes/.hermes/profiles/system-admin hermes -p system-admin\n" +
            "Output:\n" +
            "{\"reply\": \"All green.\\nNothing to do.\", \"status\": \"settled\", \"delivery_id\": \"abc123\"}\n" +
            "]"
        val m = parseAgentReply(content)!!
        assertEquals("System Admin", m.sender)
        assertEquals("All green.\nNothing to do.", m.text)
    }

    @Test fun jsonWithoutAReplyOrMalformedJsonIsShownAsItArrived() {
        val noReply = "{\"status\": \"settled\", \"delivery_id\": \"abc123\"}"
        assertEquals(noReply, agentReplyBody(noReply))
        assertEquals("{not json", agentReplyBody("{not json"))
        assertEquals("plain text", agentReplyBody("plain text"))
    }

    @Test fun malformedStampsAreNotExchanges() {
        assertNull(parseStampedMessage("Message from 🤖 : no name"))
        assertNull(parseStampedMessage("Message from 🤖 Lead Dev: no handle"))
        assertNull(parseStampedMessage("Message from Lead Dev (@lead-dev): no robot"))
    }

    @Test fun anInternalNotificationStaysHiddenEvenWhenStamped() {
        val m = historyEntries(
            "user",
            "Message from 🤖 Lead Dev (@lead-dev): x",
            1L,
            displayKind = "internal_notification",
        ).single()
        assertEquals(MessageKind.SYSTEM, m.kind)
    }
}
