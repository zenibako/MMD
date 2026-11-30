package com.mudita.mmd.samples.hermes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class ScreenStateTest {
    @Test fun screensRoundTrip() {
        assertEquals(Screen.Settings, restoreScreen(listOf("settings")))
        assertEquals(Screen.Sessions, restoreScreen(listOf("sessions")))
        assertEquals(Screen.Chat("api_1", "Title", "lead-dev", "api_server", "42"), restoreScreen(listOf("chat", "api_1", "Title", "lead-dev", "api_server", "42")))
        assertEquals(Screen.Chat("api_1", "", "", "", null), restoreScreen(listOf("chat", "api_1", "", "", "", "")))
    }

    @Test fun unreadableStateIsTheList() {
        assertEquals(Screen.Sessions, restoreScreen(emptyList()))
        assertEquals(Screen.Sessions, restoreScreen(listOf("chat", "api_1")))
    }

    @Test fun theSameLinkTwiceIsTwoEvents() {
        val link = ChatLink("lead-dev", "api_1")
        assertNotEquals(PendingLink(link, token = 1), PendingLink(link, token = 2))
    }
}

class RotationLayoutTest {
    @Test fun modelListShrinksSideways() {
        assertEquals(232, modelListCap(564)) // upright Kompakt
        assertEquals(124, modelListCap(324)) // sideways
        assertEquals(112, modelListCap(200))
    }
}

class PromptsFailureTest {
    @Test fun onlyNotOfferedIsPermanent() {
        assertEquals(PromptsResult.Unsupported, promptsFailure(403, "session_prompts_disabled"))
        assertEquals(PromptsResult.Unsupported, promptsFailure(404, null))
        assertEquals(PromptsResult.Failed, promptsFailure(404, "not_found"))
        assertEquals(PromptsResult.Failed, promptsFailure(502, null))
        assertEquals(PromptsResult.Failed, promptsFailure(403, "permission_denied"))
    }
}
