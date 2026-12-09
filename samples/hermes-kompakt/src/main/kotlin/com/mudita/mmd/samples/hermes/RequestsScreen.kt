package com.mudita.mmd.samples.hermes

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.mudita.mmd.components.lazy.LazyColumnMMD
import com.mudita.mmd.components.text.TextMMD
import com.mudita.mmd.components.text_field.TextFieldMMD
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** How often the Requests screen checks again while it's open. */
const val REQUESTS_REFRESH_MS = 15_000L

/**
 * Everything waiting on you, across chats and profiles, answered right here: each request's
 * profile and chat, then the same card the chat shows (Deny / Approve, or a question's choices
 * and Write an answer), and Open chat for context. "Always approve" is left to the chat.
 */
@Composable
fun RequestsScreen(onOpenChat: (WaitingRequest) -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    BackHandler(onBack = onBack)
    var requests by remember { mutableStateOf<List<WaitingRequest>?>(null) }
    var answering by remember { mutableStateOf<String?>(null) }
    // The line under a request once answered, by prompt id.
    val notes = remember { mutableStateMapOf<String, String>() }
    // Answered here: kept off the list even if the server still lists it for a moment.
    val answered = remember { mutableStateMapOf<String, Boolean>() }
    var approveSheet by remember { mutableStateOf<WaitingRequest?>(null) }
    var writing by remember { mutableStateOf<WaitingRequest?>(null) }

    suspend fun refresh() {
        val found = runCatching { scanRequests(SettingsStore.load(context)) }.getOrNull() ?: return
        requests = found.filterNot { answered[it.promptId] == true }
        RequestNotifications.sync(context, requests.orEmpty())
    }
    LaunchedEffect(Unit) {
        while (true) {
            refresh()
            delay(REQUESTS_REFRESH_MS)
        }
    }

    fun answer(r: WaitingRequest, choice: String) {
        if (answering != null) return
        answering = r.promptId
        scope.launch {
            val outcome = runCatching { answerRequest(context, r, choice) }.getOrElse { ApprovalOutcome.Failed(connectionError("no answer", it)) }
            notes[r.promptId] = answeredLine(r, outcome)
            if (outcome !is ApprovalOutcome.Failed) {
                answered[r.promptId] = true
                RequestNotifications.settle(context, r.promptId, answeredLine(r, outcome))
                requests = requests?.filterNot { it.promptId == r.promptId }
            }
            answering = null
        }
    }

    Column(Modifier.fillMaxSize()) {
        MessagesTopBar(label = "", title = "Requests", onBack = onBack)
        val list = requests
        val done = notes.filterKeys { id -> list?.none { it.promptId == id } != false }.values.toList()
        val state = rememberLazyListState()
        VolumeKeysPage(state)
        LazyColumnMMD(Modifier.fillMaxSize(), state = state) {
            items(done) { line -> TextMMD(line, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) }
            when {
                list == null -> item { TextMMD("Checking…", modifier = Modifier.padding(16.dp)) }
                list.isEmpty() -> item { TextMMD("Nothing is waiting on you.", modifier = Modifier.padding(16.dp)) }
                else -> items(list, key = { it.profileSlug + ":" + it.promptId }) { r ->
                    val settings = remember { SettingsStore.load(context) }
                    Column(Modifier.fillMaxWidth().padding(top = 10.dp)) {
                        TextMMD(
                            ProfileNames.label(settings.baseUrl, settings.profile(r.profileSlug)) + " · " + r.sessionTitle,
                            modifier = Modifier.padding(horizontal = 16.dp),
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                        )
                        r.approval?.let { a ->
                            ApprovalCard(
                                a,
                                enabled = answering == null,
                                onDeny = { answer(r, "deny") },
                                onApprove = {
                                    val ways = quickApproveChoices(a)
                                    if (ways.size > 1) approveSheet = r else answer(r, ways.firstOrNull() ?: "once")
                                },
                            )
                        }
                        r.question?.let { q ->
                            ClarificationCard(q, enabled = answering == null, onAnswer = { answer(r, it) }, onWrite = { writing = r })
                        }
                        notes[r.promptId]?.let { TextMMD(it, modifier = Modifier.padding(horizontal = 16.dp)) }
                        Column(Modifier.padding(horizontal = 16.dp)) {
                            SheetButton("Open chat") { onOpenChat(r) }
                        }
                        DashedRowDivider()
                    }
                }
            }
        }
    }
    approveSheet?.let { r ->
        KompaktSheet("Approve ${r.approval?.tool}?", onDismiss = { approveSheet = null }) {
            quickApproveChoices(r.approval!!).forEach { choice ->
                SheetButton(approveChoiceLabel(choice)) {
                    approveSheet = null
                    answer(r, choice)
                }
            }
        }
    }
    writing?.let { r ->
        var text by rememberSaveable(r.promptId) { mutableStateOf("") }
        KompaktSheet(r.question?.question.orEmpty(), onDismiss = { writing = null }, cancelFilled = false) {
            TextFieldMMD(value = text, onValueChange = { text = it }, label = { TextMMD("Your answer") }, modifier = Modifier.fillMaxWidth())
            if (text.isNotBlank()) {
                SheetButton("Send answer", filled = true, enabled = answering == null) {
                    writing = null
                    answer(r, text)
                }
            }
        }
    }
}
