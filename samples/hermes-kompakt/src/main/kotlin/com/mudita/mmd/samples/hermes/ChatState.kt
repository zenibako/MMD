package com.mudita.mmd.samples.hermes

import org.json.JSONObject
import java.net.URI
import java.net.URLDecoder

// --- Reading position --------------------------------------------------------------------

/**
 * Where you were reading in a chat: the first visible row and how far it's scrolled, plus
 * what the chat looked like then, so a changed chat opens at the newest message instead.
 */
data class ReadingPosition(
    val index: Int,
    val offset: Int,
    val count: Int,
    val lastMessageTime: Long?,
    val showTools: Boolean,
) {
    fun encode(): String = listOf(index, offset, count, lastMessageTime ?: "", if (showTools) 1 else 0).joinToString(",")

    companion object {
        fun decode(raw: String?): ReadingPosition? {
            val p = raw?.split(',') ?: return null
            if (p.size != 5) return null
            return ReadingPosition(
                index = p[0].toIntOrNull() ?: return null,
                offset = p[1].toIntOrNull() ?: return null,
                count = p[2].toIntOrNull() ?: return null,
                lastMessageTime = p[3].toLongOrNull(),
                showTools = p[4] == "1",
            )
        }
    }
}

/**
 * The saved position to go back to, or null to open at the newest message: only when the
 * chat still has the same rows and newest message as when you left, with the same switch.
 */
fun positionToRestore(saved: ReadingPosition?, count: Int, lastMessageTime: Long?, showTools: Boolean): ReadingPosition? =
    saved?.takeIf {
        it.count == count && it.lastMessageTime == lastMessageTime && it.showTools == showTools && it.index in 0 until count
    }

// --- Reconciling a dropped send ----------------------------------------------------------

/**
 * After the connection dropped mid-turn: the reply Hermes finished anyway, if the history now
 * has one after your last message with [sentText]. Null means nothing came back, so Retry.
 */
fun completedReplyAfter(history: List<ChatMessage>, sentText: String): ChatMessage? {
    val sent = sentText.trim()
    val at = history.indexOfLast { it.role == "user" && it.kind == MessageKind.CONVERSATION && it.text.trim() == sent }
    if (at < 0) return null
    return history.drop(at + 1).firstOrNull { it.kind == MessageKind.CONVERSATION && it.role != "user" && !it.interim }
}

// --- The gateway's model for a session ---------------------------------------------------

/**
 * The model a session is pinned to on the gateway, from `GET /api/sessions/{id}`:
 * `model_config.browser_model_lock` (Hermes 0.23), set by `POST …/model`. Null when the
 * session inherits the profile's default.
 */
fun gatewayPin(session: JSONObject): ModelChoice? {
    val config = session.opt("model_config").let {
        when (it) {
            is JSONObject -> it
            is String -> runCatching { JSONObject(it) }.getOrNull()
            else -> null
        }
    } ?: return null
    val lock = config.optJSONObject("browser_model_lock") ?: return null
    val model = lock.str("model")
    if (model.isEmpty() || !lock.optBoolean("confirmed", true)) return null
    return ModelChoice(lock.str("provider"), model)
}

/**
 * The endpoint that clears a session's model pin, if the gateway's `/v1/capabilities`
 * advertises one (a DELETE on the session's `/model`), as `method to path`. Hermes 0.23.4
 * has none.
 */
fun clearModelEndpoint(capabilities: JSONObject): Pair<String, String>? {
    val endpoints = capabilities.optJSONObject("endpoints") ?: return null
    for (name in endpoints.keys()) {
        val e = endpoints.optJSONObject(name) ?: continue
        val method = e.str("method").uppercase()
        val path = e.str("path")
        if (method == "DELETE" && path.endsWith("/model") && "{session_id}" in path) return method to path
    }
    return null
}

// --- Deep links ----------------------------------------------------------------------------

