package com.mudita.mmd.samples.hermes

/**
 * Replies, in the Hermes gateway's own format. When you reply to a message on Telegram, Signal,
 * WhatsApp and the other messaging platforms, the gateway puts a pointer line before your text
 * (`gateway/inbound_reply_context.py`, `reply_pointer`):
 *
 * ```
 * [Replying to your previous message: "the agent's message, in full"]
 *
 * your text
 * ```
 *
 * "your previous message" when you answer the agent (the model reads "your" as itself), plain
 * `[Replying to: "…"]` otherwise. Hermes's context compressor recognizes this exact shape and
 * keeps the quote from counting as your request, so this client sends the same thing.
 */

/** What a reply answers: the quoted text in full, and whether it was the agent's own message. */
data class ReplyTarget(val text: String, val toAgent: Boolean, val author: String)

/** The pointer line for [target], as the gateway writes it. */
fun replyPointer(target: ReplyTarget): String {
    val who = if (target.toAgent) " your previous message" else ""
    return "[Replying to$who: \"${target.text.trim()}\"]"
}

/** The message to send: the pointer, a blank line, then [body]. */
fun withReply(target: ReplyTarget, body: String): String = "${replyPointer(target)}\n\n$body"

/** The gateway's pointer at the start of a message (the cron-delivery variant included). */
private val POINTER = Regex(
    """\A\[Replying to( your previous message| an earlier scheduled cron delivery \([^)\n]*\))?: "(.*?)"]\n\n""",
    RegexOption.DOT_MATCHES_ALL,
)

/** A sent message split for drawing: the quoted text (null when it isn't a reply) and yours. */
data class SentReply(val quote: String?, val text: String, val toAgent: Boolean = false)

/**
 * Reads a sent message: the gateway's `[Replying to…: "…"]` pointer, or the older form, leading
 * "> " lines before the text. A message that is only a quote isn't treated as a reply.
 */
fun splitReply(message: String): SentReply {
    POINTER.find(message)?.let { m ->
        val rest = message.substring(m.range.last + 1).trim()
        if (rest.isNotEmpty()) return SentReply(m.groupValues[2], rest, toAgent = m.groupValues[1].isNotEmpty())
    }
    val lines = message.lines()
    val quoted = lines.takeWhile { it.startsWith(">") }
    if (quoted.isEmpty()) return SentReply(null, message)
    val rest = lines.drop(quoted.size).joinToString("\n").trim()
    if (rest.isEmpty()) return SentReply(null, message)
    return SentReply(quoted.joinToString("\n") { it.removePrefix(">").removePrefix(" ") }.trim(), rest)
}

/** How much of a quote a bubble shows; the reader shows it all. */
const val REPLY_QUOTE_CHARS = 160

/**
 * [text] shortened for a bubble or a line: whitespace collapsed, at most [maxChars] characters,
 * cut at a word where possible, with "…" when cut.
 */
fun replyExcerpt(text: String, maxChars: Int = REPLY_QUOTE_CHARS): String {
    val flat = text.replace(Regex("\\s+"), " ").trim()
    if (flat.length <= maxChars) return flat
    val cut = flat.take(maxChars)
    val space = cut.lastIndexOf(' ')
    return (if (space >= maxChars / 2) cut.take(space) else cut).trimEnd(' ', ',', ';', ':', '.') + "…"
}

/** The line above the field while replying, e.g. "Replying to You: Book the…". */
fun replyingLine(target: ReplyTarget): String = "Replying to ${target.author}: ${replyExcerpt(target.text, 60)}"
