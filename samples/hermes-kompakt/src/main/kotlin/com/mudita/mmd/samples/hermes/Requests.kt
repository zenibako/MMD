package com.mudita.mmd.samples.hermes

import android.content.Context
import android.util.Log
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/**
 * Something a turn is waiting on you for, in any chat of any profile: an approval or a clarify
 * question, read from `GET /api/sessions/{id}/prompts` (the session-prompts plugin). Exactly one
 * of [approval] and [question] is set.
 */
data class WaitingRequest(
    val profileSlug: String,
    val sessionId: String,
    val sessionTitle: String,
    val approval: ApprovalRequest? = null,
    val question: Clarification? = null,
) {
    /** The prompt's id, unique across chats (Hermes mints it per prompt). */
    val promptId: String get() = approval?.requestId ?: question?.target?.promptId.orEmpty()

    /** "Needs approval" or "Question", for a chat-list label. */
    val label: String get() = if (approval != null) "Needs approval" else "Question"
}

/** Chats are scanned only if they were active this recently: prompts exist only on running turns. */
const val RECENT_ACTIVITY_MS = 2 * 60 * 60 * 1000L

/** At most this many chats per profile are scanned. */
const val MAX_SCANNED_PER_PROFILE = 8

/**
 * The chats worth asking for prompts: active within [windowMs] of [nowMs] (Bot Chat always,
 * since its turns run for other surfaces too), newest first, at most [max].
 */
fun recentSessions(sessions: List<SessionSummary>, nowMs: Long, windowMs: Long = RECENT_ACTIVITY_MS, max: Int = MAX_SCANNED_PER_PROFILE): List<SessionSummary> =
    sessions.filter { s ->
        s.title.trim() == BOT_CHAT_TITLE || (epochMillis(s.updated)?.let { nowMs - it <= windowMs } ?: false)
    }.sortedByDescending { epochMillis(it.updated) ?: 0L }.distinctBy { it.id }.take(max)

/** The requests in one chat's prompts answer; nothing for a failed or unsupported check. */
fun requestsFrom(profileSlug: String, session: SessionSummary, result: PromptsResult): List<WaitingRequest> {
    if (result !is PromptsResult.Pending) return emptyList()
    val title = sessionTitleOrPlaceholder(session.title)
    return result.prompts.map { WaitingRequest(profileSlug, session.id, title, approval = it) } +
        result.questions.map { WaitingRequest(profileSlug, session.id, title, question = it) }
}

/**
 * Whether a chat has changed since you last had it open: activity more than a few seconds
 * after you left (your own last message lands just before). Never-opened chats aren't marked.
 */
fun isNewSince(updated: String, lastOpenedMs: Long?): Boolean {
    val at = epochMillis(updated) ?: return false
    return lastOpenedMs != null && at > lastOpenedMs + 5_000
}

/** The list's line for how many requests wait, or null for none. */
fun waitingLine(count: Int): String? = when (count) {
    0 -> null
    1 -> "1 request waiting on you ›"
    else -> "$count requests waiting on you ›"
}

/** The choices a notification or a quick button may approve with: never "always" (a lasting rule). */
fun quickApproveChoices(request: ApprovalRequest): List<String> = request.approveChoices.filter { it != "always" }

/** The notification line for [r], in Hermes's words. */
fun requestTitle(r: WaitingRequest, profileName: String): String =
    if (r.approval != null) "$profileName needs approval" else "$profileName asks"

fun requestText(r: WaitingRequest): String = r.approval?.let { a ->
    // The command itself when Hermes sent it (what you'd approve), else its description.
    listOf(a.tool, a.command.lineSequence().firstOrNull { it.isNotBlank() }?.trim() ?: a.summary)
        .filter { it.isNotBlank() }.joinToString(": ")
} ?: r.question?.question.orEmpty()

/** The description to show above the command, or null when it only repeats the command. */
fun approvalDescription(a: ApprovalRequest): String? =
    a.summary.trim().takeIf { it.isNotEmpty() && (a.command.isEmpty() || !a.command.trim().startsWith(it)) }

/**
 * Every waiting request across the profiles that have a key, newest chats first. One profile or
 * chat failing (network, a 404 from a gateway without the plugin) just contributes nothing.
 */
suspend fun scanRequests(settings: HermesSettings, nowMs: Long = System.currentTimeMillis()): List<WaitingRequest> = coroutineScope {
    if (settings.baseUrl.isBlank()) return@coroutineScope emptyList()
    val gate = Semaphore(4)
    settings.profiles.filter { it.apiKey.isNotBlank() }.map { profile ->
        async {
            val client = HermesClient(settings, profile)
            val sessions = runCatching { client.listSessions(limit = 20) }.getOrElse {
                Log.i("Hermes", "Request scan: sessions for '${profile.slug.ifEmpty { "default" }}' unavailable (${it.javaClass.simpleName})")
                emptyList()
            }
            recentSessions(sessions, nowMs).map { s ->
                async {
                    gate.withPermit {
                        val result = runCatching { client.sessionPrompts(s.id) }.getOrDefault(PromptsResult.Failed)
                        requestsFrom(profile.slug, s, result)
                    }
                }
            }.awaitAll().flatten()
        }
    }.awaitAll().flatten()
}

/** Answers [r] with [answer] (an approval choice, or the question's answer). */
suspend fun answerRequest(context: Context, r: WaitingRequest, answer: String): ApprovalOutcome {
    val settings = SettingsStore.load(context)
    val profile = settings.profiles.firstOrNull { it.slug == r.profileSlug } ?: return ApprovalOutcome.Failed("profile not set up")
    val client = HermesClient(settings, profile)
    return r.approval?.let { client.answerApproval(it, answer) }
        ?: r.question?.let { client.answerClarification(it.target, answer) }
        ?: ApprovalOutcome.Failed("nothing to answer")
}

/** The line after answering [r]. */
fun answeredLine(r: WaitingRequest, outcome: ApprovalOutcome): String = when {
    r.approval != null -> approvalOutcomeLine(outcome, r.approval.tool)
    outcome is ApprovalOutcome.Answered -> "Answer sent."
    outcome is ApprovalOutcome.AlreadyResolved -> "Already handled."
    else -> "Couldn't answer: ${(outcome as ApprovalOutcome.Failed).message}."
}
