package com.mudita.mmd.samples.rex

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

data class RexSession(val id: String, val label: String, val summary: String? = null, val app: String? = null)

/** A terminal block. [status] is its program status line, if a program reports one. */
data class RexPane(
    val id: String,
    val label: String,
    val focused: Boolean,
    val status: ProgramStatus? = null,
    /** The program in front: the app named by its program status, else the foreground process. */
    val app: String? = null,
    /** Last folder of the foreground process's working directory. */
    val folder: String? = null,
) {
    /** Rex labels most panes "shell", so name them by program and folder: "claude · MMD". */
    val title: String get() = listOfNotNull(app ?: label, folder).joinToString(" · ")
}

/** What a program in a pane reports through Rex's program status protocol (OSC 7501). */
data class ProgramStatus(val state: String, val kind: String?, val title: String?, val msg: String?, val app: String?) {
    val needsYou get() = state == "blocked"
    fun line(): String {
        val who = (app?.takeIf { it.isNotBlank() } ?: title?.takeIf { it.isNotBlank() })
        val what = when (state) {
            "blocked" -> when (kind) {
                "permission" -> "Wants permission"
                "question" -> "Has a question"
                "auth" -> "Needs sign-in"
                else -> "Needs you"
            }
            "working" -> "Working"
            "done" -> "Done"
            "error" -> "Failed"
            else -> "Idle"
        }
        return listOfNotNull(who, what, msg?.takeIf { it.isNotBlank() }).joinToString(" · ")
    }
}

/** A prompt the server asks every connected app to show; the first answer wins. */
data class RexPrompt(
    val callId: String,
    val kind: String,
    val title: String,
    val placeholder: String?,
    val value: String?,
    val confirm: String?,
    val multiple: Boolean,
    val allowOther: Boolean,
    val items: List<Item>,
) {
    data class Item(val id: String, val title: String, val subtitle: String?, val selected: Boolean)
}

/** Keys sent with client.key, as W3C codes in snake_case. */
enum class RexKey(val code: String, val mods: String = "", val codepoint: Int = 0) {
    ENTER("enter"),
    ESCAPE("escape"),
    TAB("tab"),
    UP("arrow_up"),
    DOWN("arrow_down"),
    CTRL_C("key_c", mods = "ctrl", codepoint = 'c'.code),
}

class RexError(val code: String, override val message: String, val status: Int) : Exception(message)

/**
 * A Rex Server control connection (WebSocket `/api/control`, subprotocol `rex.control.v1`,
 * API revision 31). Rex has no tokens: it knows the caller from the transport, here the
 * phone's Tailscale login, so the phone must be signed in as the server's owner.
 *
 * The socket opens on the first call and closes when the app leaves the screen
 * ([close]); there is no background work.
 */
class RexConnection(server: String, @Suppress("unused") private val scope: CoroutineScope) {
    private val host = server.trim()
        .removePrefix("https://").removePrefix("wss://").removePrefix("http://").removePrefix("ws://")
        .substringBefore('/')
    val hostLabel: String? = host.substringBefore('.').takeIf { it.isNotBlank() }

    private val http = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .pingInterval(120, TimeUnit.SECONDS)
        .build()

    private val connectLock = Mutex()
    private var socket: WebSocket? = null
    private var welcome: CompletableDeferred<Unit>? = null
    private val pending = ConcurrentHashMap<String, CompletableDeferred<JSONObject>>()
    private val attached = ConcurrentHashMap.newKeySet<String>()
    private val nextId = AtomicInteger(1)

    private val _prompts = MutableStateFlow<List<RexPrompt>>(emptyList())
    val prompts: StateFlow<List<RexPrompt>> = _prompts.asStateFlow()

    // ---- API ------------------------------------------------------------------------------

