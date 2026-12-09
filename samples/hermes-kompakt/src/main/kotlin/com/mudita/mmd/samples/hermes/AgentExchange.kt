package com.mudita.mmd.samples.hermes

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material3.Icon
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.layout.size
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mudita.mmd.components.text.TextMMD

/**
 * What a message from another agent says before you open it: who wrote in, never the body.
 * A chat that relays work between agents would otherwise be mostly their conversations; the
 * one line keeps the thread readable while the exchange stays one tap away.
 */
fun agentExchangeHeader(sender: String): String = "Message from $sender"

/** What tapping the row does next, for the accessibility action and the trailing hint. */
fun agentExchangeAction(open: Boolean): String = if (open) "Hide message" else "Show message"

/**
 * Another agent's message, collapsed to one line by default. Opening it draws the reply in the
 * same bubble an ordinary agent reply uses, so Markdown, the long-message preview and "Read more"
 * behave exactly as they do elsewhere. [messageKey] keeps the open/closed state with the message
 * it belongs to across a reload.
 *
 * Only what the session actually holds is shown: when Hermes delivered just the reply, there is
 * no request to draw, and none is invented.
 */
@Composable
fun AgentExchangeRow(
    sender: String,
    text: String,
    time: String?,
    messageKey: Any?,
    // A long reply still opens the reader, as it does for any other message.
    onReadMore: (() -> Unit)? = null,
    // Long press: the same message actions a reply has (Reply, Edit and resend).
    onLongPress: (() -> Unit)? = null,
    // The message an alert linked to: it opens by itself and gets the stock 3.5 dp outline.
    selected: Boolean = false,
    // Same agent next, on the same day: the rows sit 2 dp apart, as bubbles do.
    sameAuthorAsNext: Boolean = false,
) {
    var open by rememberSaveable(messageKey) { mutableStateOf(selected) }
    LaunchedEffect(selected) { if (selected) open = true }
    Column(Modifier.fillMaxWidth().padding(bottom = if (sameAuthorAsNext || open) 0.dp else 12.dp)) {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(onClickLabel = agentExchangeAction(open)) { open = !open }
                .padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // A drawn envelope, like the app's other icons (an emoji renders as a gray blob on E Ink).
            Icon(Icons.Outlined.Email, contentDescription = null, tint = Color.Black, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            TextMMD(
                agentExchangeHeader(sender),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            TextMMD(
                agentExchangeAction(open),
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
            )
        }
        if (open) {
            MessageBubble(
                text,
                mine = false,
                time = time,
                sameAuthorAsNext = sameAuthorAsNext,
                markdown = true,
                selected = selected,
                onReadMore = onReadMore,
                onLongPress = onLongPress,
            )
        }
    }
}
