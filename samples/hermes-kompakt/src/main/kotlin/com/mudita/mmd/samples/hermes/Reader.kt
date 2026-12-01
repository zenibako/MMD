package com.mudita.mmd.samples.hermes

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.DisposableEffect
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalTextToolbar
import com.mudita.mmd.components.lazy.LazyColumnMMD
import com.mudita.mmd.components.text.TextMMD

/**
 * A long message in full, over the chat, read like a page: the stock ▲/▼ column with the pill
 * scrollbar turns a screen at a time, and a paragraph cut off at the top of a page is moved
 * down to start there, so each page begins with a whole paragraph (one taller than the screen
 * pages through as is). Back closes it.
 */
@Composable
fun MessageReader(
    message: ChatMessage,
    label: String,
    onClose: () -> Unit,
    // Set (a chat you can write in): selecting text offers Reply with selection, Refine and Copy.
    onReplyWith: ((String) -> Unit)? = null,
    onRefine: ((String) -> Unit)? = null,
) {
    BackHandler(onBack = onClose)
    val markdown = message.role != "user"
    val blocks = remember(message.text) {
        if (markdown) {
            parseMarkdown(message.text)
        } else {
            // Yours: plain paragraphs, then any context blocks whole (name, then quote).
            val (rest, ctx) = splitContextBlocks(message.text)
            splitParagraphs(rest).map { MdBlock.Paragraph(listOf(MdSpan(it))) } +
                ctx.map { MdBlock.Quote(listOf(MdSpan(it.name), MdSpan(it.text))) }
        }
    }
    val state = rememberLazyListState()
    VolumeKeysPage(state)
    // After any scroll settles: a paragraph that starts above the page but fits on one moves
    // to the top, so it's read whole. No animation; one redraw.
    LaunchedEffect(state) {
        snapshotFlow { state.isScrollInProgress }.collect { scrolling ->
            if (scrolling) return@collect
            val info = state.layoutInfo
            val first = info.visibleItemsInfo.firstOrNull() ?: return@collect
            val viewport = info.viewportEndOffset - info.viewportStartOffset
            if (pageStartFor(first.offset, first.size, viewport)) state.scrollToItem(first.index)
        }
    }
    Column(Modifier.fillMaxSize().background(Color.White)) {
        MessagesTopBar(label = label, title = "Message", onBack = onClose)
        val style = MaterialTheme.typography.bodyMedium.scaledForReader()
        // Long-press a word to select; the handles widen it. The menu replaces the system one.
        val clipboard = LocalClipboardManager.current
        val toolbar = remember(clipboard) { ReaderTextToolbar(clipboard) }
        val canAct = onReplyWith != null && onRefine != null
        CompositionLocalProvider(LocalTextToolbar provides if (canAct) toolbar else LocalTextToolbar.current) {
            SelectionContainer(Modifier.weight(1f).fillMaxWidth()) {
        LazyColumnMMD(
            Modifier.fillMaxSize(),
            state = state,
            contentPadding = PaddingValues(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            scrollStep = 0,
        ) {
            items(blocks) { b ->
                Box(Modifier.fillMaxWidth()) {
                    when {
                        markdown -> MarkdownBlock(b, style)
                        b is MdBlock.Quote -> ContextBlockView(b.spans[0].text, b.spans[1].text, style)
                        else -> TextMMD(withBoldMentions((b as MdBlock.Paragraph).spans.first().text), style = style)
                    }
                }
            }
        }
            }
        }
        if (canAct) ReaderSelectionMenu(toolbar, onReply = onReplyWith!!, onRefine = onRefine!!)
    }
}

/**
 * Whether the paragraph at the top of the page should be moved down to start the page: it
 * begins above the page ([offsetPx] < 0) and fits on one ([sizePx] ≤ [viewportPx]).
 */
fun pageStartFor(offsetPx: Int, sizePx: Int, viewportPx: Int): Boolean = offsetPx < 0 && sizePx <= viewportPx

/**
 * Lets volume up/down page [state] by most of a screen while this is shown (see [VolumePaging]).
 * No animation: one jump, one redraw.
 */
@Composable
fun VolumeKeysPage(state: LazyListState) {
    val scope = rememberCoroutineScope()
    DisposableEffect(state) {
        val pager: (Int) -> Unit = { direction ->
            scope.launch {
                val info = state.layoutInfo
                val viewport = info.viewportEndOffset - info.viewportStartOffset
                state.scrollBy(direction * viewport * 0.9f)
            }
        }
        VolumePaging.push(pager)
        onDispose { VolumePaging.remove(pager) }
    }
}
