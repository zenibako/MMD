package com.mudita.mmd.samples.rex

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration

// http(s) and www. links, stopping at whitespace, quotes and brackets; trailing punctuation is dropped.
private val UrlPattern = Regex("""\b(?:https?://|www\.)[^\s<>"'`()\[\]{}]+""")
private val LinkStyle = TextLinkStyles(style = SpanStyle(textDecoration = TextDecoration.Underline))

/** A terminal line with its URLs underlined and tappable (they open in the phone's browser). */
fun linkify(line: String): AnnotatedString {
    val matches = UrlPattern.findAll(line).toList()
    if (matches.isEmpty()) return AnnotatedString(line)
    return buildAnnotatedString {
        var at = 0
        for (m in matches) {
            val url = m.value.trimEnd('.', ',', ';', ':', '!', '?')
            val start = m.range.first
            append(line, at, start)
            val target = if (url.startsWith("www.")) "https://$url" else url
            pushLink(LinkAnnotation.Url(target, LinkStyle))
            append(url)
            pop()
            at = start + url.length
        }
        append(line, at, line.length)
    }
}
