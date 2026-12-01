package com.mudita.mmd.samples.hermes

/**
 * Long messages in the chat show only their opening, ending on a paragraph break, with
 * "Read more ›"; the whole message opens in the reader. Budgets are in characters, a stand-in
 * for height that needs no measuring: 18 sp text fills about 30 characters a line in a bubble,
 * so 540 characters is roughly 18 lines, about half the upright screen. Each line is charged at
 * least a full line's worth ([PREVIEW_LINES] of the budget), so a long list, table or code
 * block of short lines counts as tall as it is, not as few characters as it has.
 */
const val PREVIEW_CHARS = 540

/** The lines a preview's budget stands for; budget / this is one line's characters. */
const val PREVIEW_LINES = 18

/** [text]'s height in characters: each line at least [lineChars], longer ones by their wraps. */
fun displayWeight(text: String, lineChars: Int): Int =
    text.lines().sumOf { line -> ((line.length + lineChars - 1) / lineChars).coerceAtLeast(1) * lineChars }

/** What a bubble shows: [text], and whether more of the message is left for the reader. */
data class MessagePreview(val text: String, val truncated: Boolean)

/**
 * The opening of [text] that fits [budget]: whole paragraphs (blank-line separated) while they
 * fit; then, from the paragraph that doesn't, its whole lines while they fit, so a list is cut
 * between items. Anything over the budget is cut, the first paragraph included; a line longer
 * than the room left is cut inside, at a sentence or word, with "…". A code block is only
 * entered when it's the first thing in the message.
 */
fun messagePreview(text: String, budget: Int = PREVIEW_CHARS): MessagePreview {
    val lineChars = (budget / PREVIEW_LINES).coerceAtLeast(1)
    val trimmed = text.trim()
    if (displayWeight(trimmed, lineChars) <= budget) return MessagePreview(trimmed, false)
    val paragraphs = splitParagraphs(trimmed)
    val kept = mutableListOf<String>()
    var used = 0
    for (p in paragraphs) {
        // A blank line between paragraphs costs a line.
        val gap = if (kept.isEmpty()) 0 else lineChars
        val cost = displayWeight(p, lineChars) + gap
        if (used + cost <= budget) {
            kept += p
            used += cost
            continue
        }
        val room = budget - used - gap
        val isCode = p.trimStart().startsWith("```")
        if ((kept.isEmpty() || (!isCode && room >= lineChars)) && room > 0) {
            cutByLines(p, room, lineChars)?.let { kept += it }
        }
        break
    }
    if (kept.isEmpty()) kept += cutInside(paragraphs.first(), budget)
    val shown = kept.joinToString("\n\n")
    return MessagePreview(shown, true)
}

/** Paragraphs separated by blank lines, keeping ``` code blocks whole. */
fun splitParagraphs(text: String): List<String> {
    val out = mutableListOf<String>()
    val current = StringBuilder()
    var inFence = false
    for (line in text.lines()) {
        if (line.trimStart().startsWith("```")) inFence = !inFence
        if (line.isBlank() && !inFence) {
            if (current.isNotBlank()) out += current.toString().trimEnd()
            current.clear()
        } else {
            if (current.isNotEmpty()) current.append('\n')
            current.append(line)
        }
    }
    if (current.isNotBlank()) out += current.toString().trimEnd()
    return out
}

/**
 * The opening of one paragraph that fits [budget]: whole lines (list items, table rows) while
 * they fit, then as much of the next line as fits when it's long, cut at a sentence or word
 * with "…". Null when not even a line's start fits.
 */
private fun cutByLines(paragraph: String, budget: Int, lineChars: Int): String? {
    val kept = mutableListOf<String>()
    var used = 0
    for (line in paragraph.lines()) {
        val w = displayWeight(line, lineChars)
        if (used + w <= budget) {
            kept += line
            used += w
            continue
        }
        val room = budget - used
        if (room >= lineChars && line.length > room) kept += cutInside(line, room)
        break
    }
    return kept.joinToString("\n").trimEnd().ifEmpty { null }
}

private fun cutInside(paragraph: String, budget: Int): String {
    val head = paragraph.take(budget)
    val sentence = Regex("""[.!?]["')\]]?\s""").findAll(head).lastOrNull()?.range?.last
    val cut = when {
        sentence != null && sentence > budget / 2 -> sentence
        else -> head.lastIndexOf(' ').takeIf { it > budget / 2 } ?: budget
    }
    return paragraph.take(cut).trimEnd() + "…"
}

/** The preview budget for the Text size choice: larger text, fewer characters. */
fun previewBudget(scale: Float): Int = (PREVIEW_CHARS / scale).toInt()
