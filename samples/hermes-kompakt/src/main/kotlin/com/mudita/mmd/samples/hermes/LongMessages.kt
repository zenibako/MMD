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
 * The opening of [text] that fits [budget] characters: whole paragraphs (blank-line separated)
 * while they fit, always at least the first one. Only a first paragraph far over the budget is
 * cut inside, at a sentence or word end, with "…". Code blocks count as one paragraph.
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
        val cost = displayWeight(p, lineChars) + if (kept.isEmpty()) 0 else lineChars
        if (kept.isNotEmpty() && used + cost > budget) break
        kept += p
        used += cost
    }
    val first = kept.first()
    if (kept.size == 1 && displayWeight(first, lineChars) > budget * 3 / 2) {
        return MessagePreview(cutByLines(first, budget, lineChars), true)
    }
    return MessagePreview(kept.joinToString("\n\n"), kept.size < paragraphs.size)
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
 * The opening of one tall paragraph: whole lines while they fit [budget], then, if the next line
 * alone is long, as much of it as fits, cut at a sentence or word; "…" at the end.
 */
private fun cutByLines(paragraph: String, budget: Int, lineChars: Int): String {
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
        if (room >= lineChars * 2 && line.length > room) kept += cutInside(line, room).removeSuffix("…")
        break
    }
    if (kept.isEmpty()) return cutInside(paragraph, budget)
    return kept.joinToString("\n").trimEnd() + "…"
}

private fun cutInside(paragraph: String, budget: Int): String {
    val head = paragraph.substring(0, budget)
    val sentence = Regex("""[.!?]["')\]]?\s""").findAll(head).lastOrNull()?.range?.last
    val cut = when {
        sentence != null && sentence > budget / 2 -> sentence
        else -> head.lastIndexOf(' ').takeIf { it > budget / 2 } ?: budget
    }
    return paragraph.substring(0, cut).trimEnd() + "…"
}

/** The preview budget for the Text size choice: larger text, fewer characters. */
fun previewBudget(scale: Float): Int = (PREVIEW_CHARS / scale).toInt()
