package com.mudita.mmd.samples.hermes

/**
 * Enter sends: whether [new] is [old] with one line break typed at the cursor (the on-screen
 * keyboard's Enter key in a multi-line field). Pasted text with line breaks doesn't count.
 */
fun typedEnter(old: String, new: String, cursor: Int): Boolean =
    new.length == old.length + 1 && cursor in 1..new.length && new[cursor - 1] == '\n' &&
        new.removeRange(cursor - 1, cursor) == old

/** The quick replies in the shortcut bar above the message field. */
val DEFAULT_SHORTCUTS = listOf("Yes", "No", "Continue")

/** The shortcut bar's buttons: the quick replies, plus "@" where mentions route. */
fun shortcutsFor(mentionChat: Boolean): List<String> = if (mentionChat) listOf("@") + DEFAULT_SHORTCUTS else DEFAULT_SHORTCUTS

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
    // Reuse a space that already follows, so the cursor lands after it either way.
    val insert = lead + shortcut + if (after.startsWith(" ")) "" else " "
    return before + insert + after to at + lead.length + shortcut.length + 1
}
