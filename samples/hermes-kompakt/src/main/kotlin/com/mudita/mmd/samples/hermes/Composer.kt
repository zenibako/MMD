package com.mudita.mmd.samples.hermes

/** The quick replies in the shortcut bar above the message field. */
val DEFAULT_SHORTCUTS = listOf("Yes", "No", "Continue")

/** The shortcut bar's buttons: the quick replies (fitted to the last reply), plus "@" where mentions route. */
fun shortcutsFor(mentionChat: Boolean, suggested: List<String> = emptyList()): List<String> =
    (if (mentionChat) listOf("@", "/") else listOf("/")) + quickReplies(suggested)

/**
 * [text] with [shortcut] inserted at [cursor] and the new cursor: "@" goes in as typed (it opens
 * the mention suggestions); a word joins with one space either side as needed, so it can start
 * or continue a message.
 */
fun insertShortcut(text: String, cursor: Int, shortcut: String): Pair<String, Int> {
    val at = cursor.coerceIn(0, text.length)
    val before = text.substring(0, at)
    val after = text.substring(at)
    val lead = if (before.isNotEmpty() && !before.last().isWhitespace()) " " else ""
    if (shortcut == "@") return before + lead + "@" + after to at + lead.length + 1
    // A command goes at the start of the message.
    if (shortcut == "/") return "/" + text.trimStart() to 1
    // Reuse a space that already follows, so the cursor lands after it either way.
    val insert = lead + shortcut + if (after.startsWith(" ")) "" else " "
    return before + insert + after to at + lead.length + shortcut.length + 1
}

/**
 * Hardware keys typed while the message field isn't focused. The open chat sets
 * [startTyping]; MainActivity passes it each printable key (or null for Enter) and drops the
 * key when it returns true.
 */
object HardwareKeys {
    var startTyping: ((Char?) -> Boolean)? = null
}

/** The draft after a key typed to start the message: [ch] appended, cursor at the end. */
fun appendTyped(text: String, ch: Char): Pair<String, Int> = (text + ch).let { it to it.length }

/** The character a hardware key types, if it's one that should start a message. */
fun startsMessage(unicodeChar: Int): Char? =
    unicodeChar.takeIf { it > 0 }?.toChar()?.takeIf { !it.isISOControl() }

/**
 * Volume up/down page the scrollable view on top: the reader over a chat, else the chat, else
 * the session list. Each registers while shown; the most recent one gets the keys.
 */
object VolumePaging {
    private val pagers = mutableListOf<(Int) -> Unit>()

    fun push(pager: (Int) -> Unit) {
        pagers += pager
    }

    fun remove(pager: (Int) -> Unit) {
        pagers.remove(pager)
    }

    fun hasPager(): Boolean = pagers.isNotEmpty()

    /** Pages the top view by [direction] (-1 up, 1 down); false when nothing pages, so the volume changes. */
    fun page(direction: Int): Boolean {
        val top = pagers.lastOrNull() ?: return false
        top(direction)
        return true
    }
}

/** How many buttons of [widths] fit in [max] px, left to right with [gap] between them. */
fun fittingCount(widths: List<Int>, gap: Int, max: Int): Int {
    var used = 0
    widths.forEachIndexed { i, w ->
        val next = used + (if (i == 0) 0 else gap) + w
        if (next > max) return i
        used = next
    }
    return widths.size
}
