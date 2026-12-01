package com.mudita.mmd.samples.hermes

/**
 * The status line's wording while a turn runs, taken from Hermes itself so the phone says
 * what the CLI and the messaging platforms say: the thinking verbs of its spinner
 * (`display.thinking_verbs` in locales/en.yaml, "pondering", "musing", …) while the model
 * works, and its friendly tool verbs (`display.verb.*`, "Searching the web for …",
 * "Running …") while a tool does.
 */

/** Hermes's English thinking verbs (agent/display.py KawaiiSpinner.THINKING_VERBS). */
val THINKING_VERBS = listOf(
    "pondering", "contemplating", "musing", "cogitating", "ruminating", "deliberating", "mulling",
    "reflecting", "processing", "reasoning", "analyzing", "computing", "synthesizing", "formulating",
    "brainstorming",
)

/** Hermes's friendly tool verbs (locales/en.yaml `display.verb`). */
val TOOL_VERBS = mapOf(
    "web_search" to "Searching the web",
    "web_extract" to "Reading",
    "browser_navigate" to "Browsing",
    "browser_click" to "Clicking",
    "browser_type" to "Typing",
    "read_file" to "Reading",
    "write_file" to "Writing",
    "patch" to "Editing",
    "search_files" to "Searching files",
    "terminal" to "Running",
    "execute_code" to "Running code",
    "image_generate" to "Generating image",
    "video_generate" to "Generating video",
    "text_to_speech" to "Generating speech",
    "vision_analyze" to "Looking at the image",
    "session_search" to "Searching past sessions",
    "skill_view" to "Reading skill",
    "skills_list" to "Listing skills",
    "skill_manage" to "Updating skill",
    "delegate_task" to "Delegating",
    "cronjob_manage" to "Scheduling",
    "clarify" to "Asking",
    "memory" to "Updating memory",
    "todo_list" to "Updating tasks",
)

/** Verbs that read better alone, and those joined to the preview with " for " (agent/display.py). */
private val NO_PREVIEW = setOf("skills_list", "session_search")
private val FOR_CONNECTOR = setOf("web_search", "search_files")

/** How much of a tool's preview or a reasoning note the line shows. */
const val ACTIVITY_PREVIEW_CHARS = 60

/** "Pondering…", for [verb] (one of [THINKING_VERBS]). */
fun thinkingLine(verb: String): String = verb.replaceFirstChar { it.uppercase() } + "…"

/** A thinking verb, different from [previous] when there's a choice. */
fun nextThinkingVerb(previous: String?, pick: (Int) -> Int = { kotlin.random.Random.nextInt(it) }): String {
    val choices = THINKING_VERBS.filter { it != previous }
    return choices[pick(choices.size)]
}

/**
 * The line for a running tool, as Hermes phrases it: "Running ls -la…", "Searching the web for
 * kompakt…"; a tool without a verb is "Using <tool>…". Null for Hermes's internal "_" tools.
 */
fun toolLine(tool: String, preview: String): String? {
    if (tool.startsWith("_")) return null
    val p = replyExcerpt(preview, ACTIVITY_PREVIEW_CHARS)
    val verb = TOOL_VERBS[tool]
    return when {
        verb == null -> "Using $tool" + if (p.isNotEmpty()) ": $p…" else "…"
        p.isEmpty() || tool in NO_PREVIEW -> "$verb…"
        else -> verb + (if (tool in FOR_CONNECTOR) " for " else " ") + p + "…"
    }
}

/**
 * How long the turn has run, in whole 10-second steps, for the status line: "" under 10 s,
 * then " · 0:10", " · 0:20", … " · 1:30".
 */
fun elapsedSuffix(elapsedMs: Long): String {
    val tens = (elapsedMs / ELAPSED_TICK_MS).coerceAtLeast(0)
    if (tens == 0L) return ""
    val s = tens * 10
    return " · %d:%02d".format(s / 60, s % 60)
}

/** How often the elapsed time (and the indicator beside it) steps. */
const val ELAPSED_TICK_MS = 10_000L

/** [buffer] without a commentary [text] that was also streamed as deltas. */
fun withoutCommentary(buffer: String, text: String): String {
    val at = buffer.lastIndexOf(text)
    return if (at < 0) buffer else (buffer.substring(0, at) + buffer.substring(at + text.length)).trimStart()
}

/** The model's note between steps ("Let me check the logs"), one line. */
fun commentaryLine(text: String): String? = replyExcerpt(text, ACTIVITY_PREVIEW_CHARS * 2).ifEmpty { null }
