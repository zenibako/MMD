package com.mudita.mmd.samples.hermes

/**
 * Quick replies that fit the agent's last message, in place of the fixed Yes / No / Continue.
 * Hermes sends no reply suggestions of its own (its API has no such field, and its clarify
 * choices only reach runs started at /v1/runs), so these are read from the reply's text, with
 * no extra model call:
 * - it ends by offering numbered or lettered options → those options ("1", "2", … or the
 *   option itself when short);
 * - it ends with a yes/no question → Yes, No (and Continue when it asks whether to go on);
 * - it was cut off, or offers to go on → Continue;
 * - otherwise the defaults.
 */

/** At most this many suggestions; the bar also leaves out what doesn't fit its width. */
const val MAX_SUGGESTIONS = 4

/** An option shorter than this is offered as itself; a longer one by its number. */
const val OPTION_LABEL_CHARS = 18

private val OPTION_LINE = Regex("""^\s*(?:[-*]\s+)?(?:\*\*)?(\d{1,2}|[A-Da-d])[.)](?:\*\*)?\s+(.+)$""")
private val YES_NO_START = Regex(
    """^(?:so,?\s+|ok(?:ay)?,?\s+|and\s+)?(?:should|shall|do|does|did|would|could|can|will|want|is|are|was|were|may|might|have|has)\b""",
    RegexOption.IGNORE_CASE,
)
private val GO_ON = Regex("""\b(continue|keep going|proceed|go ahead|carry on|next (?:step|part|one)|the rest)\b""", RegexOption.IGNORE_CASE)

/**
 * Suggestions for the agent's [reply]; [cutOff] when the turn stopped before finishing
 * (an iteration limit, an interruption). Empty means "use the defaults".
 */
fun suggestReplies(reply: String, cutOff: Boolean = false): List<String> {
    if (cutOff) return listOf("Continue")
    val text = reply.trim()
    if (text.isEmpty()) return emptyList()
    options(text)?.let { return it }
    val question = lastQuestion(text) ?: return emptyList()
    val goOn = GO_ON.containsMatchIn(question)
    return when {
        YES_NO_START.containsMatchIn(question) || question.lowercase().let { it.startsWith("want me to") || it.contains("would you like me to") } ->
            if (goOn) listOf("Yes", "No", "Continue") else listOf("Yes", "No")
        goOn -> listOf("Continue")
        else -> emptyList()
    }
}

/**
 * The options a reply ends with: a run of numbered or lettered lines in its last two blocks,
 * when the reply asks something (ends in "?" or a line like "Which…", "Choose…", "Options:").
 */
private fun options(text: String): List<String>? {
    val blocks = splitParagraphs(text)
    val tail = blocks.takeLast(2).joinToString("\n").lines()
    val items = tail.mapNotNull { OPTION_LINE.find(it) }
    if (items.size < 2) return null
    val asks = text.contains('?') ||
        Regex("""\b(which|choose|pick|select|options?|prefer)\b""", RegexOption.IGNORE_CASE).containsMatchIn(tail.joinToString(" "))
    if (!asks) return null
    return items.take(MAX_SUGGESTIONS).map { m ->
        val label = m.groupValues[2].replace("**", "").replace("`", "").trim()
            .substringBefore(" — ").substringBefore(" - ").substringBefore(": ").trimEnd('.', ':', ';')
        if (label.length in 1..OPTION_LABEL_CHARS) label else m.groupValues[1]
    }
}

/** The reply's last sentence when it's a question (markdown marks removed), else null. */
private fun lastQuestion(text: String): String? {
    val last = text.lines().lastOrNull { it.isNotBlank() }?.trim() ?: return null
    val plain = last.replace(Regex("""[*_`>#]"""), "").trim()
    if (!plain.endsWith("?")) return null
    return plain.split(Regex("""(?<=[.!?])\s+""")).last().trim()
}

/** The bar's quick replies: [suggested] when there are any, else the defaults. */
fun quickReplies(suggested: List<String>): List<String> = suggested.ifEmpty { DEFAULT_SHORTCUTS }
