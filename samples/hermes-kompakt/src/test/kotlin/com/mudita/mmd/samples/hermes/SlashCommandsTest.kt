package com.mudita.mmd.samples.hermes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SlashCommandsTest {
    @Test fun parsesKnownCommands() {
        assertEquals(SlashInput(SlashCommand.TITLE, "Trip plans"), parseSlash(" /title Trip plans "))
        assertEquals(SlashInput(SlashCommand.MODEL, ""), parseSlash("/MODEL"))
        assertNull(parseSlash("/unknown thing"))
        assertNull(parseSlash("not a /command"))
    }

    @Test fun suggestsWhileTypingTheWord() {
        assertEquals("ti", slashQuery("/ti", 3))
        assertNull(slashQuery("/title x", 8))
        assertNull(slashQuery("hi /t", 5))
        assertEquals(listOf("pin"), slashSuggestions("pi").map { it.handle })
        assertEquals(SlashCommand.entries.size, slashSuggestions("").size)
    }

    @Test fun completesTheWord() {
        assertEquals("/title " to 7, applySlash("/ti", 3, "title"))
    }

    @Test fun shortcutBarHasSlash() {
        assertEquals(listOf("/", "Yes", "No", "Continue"), shortcutsFor(false))
        assertEquals(listOf("@", "/", "Yes", "No", "Continue"), shortcutsFor(true))
        assertEquals("/hello" to 1, insertShortcut("hello", 5, "/"))
    }
}

class ShortcutFitTest {
    @Test fun leavesOutWhatDoesntFit() {
        assertEquals(3, fittingCount(listOf(48, 48, 68, 58, 120), 8, 240))
        assertEquals(5, fittingCount(listOf(48, 48, 68, 58, 120), 8, 400))
        assertEquals(0, fittingCount(listOf(500), 8, 400))
    }
}

class SlashRowsTest {
    @Test fun moreRowWhenTheyDontFit() {
        val all = slashSuggestions("")
        val rows = slashRowsToShow(all, 4)
        assertEquals(4, rows.size)
        assertEquals(MORE_COMMANDS, rows.last().handle)
        assertEquals(slashSuggestions("ti"), slashRowsToShow(slashSuggestions("ti"), 4))
    }
}
