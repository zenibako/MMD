package com.mudita.mmd.samples.hermes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PollBackoffTest {
    @Test fun oftenWhileActiveRarelyWhenQuiet() {
        assertEquals(POLL_ACTIVE_MS, pollDelayMs(0))
        assertEquals(POLL_ACTIVE_MS, pollDelayMs(QUIET_AFTER_MS - 1))
        assertEquals(POLL_QUIET_MS, pollDelayMs(QUIET_AFTER_MS))
    }

    @Test fun remoteLineTimesOut() {
        assertEquals("Working in another window…", remoteActivityLine(true, 0))
        assertNull(remoteActivityLine(true, REMOTE_ACTIVITY_TIMEOUT_MS))
        assertNull(remoteActivityLine(false, 0))
    }
}

class MergeLatestTest {
    private fun m(id: String?, role: String = "assistant", text: String = id ?: "local", kind: MessageKind = MessageKind.CONVERSATION) =
        ChatMessage(role, text, 1L, kind, id = id)

    @Test fun appendsNewRowsAfterTheSharedOne() {
        val existing = listOf(m("1"), m("2"), m("3"))
        val page = listOf(m("2"), m("3"), m("4"), m("5"))
        assertEquals(listOf("1", "2", "3", "4", "5"), mergeLatest(existing, page)!!.map { it.id })
    }

    @Test fun replacesRowsTheAppAddedItself() {
        val existing = listOf(m("1"), m(null, "user", "hi"), m(null, "assistant", "Used terminal", MessageKind.TOOL_CALL))
        val page = listOf(m("1"), m("2", "user", "hi"), m("3"))
        assertEquals(listOf("1", "2", "3"), mergeLatest(existing, page)!!.map { it.id })
    }

    @Test fun keepsBothHalvesOfOneRow() {
        // One assistant row becomes its text and a tool-call line with the same id.
        val existing = listOf(m("1"), m("2"), m("2", text = "Called terminal", kind = MessageKind.TOOL_CALL))
        val page = listOf(m("2"), m("2", text = "Called terminal", kind = MessageKind.TOOL_CALL), m("3"))
        assertEquals(listOf("1", "2", "2", "3"), mergeLatest(existing, page)!!.map { it.id })
    }

    @Test fun noOverlapMeansReload() {
        assertNull(mergeLatest(listOf(m("1")), listOf(m("9"), m("10"))))
        assertNull(mergeLatest(listOf(m("1")), emptyList()))
    }

    @Test fun turnEndsOnAnAnswer() {
        assertTrue(endsTurn(m("1")))
        assertFalse(endsTurn(m("1", "user")))
        assertFalse(endsTurn(m("1", kind = MessageKind.TOOL_CALL)))
        assertFalse(endsTurn(null))
    }
}

class NewBelowTest {
    @Test fun onlyGrowthPastWhatWasSeen() {
        assertFalse(hasNewBelow(followBottom = false, previousRows = 0, rows = 40, liveGrew = false)) // first load / restore
        assertTrue(hasNewBelow(followBottom = false, previousRows = 40, rows = 41, liveGrew = false))
        assertFalse(hasNewBelow(followBottom = false, previousRows = 40, rows = 38, liveGrew = false)) // rows hidden
        assertFalse(hasNewBelow(followBottom = true, previousRows = 40, rows = 41, liveGrew = false))
        assertTrue(hasNewBelow(followBottom = false, previousRows = 40, rows = 40, liveGrew = true))
    }
}
