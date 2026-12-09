package com.mudita.mmd.samples.hermes

import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class SessionEditTest {
    private val target = UndoTarget(21, 6, 2)
    private val edit = SessionEdit.begin(ChatMessage("user", "original", id = "21"), target)

    @Test fun snapshotMustMatchTheSelectedPersistedUserRow() {
        for (message in listOf(ChatMessage("user", "original"), ChatMessage("user", "original", id = "22"),
            ChatMessage("assistant", "original", id = "21"))) {
            assertTrue(runCatching { SessionEdit.begin(message, target) }.isFailure)
        }
        assertEquals(target, UndoTarget.parse(JSONObject(edit.encode())))
        assertEquals(edit, SessionEdit.decode(edit.encode()))
    }

    @Test fun successfulEditRewindsOnceAndPersistsBeforeSending() = runBlocking {
        val calls = mutableListOf<String>()
        edit.dispatch("replacement", { assertEquals(edit, it); calls.add("rewind") },
            { assertEquals("replacement", it.submitted); calls.add("save") },
            { assertFalse(it.canSubmit); calls.add("send") })
        assertEquals(listOf("rewind", "save", "send"), calls)
    }

    @Test fun staleOrLostUndoResponseNeverDispatchesAndRetryUsesSameSnapshot() = runBlocking {
        val restored = SessionEdit.decode(edit.encode())
        assertEquals(edit.undoBody().toString(), restored.undoBody().toString())
        for (error in listOf(HermesApiException(409, "stale"), java.io.IOException("lost response"))) {
            val result = runCatching {
                restored.dispatch("replacement", { throw error }, { fail("saved before rewind succeeded") }, { fail("sent after failure") })
            }
            assertSame(error, result.exceptionOrNull())
        }
    }

    @Test fun lostReplacementResponseSurvivesRestartAndCannotDispatchTwice() = runBlocking {
        var persisted = edit.encode()
        val lost = runCatching {
            edit.dispatch("replacement", {}, { persisted = it.encode() }, { throw java.io.IOException("connection closed") })
        }
        assertTrue(lost.isFailure)
        val restored = SessionEdit.decode(persisted)
        assertEquals("replacement", restored.submitted)
        assertTrue(runCatching { restored.dispatch("replacement", { fail() }, { fail() }, { fail() }) }.exceptionOrNull() is IllegalStateException)
        assertFalse(ChatEvent.Started.confirmsReplacement())
        assertFalse(ChatEvent.Failed("timeout", connectionLost = true).confirmsReplacement())
        assertTrue(ChatEvent.Done("received").confirmsReplacement())
    }
}
