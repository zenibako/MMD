package com.mudita.mmd.samples.hermes

/**
 * Replies and edits. Hermes's API has no threads and no way to change a sent message, so a
 * reply is your message with the one you're answering quoted above it as Markdown ("> …"),
 * which the agent reads as context, and an edit copies your message back into the field to
 * send again as a new one (the original stays in the history).
 */

/** How much of the replied-to message is quoted. */
const val REPLY_QUOTE_CHARS = 160

/**
 * [text] shortened for a quote: whitespace collapsed to single spaces, at most [maxChars]
 * characters, cut at a word where possible, with "…" when cut. A quote of a reply leaves out
 * that reply's own quote.
 */
fun replyExcerpt(text: String, maxChars: Int = REPLY_QUOTE_CHARS): String {
    val flat = splitReply(text).second.replace(Regex("\\s+"), " ").trim()
    if (flat.length <= maxChars) return flat
    val cut = flat.take(maxChars)
    val space = cut.lastIndexOf(' ')
    return (if (space >= maxChars / 2) cut.take(space) else cut).trimEnd(' ', ',', ';', ':', '.') + "…"
}

/** The message to send: [body] with [repliedTo] quoted above it. */
fun withReply(repliedTo: String, body: String): String = "> ${replyExcerpt(repliedTo)}\n\n$body"

/**
 * A sent message split into its quote (the leading "> " lines, markers removed) and the rest,
 * for drawing; the quote is null when there's none or nothing follows it.
 */
fun splitReply(text: String): Pair<String?, String> {
    val lines = text.lines()
    val quoted = lines.takeWhile { it.startsWith(">") }
    if (quoted.isEmpty()) return null to text
    val rest = lines.drop(quoted.size).joinToString("\n").trim()
    if (rest.isEmpty()) return null to text
    return quoted.joinToString(" ") { it.removePrefix(">").trim() }.trim() to rest
}

/** The line above the field while replying, e.g. "Replying to You: Book the…". */
fun replyingLine(author: String, text: String): String = "Replying to $author: ${replyExcerpt(text, 60)}"
