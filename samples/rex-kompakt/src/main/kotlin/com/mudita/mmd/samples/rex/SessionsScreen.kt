package com.mudita.mmd.samples.rex

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.mudita.mmd.components.lazy.LazyColumnMMD
import kotlinx.coroutines.launch

/**
 * The server's sessions, loaded once on open and again on Refresh. No polling: the list
 * changes only when the user asks, so the panel redraws only then.
 */
@Composable
fun SessionsScreen(rex: RexConnection, onOpen: (RexSession) -> Unit, onSettings: () -> Unit) {
    var sessions by remember { mutableStateOf<List<RexSession>?>(null) }
    var status by remember { mutableStateOf("") }
    var failed by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun load() {
        status = "Loading…"
        failed = false
        scope.launch {
            try {
                sessions = rex.sessions()
                status = ""
            } catch (e: Exception) {
                status = rex.describe(e)
                failed = true
            }
        }
    }
    LaunchedEffect(rex) { load() }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            KompaktTopBar("Rex") {
                BarIcon(MoreIcon, "More options") { menu = true }
            }
            // The server these sessions live on.
            rex.hostLabel?.let { host ->
                KompaktRow(
                    title = host,
                    leading = { Icon(HostIcon, "Host", tint = Ink, modifier = Modifier.size(28.dp)) },
                )
            }
            if (status.isNotBlank()) StatusLine(status, onRetry = if (failed) ({ load() }) else null)
            val list = sessions
            when {
                list == null -> Unit
                list.isEmpty() -> EmptyState("No sessions", "Start one on your computer with rex, then Refresh.", "Refresh" to { load() })
                else -> LazyColumnMMD(Modifier.fillMaxSize()) {
                    items(list, key = { it.id }) { s ->
                        KompaktRow(
                            title = s.label,
                            subtitle = s.summary,
                            leading = { Icon(appIcon(s.app), s.app ?: "Shell", tint = Ink, modifier = Modifier.size(28.dp)) },
                            trailing = { Icon(ChevronRightIcon, null, tint = Ink) },
                            onClick = { onOpen(s) },
                        )
                    }
                }
            }
        }
        PromptSheets(rex)
        if (menu) {
            KompaktSheet("Menu", onDismiss = { menu = false }) {
                SheetButton("Refresh") { menu = false; load() }
                SheetButton("Settings") { menu = false; onSettings() }
            }
        }
    }
}