    suspend fun sessions(): List<RexSession> {
        val list = call("session.list").optJSONArray("sessions").objects().map {
            RexSession(it.getString("session_id"), it.optString("label").ifBlank { "Untitled" })
        }
        // Summarise each session by its panes' program status, so the list says which one needs you.
        return list.map { s ->
            val panes = runCatching { panes(s.id) }.getOrNull()
            val lead = panes?.let { p -> p.firstOrNull { it.status?.needsYou == true } ?: p.firstOrNull { it.focused } ?: p.firstOrNull() }
            s.copy(summary = panes?.let { summarise(it) }, app = lead?.app)
        }
    }

    suspend fun panes(sessionId: String): List<RexPane> {
        attach(sessionId)
        val view = call("session.view", JSONObject().put("session_id", sessionId))
        val focused = view.optJSONArray("windows").objects()
            .firstOrNull { it.optString("window_id") == view.optString("active_window_id") }
            ?.optString("focused_block_id")
        val blocks = call("session.list_blocks", JSONObject().put("session_id", sessionId))
            .optJSONArray("blocks").objects()
            .filter { it.optString("creator_name").contains("terminal") || it.optString("flavor").contains("terminal") }
        return blocks.mapIndexed { i, b ->
            val id = b.getString("block_id")
            val status = runCatching { programStatus(sessionId, id) }.getOrNull()
            val fg = runCatching { foreground(sessionId, id) }.getOrNull()
            RexPane(
                id = id,
                label = b.optString("label").ifBlank { "Pane ${i + 1}" },
                focused = id == focused,
                status = status,
                app = status?.app ?: fg?.first,
                folder = fg?.second,
            )
        }
    }

    /** The pane's text (scrollback and screen), lines unwrapped, trailing blanks trimmed. */
    suspend fun screenText(sessionId: String, blockId: String): String {
        attach(sessionId)
        val first = blockMethod(
            sessionId, blockId, "com.superlogical.terminal.format",
            JSONObject().put("format", "text").put("trim", true).put("unwrap", true).put("max_bytes", CHUNK),
        )
        val text = StringBuilder(first.optString("content"))
        var blob = if (first.has("id")) first.getLong("id") else null
        var offset = text.toString().toByteArray().size.toLong()
        while (blob != null && offset < MAX_TEXT) {
            val part = blockMethod(
                sessionId, blockId, "com.superlogical.terminal.blob_read",
                JSONObject().put("id", blob).put("offset", offset).put("max_bytes", CHUNK),
            )
            val data = part.optString("data")
            text.append(data)
            offset += data.toByteArray().size
            if (part.optBoolean("eof", true) || data.isEmpty()) blob = null
        }
        return text.toString()
    }

    /** Types [text] into the pane, then Enter if [submit]. */
    suspend fun type(sessionId: String, blockId: String, text: String, submit: Boolean) {
        attach(sessionId)
        val data = if (submit) "$text\r" else text
        if (data.isEmpty()) return
        blockMethod(sessionId, blockId, "com.superlogical.terminal.write", JSONObject().put("data", data))
    }

    suspend fun key(sessionId: String, blockId: String, key: RexKey) {
        attach(sessionId)
        call(
            "client.key",
            JSONObject().put("session_id", sessionId).put("block_id", blockId).put(
                "key",
                JSONObject().put("key", key.code).put("mods", key.mods).put("consumed_mods", "")
                    .put("text", "").put("unshifted_codepoint", key.codepoint)
                    .put("composing", false).put("action", "press"),
            ),
        )
    }

    suspend fun programStatus(sessionId: String, blockId: String): ProgramStatus? {
        val records = blockMethod(sessionId, blockId, "com.superlogical.terminal.program_status", JSONObject())
            .optJSONArray("records").objects()
            .map {
                ProgramStatus(
                    state = it.optString("state"),
                    kind = it.optStringOrNull("kind"),
                    title = it.optStringOrNull("title"),
                    msg = it.optStringOrNull("msg"),
                    app = it.optStringOrNull("effective_app") ?: it.optStringOrNull("app"),
                )
            }
        // Most urgent first: a blocked program, then one working, then the rest.
        return records.minByOrNull { listOf("blocked", "error", "working", "done", "idle").indexOf(it.state).let { i -> if (i < 0) 9 else i } }
    }

