package com.mudita.mmd.samples.hermes

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ClipboardManager
import androidx.compose.ui.platform.TextToolbar
import androidx.compose.ui.platform.TextToolbarStatus
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import com.mudita.mmd.components.text.TextMMD

/**
 * The reader's text-selection menu, named as in the Hermes WebUI: Reply with selection, Refine
 * and Copy, in place of the system toolbar. Compose's selection only hands out "copy", so the selected text is read by copying
 * it and putting back what the clipboard held before.
 */
class ReaderTextToolbar(private val clipboard: ClipboardManager) : TextToolbar {
    /** Where the open menu sits (the selection's bounds, root coordinates) and its copy action. */
    var request by mutableStateOf<Pair<Rect, () -> Unit>?>(null)
        private set

    override val status: TextToolbarStatus
        get() = if (request != null) TextToolbarStatus.Shown else TextToolbarStatus.Hidden

    override fun showMenu(
        rect: Rect,
        onCopyRequested: (() -> Unit)?,
        onPasteRequested: (() -> Unit)?,
        onCutRequested: (() -> Unit)?,
        onSelectAllRequested: (() -> Unit)?,
    ) {
        request = onCopyRequested?.let { rect to it }
    }

    override fun hide() {
        request = null
    }

    /** Copies the selection (which also ends it) and returns its text, leaving the clipboard as it was. */
    fun takeSelection(): String? {
        val copy = request?.second ?: return null
        val before = clipboard.getText()
        copy()
        val selected = clipboard.getText()?.text
        if (before != null) clipboard.setText(before) else if (selected != null) clipboard.setText(AnnotatedString(""))
        request = null
        return selected?.trim()?.ifEmpty { null }
    }

    /** Copies the selection to the clipboard, as the stock Copy does. */
    fun copy() {
        request?.second?.invoke()
        request = null
    }
}

/** The menu over the selection: outlined buttons stacked in a white box with a black border. */
@Composable
fun ReaderSelectionMenu(toolbar: ReaderTextToolbar, onReply: (String) -> Unit, onRefine: (String) -> Unit) {
    val (rect, _) = toolbar.request ?: return
    Popup(popupPositionProvider = AboveSelection(rect), onDismissRequest = { toolbar.hide() }) {
        // Stacked: "Reply with selection" alone is about half the screen's width.
        Column(
            Modifier
                .width(IntrinsicSize.Max)
                .background(Color.White, RoundedCornerShape(8.dp))
                .border(2.dp, Color.Black, RoundedCornerShape(8.dp))
                .padding(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            MenuButton("Reply with selection") { toolbar.takeSelection()?.let(onReply) }
            MenuButton("Refine") { toolbar.takeSelection()?.let(onRefine) }
            MenuButton("Copy") { toolbar.copy() }
        }
    }
}

@Composable
private fun MenuButton(label: String, onClick: () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .border(1.dp, Color.Black, RoundedCornerShape(6.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        TextMMD(label, style = MaterialTheme.typography.labelLarge)
    }
}

/** Puts the menu above the selection, or below it when there's no room, kept on screen. */
private class AboveSelection(private val selection: Rect) : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset =
        menuPosition(selection, windowSize, popupContentSize)
}

/** Where the menu goes: centered over [selection], 8 px above it, else 8 px below; inside the window. */
fun menuPosition(selection: Rect, window: IntSize, menu: IntSize): IntOffset {
    val gap = 8
    val x = (selection.center.x - menu.width / 2f).toInt().coerceIn(0, (window.width - menu.width).coerceAtLeast(0))
    val above = selection.top.toInt() - menu.height - gap
    val y = if (above >= 0) above else (selection.bottom.toInt() + gap).coerceAtMost((window.height - menu.height).coerceAtLeast(0))
    return IntOffset(x, y)
}
