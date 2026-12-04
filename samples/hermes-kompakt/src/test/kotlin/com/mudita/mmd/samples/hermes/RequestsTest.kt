package com.mudita.mmd.samples.hermes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RequestsTest {
    private val now = 1_800_000_000_000L
    private fun s(id: String, agoMin: Long, title: String = id) =
        SessionSummary(id = id, title = title, updated = ((now - agoMin * 60_000) / 1000.0).toString(), source = "api_server")

    private val approval = ApprovalRequest("", "p1", 7, "terminal", "rm -rf build/", listOf("once", "session", "always", "deny"), sessionId = "a")
    private val question = Clarification(ClarifyTarget("a", "p2", 7), "Which colour?", listOf("Red", "Blue"), false)

    @Test fun onlyRecentChatsAndBotChatAreScannedNewestFirst() {
        val picked = recentSessions(listOf(s("old", 300), s("a", 5), s("b", 90), s("bot", 600, BOT_CHAT_TITLE)), now)
        assertEquals(listOf("a", "b", "bot"), picked.map { it.id })
        assertEquals(2, recentSessions((1..20).map { s("x$it", it.toLong()) }, now, max = 2).size)
    }

    @Test fun promptsBecomeRequestsAndFailuresNone() {
        val found = requestsFrom("test", s("a", 1, "Trip"), PromptsResult.Pending(listOf(approval), listOf(question)))
        assertEquals(listOf("p1", "p2"), found.map { it.promptId })
        assertEquals(listOf("Needs approval", "Question"), found.map { it.label })
        assertEquals("Trip", found.first().sessionTitle)
        assertEquals(emptyList<WaitingRequest>(), requestsFrom("test", s("a", 1), PromptsResult.Failed))
        assertEquals(emptyList<WaitingRequest>(), requestsFrom("test", s("a", 1), PromptsResult.Unsupported))
    }

    @Test fun quickButtonsNeverApproveAlways() = assertEquals(listOf("once", "session"), quickApproveChoices(approval))

    @Test fun notificationWordsNameTheProfileAndTheRequest() {
        val a = WaitingRequest("lead-dev", "a", "Trip", approval = approval)
        val q = WaitingRequest("lead-dev", "a", "Trip", question = question)
        assertEquals("Lead Dev needs approval", requestTitle(a, "Lead Dev"))
        assertEquals("terminal: rm -rf build/", requestText(a))
        assertEquals("Lead Dev asks", requestTitle(q, "Lead Dev"))
        assertEquals("Which colour?", requestText(q))
    }

    @Test fun answeredLines() {
        val q = WaitingRequest("t", "a", "Trip", question = question)
        assertEquals("Answer sent.", answeredLine(q, ApprovalOutcome.Answered("Red")))
        assertEquals("Already handled.", answeredLine(q, ApprovalOutcome.AlreadyResolved))
        assertEquals("Denied terminal.", answeredLine(WaitingRequest("t", "a", "Trip", approval = approval), ApprovalOutcome.Answered("deny")))
    }

    @Test fun newMeansChangedAfterYouLeft() {
        val opened = now - 60_000
        assertTrue(isNewSince(((now) / 1000.0).toString(), opened))
        assertFalse(isNewSince(((opened + 2_000) / 1000.0).toString(), opened)) // your own last message
        assertFalse(isNewSince((now / 1000.0).toString(), null)) // never opened: no mark
        assertFalse(isNewSince("2026-12-04T10:00:00Z", opened))
    }

    @Test fun theListLineCountsRequests() {
        assertNull(waitingLine(0))
        assertEquals("1 request waiting on you ›", waitingLine(1))
        assertEquals("3 requests waiting on you ›", waitingLine(3))
    }

    @Test fun theRequestsScreenSurvivesRecreation() = assertEquals(Screen.Requests, restoreScreen(listOf("requests")))
}

class ApprovalCommandTest {
    private val prompt = org.json.JSONObject(
        """{"prompts":[{"kind":"approval","prompt_id":"p","execution_generation":3,"description":"delete in root path",
           "command":"mkdir -p /tmp/x &&\nrm -r /tmp/x","choices":["once","deny"]}]}""",
    )

    @Test fun theFullCommandIsKeptBesideTheDescription() {
        val a = parseSessionPrompts(prompt, "s").prompts.single()
        assertEquals("delete in root path", a.summary)
        assertEquals("mkdir -p /tmp/x &&\nrm -r /tmp/x", a.command)
        assertEquals("delete in root path", approvalDescription(a))
    }

    @Test fun notificationsShowTheCommandsFirstLine() {
        val a = parseSessionPrompts(prompt, "s").prompts.single()
        assertEquals("Command: mkdir -p /tmp/x &&", requestText(WaitingRequest("r", "s", "Chat", approval = a)))
    }

    @Test fun aDescriptionThatOnlyRepeatsTheCommandIsntShownTwice() {
        val a = ApprovalRequest("", "p", 1, "terminal", "ls -la", listOf("once", "deny"), command = "ls -la /tmp")
        assertNull(approvalDescription(a))
        assertEquals("ls -la", approvalDescription(a.copy(command = "")))
    }
}

class CommandLinesTest {
    @Test fun realLineBreaksAreTheLines() {
        assertEquals(listOf("mkdir -p /tmp/x &&", "rm -r /tmp/x"), commandLines("mkdir -p /tmp/x &&\nrm -r /tmp/x"))
        assertEquals(listOf("a", "", "b"), commandLines("a\r\n\r\nb\n"))
        assertEquals(listOf("one long line that the box will wrap"), commandLines("one long line that the box will wrap"))
    }
}
