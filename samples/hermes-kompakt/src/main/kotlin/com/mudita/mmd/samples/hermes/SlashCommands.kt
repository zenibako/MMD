package com.mudita.mmd.samples.hermes

/**
 * Slash commands typed in a chat. Hermes's API doesn't run slash commands (they'd reach the
 * agent as plain text), so the app runs these itself with the API it already uses.
 */
enum class SlashCommand(val word: String, val help: String) {
    MODEL("model", "Choose this chat's model"),
    NEW("new", "Start a new chat"),
    RETRY("retry", "Send your last message again"),
    TITLE("title", "Rename this chat: /title <name>"),
    PIN("pin", "Pin this chat to the top"),
    UNPIN("unpin", "Unpin this chat"),
    HELP("help", "List these commands"),
}

/** A typed command and the text after it. */
data class SlashInput(val command: SlashCommand, val arg: String)

/** [text] as a command when it starts with a known `/word`; anything else is a message. */
fun parseSlash(text: String): SlashInput? {
    val t = text.trim()
    if (!t.startsWith("/")) return null
    val word = t.drop(1).substringBefore(' ').lowercase()
    val command = SlashCommand.entries.firstOrNull { it.word == word } ?: return null
    return SlashInput(command, t.drop(1 + word.length).trim())
}

/** The command word being typed: the draft starts with "/" and the cursor is still in the first word. */
fun slashQuery(text: String, cursor: Int): String? {
    if (!text.startsWith("/") || cursor < 1 || cursor > text.length) return null
    val word = text.substring(1, cursor)
    return word.takeIf { w -> w.none { it.isWhitespace() } }
}

/** Commands whose word starts with [prefix], as picker rows (word, help). */
fun slashSuggestions(prefix: String): List<MentionCandidate> =
    SlashCommand.entries.filter { it.word.startsWith(prefix.lowercase()) }.map { MentionCandidate(it.word, it.help) }

/** [text] with the typed command word completed to "/word " and the cursor after it. */
fun applySlash(text: String, cursor: Int, word: String): Pair<String, Int> {
    val rest = text.substring(cursor.coerceIn(0, text.length)).trimStart()
    val head = "/$word "
    return head + rest to head.length
}

/** The /help line. */
fun slashHelp(): String = SlashCommand.entries.joinToString("  ") { "/${it.word}" }
