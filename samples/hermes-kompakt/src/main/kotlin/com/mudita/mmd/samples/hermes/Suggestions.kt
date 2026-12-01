package com.mudita.mmd.samples.hermes

/**
 * The shortcut bar's quick replies follow the agent's last reply:
 * - it ends by offering numbered (or lettered) options → their numbers, "1", "2", …;
 * - it ends with a question → Yes, No;
 * - the last turn failed → Retry (which retries it, as the failure line's button does);
 * - otherwise → Continue.
 * Hermes sends no reply suggestions of its own, and its clarify questions aren't listed by
 * `GET /api/sessions/{id}/prompts` (that route lists terminal-command approvals only), so
 * these come from the reply's text, with no extra model call.
 */

/** At most this many option numbers; the bar also leaves out what doesn't fit its width. */
const val MAX_SUGGESTIONS = 5

/** The quick reply that retries a failed turn instead of typing. */
const val RETRY_SHORTCUT = "Retry"

private val OPTION_LINE = Regex("""^\s*(?:[-*]\s+)?(?:\*\*)?(\d{1,2}|[A-Da-d])[.)](?:\*\*)?\s+\S""")
private val ASKS = Regex("""\b(which|choose|pick|select|options?|prefer)\b""", RegexOption.IGNORE_CASE)

/** The quick replies for the agent's [reply], or Retry when the turn [failed]. */
fun quickReplies(reply: String?, failed: Boolean = false): List<String> {
    if (failed) return listOf(RETRY_SHORTCUT)
    val text = reply?.trim().orEmpty()
    if (text.isEmpty()) return DEFAULT_SHORTCUTS
    optionNumbers(text)?.let { return it }
    if (endsWithQuestion(text)) return listOf("Yes", "No")
    return listOf("Continue")
}

/**
 * The options a reply ends with: a run of two or more numbered or lettered lines in its last
 * two blocks, when it asks something (a "?" anywhere, or "which", "choose", "options"… near
 * the list). Their numbers (or letters), in order.
 */
private fun optionNumbers(text: String): List<String>? {
    val tail = splitParagraphs(text).takeLast(2).joinToString("\n").lines()
    val marks = tail.mapNotNull { OPTION_LINE.find(it)?.groupValues?.get(1) }
    if (marks.size < 2) return null
    if (!text.contains('?') && !ASKS.containsMatchIn(tail.joinToString(" "))) return null
    return marks.distinct().take(MAX_SUGGESTIONS)
}

/** Whether the reply's last line (markdown marks removed) ends in "?". */
private fun endsWithQuestion(text: String): Boolean =
    text.lines().lastOrNull { it.isNotBlank() }?.replace(Regex("""[*_`>#)\]]"""), "")?.trim()?.endsWith("?") == true
