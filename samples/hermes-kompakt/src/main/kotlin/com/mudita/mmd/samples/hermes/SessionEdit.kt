package com.mudita.mmd.samples.hermes

import org.json.JSONObject
import java.util.UUID

/** Snapshot captured when Edit opens. Never replace it with a newer turn on Send. */
data class UndoTarget(val messageId: Long, val revision: Long, val generation: Long) {
    fun json() = JSONObject().put("target_message_id", messageId)
        .put("expected_revision", revision).put("expected_generation", generation)

    companion object {
        fun parse(o: JSONObject): UndoTarget {
            fun integer(k: String): Long = o.get(k).toString().toLong().also { require(it >= 0) }
            return UndoTarget(integer("target_message_id"), integer("expected_revision"), integer("expected_generation"))
        }
    }
}

data class SessionEdit(
    val target: UndoTarget,
    val requestId: String,
    // Persist before opening the replacement stream. A lost response must never trigger a blind resend.
    val submitted: String? = null,
) {
    /** After an uncertain stream submission, only an explicit "Keep as draft" allows a new send. */
    val canSubmit: Boolean get() = submitted == null

    suspend fun dispatch(
        text: String,
        rewind: suspend (SessionEdit) -> Unit,
        saveDispatched: (SessionEdit) -> Unit,
        send: (SessionEdit) -> Unit,
    ) {
        check(canSubmit)
        rewind(this)
        val dispatched = copy(submitted = text)
        saveDispatched(dispatched)
        send(dispatched)
    }

    fun undoBody() = target.json().put("request_id", requestId)
    fun encode(): String = undoBody().put("submitted", submitted).toString()

    companion object {
        fun begin(message: ChatMessage, target: UndoTarget): SessionEdit {
            require(message.role == "user" && message.kind == MessageKind.CONVERSATION &&
                message.id?.toLongOrNull() == target.messageId) { "The last turn changed. Open the latest message to edit." }
            return SessionEdit(target, UUID.randomUUID().toString())
        }

        fun decode(value: String): SessionEdit {
            val o = JSONObject(value)
            return SessionEdit(UndoTarget.parse(o), o.getString("request_id"), if (o.has("submitted")) o.getString("submitted") else null)
        }
    }
}

/** A start frame may precede durable admission. Wait for actual turn work or completion. */
fun ChatEvent.confirmsReplacement(): Boolean = when (this) {
    is ChatEvent.Delta, is ChatEvent.Tool, is ChatEvent.Done, is ChatEvent.Approval,
    is ChatEvent.Clarify, is ChatEvent.Commentary, ChatEvent.Reasoned, ChatEvent.Queued -> true
    else -> false
}
