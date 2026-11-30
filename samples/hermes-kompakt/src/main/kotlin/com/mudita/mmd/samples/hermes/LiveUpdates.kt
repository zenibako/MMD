package com.mudita.mmd.samples.hermes

/**
 * Seeing a chat move while it's open, when the activity comes from elsewhere (Desktop, the TUI,
 * the WebUI, a relay or a cron run). Hermes 0.23.4 has no session event stream for API keys, so
 * the app probes the newest message now and then and fetches only when it changed.
 */

/** Probe often while something is happening, rarely once the chat has been quiet a while. */
const val POLL_ACTIVE_MS = 15_000L
const val POLL_QUIET_MS = 60_000L
const val QUIET_AFTER_MS = 3 * 60_000L

/** How long after the last change "Working in another window…" stays up without a final reply. */
const val REMOTE_ACTIVITY_TIMEOUT_MS = 60_000L

/** The wait before the next probe, given how long the chat has been unchanged. */
fun pollDelayMs(quietForMs: Long): Long = if (quietForMs < QUIET_AFTER_MS) POLL_ACTIVE_MS else POLL_QUIET_MS

/**
 * [existing] with the newest page of history ([page], chronological) merged in by message id:
 * everything up to the last row both share, then the page's rows after it. Rows the app added
 * itself (no id, e.g. the message you just sent) after that point are replaced by the server's
 * copies. Null when the page doesn't overlap what's shown (more than a page arrived), so the
 * caller reloads the whole history instead.
 */
fun mergeLatest(existing: List<ChatMessage>, page: List<ChatMessage>): List<ChatMessage>? {
    val pageIds = page.mapNotNull { it.id }.toSet()
    if (pageIds.isEmpty()) return null
    val anchor = existing.indexOfLast { it.id != null && it.id in pageIds }
    if (anchor < 0) return null
    val anchorId = existing[anchor].id
    val after = page.indexOfLast { it.id == anchorId }
    return existing.subList(0, anchor + 1) + page.drop(after + 1)
}

/** Whether the newest row ends a turn: an answer (yours, an agent's), not a tool step or notice. */
fun endsTurn(newest: ChatMessage?): Boolean =
    newest != null && newest.kind == MessageKind.CONVERSATION && newest.role != "user"

/** The status line for activity from elsewhere, or null when there's none to show. */
fun remoteActivityLine(working: Boolean, quietForMs: Long): String? =
    if (working && quietForMs < REMOTE_ACTIVITY_TIMEOUT_MS) "Working in another window…" else null

/**
 * Whether to show "New reply ↓": you're scrolled up and the chat gained rows beyond the ones
 * already seen ([previousRows], 0 before the first load), or a streaming reply grew.
 */
fun hasNewBelow(followBottom: Boolean, previousRows: Int, rows: Int, liveGrew: Boolean): Boolean =
    !followBottom && previousRows > 0 && (rows > previousRows || liveGrew)

/**
 * Whether to offer "↑ Top of message": the message at the top of the screen starts above it by
 * more than [thresholdPx] (a long reply read from its end, as chats open).
 */
fun showTopOfMessage(firstItemScrolledPx: Int, thresholdPx: Int): Boolean = firstItemScrolledPx > thresholdPx
