package com.mudita.mmd.samples.rex

import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

// Host and app icons: Lucide line icons (ISC licence, lucide.dev) on their 24 grid with 2 dp
// strokes and round caps, like the stock icons. Generic glyphs only: no product logos.

private fun rect(x: Int, y: Int, w: Int, h: Int, r: Int) =
    "M${x + r},${y}h${w - 2 * r}a$r,$r 0 0 1 $r,${r}v${h - 2 * r}a$r,$r 0 0 1 -$r,${r}h-${w - 2 * r}a$r,$r 0 0 1 -$r,-${r}v-${h - 2 * r}a$r,$r 0 0 1 $r,-${r}z"

private fun lucide(name: String, vararg paths: String): ImageVector =
    ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
        paths.forEach {
            addPath(
                addPathNodes(it),
                stroke = SolidColor(Ink),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            )
        }
    }.build()

/** Lucide "laptop": the Rex Server's computer. */
val HostIcon = lucide(
    "Host",
    "M20 16V7a2 2 0 0 0-2-2H6a2 2 0 0 0-2 2v9m16 0H4m16 0 1.28 2.55a1 1 0 0 1-.9 1.45H3.62a1 1 0 0 1-.9-1.45L4 16",
)

/** Lucide "square-terminal": a shell, or anything we don't recognise. */
val ShellIcon = lucide("Shell", "m7 11 2-2-2-2", "M11 13h4", rect(3, 3, 18, 18, 2))

/** Lucide "bot": a coding agent. */
val AgentIcon = lucide("Agent", "M12 8V4H8", rect(4, 8, 16, 12, 2), "M2 14h2", "M20 14h2", "M15 13v2", "M9 13v2")

/** Lucide "code": an editor. */
val EditorIcon = lucide("Editor", "m16 18 6-6-6-6", "m8 6-6 6 6 6")

/** Lucide "server": a remote shell (ssh, mosh). */
val RemoteIcon = lucide("Remote", rect(2, 2, 20, 8, 2), rect(2, 14, 20, 8, 2), "M6 6h.01", "M6 18h.01")

private val Agents = listOf("claude", "codex", "gemini", "opencode", "aider", "amp", "cursor", "hermes", "goose", "copilot", "crush")
private val Editors = listOf("vim", "nvim", "vi", "hx", "helix", "emacs", "nano", "micro", "kak")
private val Remotes = listOf("ssh", "mosh", "et")

/** The icon for the program a pane runs, from its reported app name or process name. */
fun appIcon(app: String?): ImageVector {
    val name = app?.lowercase()?.substringAfterLast('/')?.trim().orEmpty()
    return when {
        name.isEmpty() -> ShellIcon
        Agents.any { name.startsWith(it) } -> AgentIcon
        name in Editors -> EditorIcon
        name in Remotes -> RemoteIcon
        else -> ShellIcon
    }
}
