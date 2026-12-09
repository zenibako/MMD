package com.mudita.mmd.samples.rex

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import com.mudita.mmd.components.text.TextMMD
import com.mudita.mmd.components.text_field.TextFieldMMD
import kotlinx.coroutines.launch

/**
 * A prompt from the server (Rex's client_prompt_requested: a script or binding asking the
 * user for text or a pick). Shown as a stock bottom sheet over the current screen, oldest
 * first; another app answering first closes it.
 */
@Composable
fun PromptSheets(rex: RexConnection) {
    val prompts by rex.prompts.collectAsState()
    val prompt = prompts.firstOrNull() ?: return
    val scope = rememberCoroutineScope()
    var error by remember(prompt.callId) { mutableStateOf("") }
    var text by remember(prompt.callId) { mutableStateOf(prompt.value ?: "") }
    var picked by remember(prompt.callId) { mutableStateOf(prompt.items.filter { it.selected }.map { it.id }.toSet()) }

    fun answer(text: String? = null, ids: List<String>? = null) {
        scope.launch {
            try {
                rex.reply(prompt, text = text, ids = ids)
            } catch (e: Exception) {
                error = rex.describe(e)
            }
        }
    }

    val placeholder: (@Composable () -> Unit)? =
        prompt.placeholder?.let { p -> @Composable { TextMMD(p, style = MaterialTheme.typography.bodyLarge) } }

    KompaktSheet(prompt.title.ifBlank { "Rex asks" }, onDismiss = { answer() }, closeFilled = false) {
        if (prompt.kind == "pick" && prompt.items.isNotEmpty()) {
            SheetChoices(
                prompt.items,
                label = { listOfNotNull(it.title, it.subtitle).joinToString(" · ") },
                selected = { it.id in picked },
            ) { item ->
                if (prompt.multiple) {
                    picked = if (item.id in picked) picked - item.id else picked + item.id
                } else {
                    answer(ids = listOf(item.id))
                }
            }
            if (prompt.multiple) SheetButton(prompt.confirm ?: "Done", filled = true) { answer(ids = picked.toList()) }
        }
        if (prompt.kind != "pick" || prompt.allowOther) {
            TextFieldMMD(
                value = text,
                onValueChange = { text = it },
                modifier = Modifier.fillMaxWidth(),
                textStyle = MaterialTheme.typography.bodyLarge,
                placeholder = placeholder,
            )
            SheetButton(prompt.confirm ?: "Send", filled = true) { answer(text = text) }
        }
        if (error.isNotBlank()) {
            TextMMD(error, Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
        }
    }
}