/** A link to one chat: `hermes://chat/<profile>/<session>[#<message>]`. */
data class ChatLink(val profile: String, val session: String, val message: String? = null)

/** Profile names in links that mean the default profile. */
private val DEFAULT_PROFILE_NAMES = setOf("", "default", "hermes", "-")

/**
 * Reads a chat link: `hermes://chat/<profile>/<session>[#<message>]`, or
 * `hermes-kompakt://chat?profile=…&session=…[&message=…]`. The default profile may be written
 * "default", "hermes" or "-"; it comes back as "". Null for anything else.
 */
fun parseChatLink(link: String): ChatLink? {
    val uri = runCatching { URI(link.trim()) }.getOrNull() ?: return null
    if (uri.host != "chat") return null
    fun dec(s: String) = URLDecoder.decode(s, "UTF-8")
    val (profile, session, message) = when (uri.scheme) {
        "hermes" -> {
            val parts = uri.rawPath.orEmpty().trim('/').split('/').filter { it.isNotEmpty() }
            if (parts.size != 2) return null
            Triple(dec(parts[0]), dec(parts[1]), uri.rawFragment?.let(::dec))
        }
        "hermes-kompakt" -> {
            val q = uri.rawQuery.orEmpty().split('&').mapNotNull {
                val kv = it.split('=', limit = 2)
                if (kv.size == 2) kv[0] to dec(kv[1]) else null
            }.toMap()
            Triple(q["profile"].orEmpty(), q["session"] ?: return null, q["message"])
        }
        else -> return null
    }
    if (session.isBlank()) return null
    val slug = profile.trim().lowercase().let { if (it in DEFAULT_PROFILE_NAMES) "" else it }
    return ChatLink(slug, session.trim(), message?.trim()?.ifEmpty { null })
}


// --- The gateway's model selection (Hermes 0.23.4-session-prompts and later) ---------------

/**
 * What a session runs on, as `GET /api/sessions/{id}` reports it: [model] and [provider] are
 * the effective selection for the next turn; [source] says where it comes from:
 * `profile_default` (the chat follows the profile's default), `session_lock` (pinned with
 * POST …/model), `session_override` (a /model override from another surface) or
 * `session_model` (a model saved on the session row). Only `profile_default` follows later
 * changes to the default; whether a chat is pinned never comes from comparing names.
 */
data class ModelSelection(val model: String, val provider: String, val source: String) {
    val inherited: Boolean get() = source == "profile_default"
}

/**
 * Reads `effective_model`, `effective_provider` and `model_source` from a session row. On an
 * older gateway without them, falls back to its `model_config.browser_model_lock` pin (a pin
 * there is certain; no pin can't be told from "unknown", so that gives null).
 */
fun parseModelSelection(row: JSONObject): ModelSelection? {
    val model = row.str("effective_model")
    val source = row.str("model_source")
    if (model.isNotEmpty() && source.isNotEmpty()) return ModelSelection(model, row.str("effective_provider"), source)
    return gatewayPin(row)?.let { ModelSelection(it.model, it.provider, "session_lock") }
}

/**
 * Whether a picker row is the chat's selection. [row] null is "Profile default": checked when
 * the chat inherits. A model row is checked when the chat is pinned to that model (provider
 * compared when both name one), even if it has the same name as today's default.
 */
fun isSelectedRow(row: ModelChoice?, selection: ModelSelection?): Boolean {
    if (selection == null) return false
    if (row == null) return selection.inherited
    if (selection.inherited || row.model != selection.model) return false
    return row.provider.isBlank() || selection.provider.isBlank() || row.provider == selection.provider
}

/** The line shown when "Profile default" can't be applied: the chat keeps its confirmed model. */
fun cannotClearLine(selection: ModelSelection?, reason: String?): String {
    val keeps = selection?.let { " It stays on ${it.model}." }.orEmpty()
    return (reason ?: "This gateway can't return a chat to the profile default.") + keeps
}
