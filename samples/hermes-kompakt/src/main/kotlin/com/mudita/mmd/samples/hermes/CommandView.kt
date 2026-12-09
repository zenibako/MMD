package com.mudita.mmd.samples.hermes

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.mudita.mmd.components.lazy.LazyColumnMMD
import com.mudita.mmd.components.text.TextMMD

/**
 * Showing a command so its real line breaks read clearly: each line the command actually has
 * gets a number in a narrow gutter, and a long line wraps under its own text, never under the
 * gutter, so a wrap has no number. One-line commands get no gutter.
 */
fun commandLines(command: String): List<String> =
    command.replace("\r\n", "\n").trimEnd('\n').split('\n')

/** How tall the command box grows before it scrolls. */
private val COMMAND_BOX_MAX_HEIGHT = 140.dp

private fun monospace(size: TextUnit, line: TextUnit) =
    TextStyle(fontFamily = FontFamily.Monospace, fontSize = size, lineHeight = line, color = Color.Black)

/** The command's lines, numbered when there are several, in [style]. */
@Composable
private fun NumberedLine(number: Int?, line: String, style: TextStyle, gutterChars: Int) {
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
        if (number != null) {
            TextMMD(
                number.toString(),
                modifier = Modifier.width((gutterChars * 9 + 4).dp).padding(end = 4.dp),
                style = style.copy(fontSize = style.fontSize * 0.85f),
                textAlign = TextAlign.End,
            )
            // The gutter's rule: a wrapped line continues to the right of it.
            Box(Modifier.width(1.dp).fillMaxHeight().background(Color.Black))
        }
        TextMMD(line.ifEmpty { " " }, modifier = Modifier.weight(1f).padding(start = if (number != null) 6.dp else 0.dp), style = style)
    }
}

/**
 * The exact command an approval would run, in 13 sp monospace inside a 1 dp outline. Real lines
 * are numbered (wraps aren't); the box grows to about eight lines, then scrolls inside, with a
 * thin scroll bar at its right edge, so Deny / Approve stay on screen. When it overflows,
 * "Full command ›" opens it full screen.
 */
@Composable
internal fun CommandBox(command: String) {
    val lines = remember(command) { commandLines(command) }
    val numbered = lines.size > 1
    val gutter = lines.size.toString().length
    val scroll = rememberScrollState()
    var viewport by remember { mutableIntStateOf(0) }
    var full by remember { mutableStateOf(false) }
    val style = monospace(13.sp, 17.sp)
    Column(Modifier.fillMaxWidth()) {
        Box(
            Modifier
                .fillMaxWidth()
                .heightIn(max = COMMAND_BOX_MAX_HEIGHT)
                .border(1.dp, Color.Black, RoundedCornerShape(4.dp))
                .semantics { contentDescription = "Command: $command" },
        ) {
            Column(
                Modifier
                    .onSizeChanged { viewport = it.height }
                    .verticalScroll(scroll)
                    .padding(start = 6.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
            ) {
                lines.forEachIndexed { i, line -> NumberedLine(if (numbered) i + 1 else null, line, style, gutter) }
            }
            if (scroll.maxValue > 0) {
                // A thin bar: where the visible part sits in the whole command.
                Canvas(Modifier.align(Alignment.CenterEnd).width(6.dp).fillMaxHeight().padding(vertical = 4.dp, horizontal = 1.5.dp)) {
                    val total = viewport + scroll.maxValue
                    val thumb = (size.height * viewport / total).coerceAtLeast(12.dp.toPx())
                    val top = (size.height - thumb) * scroll.value / scroll.maxValue
                    drawRoundRect(Color.Black, Offset(0f, top), Size(size.width, thumb), CornerRadius(size.width / 2))
                }
            }
        }
        if (scroll.maxValue > 0) {
            TextMMD(
                "Full command ›",
                modifier = Modifier.clickable(onClickLabel = "Show the whole command") { full = true }.padding(top = 6.dp, bottom = 2.dp),
                style = MaterialTheme.typography.labelMedium,
            )
        }
    }
    if (full) CommandReader(command, onClose = { full = false })
}

/**
 * The whole command, full screen: 16 sp monospace, numbered lines, and the stock ▲/▼ column with
 * its scroll bar to page; Back closes it.
 */
@Composable
fun CommandReader(command: String, onClose: () -> Unit) {
    val lines = remember(command) { commandLines(command) }
    val numbered = lines.size > 1
    val gutter = lines.size.toString().length
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxSize().background(Color.White)) {
            MessagesTopBar(label = if (numbered) "${lines.size} lines" else "", title = "Command", onBack = onClose)
            val state = rememberLazyListState()
            LazyColumnMMD(
                Modifier.weight(1f).fillMaxWidth(),
                state = state,
                contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 12.dp, end = 8.dp, top = 12.dp, bottom = 24.dp),
                scrollStep = 0,
            ) {
                itemsIndexed(lines) { i, line -> NumberedLine(if (numbered) i + 1 else null, line, monospace(16.sp, 22.sp), gutter) }
            }
        }
    }
}
