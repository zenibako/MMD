package com.mudita.mmd.samples.hermes

/**
 * Slash commands typed in a chat. Hermes's API doesn't run slash commands (they'd reach the
 * agent as plain text), so the app runs these itself with the API it already uses.
 */
enum class SlashCommand(val word: String, val help: String, val takesText: Boolean = false) {
    MODEL("model", "Choose this chat's model"),
    NEW("new", "Start a new chat"),
    RETRY("retry", "Send your last message again"),
    TITLE("title", "Rename this chat: /title <name>", takesText = true),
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

/** The row that stands for "more commands than fit here": opens the Commands sheet. */
const val MORE_COMMANDS = "…"

/**
 * The suggestion rows for [matches] in [rows] rows: all of them when they fit, else the first
 * rows − 1 and a last "… More commands" row.
 */
fun slashRowsToShow(matches: List<MentionCandidate>, rows: Int): List<MentionCandidate> =
    if (matches.size <= rows) matches else matches.take(rows - 1) + MentionCandidate(MORE_COMMANDS, "More commands")

// --- Hermes slash commands the app can't run -------------------------------------------------

/** A command word as Hermes writes them: "/reload-mcp", "/compress". Paths like "/etc/x" aren't. */
private val COMMAND_WORD = Regex("""^/([A-Za-z][A-Za-z0-9_-]*)(?:\s|$)""")

/**
 * "/word" when [text] starts with a slash command this app doesn't run itself (one of Hermes's,
 * like /reload-mcp), else null. Hermes's API doesn't execute slash commands: an ordinary chat
 * gets it as text, and a Bot Chat refuses it (invalid_params).
 */
fun unknownSlashCommand(text: String): String? {
    val t = text.trim()
    if (parseSlash(t) != null) return null
    return COMMAND_WORD.find(t)?.let { "/" + it.groupValues[1] }
}

/** The warning before sending [command]; in a Bot Chat it can't be sent at all. */
fun slashCommandNotice(command: String, botChat: Boolean): String =
    if (botChat) {
        "Bot Chat can't take $command from this app; Hermes runs slash commands only in the TUI or Desktop."
    } else {
        "Hermes's API doesn't run $command; it would reach the agent as text. Run it in the TUI or Desktop."
    }

/**
 * The failure line for a command Hermes refused (a Bot Chat answers invalid_params), or null
 * when [reason] is some other failure. Retrying such a refusal can't help.
 */
fun commandRefusalLine(sent: String, reason: String): String? {
    val command = unknownSlashCommand(sent) ?: return null
    if (!reason.contains("invalid_params")) return null
    return "Hermes didn't run $command: Bot Chat takes no slash commands from the app. Run it in the TUI or Desktop."
}

/** Whether Retry can help a failed send of [sent]: not for a slash command a Bot Chat refuses. */
fun retryableFailure(sent: String, botChat: Boolean): Boolean = !(botChat && unknownSlashCommand(sent) != null)
