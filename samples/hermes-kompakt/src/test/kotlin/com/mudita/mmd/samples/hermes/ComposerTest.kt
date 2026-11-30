package com.mudita.mmd.samples.hermes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EnterKeyTest {
    @Test fun aTypedLineBreakSends() {
        assertTrue(typedEnter("Hello", "Hello\n", 6))
        assertTrue(typedEnter("Hello world", "Hello\n world", 6))
    }

    @Test fun pastedTextAndOtherEditsDont() {
        assertFalse(typedEnter("Hello", "Hello\nthere", 11))
        assertFalse(typedEnter("Hello", "Hellos", 6))
        assertFalse(typedEnter("", "", 0))
    }
}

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