    /** The pane's foreground program name and the last folder of its working directory. */
    suspend fun foreground(sessionId: String, blockId: String): Pair<String?, String?>? {
        val p = blockMethod(sessionId, blockId, "com.superlogical.terminal.process", JSONObject())
        val fg = p.optJSONObject("foreground") ?: p.optJSONObject("child") ?: return null
        // Rex's own labelling rule: the first of script, argv0 and name; a login shell's argv0 is "-zsh".
        val name = listOf("script", "argv0", "name").firstNotNullOfOrNull { fg.optStringOrNull(it) }
            ?.removePrefix("-")?.substringAfterLast('/')
        val folder = fg.optStringOrNull("cwd")?.trimEnd('/')?.substringAfterLast('/')?.takeIf { it.isNotBlank() && it != "~" }
        return name to folder
    }

    /** Answers a prompt: text for input prompts, ids for pick prompts, or null to cancel. */
    suspend fun reply(prompt: RexPrompt, text: String? = null, ids: List<String>? = null) {
        val result = when {
            text != null -> JSONObject().put("text", text)
            ids != null -> JSONObject().put("ids", JSONArray(ids))
            else -> JSONObject().put("cancelled", true)
        }
        try {
            call("client.reply", JSONObject().put("call_id", prompt.callId).put("result", result))
        } finally {
            _prompts.update { list -> list.filterNot { it.callId == prompt.callId } }
        }
    }

    fun close() {
        socket?.close(1000, null)
        socket = null
        attached.clear()
        failAll(IOException("closed"))
    }

    /** One plain line for a failure, with the likely fix. */
    fun describe(e: Throwable): String = when (e) {
        is RexError -> when (e.status) {
            403 -> "Rex refused this phone. Sign Tailscale in as the server's owner."
            404 -> "Not found. It may have closed; Refresh."
            else -> "Rex said: ${e.message}"
        }
        is UnknownHostException, is ConnectException, is SocketTimeoutException ->
            "Couldn't reach Rex. Check Tailscale and the server name."
        is kotlinx.coroutines.TimeoutCancellationException -> "Rex didn't answer. Try again."
        else -> "Couldn't connect: ${e.message ?: e.javaClass.simpleName}"
    }

    // ---- Protocol -------------------------------------------------------------------------

    private suspend fun attach(sessionId: String) {
        if (sessionId in attached) return
        call("session.attach", JSONObject().put("session_id", sessionId))
        attached += sessionId
    }

    private suspend fun blockMethod(sessionId: String, blockId: String, method: String, args: JSONObject): JSONObject =
        call(method, JSONObject().put("session_id", sessionId).put("block_id", blockId).put("args", args))

    private suspend fun call(method: String, payload: JSONObject? = null): JSONObject {
        val ws = connected()
        val id = nextId.getAndIncrement().toString()
        val reply = CompletableDeferred<JSONObject>()
        pending[id] = reply
        val msg = JSONObject().put("type", "request").put("id", id).put("method", method)
        if (payload != null) msg.put("payload", payload)
        if (!ws.send(msg.toString())) {
            pending.remove(id)
            throw IOException("connection closed")
        }
        return try {
            withTimeout(CALL_TIMEOUT_MS) { reply.await() }
        } finally {
            pending.remove(id)
        }
    }

    private suspend fun connected(): WebSocket = connectLock.withLock {
        // A socket is kept only once its welcome arrived; failures clear it.
        socket?.let { return@withLock it }
        if (host.isBlank()) throw IOException("No server set")
        val ready = CompletableDeferred<Unit>()
        welcome = ready
        attached.clear()
        val request = Request.Builder()
            .url("wss://$host/api/control")
            .header("Sec-WebSocket-Protocol", "rex.control.v1")
            .build()
        val ws = http.newWebSocket(request, Listener(ready))
        socket = ws
        try {
            withTimeout(CONNECT_TIMEOUT_MS) { ready.await() }
        } catch (e: Throwable) {
            ws.cancel()
            socket = null
            throw e
        }
        ws
    }

