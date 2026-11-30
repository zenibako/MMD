package com.mudita.mmd.samples.hermes

/**
 * Long messages in the chat show only their opening, ending on a paragraph break, with
 * "Read more ›"; the whole message opens in the reader. Budgets are in characters, a stand-in
 * for height that needs no measuring: 18 sp text fills about 30 characters a line in a bubble,
 * so 540 characters is roughly 18 lines, about half the upright screen.
 */
const val PREVIEW_CHARS = 540

/** What a bubble shows: [text], and whether more of the message is left for the reader. */
data class MessagePreview(val text: String, val truncated: Boolean)

/**
 * The opening of [text] that fits [budget] characters: whole paragraphs (blank-line separated)
 * while they fit, always at least the first one. Only a first paragraph far over the budget is
 * cut inside, at a sentence or word end, with "…". Code blocks count as one paragraph.
 */
fun messagePreview(text: String, budget: Int = PREVIEW_CHARS): MessagePreview {
    val trimmed = text.trim()
    if (trimmed.length <= budget) return MessagePreview(trimmed, false)
    val paragraphs = splitParagraphs(trimmed)
    val kept = mutableListOf<String>()
    var used = 0
    for (p in paragraphs) {
        val cost = p.length + if (kept.isEmpty()) 0 else 2
        if (kept.isNotEmpty() && used + cost > budget) break
        kept += p
        used += cost
    }
    val first = kept.first()
    if (kept.size == 1 && first.length > budget * 3 / 2) {
        return MessagePreview(cutInside(first, budget), true)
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
