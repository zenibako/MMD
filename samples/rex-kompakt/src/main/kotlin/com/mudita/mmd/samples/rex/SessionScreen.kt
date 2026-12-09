package com.mudita.mmd.samples.rex

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mudita.mmd.components.lazy.LazyColumnMMD
import com.mudita.mmd.components.text.TextMMD
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

object ScreenText {
    const val DEFAULT_SIZE = 14
    const val MIN_SIZE = 10
    const val MAX_SIZE = 20
}

/** Keys offered in the Keys sheet: label and the key name Rex understands. */
private val Keys = listOf(
    "Enter" to RexKey.ENTER,
    "Ctrl-C" to RexKey.CTRL_C,
    "Esc" to RexKey.ESCAPE,
    "Tab" to RexKey.TAB,
    "Up" to RexKey.UP,
    "Down" to RexKey.DOWN,
)

/** Single characters typed without Enter, for menus that take one key (agents' 1/2/3, y/n). */
private val QuickText = listOf("1", "2", "3", "y", "n")

/**
 * One session: a snapshot of a pane's screen as plain text, taken when the screen opens, on
 * Refresh and once shortly after sending input. Never a live stream: E Ink shows each redraw,
 * so the text changes only when the user acts.
 */
@Composable
fun SessionScreen(
    rex: RexConnection,
    session: RexSession,
    textSize: Int,
    onTextSize: (Int) -> Unit,
    onBack: () -> Unit,
) {
    var panes by remember { mutableStateOf<List<RexPane>>(emptyList()) }
    var pane by remember { mutableStateOf<RexPane?>(null) }
    var lines by remember { mutableStateOf<List<String>>(emptyList()) }
    var status by remember { mutableStateOf("") }
    var failed by remember { mutableStateOf(false) }
    var input by remember { mutableStateOf("") }
    var sheet by remember { mutableStateOf<String?>(null) }
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()

    fun snapshot(after: Long = 0) {
        val p = pane ?: return
        scope.launch {
            if (after > 0) delay(after)
            status = "Loading screen…"
            failed = false
            try {
                lines = rex.screenText(session.id, p.id).trimEnd('\n').split('\n')
                val ps = runCatching { rex.programStatus(session.id, p.id) }.getOrNull()
                pane = p.copy(status = ps, app = ps?.app ?: p.app)
                status = ""
                if (lines.isNotEmpty()) list.scrollToItem(lines.size - 1, Int.MAX_VALUE)
            } catch (e: Exception) {
                status = rex.describe(e)
                failed = true
            }
        }
    }

    fun loadPanes() {
        scope.launch {
            status = "Loading…"
            failed = false
            try {
                panes = rex.panes(session.id)
                pane = panes.firstOrNull { it.status?.needsYou == true } ?: panes.firstOrNull { it.focused } ?: panes.firstOrNull()
                if (pane == null) status = "This session has no terminal panes." else snapshot()
            } catch (e: Exception) {
                status = rex.describe(e)
                failed = true
            }
        }
    }
    LaunchedEffect(session.id) { loadPanes() }

    // Volume up/down page the text by most of a screen, one redraw per press (no animation).
    // Row height in px, set during layout below; read when a volume key pages the text.
    val rowRef = remember { intArrayOf(1) }
    DisposableEffect(list) {
        VolumeKeys.handler = { direction ->
            scope.launch {
                // A page is the visible rows less one, so the last line stays in view for context.
                val row = rowRef[0]
                val rows = list.layoutInfo.viewportSize.height / row
                val page = ((rows - 1).coerceAtLeast(1) * row).toFloat()
                list.scrollBy(direction * page)
            }
        }
        onDispose { VolumeKeys.handler = null }
    }

    fun send(action: suspend (String, String) -> Unit) {
        val p = pane ?: return
        scope.launch {
            try {
                action(session.id, p.id)
                // One snapshot once the program has had a moment to answer; no polling after that.
                snapshot(after = 800)
            } catch (e: Exception) {
                status = rex.describe(e)
                failed = false
            }
        }
    }

    // Every text row is a whole number of pixels tall, and the pane a whole number of rows, so
    // the pane never shows half a line at its top or bottom.
    val density = LocalDensity.current
    val rowPx = with(density) { (textSize * 1.2f).sp.toPx() }.roundToInt().coerceAtLeast(1)
    val mono = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Medium,
        fontSize = textSize.sp,
        lineHeight = with(density) { rowPx.toSp() },
        lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
        color = Ink,
    )

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            KompaktTopBar(
                title = session.label,
                onBack = onBack,
                label = pane?.takeIf { panes.size > 1 }?.label,
            ) {
                BarIcon(RetryIcon, "Refresh", enabled = pane != null) { snapshot() }
                BarIcon(MoreIcon, "More options") { sheet = "menu" }
            }
            pane?.let { p ->
                val ps = p.status?.takeIf { it.state != "idle" }
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = Kompakt.TextInset, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(appIcon(p.app), p.app ?: "Shell", tint = Ink, modifier = Modifier.size(24.dp))
                    TextMMD(
                        ps?.line() ?: p.app ?: "Shell",
                        Modifier.padding(start = 12.dp),
                        style = if (ps?.needsYou == true) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium,
                        maxLines = 2,
                    )
                }
                DashedRowDivider()
            }
            if (status.isNotBlank()) StatusLine(status, onRetry = if (failed) ({ if (pane == null) loadPanes() else snapshot() }) else null)
            rowRef[0] = rowPx
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val rows = (constraints.maxHeight / rowPx).coerceAtLeast(1)
                // Long-press selects text (then Copy); a tap on an underlined URL opens it.
                SelectionContainer {
                    LazyColumnMMD(
                        Modifier.fillMaxWidth().height(with(density) { (rows * rowPx).toDp() }),
                        state = list,
                        contentPadding = PaddingValues(0.dp),
                    ) {
                        itemsIndexed(lines) { _, line ->
                            // A blank line keeps its height so the screen's layout survives.
                            TextMMD(
                                linkify(line.ifEmpty { " " }),
                                Modifier.fillMaxWidth().padding(horizontal = 8.dp).snapToRows(rowPx),
                                style = mono,
                            )
                        }
                    }
                }
            }
            KompaktBottomBar {
                MessageField(
                    value = input,
                    onValueChange = { input = it },
                    placeholder = "Type, then send",
                    onSend = { val t = input; input = ""; send { s, b -> rex.type(s, b, t, submit = true) } },
                    modifier = Modifier.weight(1f),
                    textStyle = mono.copy(fontSize = 18.sp, lineHeight = 22.sp),
                )
                OutlinedIconButton(SendOutlineIcon, "Send and press Enter", enabled = pane != null) {
                    val t = input
                    input = ""
                    send { s, b -> rex.type(s, b, t, submit = true) }
                }
            }
        }

        PromptSheets(rex)

        when (sheet) {
            "menu" -> KompaktSheet(session.label, onDismiss = { sheet = null }) {
                SheetButton("Keys") { sheet = "keys" }
                if (panes.size > 1) SheetButton("Pane: ${pane?.label ?: ""}") { sheet = "pane" }
                SheetButton("Text size: $textSize") { sheet = "size" }
            }
            "keys" -> KompaktSheet("Send a key", onDismiss = { sheet = null }) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    QuickText.forEach { t ->
                        KompaktButton(t, filled = false, modifier = Modifier.weight(1f)) {
                            sheet = null
                            send { s, b -> rex.type(s, b, t, submit = false) }
                        }
                    }
                }
                Keys.chunked(2).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        row.forEach { (label, key) ->
                            KompaktButton(label, filled = false, modifier = Modifier.weight(1f)) {
                                sheet = null
                                send { s, b -> rex.key(s, b, key) }
                            }
                        }
                    }
                }
            }
            "pane" -> KompaktSheet("Pane", onDismiss = { sheet = null }) {
                SheetChoices(panes, label = { p -> p.status?.takeIf { it.needsYou }?.let { "${p.label} · waiting" } ?: p.label }, selected = { it.id == pane?.id }) {
                    sheet = null
                    pane = it
                    lines = emptyList()
                    snapshot()
                }
            }
            "size" -> KompaktSheet("Text size", onDismiss = { sheet = null }, closeLabel = "Done") {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    KompaktButton("−", filled = false, enabled = textSize > ScreenText.MIN_SIZE) { onTextSize(textSize - 1) }
                    TextMMD("$textSize sp", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
                    KompaktButton("+", filled = false, enabled = textSize < ScreenText.MAX_SIZE) { onTextSize(textSize + 1) }
                }
            }
        }
    }
}

/**
 * Makes an item exactly a whole number of [rowPx] rows tall, so with a pane that is also whole
 * rows tall, scrolling to the end never leaves half a line at the top.
 */
private fun Modifier.snapToRows(rowPx: Int): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    val rows = ((placeable.height + rowPx / 2) / rowPx).coerceAtLeast(1)
    layout(placeable.width, rows * rowPx) { placeable.place(0, 0) }
}
