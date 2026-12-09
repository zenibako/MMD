@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package com.mudita.mmd.samples.hermes

import androidx.compose.foundation.clickable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.height
import com.mudita.mmd.components.switcher.SwitchMMD
import androidx.compose.runtime.snapshotFlow
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.foundation.layout.widthIn
import com.mudita.mmd.components.menus.DropdownMenuItemMMD
import com.mudita.mmd.components.menus.DropdownMenuMMD
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material.icons.filled.MoreVert
import com.mudita.mmd.components.divider.HorizontalDividerMMD
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.TextRange
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.activity.compose.BackHandler
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.Icon
import androidx.compose.material.icons.outlined.Check
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.runtime.getValue
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.focus.FocusRequester
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mudita.mmd.components.buttons.ButtonMMD
import com.mudita.mmd.components.buttons.OutlinedButtonMMD
import com.mudita.mmd.components.lazy.LazyColumnMMD
import com.mudita.mmd.components.text.TextMMD
import com.mudita.mmd.components.text_field.TextFieldMMD
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

// All screens follow the same E Ink rules: static lists, explicit "Refresh" instead of
// auto-polling, and agent replies rendered once when complete rather than token by token.

@Composable
fun SessionsScreen(
    onOpen: (sessionId: String, title: String, profileSlug: String, source: String) -> Unit,
    onSettings: () -> Unit,
    onRequests: () -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var settings by remember { mutableStateOf(SettingsStore.load(context)) }
    // A new client (and session list) whenever the active profile changes.
    val client = remember(settings.active) { HermesClient(settings) }
    val profileName = client.profileLabel()
    LaunchedEffect(client) { client.profileName() }
    var sessions by remember { mutableStateOf<List<SessionSummary>>(emptyList()) }
    // Requests waiting on you in any profile's recent chats, checked while the list is open.
    var waiting by remember { mutableStateOf<List<WaitingRequest>>(emptyList()) }
    LaunchedEffect(settings) {
        while (true) {
            runCatching { scanRequests(settings) }.getOrNull()?.let { waiting = it }
            delay(30_000)
        }
    }
    var hiddenGroups by remember { mutableStateOf(SettingsStore.hiddenSessionGroups(context)) }
    var status by remember { mutableStateOf("Loading…") }
    val today = rememberToday()
    val use24h = android.text.format.DateFormat.is24HourFormat(context)

    val currentClient by rememberUpdatedState(client)
    var refreshJob by remember { mutableStateOf<Job?>(null) }

    fun refresh() {
        refreshJob?.cancel()
        val c = client
        refreshJob = scope.launch {
            status = "Loading…"
            val result = runCatching { c.listSessions() }
            // A late answer for a profile we've since switched away from must not land here:
            // its session ids would be opened with the new profile's routes and key.
            if (!isActive || c !== currentClient) return@launch
            result
                .onSuccess { sessions = it; status = "" }
                .onFailure { status = connectionError("Couldn't load sessions", it) }
        }
    }
    LaunchedEffect(client) {
        sessions = emptyList()
        refresh()
    }

    fun switchProfile(to: HermesProfile) {
        if (to.slug == settings.active.slug) return
        SettingsStore.setActiveProfile(context, to.slug)
        settings = settings.copy(activeProfile = to.slug)
    }

    val newChat = remember { NewChatChooser() }

    // Creates one chat in [profile] (the active one for a tap on "+", or the one picked from
    // the long-press chooser) and opens it; a second request while one runs is ignored.
    fun newSession(profile: HermesProfile = settings.active) {
        if (!newChat.beginCreate()) return
        val active = profile.slug == client.profile.slug
        val c = if (active) client else HermesClient(settings, profile)
        scope.launch {
            try {
                // No title: Hermes names the session from its first message (auto-titling).
                runCatching { c.createSession() }
                    // A tap's chat belongs to the profile it was made in; if you've switched
                    // profiles meanwhile, it isn't opened under the new one.
                    .onSuccess { if (!active || c === currentClient) onOpen(it, "", profile.slug, "api_server") }
                    // An error from a profile we've since left belongs to that profile, not this list.
                    .onFailure {
                        if (it is CancellationException) throw it
                        if (!active || c === currentClient) status = connectionError("Couldn't start a session", it)
                    }
            } finally {
                newChat.endCreate()
            }
        }
    }

    var profileMenu by remember { mutableStateOf(false) }
    var moreSheet by remember { mutableStateOf(false) }
    // The session whose long-press sheet (pin / unpin) is open.
    var sessionSheet by remember { mutableStateOf<SessionSummary?>(null) }
    var deleteConfirm by remember { mutableStateOf<SessionSummary?>(null) }
    var filterSheet by remember { mutableStateOf(false) }

    fun delete(s: SessionSummary) {
        val c = client
        scope.launch {
            runCatching { c.deleteSession(s.id) }
                .onSuccess { if (c === currentClient) refresh() }
                .onFailure {
                    if (it is CancellationException) throw it
                    if (c === currentClient) status = connectionError("Couldn't delete the session", it)
                }
        }
    }

    fun setPinned(s: SessionSummary, pinned: Boolean) {
        val c = client
        scope.launch {
            runCatching { c.setPinned(s.id, pinned) }
                .onSuccess { if (c === currentClient) refresh() }
                .onFailure {
                    if (it is CancellationException) throw it
                    if (c === currentClient) status = connectionError("Couldn't update the pin", it)
                }
        }
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            // Like the Messages list: one bold title (the profile, as Messages shows "SMS"), plain
            // icons, and the main action as a filled "+".
            // The profile name is the switcher (with more than one profile), so the name gets the
            // width a separate icon would take.
            MessagesTopBar(
                label = "",
                title = profileName,
                onTitleClick = if (settings.profiles.size > 1) ({ profileMenu = true }) else null,
                titleClickLabel = "Switch profile",
                titleMenu = {
                    ProfileDropdown(
                        settings,
                        expanded = profileMenu,
                        onSelect = {
                            profileMenu = false
                            switchProfile(it)
                        },
                        onDismiss = { profileMenu = false },
                    )
                },
            ) {
                // Refresh and Settings live in the ⋮ sheet, leaving the width to the name.
                BarIcon(Icons.Filled.MoreVert, "More") { moreSheet = true }
                // "+" makes a chat in the active profile and says which; with several profiles,
                // a long press picks another from the same menu as the title's.
                Box {
                    PrimaryBarIcon(
                        newChatLabel(profileName),
                        onLongClick = if (settings.profiles.size > 1) ({ newChat.show(settings.profiles.size) }) else null,
                        longClickLabel = "Choose a profile for the new chat",
                    ) { newSession() }
                    ProfileDropdown(
                        settings,
                        expanded = newChat.open,
                        onSelect = { picked -> newChat.choose(picked)?.let { newSession(it) } },
                        onDismiss = { newChat.dismiss() },
                    )
                }
            }
            if (status.isNotBlank()) TextMMD(status, modifier = Modifier.padding(16.dp))
            // Requests waiting on you anywhere: one line that opens the Requests screen.
            waitingLine(waiting.size)?.let { line ->
                Column(Modifier.fillMaxWidth().clickable(onClickLabel = "Answer requests", onClick = onRequests)) {
                    TextMMD(
                        line,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    DashedRowDivider()
                }
            }
            val sessionsState = rememberLazyListState()
            VolumeKeysPage(sessionsState)
            LazyColumnMMD(Modifier.fillMaxSize(), state = sessionsState) {
                items(filterSessions(sessions, hiddenGroups), key = { it.id }) { s ->
                    // Messages-list row: bold name on one line, date at the right, then one line of
                    // preview (Hermes's preview, else the source), flagged when read-only.
                    Column(
                        Modifier.fillMaxWidth()
                            .combinedClickable(
                                onClickLabel = "Open",
                                onLongClickLabel = if (s.pinned) "Unpin" else "Pin",
                                onLongClick = { sessionSheet = s },
                                onClick = { onOpen(s.id, s.title, client.profile.slug, s.source) },
                            )
                            // End padding too: LazyColumnMMD only draws its scrollbar when the
                            // list can scroll, so a short list would put the time at the edge.
                            // Stock message-list row: 72 dp, text at 16 dp.
                            .heightIn(min = 72.dp)
                            .padding(start = 16.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
                    ) {
                        val waits = waiting.firstOrNull { it.profileSlug == client.profile.slug && it.sessionId == s.id }
                        val isNew = remember(s.updated) { isNewSince(s.updated, SettingsStore.lastOpened(context, client.profile.slug, s.id)) }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            // Changed since you last had it open: a black dot before the title.
                            if (isNew) {
                                Box(
                                    Modifier.padding(end = 8.dp).size(10.dp).background(Color.Black, androidx.compose.foundation.shape.CircleShape)
                                        .semantics { contentDescription = "New" },
                                )
                            }
                            if (s.pinned) {
                                Icon(PinOutline, contentDescription = "Pinned", tint = Color.Black, modifier = Modifier.padding(end = 6.dp).size(20.dp))
                            }
                            TextMMD(
                                sessionTitleOrPlaceholder(s.title),
                                modifier = Modifier.weight(1f),
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            TextMMD(
                                formatUpdated(s.updated, today, use24h),
                                modifier = Modifier.padding(start = 12.dp),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                        val preview = s.preview.lineSequence().firstOrNull { it.isNotBlank() }?.trim() ?: s.source
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (s.isReadOnly) ReadOnlyIcons(s.source, 18.dp)
                            // Waiting on you: the label in bold before the preview.
                            waits?.let { TextMMD(it.label, style = MaterialTheme.typography.labelMedium, maxLines = 1) }
                            TextMMD(
                                preview,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    DashedRowDivider()
                }
            }
        }
        sessionSheet?.let { s ->
            KompaktSheet(sessionTitleOrPlaceholder(s.title), onDismiss = { sessionSheet = null }) {
                SheetButton(if (s.pinned) "Unpin" else "Pin to top") {
                    sessionSheet = null
                    setPinned(s, !s.pinned)
                }
                SheetButton("Delete") {
                    sessionSheet = null
                    deleteConfirm = s
                }
            }
        }
        deleteConfirm?.let { s ->
            KompaktSheet("Delete this session?", onDismiss = { deleteConfirm = null }, cancelFilled = false) {
                TextMMD(
                    sessionTitleOrPlaceholder(s.title),
                    modifier = Modifier.fillMaxWidth(),
                    style = MaterialTheme.typography.bodyLarge,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                SheetButton("Delete", filled = true) {
                    deleteConfirm = null
                    delete(s)
                }
            }
        }
        if (filterSheet) {
            KompaktSheet("Show", onDismiss = { filterSheet = false }, cancelLabel = "Done") {
                SessionGroup.entries.forEach { g ->
                    SheetToggle(g.label, checked = g !in hiddenGroups) { show ->
                        hiddenGroups = if (show) hiddenGroups - g else hiddenGroups + g
                        SettingsStore.setHiddenSessionGroups(context, hiddenGroups)
                    }
                }
            }
        }
        if (moreSheet) {
            KompaktSheet("Menu", onDismiss = { moreSheet = false }) {
                SheetButton("Refresh") {
                    moreSheet = false
                    refresh()
                }
                SheetButton(if (hiddenGroups.isEmpty()) "Filter" else "Filter (some hidden)") {
                    moreSheet = false
                    filterSheet = true
                }
                SheetButton("Settings") {
                    moreSheet = false
                    onSettings()
                }
            }
        }
    }
}

@Composable
fun ChatScreen(
    sessionId: String,
    title: String,
    profileSlug: String,
    source: String,
    onOpenSession: (sessionId: String, title: String) -> Unit,
    onBack: () -> Unit,
    // From a link: the message to open at instead of the newest.
    anchorMessageId: String? = null,
) {
    // A chat opened from a link starts without its source; the session row fills it in.
    var sessionSource by remember { mutableStateOf(source) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // Hermes names a new session from its first message; shown once it has.
    var shownTitle by remember { mutableStateOf(title) }
    val readOnly = isReadOnlySession(sessionSource, shownTitle.ifBlank { title }, sessionId)
    val client = remember {
        val settings = SettingsStore.load(context)
        HermesClient(settings, settings.profile(profileSlug))
    }
    val profileName = client.profileLabel()
    // The chat's model as the gateway last confirmed it (GET /api/sessions/{id}: effective
    // model and where it comes from); null until that answer arrives. The app never decides
    // pinned vs inherited itself. Keyed per server, profile and session: the draft and the
    // reading position.
    val modelKey = remember { sessionModelKey(SettingsStore.load(context).baseUrl, profileSlug, sessionId) }
    // While this chat is open its requests show inline, so they get no notification; leaving it
    // marks it read for the list's "new" dot.
    DisposableEffect(profileSlug, sessionId) {
        val here = profileSlug to sessionId
        RequestNotifications.openChat = here
        SettingsStore.setLastOpened(context, profileSlug, sessionId)
        onDispose {
            if (RequestNotifications.openChat == here) RequestNotifications.openChat = null
            SettingsStore.setLastOpened(context, profileSlug, sessionId)
        }
    }
    var selection by remember { mutableStateOf<ModelSelection?>(null) }
    // How this gateway clears a pin (from /v1/capabilities); null: it can't.
    var clearEndpoint by remember { mutableStateOf<Pair<String, String>?>(null) }
    var undoSupported by remember { mutableStateOf(false) }
    var edit by remember { mutableStateOf(SettingsStore.sessionEdit(context, modelKey)) }
    var editNote by remember { mutableStateOf<String?>(null) }
    var editLoading by remember { mutableStateOf(false) }
    var modelSaving by remember { mutableStateOf(false) }
    var lockError by remember { mutableStateOf<String?>(null) }

    // Re-reads the session row: the model selection, and the source and title a linked chat
    // starts without. A failed read keeps the last confirmed selection.
    suspend fun reloadSessionRow(): Boolean {
        val row = client.session(sessionId) ?: return false
        if (sessionSource.isBlank()) sessionSource = row.str("source")
        if (shownTitle.isBlank()) row.str("title").takeIf { it.isNotBlank() }?.let { shownTitle = it }
        parseModelSelection(row)?.let { selection = it }
        return true
    }

    fun refreshSessionRow() {
        scope.launch { reloadSessionRow() }
    }
    LaunchedEffect(sessionId) {
        val caps = client.capabilities()
        clearEndpoint = caps?.let(::clearModelEndpoint)
        undoSupported = caps?.optJSONObject("features")?.optBoolean("session_undo") == true
        refreshSessionRow()
    }
    LaunchedEffect(Unit) { client.profileName() }
    val messages = remember { mutableStateListOf<ChatMessage>() }
    // What you were typing, kept across leaving the chat, sleep and alerts.
    var draft by remember {
        val saved = SettingsStore.draft(context, modelKey)
        mutableStateOf(TextFieldValue(saved, TextRange(saved.length)))
    }
    var working by remember { mutableStateOf<String?>("Loading…") }
    // The thinking verb on show, so the next one differs.
    var thinkingVerb by remember { mutableStateOf<String?>(null) }
    // What your next message replies to; sent as the gateway's [Replying to…: "…"] pointer.
    var replyTo by remember { mutableStateOf<ReplyTarget?>(null) }
    // The message whose long-press actions are open.
    var messageSheet by remember { mutableStateOf<ChatMessage?>(null) }

    fun authorOf(m: ChatMessage): String = m.sender ?: if (m.role == "user") "You" else profileName

    // The agent's own replies are "your previous message" to it; yours and other agents' aren't.
    fun replyTargetFor(m: ChatMessage, text: String) =
        ReplyTarget(text, toAgent = m.role != "user" && m.sender == null, author = authorOf(m))

    // Explicit flags rather than the status text, which changes while a turn runs.
    var historyLoaded by remember { mutableStateOf(false) }
    var sending by remember { mutableStateOf(false) }
    // Whether new messages should scroll the chat; off while you are reading further up.
    var followBottom by remember { mutableStateOf(true) }
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current

    var historyFailed by remember { mutableStateOf(false) }
    // Fork progress is shown apart from history status, which a late history load would clear.
    var forking by remember { mutableStateOf(false) }
    var forkStatus by remember { mutableStateOf<String?>(null) }
    var historyAttempt by remember { mutableStateOf(0) }
    LaunchedEffect(sessionId, historyAttempt) {
        historyFailed = false
        working = "Loading…"
        // One quiet retry: after waking or switching networks, Tailscale can take a few
        // seconds to reconnect, and the first connect times out.
        val result = runCatching { client.messages(sessionId) }.recoverCatching {
            if (it is CancellationException) throw it
            delay(3_000)
            client.messages(sessionId)
        }
        result
            .onSuccess {
                messages.clear()
                messages.addAll(it)
                working = null
                // Sending waits for this, so the history snapshot can't replace a message sent
                // meanwhile, and a later Retry can't wipe a message that never reached Hermes.
                historyLoaded = true
            }
            .onFailure {
                if (it is CancellationException) throw it
                Log.w("Hermes", "History load failed", it)
                working = connectionError("Couldn't load history", it)
                historyFailed = true
            }
    }

    // Hermes writes a quick title at the turn's start and may upgrade it with a model shortly
    // after; read it once now and once a little later.
    fun refreshTitle() {
        scope.launch {
            for (wait in listOf(0L, 8_000L)) {
                delay(wait)
                client.sessionTitle(sessionId)?.let { shownTitle = it }
            }
        }
    }

    var modelSheet by remember { mutableStateOf(false) }
    // The choices and the profile's default, loaded on open so the header can name the model a
    // chat inherits, and again from the model sheet if that first load failed.
    var catalog by remember { mutableStateOf<Pair<List<ModelChoice>, ModelChoice?>?>(null) }
    var catalogError by remember { mutableStateOf<String?>(null) }
    var catalogLoading by remember { mutableStateOf(false) }

    fun loadCatalog() {
        if (catalog != null || catalogLoading) return
        catalogLoading = true
        catalogError = null
        scope.launch {
            runCatching { client.modelOptions() }
                .onSuccess { (providers, default) -> catalog = pickerRows(modelChoices(providers), default) to default }
                .onFailure { if (it !is CancellationException) catalogError = connectionError("Couldn't load models", it) }
            catalogLoading = false
        }
    }
    LaunchedEffect(Unit) { loadCatalog() }

    fun openModelSheet() {
        modelSheet = true
        lockError = null
        loadCatalog()
        // Another surface may have changed the model since: show the gateway's current answer.
        refreshSessionRow()
    }

    // A failed turn: the message that failed and one readable line about why, shown under it.
    var failure by remember { mutableStateOf<Pair<String, String>?>(null) }
    // The reply so far while it streams, in whole paragraphs only (see completedParagraphs).
    var live by remember { mutableStateOf<String?>(null) }
    // A tool call the run is waiting on you to allow, and the quiet line once it's answered.
    var approval by remember { mutableStateOf<ApprovalRequest?>(null) }
    var approvalNote by remember { mutableStateOf<String?>(null) }
    var approveSheet by remember { mutableStateOf(false) }
    var answering by remember { mutableStateOf(false) }

    val questions = remember { mutableStateListOf<Clarification>() }
    var questionRevision by remember { mutableStateOf(0L) }
    var writingAnswer by remember { mutableStateOf<ClarifyTarget?>(null) }
    var submittingAnswer by remember { mutableStateOf<ClarifyTarget?>(null) }
    var questionNote by remember { mutableStateOf<String?>(null) }

    fun showQuestion(question: Clarification) {
        if (questions.none { it.target == question.target }) {
            questions.add(question)
            questionRevision++
            questionNote = null
        }
    }

    fun closeQuestion(target: ClarifyTarget) {
        if (questions.removeAll { it.target == target }) {
            questionRevision++
            if (writingAnswer == target) writingAnswer = null
            if (submittingAnswer != target) questionNote = "Already handled."
        }
    }

    fun answerQuestion(target: ClarifyTarget, answer: String) {
        if (submittingAnswer != null || questions.none { it.target == target }) return
        submittingAnswer = target
        scope.launch {
            try {
                when (val result = client.answerClarification(target, answer)) {
                    is ApprovalOutcome.Answered -> {
                        closeQuestion(target)
                        questionNote = "Answer sent."
                    }
                    ApprovalOutcome.AlreadyResolved -> {
                        closeQuestion(target)
                        questionNote = "Already handled."
                    }
                    is ApprovalOutcome.Failed -> questionNote = "Couldn't answer: ${result.message}"
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                questionNote = connectionError("Couldn't answer", e)
            } finally {
                submittingAnswer = null
            }
        }
    }

    // A waiting approval that the run moved past was answered somewhere else.
    fun approvalMovedOn() {
        if (approval != null) {
            approvalNote = approvalOutcomeLine(ApprovalOutcome.AlreadyResolved, approval!!.tool)
            approval = null
            approveSheet = false
        }
    }

    fun answerApproval(choice: String) {
        val request = approval ?: return
        if (answering) return
        answering = true
        scope.launch {
            val outcome = try {
                client.answerApproval(request, choice)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ApprovalOutcome.Failed(connectionError("no answer from Hermes", e))
            } finally {
                // Also when the chat is left mid-request, so a reopened card isn't stuck disabled.
                answering = false
            }
            approvalNote = approvalOutcomeLine(outcome, request.tool)
            // Keep the card on a failure, so you can try again or answer elsewhere.
            if (outcome !is ApprovalOutcome.Failed && approval == request) {
                approval = null
                if (sending) working = "Working…"
            }
        }
    }

    // After the connection dropped: if Hermes finished the reply anyway, show the history with
    // it instead of a failure, so Retry never sends a message twice. Else the failure line.
    suspend fun reconcileAfterDrop(text: String, reason: String) {
        working = "Checking whether Hermes finished…"
        val history = runCatching { client.messages(sessionId) }.getOrNull()
        working = null
        if (history != null && completedReplyAfter(history, text) != null) {
            messages.clear()
            messages.addAll(history)
            failure = null
        } else {
            failure = text to reason
        }
    }

    // Runs one turn for [text], already shown as your message.
    fun runTurn(text: String, replacement: SessionEdit? = null) {
        // Watch for approvals and questions for a while, in case you leave the app meanwhile.
        RequestWatch.start(context)
        failure = null
        live = null
        approval = null
        approvalNote = null
        questionNote = null
        questionRevision++
        // You just sent it: show it, even if you had scrolled up.
        followBottom = true
        // Hermes's own words for the model at work; the indicator beside it ticks once a second.
        thinkingVerb = nextThinkingVerb(thinkingVerb)
        working = thinkingLine(thinkingVerb!!)
        sending = true
        // The model this chat should answer with, to notice a fallback.
        val expected = selection?.model
        scope.launch {
            try {
                // Tools this turn used, for the "Used …" line placed before the reply.
                val usedTools = mutableListOf<String>()
                val turnQuestions = mutableSetOf<ClarifyTarget>()
                val buffer = StringBuilder()
                runCatching {
                    client.chatStream(sessionId, text).collect { e ->
                        if (replacement != null && edit == replacement && e.confirmsReplacement()) {
                            // Preserve anything typed since Send, including after a slow connection.
                            val remainder = draft.text.takeUnless { it.trim() == text }.orEmpty()
                            SettingsStore.saveEdit(context, modelKey, null, remainder)
                            edit = null
                            editNote = null
                            if (remainder.isEmpty()) draft = TextFieldValue("")
                        }
                        when (e) {
                            // Show which tool is running, but don't repaint per token.
                            is ChatEvent.Tool -> {
                                // A tool finishing means the run got past the approval.
                                if (e.phase == "completed" || e.phase == "failed") approvalMovedOn()
                                usedTools += e.name
                                if (e.phase == "started" || e.phase == "progress") {
                                    toolLine(e.name, e.detail)?.let { working = it }
                                } else {
                                    // Back to the model, which reads the result: a new verb, as the CLI.
                                    thinkingVerb = nextThinkingVerb(thinkingVerb)
                                    working = thinkingLine(thinkingVerb!!)
                                }
                            }
                            // Redraw only when a paragraph completes.
                            is ChatEvent.Delta -> {
                                approvalMovedOn()
                                buffer.append(e.text)
                                val ready = completedParagraphs(buffer.toString())
                                if (ready.length > (live?.length ?: 0)) {
                                    live = ready
                                    working = null
                                }
                            }
                            is ChatEvent.Done -> {
                                turnQuestions.forEach(::closeQuestion)
                                toolCallEntry(usedTools, System.currentTimeMillis())?.let { messages.add(it) }
                                e.finalText?.takeIf { it.isNotBlank() }?.let {
                                    messages.add(
                                        ChatMessage(
                                            "assistant",
                                            it,
                                            System.currentTimeMillis(),
                                            footer = answeredByLabel(e.servedModel, expected),
                                        ),
                                    )
                                }
                                live = null
                                working = null
                                approval = null
                                approveSheet = false
                                if (shownTitle.isBlank()) refreshTitle()
                                refreshSessionRow()
                                if (undoSupported && sessionSource == "api_server") {
                                    // Replace optimistic rows with gateway ids for the next edit.
                                    val history = runCatching { client.messages(sessionId) }.getOrNull()
                                    if (history != null) {
                                        messages.clear()
                                        messages.addAll(history)
                                    }
                                }
                            }
                            // The model's note between steps: a quiet interim line in the chat
                            // (not the reply), and the status line until the next event.
                            is ChatEvent.Commentary -> {
                                messages.add(ChatMessage("assistant", e.text.trim(), System.currentTimeMillis(), interim = true))
                                if (e.alreadyStreamed) {
                                    buffer.replace(0, buffer.length, withoutCommentary(buffer.toString(), e.text.trim()))
                                    live = completedParagraphs(buffer.toString()).ifEmpty { null }
                                }
                                if (live == null) commentaryLine(e.text)?.let { working = it }
                            }
                            is ChatEvent.Started -> if (live == null && approval == null) {
                                thinkingVerb = nextThinkingVerb(thinkingVerb)
                                working = thinkingLine(thinkingVerb!!)
                            }
                            is ChatEvent.Reasoned -> if (live == null && approval == null) {
                                thinkingVerb = nextThinkingVerb(thinkingVerb)
                                working = thinkingLine(thinkingVerb!!)
                            }
                            is ChatEvent.Queued -> working = "Queued behind another turn…"
                            is ChatEvent.Approval -> {
                                approval = e.request
                                approvalNote = null
                                working = "Waiting for your approval"
                            }
                            is ChatEvent.Clarify -> {
                                turnQuestions.add(e.request.target)
                                showQuestion(e.request)
                            }
                            is ChatEvent.ClarifySettled -> closeQuestion(e.target)
                            is ChatEvent.Failed -> {
                                if (!e.connectionLost) turnQuestions.forEach(::closeQuestion)
                                live = null
                                working = null
                                approval = null
                                approveSheet = false
                                if (e.connectionLost) {
                                    reconcileAfterDrop(text, runFailureLine(e.reason))
                                } else {
                                    failure = text to (commandRefusalLine(text, e.reason) ?: runFailureLine(e.reason))
                                }
                            }
                        }
                    }
                }.onFailure {
                    if (it is CancellationException) throw it
                    live = null
                    working = null
                    // A refused turn (e.g. 409 session_active_turn while another window is
                    // answering) is a failure line with Retry like any other. A dropped
                    // connection may have left a finished reply behind: check first.
                    if (it is HermesApiException || it is ProfileUnknownException) {
                        failure = text to (commandRefusalLine(text, it.message.orEmpty()) ?: sendFailureLine(it))
                    } else {
                        reconcileAfterDrop(text, sendFailureLine(it))
                    }
                }
            } finally {
                if (replacement != null) {
                    // Retrying a failed reply here could submit the replacement a second time.
                    if (edit == replacement) editNote = "Delivery unconfirmed. Check the chat before sending again."
                    else failure?.let { working = it.second }
                    failure = null
                }
                sending = false
            }
        }
    }

    // @mentions route only in bot rooms and Bot Chat. Known handles: the phone's profiles and
    // agents that wrote into this chat; a bot room also takes @all and @everyone.
    val mentionChat = mentionsRoute(sessionSource, shownTitle.ifBlank { title }, sessionId)
    val botChat = isBotChat(sessionSource, shownTitle.ifBlank { title }, sessionId)
    val mentionCandidates = remember(mentionChat, messages.size) {
        if (!mentionChat) {
            emptyList()
        } else {
            val settings = SettingsStore.load(context)
            val fromProfiles = profileCandidates(settings.profiles.map { it.slug to ProfileNames.label(settings.baseUrl, it) })
            val seen = messages.mapNotNull { m -> m.senderHandle?.let { MentionCandidate(it, m.sender ?: it) } }
            (fromProfiles + seen).distinctBy { it.handle.lowercase() }
        }
    }
    val knownHandles = remember(mentionCandidates, sessionSource) {
        mentionCandidates.map { it.handle }.toSet() + if (sessionSource == "bot_room") ROOM_WIDE_HANDLES else emptySet()
    }
    // Typing on a hardware keyboard anywhere in the chat starts the message: the first key goes
    // into the field and focuses it (Enter just focuses it).
    val messageFocus = remember { FocusRequester() }
    var messageFocused by remember { mutableStateOf(false) }
    DisposableEffect(readOnly) {
        val handler: (Char?) -> Boolean = handler@{ ch ->
            if (readOnly || messageFocused || writingAnswer != null) return@handler false
            runCatching { messageFocus.requestFocus() }
            if (ch != null) {
                val (text, cursor) = appendTyped(draft.text, ch)
                draft = TextFieldValue(text, TextRange(cursor))
                SettingsStore.setDraft(context, modelKey, text)
            }
            true
        }
        HardwareKeys.startTyping = handler
        onDispose { if (HardwareKeys.startTyping === handler) HardwareKeys.startTyping = null }
    }

    var commandsSheet by remember { mutableStateOf(false) }
    // A slash command's result, shown in the status line until the next one or a send.
    var commandNote by remember { mutableStateOf<String?>(null) }

    // A send held back because a mention names nobody here; Send anyway goes ahead.
    var mentionWarning by remember { mutableStateOf<String?>(null) }
    // The warning for a Hermes slash command the app can't run (see unknownSlashCommand).
    var commandWarning by remember { mutableStateOf<String?>(null) }

    // Runs a typed slash command with the app's own API calls (Hermes's API doesn't run them).
    fun runSlash(input: SlashInput) {
        commandNote = null
        when (input.command) {
            SlashCommand.MODEL -> openModelSheet()
            SlashCommand.HELP -> commandNote = slashHelp()
            SlashCommand.RETRY -> {
                val last = failure?.first ?: messages.lastOrNull { it.role == "user" && it.kind == MessageKind.CONVERSATION }?.text
                if (last == null) {
                    commandNote = "Nothing to send again yet."
                } else {
                    if (failure == null) messages.add(ChatMessage("user", last, System.currentTimeMillis()))
                    runTurn(last)
                }
            }
            SlashCommand.NEW -> scope.launch {
                runCatching { client.createSession() }
                    .onSuccess { onOpenSession(it, "") }
                    .onFailure {
                        if (it is CancellationException) throw it
                        commandNote = connectionError("Couldn't start a chat", it)
                    }
            }
            SlashCommand.TITLE -> if (input.arg.isBlank()) {
                commandNote = "Type a name after /title."
            } else {
                scope.launch {
                    runCatching { client.setTitle(sessionId, input.arg) }
                        .onSuccess {
                            shownTitle = input.arg
                            commandNote = "Renamed."
                        }
                        .onFailure {
                            if (it is CancellationException) throw it
                            commandNote = connectionError("Couldn't rename", it)
                        }
                }
            }
            SlashCommand.PIN, SlashCommand.UNPIN -> scope.launch {
                val pin = input.command == SlashCommand.PIN
                runCatching { client.setPinned(sessionId, pin) }
                    .onSuccess { commandNote = if (pin) "Pinned to the top of the list." else "Unpinned." }
                    .onFailure {
                        if (it is CancellationException) throw it
                        commandNote = connectionError("Couldn't change the pin", it)
                    }
            }
        }
    }

    fun send(force: Boolean = false) {
        val text = draft.text.trim()
        // A clarify question is waiting (its turn is paused on it): what you type answers it.
        questions.firstOrNull()?.let { asked ->
            if (text.isNotEmpty() && submittingAnswer == null) {
                answerQuestion(asked.target, text)
                draft = TextFieldValue("")
                SettingsStore.setDraft(context, modelKey, "")
                keyboard?.hide()
            }
            return
        }
        // A reply may go without text of its own: just the quote, as on the messaging platforms.
        if ((text.isEmpty() && replyTo == null) || !historyLoaded || sending || editLoading) return
        val pending = edit
        if (pending != null) {
            if (!pending.canSubmit || !undoSupported) return
            sending = true
            keyboard?.hide()
            focusManager.clearFocus()
            scope.launch {
                try {
                    SettingsStore.saveEdit(context, modelKey, pending, draft.text)
                    pending.dispatch(text,
                        rewind = { client.rewind(sessionId, it) },
                        saveDispatched = {
                            SettingsStore.saveEdit(context, modelKey, it, draft.text)
                            edit = it
                        },
                        send = { dispatched ->
                            val firstRemoved = messages.indexOfFirst { it.id == pending.target.messageId.toString() }
                            if (firstRemoved >= 0) messages.subList(firstRemoved, messages.size).clear()
                            messages.add(ChatMessage("user", text, System.currentTimeMillis()))
                            runTurn(text, replacement = dispatched)
                        },
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    sending = false
                    editNote = if (e is HermesApiException && e.code == 409)
                        "The chat changed or is busy. Your edit is saved."
                    else connectionError("Couldn't finish the edit. Draft saved", e)
                }
            }
            return
        }
        parseSlash(text)?.let { input ->
            draft = TextFieldValue("")
            SettingsStore.setDraft(context, modelKey, "")
            runSlash(input)
            return
        }
        // One of Hermes's own slash commands (e.g. /reload-mcp): its API doesn't run them, and a
        // Bot Chat refuses them outright. Warn first; elsewhere it can still go as text.
        unknownSlashCommand(text)?.let { command ->
            if (!force || botChat) {
                commandWarning = slashCommandNotice(command, botChat)
                return
            }
        }
        if (mentionChat && !force) {
            val issues = unknownMentions(text, knownHandles)
            if (issues.isNotEmpty()) {
                mentionWarning = mentionNotice(issues)
                return
            }
        }
        mentionWarning = null
        // Close the keyboard so the reply has the whole screen.
        keyboard?.hide()
        focusManager.clearFocus()
        draft = TextFieldValue("")
        SettingsStore.setDraft(context, modelKey, "")
        val outgoing = replyTo?.let { withReply(it, text) } ?: text
        replyTo = null
        messages.add(ChatMessage("user", outgoing, System.currentTimeMillis()))
        runTurn(outgoing)
    }

    // Sends the failed message again to this session; your message stays where it is. Checks
    // the history first, in case the reply finished after all.
    fun retry() {
        val text = failure?.first ?: return
        if (sending || edit != null) return
        sending = true
        scope.launch {
            val history = runCatching { client.messages(sessionId) }.getOrNull()
            sending = false
            if (history != null && completedReplyAfter(history, text) != null) {
                messages.clear()
                messages.addAll(history)
                failure = null
            } else {
                runTurn(text)
            }
        }
    }

    var showTools by remember { mutableStateOf(SettingsStore.showToolMessages(context)) }
    var chatSheet by remember { mutableStateOf(false) }


    // Applies a choice on the gateway, then shows what the gateway then reports: "Profile
    // default" clears the pin (DELETE …/model), a model pins it (POST …/model). On a failure,
    // or a gateway that can't clear, the last confirmed selection stays, with one line why.
    fun chooseModel(choice: ModelChoice?) {
        if (modelSaving) return
        if (isSelectedRow(choice, selection)) {
            modelSheet = false
            return
        }
        val clear = clearEndpoint
        if (choice == null && clear == null) {
            lockError = cannotClearLine(selection, null)
            return
        }
        modelSaving = true
        lockError = null
        scope.launch {
            val applied = runCatching {
                if (choice == null) client.clearSessionModel(sessionId, clear!!) else client.lockSessionModel(sessionId, choice)
            }
            applied.onFailure {
                lockError = if (choice == null) {
                    cannotClearLine(selection, connectionError("Hermes didn't clear the model", it) + ".")
                } else {
                    connectionError("Hermes didn't accept ${choice.model}", it)
                }
            }
            if (applied.isSuccess) {
                if (reloadSessionRow()) {
                    modelSheet = false
                } else {
                    lockError = "Saved, but Hermes didn't confirm the chat's model. Reopen the chat to check."
                }
            }
            modelSaving = false
        }
    }
    val shown = visibleMessages(messages, showTools)

    // Newest at the bottom, like a Messages thread. Opening (and each history load) lands on
    // the very end of the latest message; later messages keep following the bottom only while
    // the reader is there, so scrolling up to read isn't undone when a reply arrives.
    val listState = rememberLazyListState()
    VolumeKeysPage(listState)
    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress }.collect { scrolling ->
            if (!scrolling) followBottom = !listState.canScrollForward
        }
    }
    // The list's rows: the messages, then the reply streaming in, then a failure line.
    val rowCount = shown.size + questions.size + listOf(live, approval, approvalNote, questionNote, failure).count { it != null }
    // Something new landed below while you were reading further up.
    var unseenBelow by remember { mutableStateOf(false) }
    LaunchedEffect(followBottom) { if (followBottom) unseenBelow = false }
    // Only rows that weren't there before count as new: not the first load, not restoring
    // your place, not a toggle that hides rows.
    var seenRows by remember { mutableStateOf(0) }
    LaunchedEffect(rowCount, live?.length) {
        if (hasNewBelow(followBottom, previousRows = seenRows, rows = rowCount, liveGrew = live != null && seenRows > 0)) unseenBelow = true
        if (rowCount > seenRows || followBottom) seenRows = rowCount
    }

    fun goToLatest() {
        followBottom = true
        unseenBelow = false
        if (rowCount > 0) scope.launch { listState.scrollToItem(rowCount - 1, scrollOffset = Int.MAX_VALUE) }
    }

    fun goToStart() {
        followBottom = false
        if (rowCount > 0) scope.launch { listState.scrollToItem(0) }
    }

    // Remember where you were reading when the chat goes out of view (leaving it, sleep, an
    // alert or another app on top); at the newest message there is nothing to keep.
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentRowCount by rememberUpdatedState(rowCount)
    val currentShowTools by rememberUpdatedState(showTools)
    fun savePosition() {
        if (!historyLoaded) return
        val atBottom = followBottom || !listState.canScrollForward
        SettingsStore.setReadingPosition(
            context,
            modelKey,
            if (atBottom) {
                null
            } else {
                ReadingPosition(
                    listState.firstVisibleItemIndex,
                    listState.firstVisibleItemScrollOffset,
                    currentRowCount,
                    messages.lastOrNull()?.time,
                    currentShowTools,
                )
            },
        )
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) savePosition()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            savePosition()
        }
    }

    // Activity from elsewhere (Desktop, TUI, WebUI, relays, cron) while this chat is open and on
    // screen: probe the newest message id, and fetch and merge the newest rows only when it
    // changed, so a quiet chat costs one small request and no redraw. Paused while this app's
    // own turn is running; stops with the screen off or the app in the background.
    var remoteStatus by remember { mutableStateOf<String?>(null) }
    // Approvals waiting in this chat for any turn, Desktop and the TUI included
    // (GET /api/sessions/{id}/prompts). Off for good once the gateway or profile says it
    // doesn't offer them.
    var promptsSupported by remember { mutableStateOf(true) }
    suspend fun checkPrompts() {
        if (!promptsSupported || sending) return
        // A network error (e.g. Tailscale reconnecting) skips this check; the next probe retries.
        // Only cancellation propagates, so neither the open effect nor the loop can crash.
        val revision = questionRevision
        val pending = try {
            client.sessionPrompts(sessionId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("Hermes", "Prompt check failed", e)
            return
        }
        if (sending || questionRevision != revision) return
        val prompts = when (pending) {
            PromptsResult.Unsupported -> {
                promptsSupported = false
                return
            }
            PromptsResult.Failed -> return
            is PromptsResult.Pending -> {
                val targets = pending.questions.map { it.target }.toSet()
                questions.map { it.target }.filterNot { it in targets }.forEach(::closeQuestion)
                pending.questions.forEach(::showQuestion)
                pending.prompts
            }
        }
        val shownPrompt = approval
        if (shownPrompt?.sessionId != null && !stillPending(shownPrompt, prompts)) {
            // Answered elsewhere, or the turn moved on.
            approval = null
            approveSheet = false
            approvalNote = approvalOutcomeLine(ApprovalOutcome.AlreadyResolved, shownPrompt.tool)
        }
        if (approval == null && prompts.isNotEmpty()) {
            approval = prompts.first()
            approvalNote = null
        }
    }
    LaunchedEffect(sessionId, historyLoaded, sending) {
        if (historyLoaded && !sending) checkPrompts()
    }
    LaunchedEffect(sessionId, historyLoaded) {
        if (!historyLoaded) return@LaunchedEffect
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var lastChange = System.currentTimeMillis()
            var remoteWorking = false
            while (true) {
                delay(pollDelayMs(System.currentTimeMillis() - lastChange))
                if (sending || live != null) {
                    lastChange = System.currentTimeMillis()
                    continue
                }
                checkPrompts()
                val newest = runCatching { client.newestMessageId(sessionId) }.getOrNull()
                val known = messages.lastOrNull { it.id != null }?.id
                if (newest == null || newest == known) {
                    remoteStatus = remoteActivityLine(remoteWorking, System.currentTimeMillis() - lastChange)
                    if (remoteStatus == null) remoteWorking = false
                    continue
                }
                val page = runCatching { client.messages(sessionId, latest = 50) }.getOrNull() ?: continue
                val merged = mergeLatest(messages, page)
                    ?: runCatching { client.messages(sessionId) }.getOrNull()
                    ?: continue
                // This app's own turn may have started while fetching: its stream owns the chat.
                if (sending || live != null) continue
                messages.clear()
                messages.addAll(merged)
                lastChange = System.currentTimeMillis()
                remoteWorking = !endsTurn(merged.lastOrNull { it.kind != MessageKind.SYSTEM })
                remoteStatus = remoteActivityLine(remoteWorking, 0)
            }
        }
    }

    // A long message opened in full ("Read more ›"); null shows the chat.
    var readerMessage by remember { mutableStateOf<ChatMessage?>(null) }

    // The linked message stays outlined (3.5 dp, the stock "selected" bubble) until you drag the
    // list; jumps made by the app itself don't count.
    var highlightId by remember { mutableStateOf(anchorMessageId) }
    LaunchedEffect(listState) {
        listState.interactionSource.interactions.collect {
            if (it is DragInteraction.Start) highlightId = null
        }
    }

    // Once the history is in: open at a linked message, else where you left off if the chat
    // hasn't changed since, else (below) at the newest message.
    var openPending by remember { mutableStateOf(true) }
    LaunchedEffect(rowCount, live?.length, showTools, historyLoaded) {
        if (historyLoaded && openPending && rowCount > 0) {
            openPending = false
            val anchor = anchorMessageId?.let { id -> shown.indexOfFirst { it.id == id } }?.takeIf { it >= 0 }
            val restore = positionToRestore(SettingsStore.readingPosition(context, modelKey), rowCount, messages.lastOrNull()?.time, showTools)
            if (anchor != null || restore != null) {
                followBottom = false
                if (anchor != null) listState.scrollToItem(anchor) else listState.scrollToItem(restore!!.index, restore.offset)
                return@LaunchedEffect
            }
        }
        if (rowCount > 0 && followBottom && !listState.isScrollInProgress) {
            // Never move the list under the reader's finger: a reply that lands mid-scroll
            // waits. The offset is clamped, so this shows the end of the last item, not just its top.
            listState.scrollToItem(rowCount - 1, scrollOffset = Int.MAX_VALUE)
        }
    }

    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize()) {
        // Like a Messages thread: who you're talking to (the profile) above the conversation.
        // The profile and the model this chat answers with (picked, or the profile's default
        // once known) in the small line above the title; tapping it opens the Model sheet.
        val shownModel = selection?.model
        MessagesTopBar(
            label = listOfNotNull(profileName, shownModel).joinToString(" · "),
            title = sessionTitleOrPlaceholder(shownTitle),
            onBack = onBack,
            onLabelClick = if (readOnly) null else ({ openModelSheet() }),
            labelClickLabel = "Change model",
        ) {
            BarIcon(Icons.Filled.MoreVert, "More") { chatSheet = true }
        }
        val today = rememberToday()
        val use24h = android.text.format.DateFormat.is24HourFormat(context)
        val zone = java.time.ZoneId.systemDefault()
        val locale = java.util.Locale.getDefault()
        val dayNames = remember(today) { systemDayNames() }
        // Scrolls like a Messages thread: follows the finger (scrollStep = 0); the default (jump 4
        // items, aligned to an item's top) never shows the rest of a long reply. Once the chat is
        // longer than the screen, the stock ▲/▼ column pages one screen per tap (long-press
        // ▲ for the start), with the pill scrollbar between them.
        LazyColumnMMD(
            Modifier.weight(1f).fillMaxWidth(),
            state = listState,
            scrollStep = 0,
            isScrollbarVisible = true,
        ) {
            itemsIndexed(shown) { i, m ->
                // Markers compare calendar days, not their labels.
                val day = m.time?.let { localDay(it, zone) }
                val previousDay = shown.getOrNull(i - 1)?.time?.let { localDay(it, zone) }
                if (day != null && day != previousDay) DaySeparator(dayMarkerLabel(day, today, locale, dayNames))
                when {
                    m.interim -> InterimLine(m.text)
                    // Another agent's message: one quiet line until you open it. Its body stays
                    // out of the thread; the tap draws it in the ordinary reply bubble.
                    m.kind == MessageKind.CONVERSATION && m.role == AGENT_ROLE && !m.sender.isNullOrBlank() ->
                        AgentExchangeRow(
                            sender = m.sender.orEmpty(),
                            text = m.text,
                            time = listOfNotNull(m.time?.let { timeOfDayLabel(it, zone, locale, use24h) }, m.footer)
                                .joinToString(" · "),
                            messageKey = m.id ?: "${m.time}:${m.text.hashCode()}",
                            onReadMore = { readerMessage = m },
                            onLongPress = if (readOnly) null else ({ messageSheet = m }),
                            // The message an alert linked to opens, outlined, like any other.
                            selected = m.id != null && m.id == highlightId,
                            sameAuthorAsNext = shown.getOrNull(i + 1)?.let { n ->
                                n.kind == MessageKind.CONVERSATION && n.role == m.role && n.sender == m.sender &&
                                    n.time?.let { localDay(it, zone) } == day
                            } == true,
                        )
                    m.kind == MessageKind.CONVERSATION ->
                        MessageBubble(
                            m.text,
                            mine = m.role == "user",
                            // Agent replies and messages from other agents are Markdown.
                            markdown = m.role != "user",
                            time = listOfNotNull(m.time?.let { timeOfDayLabel(it, zone, locale, use24h) }, m.footer)
                                .joinToString(" · "),
                            // Same author next, on the same day: group the two 2 dp apart.
                            sameAuthorAsNext = shown.getOrNull(i + 1)?.let { n ->
                                n.kind == MessageKind.CONVERSATION && n.role == m.role && n.sender == m.sender &&
                                    n.time?.let { localDay(it, zone) } == day
                            } == true,
                            // The message an alert linked to, outlined until you scroll.
                            selected = m.id != null && m.id == highlightId,
                            // A long message shows its opening; a tap reads it all.
                            onReadMore = { readerMessage = m },
                            // Long press: Reply, or Edit and resend for your newest (not in read-only chats).
                            onLongPress = if (readOnly) null else ({ messageSheet = m }),
                            // Another agent's name, once at the start of its run of messages.
                            sender = m.sender?.takeUnless {
                                shown.getOrNull(i - 1)?.let { p -> p.kind == MessageKind.CONVERSATION && p.sender == m.sender } == true
                            },
                        )
                    m.kind == MessageKind.TOOL_CALL && !showTools -> ToolSummaryLine(m.text)
                    else -> EventLine(m.label, m.text)
                }
            }
            // The reply still arriving: cut like any other, and Read more shows what's come so far.
            live?.let { text ->
                item(key = "live") {
                    MessageBubble(
                        text,
                        mine = false,
                        time = null,
                        markdown = true,
                        onReadMore = { readerMessage = ChatMessage("assistant", text, System.currentTimeMillis()) },
                    )
                }
            }
            approval?.let { request ->
                item(key = "approval") {
                    ApprovalCard(
                        request,
                        enabled = !answering,
                        onDeny = { answerApproval("deny") },
                        onApprove = {
                            val ways = request.approveChoices
                            if (ways.size > 1) approveSheet = true else answerApproval(ways.first())
                        },
                    )
                }
            }
            approvalNote?.let { note -> item(key = "approvalNote") { ToolSummaryLine(note) } }
            items(questions, key = { "clarify:${it.target.sessionId}:${it.target.generation}:${it.target.promptId}" }) { question ->
                ClarificationCard(question, enabled = submittingAnswer == null,
                    onAnswer = { answer -> answerQuestion(question.target, answer) },
                    onWrite = { writingAnswer = question.target })
            }
            questionNote?.let { note -> item(key = "questionNote") { ToolSummaryLine(note) } }
            failure?.let { (sent, line) ->
                // A slash command a Bot Chat refused fails the same way every time: no Retry.
                item(key = "failure") { FailureLine(line, retryEnabled = !sending, showRetry = retryableFailure(sent, botChat)) { retry() } }
            }
        }
        latestButtonLabel(atBottom = followBottom || !listState.canScrollForward, unseenBelow = unseenBelow)?.let { label ->
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 4.dp), horizontalArrangement = Arrangement.End) {
                SmallOutlinedButton(label) { goToLatest() }
            }
        }
        // One quiet line for what needs you or what's happening: this app's turn, an approval
        // waiting (from any surface), work in another window, or a command's result.
        (forkStatus ?: questions.firstOrNull()?.let { "Waiting for your answer" } ?: working ?: approval?.let { "Waiting for your approval" } ?: remoteStatus ?: commandNote)?.let {
            Row(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Something is running (this turn, or one in another window): a small arc, like
                // Hermes's spinner, that steps with each new status and every second between
                // them (one 16 dp partial refresh a second while Hermes is quiet).
                val ownTurn = sending && approval == null && questions.isEmpty() && working != null && forkStatus == null
                val active = ownTurn || (it == remoteStatus && remoteStatus != null && working == null)
                var step by remember { mutableStateOf(0) }
                LaunchedEffect(it, active) {
                    step++
                    while (active) {
                        delay(ACTIVITY_STEP_MS)
                        step++
                    }
                }
                if (active) ActivityIndicator(step, Modifier.padding(end = 8.dp))
                TextMMD(it, modifier = Modifier.weight(1f).padding(vertical = 4.dp), maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (historyFailed && !sending) {
                    BarIcon(Icons.Outlined.Refresh, "Retry") {
                        historyLoaded = false
                        historyAttempt++
                    }
                }
            }
        }
        if (readOnly) {
            // Hermes refuses API turns on sessions owned by cron, kanban or messaging. In place
            // of the compose bar: a lock and the source's icon, and a pencil that copies the
            // session into a writable one ("Continue here").
            ComposeBar {
                ReadOnlyIcons(sessionSource, 24.dp)
                Spacer(Modifier.weight(1f))
                OutlinedSquareButton(Icons.Outlined.Edit, "Continue here", enabled = !forking) {
                    forking = true
                    forkStatus = "Copying…"
                    scope.launch {
                        val newTitle = "${sessionTitleOrPlaceholder(shownTitle)} (Kompakt ${uniqueStamp()})"
                        runCatching { client.forkSession(sessionId, newTitle) }
                            .onSuccess { onOpenSession(it, newTitle) }
                            .onFailure {
                                forkStatus = connectionError("Couldn't continue", it)
                                forking = false
                            }
                    }
                }
            }
        } else {
            // Typing @… in a chat where mentions route: matching bots, tap to insert.
            val query = if (mentionChat) activeMentionQuery(draft.text, draft.selection.end) else null
            // Sideways there's room for two suggestions above the keyboard, upright four.
            val suggestionRows = if (LocalConfiguration.current.screenHeightDp < 480) 2 else 4
            val suggestions = query?.let { mentionSuggestions(it.prefix, mentionCandidates, suggestionRows) }.orEmpty()
            // Typing "/" at the start: the app's commands, tap to complete.
            val slash = if (edit == null) slashQuery(draft.text, draft.selection.end) else null
            val slashMatches = slash?.let { slashSuggestions(it) }.orEmpty()
            // More matches than rows: the last row opens the full Commands sheet instead.
            val slashRows = slashRowsToShow(slashMatches, suggestionRows)
            if (slashRows.isNotEmpty()) {
                MentionSuggestions(slashRows, prefix = "/") { c ->
                    if (c.handle == MORE_COMMANDS) {
                        commandsSheet = true
                    } else {
                        val (text, cursor) = applySlash(draft.text, draft.selection.end, c.handle)
                        draft = TextFieldValue(text, TextRange(cursor))
                        SettingsStore.setDraft(context, modelKey, text)
                    }
                }
            }
            if (query != null && suggestions.isNotEmpty()) {
                MentionSuggestions(suggestions) { c ->
                    val (text, cursor) = applyMention(draft.text, query, draft.selection.end, c.handle)
                    draft = TextFieldValue(text, TextRange(cursor))
                    SettingsStore.setDraft(context, modelKey, text)
                    mentionWarning = null
                }
            }
            mentionWarning?.let { warning ->
                MentionWarningLine(warning, onSendAnyway = { send(force = true) }, onEdit = { mentionWarning = null })
            }
            commandWarning?.let { warning ->
                // In a Bot Chat the command can't be sent at all, so only Edit.
                MentionWarningLine(
                    warning,
                    sendLabel = if (botChat) null else "Send as text",
                    onSendAnyway = {
                        commandWarning = null
                        send(force = true)
                    },
                    onEdit = { commandWarning = null },
                )
            }
            edit?.let { pending ->
                val status = when {
                    sending -> "Sending edited turn…"
                    editNote != null -> editNote!!
                    !pending.canSubmit -> "Delivery unconfirmed. Check the chat before sending again."
                    !undoSupported -> "Waiting for gateway edit support. Your draft is saved."
                    else -> "Editing last turn. Send replaces it."
                }
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextMMD(status, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    if (!sending) SmallOutlinedButton("Keep as draft") {
                        SettingsStore.saveEdit(context, modelKey, null, draft.text)
                        edit = null
                        editNote = null
                    }
                }
            }
            replyTo?.let { target -> ReplyingLine(replyingLine(target)) { replyTo = null } }
            // Quick replies above the field; tapping one inserts it at the cursor, and Enter (or
            // the send button) sends. Hidden while mention suggestions use the space.
            if (edit == null && (query == null || suggestions.isEmpty()) && slashRows.isEmpty()) {
                // Quick replies follow the agent's last reply: option numbers, Yes/No for a
                // question, Retry after a failure, else Continue (the defaults while sending).
                val lastTurn = messages.lastOrNull { it.kind == MessageKind.CONVERSATION && !it.interim }
                val quick = remember(lastTurn, failure, sending) {
                    when {
                        sending -> DEFAULT_SHORTCUTS
                        failure != null -> if (retryableFailure(failure!!.first, botChat)) quickReplies(null, failed = true) else DEFAULT_SHORTCUTS
                        lastTurn == null || lastTurn.role == "user" -> DEFAULT_SHORTCUTS
                        else -> quickReplies(lastTurn.text)
                    }
                }
                // A clarify question waiting on you: its choices instead, and a tap answers it.
                val asked = questions.firstOrNull()
                val choices = asked?.let(::choiceShortcuts).orEmpty()
                ShortcutBar(if (choices.isNotEmpty()) choices.map { it.first } else shortcutsFor(mentionChat, quick)) { shortcut ->
                    if (asked != null && choices.isNotEmpty()) {
                        choices.firstOrNull { it.first == shortcut }?.let { answerQuestion(asked.target, it.second) }
                        return@ShortcutBar
                    }
                    // Retry retries the failed turn, like the failure line's button.
                    if (shortcut == RETRY_SHORTCUT && failure != null) {
                        retry()
                        return@ShortcutBar
                    }
                    // "/" lists every command in a sheet rather than typing a slash.
                    if (shortcut == "/") {
                        commandsSheet = true
                        return@ShortcutBar
                    }
                    val (text, cursor) = insertShortcut(draft.text, draft.selection.end, shortcut)
                    draft = TextFieldValue(text, TextRange(cursor))
                    SettingsStore.setDraft(context, modelKey, text)
                    mentionWarning = null
                }
            }
            ComposeBar {
                MessageField(
                    value = draft,
                    focusRequester = messageFocus,
                    onFocusChange = { messageFocused = it },
                    onValueChange = {
                        if (it.text != draft.text) {
                            mentionWarning = null
                            commandWarning = null
                        }
                        draft = it
                        SettingsStore.setDraft(context, modelKey, it.text)
                    },
                    placeholder = if (questions.isNotEmpty()) "Your answer" else "Message",
                    onSend = { send() },
                    modifier = Modifier.weight(1f),
                    bold = { text ->
                        if (!mentionChat) {
                            emptyList()
                        } else {
                            mentionsIn(text).filter { (_, h) -> knownHandles.any { it.equals(h, ignoreCase = true) } }.map { it.first }
                        }
                    },
                )
                SendButton(
                    onClick = { send() },
                    // While a question waits, Send answers it (the turn itself is paused).
                    enabled = (questions.isNotEmpty() && submittingAnswer == null) ||
                        (historyLoaded && !sending && !editLoading && (edit == null || (undoSupported && edit?.canSubmit == true))),
                )
            }
        }
    }
        if (commandsSheet) {
            // Every command, one outlined row each (the sheet scrolls when sideways). Commands
            // that take text (/title) go into the field to finish; the rest run at once.
            KompaktSheet("Commands", onDismiss = { commandsSheet = false }) {
                SlashCommand.entries.forEach { c ->
                    ChoiceButton("/${c.word} · ${c.help}", selected = false) {
                        commandsSheet = false
                        if (c.takesText) {
                            val text = "/${c.word} "
                            draft = TextFieldValue(text, TextRange(text.length))
                            SettingsStore.setDraft(context, modelKey, text)
                            runCatching { messageFocus.requestFocus() }
                        } else {
                            runSlash(SlashInput(c, ""))
                        }
                    }
                }
            }
        }
        messageSheet?.let { m ->
            KompaktSheet(authorOf(m), onDismiss = { messageSheet = null }) {
                // Replies to the whole message (a reply of yours: just your text, not its quote).
                SheetButton("Reply") {
                    messageSheet = null
                    replyTo = replyTargetFor(m, splitReply(m.text).text)
                    runCatching { messageFocus.requestFocus() }
                }
                // Only the newest user turn can be replaced. Older gateways support resending a copy.
                val newestMine = messages.lastOrNull { it.role == "user" && it.kind == MessageKind.CONVERSATION }
                if (m.role == "user" && m === newestMine && !sending && !editLoading && edit == null) {
                    if (undoSupported && sessionSource == "api_server") {
                        SheetButton("Edit last turn") {
                            messageSheet = null
                            commandNote = null
                            if (draft.text.isNotEmpty() || replyTo != null) {
                                commandNote = "Finish your current draft before editing a turn."
                            } else {
                                editLoading = true
                                scope.launch {
                                    try {
                                        val pending = SessionEdit.begin(m, client.undoTarget(sessionId))
                                        if (draft.text.isEmpty() && replyTo == null) {
                                            SettingsStore.saveEdit(context, modelKey, pending, m.text)
                                            edit = pending
                                            editNote = null
                                            draft = TextFieldValue(m.text, TextRange(m.text.length))
                                            runCatching { messageFocus.requestFocus() }
                                        }
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (e: Exception) {
                                        commandNote = "Can't edit this turn. Refresh the chat and try again."
                                    } finally {
                                        editLoading = false
                                    }
                                }
                            }
                        }
                    } else SheetButton("Edit and resend") {
                        messageSheet = null
                        val sent = splitReply(m.text)
                        val text = sent.text
                        replyTo = sent.quote?.let { ReplyTarget(it, sent.toAgent, if (sent.toAgent) profileName else "a message") }
                        draft = TextFieldValue(text, TextRange(text.length))
                        SettingsStore.setDraft(context, modelKey, text)
                        commandNote = "Sends as a new message; the original stays."
                        runCatching { messageFocus.requestFocus() }
                    }
                }
            }
        }
        readerMessage?.let { m ->
            MessageReader(
                message = m,
                label = listOfNotNull(
                    authorOf(m),
                    m.time?.let { timeOfDayLabel(it, java.time.ZoneId.systemDefault(), java.util.Locale.getDefault(), android.text.format.DateFormat.is24HourFormat(context)) },
                ).joinToString(" · "),
                onClose = { readerMessage = null },
                // A selection: Reply quotes just that part.
                onReplyWith = if (readOnly) null else ({ selected ->
                    readerMessage = null
                    replyTo = replyTargetFor(m, selected)
                    runCatching { messageFocus.requestFocus() }
                }),
            )
        }
        if (chatSheet) {
            KompaktSheet("Chat", onDismiss = { chatSheet = false }) {
                SheetButton("Go to first message") {
                    chatSheet = false
                    goToStart()
                }
                SheetButton("Go to latest") {
                    chatSheet = false
                    goToLatest()
                }
                SheetButton("Model: ${selection?.let { if (it.inherited) "Profile default · ${it.model}" else "Pinned · ${it.model}" } ?: "…"}") {
                    chatSheet = false
                    openModelSheet()
                }
                SheetToggle("Show tool and system messages", checked = showTools) {
                    showTools = it
                    SettingsStore.setShowToolMessages(context, it)
                }
            }
        }
        questions.firstOrNull { it.target == writingAnswer }?.let { question ->
            var answer by androidx.compose.runtime.saveable.rememberSaveable(question.target.promptId, question.target.generation) {
                mutableStateOf("")
            }
            KompaktSheet(question.question, onDismiss = { writingAnswer = null }, cancelFilled = false) {
                TextFieldMMD(value = answer, onValueChange = { answer = it }, label = { TextMMD("Your answer") },
                    modifier = Modifier.fillMaxWidth())
                if (answer.isNotBlank()) {
                    SheetButton("Send answer", filled = true, enabled = submittingAnswer == null) {
                        answerQuestion(question.target, answer)
                    }
                }
                questionNote?.let { TextMMD(it) }
            }
        }
        approval?.takeIf { approveSheet }?.let { request ->
            KompaktSheet("Approve ${request.tool}?", onDismiss = { approveSheet = false }) {
                request.approveChoices.forEach { choice ->
                    SheetButton(approveChoiceLabel(choice)) {
                        approveSheet = false
                        answerApproval(choice)
                    }
                }
            }
        }
        if (modelSheet) {
            KompaktSheet("Model", onDismiss = { modelSheet = false }) {
                val c = catalog
                // Always offered, so a chat can go back to the default even if the catalog fails.
                val defaultModel = selection?.takeIf { it.inherited }?.model ?: c?.second?.model
                ChoiceButton(
                    "Profile default" + (defaultModel?.let { " · $it" } ?: ""),
                    selected = isSelectedRow(null, selection),
                ) { chooseModel(null) }
                // A pinned chat says so, also when the pin has the default's name.
                selection?.takeIf { !it.inherited }?.let {
                    TextMMD("Pinned to ${it.model}; it won't follow the profile default.", style = MaterialTheme.typography.bodyMedium)
                }
                lockError?.let { TextMMD(it, style = MaterialTheme.typography.bodyLarge) }
                if (modelSaving) TextMMD("Saving…", style = MaterialTheme.typography.bodyLarge)
                when {
                    c == null && catalogError != null -> TextMMD(catalogError.orEmpty(), style = MaterialTheme.typography.bodyLarge)
                    c == null -> TextMMD("Loading…", style = MaterialTheme.typography.bodyLarge)
                    // The stock paged list: ▲/▼ and the pill scrollbar appear when it overflows.
                    // Sized to its rows up to a cap, since the list fills whatever height it gets.
                    // The cap (about three and a half two-line rows) keeps the whole sheet below
                    // the chat header, so the model line you tapped stays in view.
                    else -> LazyColumnMMD(
                        Modifier.fillMaxWidth().height(((c.first.size + 1) * 56).coerceIn(56, modelListCap(LocalConfiguration.current.screenHeightDp)).dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        // The gateway's own selection (the inherited default, or the pin) is
                        // always offered, also when the catalog doesn't list that route.
                        val sel = selection?.let { ModelChoice(it.provider, it.model) }
                        items(pickerRows(c.first, sel)) { m ->
                            Box(Modifier.padding(end = 4.dp)) {
                                ChoiceButton(m.label, selected = isSelectedRow(m, selection)) { chooseModel(m) }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Under a message whose run failed: one plain line saying why, and an outlined Retry that sends
 * the same message again. Aligned with your messages, at the right.
 */
@Composable
private fun FailureLine(line: String, retryEnabled: Boolean, showRetry: Boolean = true, onRetry: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        TextMMD(
            line,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium.scaledForMessages(),
            textAlign = TextAlign.End,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
        if (showRetry) OutlinedSquareButton(Icons.Outlined.Refresh, "Retry", enabled = retryEnabled, onClick = onRetry)
    }
}

/**
 * A tool call waiting on you, inline in the chat like an info card (2 dp outline, 8 dp corners):
 * what wants to run and one line about it, then an outlined Deny and the one black Approve.
 */
@Composable
internal fun ApprovalCard(request: ApprovalRequest, enabled: Boolean, onDeny: () -> Unit, onApprove: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .border(2.dp, Color.Black, RoundedCornerShape(8.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        TextMMD("Allow ${request.tool}?", style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        approvalDescription(request)?.let {
            TextMMD(it, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
        if (request.command.isNotBlank()) CommandBox(request.command)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.weight(1f)) { SheetButton("Deny") { if (enabled) onDeny() } }
            Box(Modifier.weight(1f)) { SheetButton("Approve", filled = true) { if (enabled) onApprove() } }
        }
    }
}

@Composable
internal fun ClarificationCard(
    question: Clarification,
    enabled: Boolean,
    onAnswer: (String) -> Unit,
    onWrite: () -> Unit,
) {
    var selected by androidx.compose.runtime.saveable.rememberSaveable(question.target.promptId, question.target.generation) {
        mutableStateOf(arrayListOf<String>())
    }
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
            .border(2.dp, Color.Black, RoundedCornerShape(8.dp)).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        TextMMD(question.question, style = MaterialTheme.typography.titleSmall)
        question.choices.forEach { choice ->
            if (question.multiSelect) {
                SheetToggle(choice, choice in selected) { checked ->
                    if (enabled) selected = ArrayList(if (checked) selected + choice else selected - choice)
                }
            } else {
                SheetButton(choice, enabled = enabled) { onAnswer(choice) }
            }
        }
        if (question.multiSelect && selected.isNotEmpty()) {
            SheetButton("Send selection", filled = true, enabled = enabled) {
                onAnswer(selectedAnswer(question.choices.filter { it in selected }))
            }
        }
        SheetButton("Write an answer", enabled = enabled, onClick = onWrite)
    }
}

/** A small (36 dp) outlined button with 8 dp corners and a 21 sp Black label, as in the stock apps. */
@Composable
private fun SmallOutlinedButton(label: String, onClick: () -> Unit) {
    Box(
        Modifier
            .heightIn(min = 48.dp)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .heightIn(min = 36.dp)
                .border(2.dp, Color.Black, RoundedCornerShape(8.dp))
                .padding(horizontal = 12.dp, vertical = 4.dp),
            contentAlignment = Alignment.Center,
        ) {
            TextMMD(label, style = MaterialTheme.typography.labelLarge)
        }
    }
}

/**
 * Bots matching the @word being typed, above the compose bar: outlined 48 dp rows with the
 * handle in Black and the name after it, at most four (from [mentionSuggestions]).
 */
@Composable
private fun MentionSuggestions(suggestions: List<MentionCandidate>, prefix: String = "@", onPick: (MentionCandidate) -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        suggestions.forEach { c ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .border(2.dp, Color.Black, RoundedCornerShape(12.dp))
                    .clickable(onClickLabel = "Mention ${c.name}") { onPick(c) }
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextMMD(if (c.handle == MORE_COMMANDS) "More commands ›" else "$prefix${c.handle}", style = MaterialTheme.typography.labelLarge, maxLines = 1)
                if (c.handle != MORE_COMMANDS && !c.name.equals(c.handle, ignoreCase = true)) {
                    TextMMD(
                        "  ${c.name}",
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/** A held send: one line on what's wrong with a mention, then Edit and Send anyway. */
@Composable
private fun ReplyingLine(text: String, onCancel: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 12.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        TextMMD(
            text,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium.copy(fontStyle = androidx.compose.ui.text.font.FontStyle.Italic),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        SmallOutlinedButton("Cancel") { onCancel() }
    }
}

@Composable
private fun MentionWarningLine(text: String, sendLabel: String? = "Send anyway", onSendAnyway: () -> Unit, onEdit: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        TextMMD(text, style = MaterialTheme.typography.bodyMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.weight(1f)) { SheetButton("Edit") { onEdit() } }
            sendLabel?.let { label -> Box(Modifier.weight(1f)) { SheetButton(label) { onSendAnyway() } } }
        }
    }
}

/**
 * A row of small outlined buttons above the message field, as in the stock apps' quick actions:
 * no scrolling, no animation; whatever doesn't fit the width is left out.
 */
@Composable
private fun ShortcutBar(shortcuts: List<String>, onTap: (String) -> Unit) {
    // Lays the buttons out left to right and leaves out any that don't fit the width.
    Layout(
        content = { shortcuts.forEach { s -> SmallOutlinedButton(s) { onTap(s) } } },
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
    ) { measurables, constraints ->
        val gap = 8.dp.roundToPx()
        val placeables = measurables.map { it.measure(constraints.copy(minWidth = 0)) }
        val kept = fittingCount(placeables.map { it.width }, gap, constraints.maxWidth)
        val height = placeables.take(kept).maxOfOrNull { it.height } ?: 0
        layout(constraints.maxWidth, height) {
            var x = 0
            placeables.take(kept).forEach { p ->
                p.placeRelative(x, (height - p.height) / 2)
                x += p.width + gap
            }
        }
    }
}

/** "Used web_search, read_file": one small line between messages where the agent used tools. */
@Composable
private fun ToolSummaryLine(text: String) {
    TextMMD(
        text,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
        style = MaterialTheme.typography.bodyMedium.scaledForMessages(),
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
    )
}

/**
 * The model's note between steps of a turn ("Let me check the logs first."): italic, beside a
 * thin bar, a step in from the agent's bubbles, so it reads as working notes, not the answer.
 */
@Composable
private fun InterimLine(text: String) {
    ReplyQuote(
        replyExcerpt(text, 240),
        MaterialTheme.typography.bodyMedium.scaledForMessages(),
        Modifier.padding(start = 20.dp, end = 20.dp, top = 2.dp, bottom = 8.dp),
    )
}

/** A tool call/result or system entry: a small bold heading over a few lines of its text. */
@Composable
private fun EventLine(label: String, text: String) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        if (label.isNotBlank()) {
            TextMMD(label, style = MaterialTheme.typography.labelMedium, maxLines = 1)
        }
        TextMMD(text, style = MaterialTheme.typography.bodyMedium, maxLines = 4, overflow = TextOverflow.Ellipsis)
    }
    DashedRowDivider()
}

/** A picker row: full-width outlined 48 dp button, label at the start, bold with a check when selected. */
@Composable
internal fun ChoiceButton(label: String, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .border(if (selected) 3.dp else 2.dp, Color.Black, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TextMMD(
            label,
            modifier = Modifier.weight(1f),
            style = if (selected) MaterialTheme.typography.labelLarge else MaterialTheme.typography.bodyLarge,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (selected) {
            Icon(Icons.Outlined.Check, contentDescription = "Current model", tint = Color.Black, modifier = Modifier.padding(start = 4.dp).size(24.dp))
        }
    }
}

/** A sheet row with a label and a switch; the whole 48 dp row toggles it. */
@Composable
private fun SheetToggle(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    // The whole labelled row is one accessible switch; the switch itself only draws.
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .toggleable(value = checked, role = Role.Switch, onValueChange = onChange)
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TextMMD(label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        SwitchMMD(checked = checked, onCheckedChange = null)
    }
}

/** Hermes reports times as epoch seconds (e.g. `1.7954E9`); show those day-relative, else as given. */
private fun formatUpdated(raw: String, today: java.time.LocalDate, use24h: Boolean): String =
    raw.toDoubleOrNull()?.let {
        listTimeLabel((it * 1000).toLong(), today, java.time.ZoneId.systemDefault(), java.util.Locale.getDefault(), use24h, systemDayNames())
    } ?: raw

/** Date and time to the second, e.g. "Nov 23 16:21:05", to keep session titles unique. */
private fun uniqueStamp(): String =
    java.text.SimpleDateFormat("MMM d HH:mm:ss", java.util.Locale.getDefault()).format(Date()) +
        // Two taps within the same second would otherwise get the same title.
        " " + java.util.UUID.randomUUID().toString().take(4)

/** One short line for a failed request; a network failure gets a hint instead of a stack of hosts. */
fun connectionError(what: String, e: Throwable): String = when (e) {
    is java.net.SocketTimeoutException, is java.net.ConnectException, is java.net.UnknownHostException ->
        "$what. Can't reach Hermes; check Tailscale."
    is ProfileUnknownException -> profileUnknownLine(what, e.slug)
    else -> "$what: ${e.message ?: e.javaClass.simpleName}"
}

/**
 * A ⋮ menu as the stock apps (Calendar, Settings) show it: a full-width white sheet at the
 * bottom with a 3 dp top rule, a centred 25 sp Black title, stacked full-width outlined
 * buttons with centred 21 sp Black labels, and a filled black Cancel; 16 dp between them and
 * 12 dp at the sides. Back and a tap above the sheet close it; no dimming, which E Ink
 * renders as grey.
 */
@Composable
internal fun KompaktSheet(
    title: String,
    onDismiss: () -> Unit,
    cancelLabel: String = "Cancel",
    // A confirm sheet makes its action the filled button and Cancel the outlined one.
    cancelFilled: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    BackHandler(onBack = onDismiss)
    Box(
        Modifier
            .fillMaxSize()
            .clickable(interactionSource = null, indication = null, onClick = onDismiss),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .background(Color.White)
                // Swallow taps on the sheet itself so they don't dismiss it.
                .clickable(interactionSource = null, indication = null, onClick = {}),
        ) {
            HorizontalDividerMMD(thickness = 3.dp)
            // Turned sideways the screen is only ~320 dp tall: the sheet scrolls rather than run
            // off the bottom, and leaves the top of the screen in view.
            val maxSheet = (LocalConfiguration.current.screenHeightDp * 0.85f).dp
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = maxSheet)
                    .verticalScroll(rememberScrollState())
                    .padding(start = 12.dp, end = 12.dp, top = 16.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                TextMMD(
                    title,
                    modifier = Modifier.fillMaxWidth(),
                    style = MaterialTheme.typography.titleLarge,
                    textAlign = TextAlign.Center,
                )
                content()
                SheetButton(cancelLabel, filled = cancelFilled, onClick = onDismiss)
            }
        }
    }
}

/** A stock button: full width, 48 dp, 12 dp corners, 2 dp outline or filled black, 21 sp Black label. */
@Composable
internal fun SheetButton(label: String, filled: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Box(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .then(if (filled) Modifier.background(Color.Black, shape) else Modifier.border(2.dp, Color.Black, shape))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        TextMMD(
            label,
            style = MaterialTheme.typography.labelLarge,
            color = if (filled) Color.White else Color.Black,
            textAlign = TextAlign.Center,
        )
    }
}

/**
 * Profile picker, opened from the profile name: an outlined dropdown under the title listing
 * every profile by name, the current one bold with a check. Names may wrap to two lines.
 */
@Composable
private fun ProfileDropdown(
    settings: HermesSettings,
    expanded: Boolean,
    onSelect: (HermesProfile) -> Unit,
    onDismiss: () -> Unit,
) {
    // Names come from each profile's /v1/models; fetch the missing ones when the menu opens.
    LaunchedEffect(expanded) {
        if (expanded) {
            settings.profiles
                .filter { ProfileNames.get(settings.baseUrl, it.slug) == null }
                .forEach { p -> launch { HermesClient(settings, p).profileName() } }
        }
    }
    DropdownMenuMMD(
        expanded = expanded,
        onDismissRequest = onDismiss,
        modifier = Modifier.widthIn(min = 220.dp, max = (LocalConfiguration.current.screenWidthDp - 16).dp),
    ) {
        settings.profiles.forEach { p ->
            val active = p.slug == settings.active.slug
            DropdownMenuItemMMD(
                text = {
                    TextMMD(
                        ProfileNames.label(settings.baseUrl, p),
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = if (active) FontWeight.Black else FontWeight.Medium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                trailingIcon = if (active) {
                    { Icon(Icons.Outlined.Check, contentDescription = "Current profile", tint = Color.Black) }
                } else {
                    null
                },
                onClick = { onSelect(p) },
            )
        }
    }
}
