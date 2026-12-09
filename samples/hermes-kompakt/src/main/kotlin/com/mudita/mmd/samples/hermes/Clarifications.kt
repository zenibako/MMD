package com.mudita.mmd.samples.hermes

import org.json.JSONArray
import org.json.JSONObject

/** The authority fences an answer by session, prompt and execution generation. */
data class ClarifyTarget(val sessionId: String, val promptId: String, val generation: Long) {
    fun answerBody(answer: String): Map<String, Any> = mapOf("execution_generation" to generation, "answer" to answer)
}

data class Clarification(
    val target: ClarifyTarget,
    val question: String,
    val choices: List<String>,
    val multiSelect: Boolean,
)

internal fun clarifyTarget(data: JSONObject, sessionId: String = data.str("session_id")): ClarifyTarget? {
    val promptId = data.str("prompt_id")
    val generation = data.opt("execution_generation")?.toString()?.toLongOrNull() ?: return null
    if (sessionId.isBlank() || promptId.isBlank()) return null
    return ClarifyTarget(sessionId, promptId, generation)
}

internal fun parseClarification(data: JSONObject, sessionId: String = data.str("session_id")): Clarification? {
    val target = clarifyTarget(data, sessionId) ?: return null
    val question = data.str("question").takeIf { it.isNotBlank() } ?: return null
    val choices = data.optJSONArray("choices")
    val labels = (0 until (choices?.length() ?: 0)).mapNotNull { (choices?.opt(it) as? String)?.takeIf(String::isNotBlank) }
    return Clarification(target, question, labels, data.optBoolean("multi_select"))
}

/** Hermes accepts multiple choices as a JSON array encoded inside the answer string. */
internal fun selectedAnswer(labels: List<String>): String = JSONArray(labels).toString()

/** A choice longer than this shows in the shortcut bar by its number; the card shows it whole. */
const val CHOICE_SHORTCUT_CHARS = 18

/**
 * The shortcut bar's buttons for a waiting question, as label to the choice it answers: a short
 * choice as itself, a longer one by its number ("2"). Empty for a multi-select question, which
 * is answered on its card.
 */
fun choiceShortcuts(question: Clarification): List<Pair<String, String>> {
    if (question.multiSelect) return emptyList()
    return question.choices.mapIndexed { i, c ->
        val short = c.trim()
        (if (short.length <= CHOICE_SHORTCUT_CHARS && short != "/" && short != "@") short else "${i + 1}") to c
    }.distinctBy { it.first }
}