    private inner class Listener(private val ready: CompletableDeferred<Unit>) : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            val client = JSONObject().put("kind", "app").put("platform", "other")
                .put("name", "Rex for Kompakt").put("version", "0.1.0").put("label", "Kompakt")
            webSocket.send(JSONObject().put("type", "hello").put("api_revision", API_REVISION).put("client", client).toString())
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            val msg = runCatching { JSONObject(text) }.getOrNull() ?: return
            when (msg.optString("type")) {
                "welcome" -> ready.complete(Unit)
                "response" -> {
                    val reply = pending[msg.optString("id")] ?: return
                    val err = msg.optJSONObject("error")
                    if (err != null) {
                        reply.completeExceptionally(RexError(err.optString("code"), err.optString("message"), err.optInt("status")))
                    } else {
                        reply.complete(msg.optJSONObject("payload") ?: JSONObject())
                    }
                }
                "event" -> onEvent(msg.optJSONObject("payload") ?: return)
            }
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            val error = if (response?.code == 403) RexError("refused", "refused", 403) else t
            ready.completeExceptionally(error)
            if (socket === webSocket) socket = null
            failAll(error)
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
            ready.completeExceptionally(IOException("closed: $code $reason"))
            if (socket === webSocket) socket = null
            failAll(IOException("closed: $code $reason"))
        }
    }

    private fun onEvent(event: JSONObject) {
        val body = event.optJSONObject("payload") ?: JSONObject()
        when (event.optString("type")) {
            "client_prompt_requested" -> parsePrompt(body)?.let { p ->
                _prompts.update { list -> list.filterNot { it.callId == p.callId } + p }
            }
            "client_prompt_ended" -> {
                val id = body.optString("call_id")
                _prompts.update { list -> list.filterNot { it.callId == id } }
            }
        }
    }

    private fun parsePrompt(body: JSONObject): RexPrompt? {
        val p = body.optJSONObject("prompt") ?: return null
        return RexPrompt(
            callId = body.optString("call_id").ifBlank { return null },
            kind = p.optString("kind", "input"),
            title = p.optString("title"),
            placeholder = p.optStringOrNull("placeholder"),
            value = p.optStringOrNull("value"),
            confirm = p.optStringOrNull("confirm"),
            multiple = p.optBoolean("multiple"),
            allowOther = p.optBoolean("allow_other"),
            items = p.optJSONArray("items").objects().map {
                RexPrompt.Item(it.optString("id"), it.optString("title"), it.optStringOrNull("subtitle"), it.optBoolean("selected"))
            },
        )
    }

    private fun failAll(t: Throwable) {
        pending.values.forEach { it.completeExceptionally(t) }
        pending.clear()
    }

    companion object {
        const val API_REVISION = 31
        private const val CHUNK = 262_144
        private const val MAX_TEXT = 1_048_576L
        private const val CALL_TIMEOUT_MS = 15_000L
        private const val CONNECT_TIMEOUT_MS = 12_000L
    }
}

private fun summarise(panes: List<RexPane>): String? {
    val waiting = panes.filter { it.status?.needsYou == true }
    return when {
        waiting.isNotEmpty() -> waiting.first().status!!.line()
        panes.any { it.status?.state == "working" } -> panes.first { it.status?.state == "working" }.status!!.line()
        panes.size == 1 -> "1 pane"
        else -> "${panes.size} panes"
    }
}

private fun JSONArray?.objects(): List<JSONObject> =
    if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

private fun JSONObject.optStringOrNull(name: String): String? =
    if (isNull(name)) null else optString(name).takeIf { it.isNotEmpty() }
