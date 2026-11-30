package com.mudita.mmd.samples.hermes

import org.junit.Assert.assertEquals
import org.junit.Test

class ShortcutTest {
    @Test fun barHasMentionOnlyWhereMentionsRoute() {
        assertEquals(listOf("Yes", "No", "Continue"), shortcutsFor(false))
        assertEquals(listOf("@", "Yes", "No", "Continue"), shortcutsFor(true))
    }

    @Test fun insertsWithSpacing() {
        assertEquals("Yes " to 4, insertShortcut("", 0, "Yes"))
        assertEquals("Ok, Continue " to 13, insertShortcut("Ok,", 3, "Continue"))
        assertEquals("Ask @" to 5, insertShortcut("Ask", 3, "@"))
        assertEquals("No thanks" to 3, insertShortcut(" thanks", 0, "No"))
    }
}

class HardwareStartTest {
    @Test fun printableKeysStartTheMessage() {
        assertEquals('h', startsMessage('h'.code))
        assertEquals('@', startsMessage('@'.code))
        assertEquals(null, startsMessage(0)) // arrows, function keys
        assertEquals(null, startsMessage('\n'.code))
        assertEquals("Draft h" to 7, appendTyped("Draft ", 'h'))
    }

    @Test fun topOfMessageOnlyWhenItsStartIsOffScreen() {
        assertEquals(false, showTopOfMessage(0, 64))
        assertEquals(true, showTopOfMessage(300, 64))
    }
}
