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

}

class VolumePagingTest {
    @Test fun theTopViewGetsTheKeys() {
        val got = mutableListOf<String>()
        val list: (Int) -> Unit = { got += "list $it" }
        val reader: (Int) -> Unit = { got += "reader $it" }
        VolumePaging.push(list)
        VolumePaging.push(reader)
        assertEquals(true, VolumePaging.page(1))
        VolumePaging.remove(reader)
        VolumePaging.page(-1)
        VolumePaging.remove(list)
        assertEquals(false, VolumePaging.page(1))
        assertEquals(listOf("reader 1", "list -1"), got)
    }
}
