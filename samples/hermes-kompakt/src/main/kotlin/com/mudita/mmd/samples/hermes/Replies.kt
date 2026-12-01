package com.mudita.mmd.samples.hermes

/**
 * Replying with context, in the Hermes WebUI's terms. Its selection menu has "Reply with
 * selection", which adds the selected text as a named context block ("Context 1", "Context 2",
 * …) shown above the composer and sent after your text, and "Refine", which starts a draft
 * from the selection followed by "Refine instruction: ". This client does the same, with the
 * WebUI's wire format, so a message sent from either one shows its context blocks in both:
 *
 * ```
 * your text
 *
 * **Context 1:**
 * <!-- hermes-selected-context -->
 * > the selected text
 * ```
 *
 * Hermes's API has no threads and can't change a sent message; the blocks are how the agent
 * sees what you're answering.
 */

/** A piece of a message added as context for your reply. */
data class ContextBlock(val name: String, val text: String)

/** The WebUI's default block name; blocks are numbered from 1. */
const val CONTEXT_BLOCK_NAME = "Context"

/** The WebUI's marker line under a block's label. */
const val CONTEXT_MARKER = "<!-- hermes-selected-context -->"

/** The WebUI's lead-in for a refinement draft. */
const val REFINE_INSTRUCTION = "Refine instruction:"

/** How much of a block the composer and the chat show; the reader shows it all. */
const val REPLY_QUOTE_CHARS = 160

/** The next block's name: "Context n", one past the blocks already added. */
fun nextContextName(blocks: List<ContextBlock>): String = "$CONTEXT_BLOCK_NAME ${blocks.size + 1}"

/** [text] as Markdown quote lines, line ends normalized and runs of blank lines kept to one. */
fun quoteLines(text: String): String =
    text.replace(Regex("\r\n?"), "\n").replace(Regex("\n{3,}"), "\n\n").trim()
        .lines().joinToString("\n") { "> $it" }

/** The message to send: [body], then each block in the WebUI's format. */
fun withContextBlocks(body: String, blocks: List<ContextBlock>): String {
    if (blocks.isEmpty()) return body
    val rendered = blocks.joinToString("\n\n") { "**${it.name}:**\n$CONTEXT_MARKER\n${quoteLines(it.text)}" }
    return if (body.isBlank()) rendered else "${body.trimEnd()}\n\n$rendered"
}

/**
 * A sent message split into your text and its context blocks (the WebUI's format, anywhere in
 * the message). A message from before this format, with a leading "> " quote, reads as one
 * block named "Reply".
 */
fun splitContextBlocks(text: String): Pair<String, List<ContextBlock>> {
    val lines = text.lines()
    val body = mutableListOf<String>()
    val blocks = mutableListOf<ContextBlock>()
    var i = 0
    while (i < lines.size) {
        val label = Regex("""^\*\*([^\n]{1,200}):\*\*\s*$""").find(lines[i])
        if (label != null && lines.getOrNull(i + 1) == CONTEXT_MARKER) {
            var j = i + 2
            val quoted = mutableListOf<String>()
            while (j < lines.size && lines[j].startsWith(">")) {
                quoted += lines[j].removePrefix(">").removePrefix(" ")
                j++
            }
            blocks += ContextBlock(label.groupValues[1], quoted.joinToString("\n").trim())
            i = j
        } else {
            body += lines[i]
            i++
        }
    }
    val rest = body.joinToString("\n").trim()
    if (blocks.isEmpty()) {
        val (legacy, after) = legacyQuote(text)
        if (legacy != null) return after to listOf(ContextBlock("Reply", legacy))
    }
    return rest to blocks
}

/** The earlier reply format: leading "> " lines, then the text. */
private fun legacyQuote(text: String): Pair<String?, String> {
    val lines = text.lines()
    val quoted = lines.takeWhile { it.startsWith(">") }
    if (quoted.isEmpty()) return null to text
    val rest = lines.drop(quoted.size).joinToString("\n").trim()
    if (rest.isEmpty()) return null to text
    return quoted.joinToString(" ") { it.removePrefix(">").trim() }.trim() to rest
}

/**
 * [text] shortened for one line: whitespace collapsed, at most [maxChars] characters, cut at a
 * word where possible, with "…" when cut.
 */
fun replyExcerpt(text: String, maxChars: Int = REPLY_QUOTE_CHARS): String {
    val flat = text.replace(Regex("\\s+"), " ").trim()
    if (flat.length <= maxChars) return flat
    val cut = flat.take(maxChars)
    val space = cut.lastIndexOf(' ')
    return (if (space >= maxChars / 2) cut.take(space) else cut).trimEnd(' ', ',', ';', ':', '.') + "…"
}

/** The composer's line for a pending block, e.g. "Context 1: Book the…". */
fun contextBlockLine(block: ContextBlock): String = "${block.name}: ${replyExcerpt(block.text, 60)}"

/**
 * [draft] with a refinement of [selection] added, as the WebUI's Refine does: the selection
 * quoted, a blank line, then "Refine instruction: " to finish. Text already in the field stays
 * above it. The cursor goes at the end.
 */
fun refineDraft(draft: String, selection: String): Pair<String, Int> {
    val seed = "${quoteLines(selection)}\n\n$REFINE_INSTRUCTION "
    val text = if (draft.isBlank()) seed else "${draft.trimEnd()}\n\n$seed"
    return text to text.length
}
