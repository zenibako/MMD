package com.mudita.mmd.samples.hermes

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ActivityTest {
    @Test fun thinkingUsesHermesVerbs() {
        assertEquals("Pondering…", thinkingLine("pondering"))
        assertTrue(THINKING_VERBS.contains(nextThinkingVerb(null)))
        repeat(20) { assertNotEquals("musing", nextThinkingVerb("musing")) }
    }

    @Test fun toolsReadAsHermesPhrasesThem() {
        assertEquals("Running ls -la…", toolLine("terminal", "ls -la"))
        assertEquals("Searching the web for kompakt e ink…", toolLine("web_search", "kompakt e ink"))
        assertEquals("Searching past sessions…", toolLine("session_search", "trains"))
        assertEquals("Updating memory…", toolLine("memory", ""))
        assertEquals("Using obsidian_read: Daily.md…", toolLine("obsidian_read", "Daily.md"))
        assertEquals("Using kanban…", toolLine("kanban", " "))
        assertNull(toolLine("_thinking", "x"))
    }

    @Test fun longPreviewsAreCut() {
        val line = toolLine("terminal", "echo " + "x ".repeat(80))!!
        assertTrue(line.length <= "Running ".length + ACTIVITY_PREVIEW_CHARS + 2)
    }

    @Test fun commentaryIsOneLine() {
        assertEquals("Let me check the logs first.", commentaryLine("Let me check\nthe logs first."))
        assertNull(commentaryLine("  "))
    }
}

class ActivityEventsTest {
    private fun accept(event: String, json: String) = StreamAssembler().accept(event, JSONObject(json))

    @Test fun toolStartsCarryTheirPreview() =
        assertEquals(listOf(ChatEvent.Tool("terminal", "started", "ls -la")), accept("tool.started", """{"tool_name":"terminal","preview":"ls -la"}"""))

    @Test fun reasoningProgressIsAThinkingRound() {
        assertEquals(listOf(ChatEvent.Reasoned), accept("tool.progress", """{"tool_name":"_thinking","delta":"hmm"}"""))
        assertEquals(emptyList<ChatEvent>(), accept("tool.progress", """{"tool_name":"terminal"}"""))
    }

    @Test fun commentaryAndQueueing() {
        assertEquals(listOf(ChatEvent.Commentary("Checking.")), accept("assistant.commentary", """{"text":"Checking."}"""))
        assertEquals(emptyList<ChatEvent>(), accept("assistant.commentary", """{"text":" "}"""))
        assertEquals(listOf(ChatEvent.Queued), accept("run.queued", """{"status":"queued"}"""))
    }
}
