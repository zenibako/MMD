package com.mudita.mmd.samples.hermes

import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.mudita.mmd.ThemeMMD

sealed interface Screen {
    data object Sessions : Screen
    data class Chat(
        val sessionId: String,
        val title: String,
        val profileSlug: String,
        val source: String = "",
        // From a link: the message to open at.
        val anchorMessageId: String? = null,
    ) : Screen
    data object Settings : Screen

    /** Everything waiting on you across chats (from a notification, or the chat list). */
    data object Requests : Screen
}

/** Keeps the current screen across activity recreation (rotation, process death). */
val ScreenSaver: Saver<Screen, List<String>> = Saver(
    save = { s ->
        when (s) {
            Screen.Sessions -> listOf("sessions")
            Screen.Settings -> listOf("settings")
            Screen.Requests -> listOf("requests")
            is Screen.Chat -> listOf("chat", s.sessionId, s.title, s.profileSlug, s.source, s.anchorMessageId.orEmpty())
        }
    },
    restore = { v -> restoreScreen(v) },
)

/** The screen [saved] by [ScreenSaver]; anything unreadable is the session list. */
fun restoreScreen(saved: List<String>): Screen = when (saved.firstOrNull()) {
    "settings" -> Screen.Settings
    "requests" -> Screen.Requests
    "chat" -> if (saved.size >= 6) {
        Screen.Chat(saved[1], saved[2], saved[3], saved[4], saved[5].ifEmpty { null })
    } else {
        Screen.Sessions
    }
    else -> Screen.Sessions
}

/** A chat link to open, with a fresh [token] each time so tapping the same link twice opens it again. */
data class PendingLink(val link: ChatLink, val token: Long = System.nanoTime())

class MainActivity : ComponentActivity() {
    // A chat link to open (hermes://chat/<profile>/<session>[#<message>]), e.g. from an ntfy alert.
    private var link by mutableStateOf<PendingLink?>(null)

    // Set when a request notification is tapped: open the Requests screen (a fresh token each time).
    private var openRequests by mutableStateOf<Long?>(null)

    private fun readIntent(intent: Intent?) {
        if (intent?.action == RequestNotifications.ACTION_OPEN_REQUESTS) {
            openRequests = System.nanoTime()
        } else {
            link = intent?.dataString?.let(::parseChatLink)?.let(::PendingLink)
        }
    }

    // A hardware key while no text field has focus starts a message in the open chat.
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        // Volume up/down page the list or reader on screen; with nothing to page they change the
        // volume as usual. The key-up is swallowed too, so the volume doesn't move.
        val volume = when (event.keyCode) {
            KeyEvent.KEYCODE_VOLUME_UP -> -1
            KeyEvent.KEYCODE_VOLUME_DOWN -> 1
            else -> 0
        }
        if (volume != 0) {
            if (event.action == KeyEvent.ACTION_DOWN) {
                if (VolumePaging.page(volume)) return true
            } else if (VolumePaging.hasPager()) {
                return true
            }
        }
        val handler = HardwareKeys.startTyping
        if (handler != null && event.action == KeyEvent.ACTION_DOWN && !event.isCtrlPressed && !event.isAltPressed && !event.isMetaPressed) {
            val ch = startsMessage(event.unicodeChar)
            val consumed = when {
                ch != null -> handler(ch)
                event.keyCode == KeyEvent.KEYCODE_ENTER -> handler(null)
                else -> false
            }
            if (consumed) return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        readIntent(intent)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) readIntent(intent)
        RequestNotifications.ensureChannel(this)
        // Pick up profiles pushed by tools/import-profiles.py before reading the settings.
        SettingsStore.importPendingProfiles(this)
        MessageTextSize.load(this)
        val start: Screen = when {
            !SettingsStore.load(this).isHermesConfigured -> Screen.Settings
            else -> Screen.Sessions
        }
        setContent {
            ThemeMMD(typography = KompaktTypography) {
                Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
                    App(start, link, openRequests, onRequestsOpened = { openRequests = null }) { link = null }
                }
            }
        }
    }
}

@Composable
private fun App(start: Screen, link: PendingLink?, openRequests: Long?, onRequestsOpened: () -> Unit, onLinkHandled: () -> Unit) {
    val context = LocalContext.current
    var screen by rememberSaveable(stateSaver = ScreenSaver) { mutableStateOf(start) }
    // Open a linked chat, but only on a profile this phone has a key for.
    LaunchedEffect(link) {
        val l = link?.link ?: return@LaunchedEffect
        val settings = SettingsStore.load(context)
        if (settings.isHermesConfigured && settings.profiles.any { it.slug == l.profile }) {
            screen = Screen.Chat(l.session, "", l.profile, anchorMessageId = l.message)
        } else {
            Log.w("Hermes", "Chat link for a profile that isn't set up here")
        }
        onLinkHandled()
    }
    LaunchedEffect(openRequests) {
        if (openRequests != null) {
            if (SettingsStore.load(context).isHermesConfigured) screen = Screen.Requests
            onRequestsOpened()
        }
    }
    BackHandler(enabled = screen != Screen.Sessions) { screen = Screen.Sessions }
    when (val s = screen) {
        Screen.Sessions -> SessionsScreen(
            onOpen = { id, title, profile, source -> screen = Screen.Chat(id, title, profile, source) },
            onSettings = { screen = Screen.Settings },
            onRequests = { screen = Screen.Requests },
        )
        // Keyed by session, so a fork opened from a chat starts with fresh state.
        is Screen.Chat -> key(s.profileSlug, s.sessionId) {
            ChatScreen(
                sessionId = s.sessionId,
                title = s.title,
                profileSlug = s.profileSlug,
                source = s.source,
                anchorMessageId = s.anchorMessageId,
                onOpenSession = { id, title -> screen = Screen.Chat(id, title, s.profileSlug) },
                onBack = { screen = Screen.Sessions },
            )
        }
        Screen.Settings -> SettingsScreen(onDone = { screen = Screen.Sessions })
        Screen.Requests -> RequestsScreen(
            onOpenChat = { r -> screen = Screen.Chat(r.sessionId, r.sessionTitle, r.profileSlug) },
            onBack = { screen = Screen.Sessions },
        )
    }
}
