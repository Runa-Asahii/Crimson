package com.barroute.app.feature.chat

import android.graphics.Typeface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.barroute.app.Ui
import com.barroute.app.designsystem.Colors
import com.barroute.app.designsystem.ink
import com.barroute.app.sandbox.StatusBarWebView
import com.barroute.engine.frontend.FrontendHtmlExtractor
import java.io.File
import java.util.concurrent.ConcurrentHashMap

private val customFontCache = ConcurrentHashMap<String, FontFamily>()

private fun cachedFontFamily(path: String?): FontFamily? {
    if (path.isNullOrBlank()) return null
    customFontCache[path]?.let { return it }
    if (!File(path).isFile) return null
    val loaded = runCatching { FontFamily(Typeface.createFromFile(path)) }.getOrNull() ?: return null
    customFontCache[path] = loaded
    return loaded
}

private val markup =
    Regex(
        """(?m)(\x60{3}[\s\S]*?\x60{3}|\x60[^\x60\n]+\x60|\*\*[^\n*]+?\*\*|__[^\n_]+?__|~~[^\n~]+?~~|\*[^*\n]+\*|_[^_\n]+_|“[^”\n]+”|「[^」\n]+」|"[^"\n]+"|（[^）\n]+）|\([^)\n]+\)|^#{1,6} [^\n]+|^> [^\n]+|\[[^\]\n]+\]\([^)\n]+\))"""
    )

private val multiBlankLinesRe = Regex("""\n[ \t]*\n+""")

private fun compactParagraphs(raw: String): String {
    val trimmed = raw.trim()
    if (trimmed.isEmpty() || "```" in trimmed) return trimmed
    return trimmed.replace(multiBlankLinesRe, "\n")
}

private fun renderText(text: String, c: Colors, serif: Boolean) = buildAnnotatedString {
    var pos = 0
    for (m in markup.findAll(text)) {
        append(text.substring(pos, m.range.first))
        val s = m.value
        val (style, value) =
            when {
                s.startsWith("**") || s.startsWith("__") ->
                    SpanStyle(fontWeight = FontWeight.Bold) to s.drop(2).dropLast(2)
                s.startsWith("~~") ->
                    SpanStyle(textDecoration = TextDecoration.LineThrough) to
                        s.drop(2).dropLast(2)
                s.startsWith('*') || s.startsWith('_') ->
                    SpanStyle(color = c.action, fontStyle = FontStyle.Italic) to
                        s.drop(1).dropLast(1)
                s.startsWith('\u0060') ->
                    SpanStyle(
                        fontFamily = FontFamily.Monospace,
                        background = c.primary.copy(alpha = .13f),
                    ) to s.trim('\u0060')
                s.startsWith('#') ->
                    SpanStyle(fontWeight = FontWeight.Bold, fontSize = 1.14.em) to
                        s.substringAfter(' ')
                s.startsWith('>') -> SpanStyle(color = c.muted) to "▎" + s.drop(2)
                s.startsWith('[') ->
                    SpanStyle(color = c.primary, textDecoration = TextDecoration.Underline) to
                        s.substringAfter('[').substringBefore(']')
                s.startsWith('（') || s.startsWith('(') -> SpanStyle(color = c.action) to s
                else ->
                    SpanStyle(
                        color = c.dialogue,
                        fontWeight = if (serif) FontWeight.Bold else FontWeight.Normal,
                    ) to s
            }
        withStyle(style) { append(value) }
        pos = m.range.last + 1
    }
    append(text.substring(pos))
}

@Composable
fun Ui.RichText(
    text: String,
    chatId: String? = null,
    theater: Boolean = false,
    input: ((String) -> Unit)? = null,
    send: ((String) -> Unit)? = null,
    onSlash: ((String) -> String)? = null,
) {
    val c = ink
    val family =
        remember(pref.fontPath, theater, pref.theme) {
            cachedFontFamily(pref.fontPath)
                ?: if (theater || pref.theme == 4) FontFamily.Serif else FontFamily.Default
        }
    val parts = remember(text) { FrontendHtmlExtractor.extract(text) }
    val compact = pref.paragraphCompact
    parts.forEachIndexed { idx, seg ->
        key(idx, seg.isHtml) {
            if (seg.isHtml) {
                StatusBarWebView(
                    html = seg.content,
                    chatId = chatId,
                    input = input,
                    send = send,
                    isFullDocument = seg.isFullDocument,
                    isHeavy = seg.isHeavy,
                    isInvisibleScriptOnly = seg.isInvisibleScriptOnly,
                    onSlash = onSlash,
                )
            } else if (seg.content.isNotBlank()) {
                val normalized =
                    remember(seg.content, compact) {
                        if (compact) compactParagraphs(seg.content) else seg.content.trim()
                    }
                val value =
                    remember(normalized, c, pref.theme) {
                        renderText(normalized, c, pref.theme == 4)
                    }
                Text(
                    value,
                    color = c.text,
                    fontSize = pref.fontSize.sp,
                    lineHeight = (pref.fontSize * pref.lineHeightMultiplier).sp,
                    fontFamily = family,
                )
            }
        }
    }
}
