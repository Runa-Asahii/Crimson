package com.barroute.engine.frontend

data class FrontendSegment(
    val isHtml: Boolean,
    val content: String,
    val isFullDocument: Boolean = false,
    val isHeavy: Boolean = false,
    val isInvisibleScriptOnly: Boolean = false,
)

/**
 * 酒馆 (SillyTavern) 轻前端 & 重前端 HTML/CSS/JS 提取器：
 * 1. 支持 ```html ... ``` 围栏重前端应用（JS-Slash-Runner / TavernHelper 标准写法），并保护非 HTML 代码围栏与行内反引号
 * 2. 支持 <!DOCTYPE html> / <html>...</html> 完整文档
 * 3. 支持正则替换或内联输出的状态栏、折叠卡、SVG/Canvas、<style>+<div>+<script> 组合
 * 4. 引号感知的属性解析 + 跳过 <script>/<style> 内部字面量与 <!-- 注释 -->，绝不被属性内 `>` 或 JS 字符串里的标签破坏配对
 * 5. 自动合并同消息中的 CSS/DOM/JS，确保重前端样式与脚本在同一 WebView DOM 上下文中运行
 */
object FrontendHtmlExtractor {
    private const val ATTR_SAFE = """(?:"[^"]*"|'[^']*'|[^>"'])*"""
    private val anyFenceRe =
        Regex("""(?is)\x60{3}[ \t]*([^\s\x60]*)[ \t]*[^\n]*\r?\n(.*?)\r?\n?[ \t]*\x60{3}""")
    private val htmlTagHintRe = Regex("""<[a-zA-Z!][a-zA-Z0-9!-]*""")
    private val doctypeStartRe = Regex("""(?i)<!doctype\s+html$ATTR_SAFE>""")
    private val htmlOpenRe = Regex("""(?i)<html\b$ATTR_SAFE>""")
    private val htmlCloseRe = Regex("""(?i)</html\s*>""")
    private val scriptCloseRe = Regex("""(?i)</script\s*>""")
    private val styleCloseRe = Regex("""(?i)</style\s*>""")
    private val blockStartRe =
        Regex(
            """(?i)<(html|div|section|article|style|details|table|script|main|aside|figure|form|button|ul|ol|svg|canvas|header|footer|nav|iframe|center)\b$ATTR_SAFE>|<(p|span)\s+$ATTR_SAFE>"""
        )
    private val inlineCodeRe = Regex("""\x60[^\x60\n]+\x60""")
    private val tagOpenOrCloseRe = Regex("""(?i)<!--|</?([a-zA-Z][a-zA-Z0-9-]*)\b($ATTR_SAFE)>""")
    private val styleOnlyRe = Regex("""(?is)^\s*(?:<style\b$ATTR_SAFE>.*?</style>\s*)+$""")
    private val scriptOnlyRe = Regex("""(?is)^\s*(?:<script\b$ATTR_SAFE>.*?</script>\s*)+$""")
    private val styleOrScriptOnlyRe =
        Regex("""(?is)^\s*(?:(?:<style\b$ATTR_SAFE>.*?</style>|<script\b$ATTR_SAFE>.*?</script>)\s*)+$""")
    private val htmlCommentRe = Regex("""(?s)<!--.*?-->""")
    private val heavyHintRe =
        Regex(
            """(?i)<script\b|<canvas\b|TavernHelper|triggerSlash|SillyTavern|addEventListener|document\.querySelector|document\.getElementById|postMessage|<!doctype|<html\b"""
        )

    private val voidTags =
        setOf(
            "area",
            "base",
            "br",
            "col",
            "embed",
            "hr",
            "img",
            "input",
            "link",
            "meta",
            "param",
            "source",
            "track",
            "wbr",
        )

    fun extract(text: String): List<FrontendSegment> {
        if (text.isEmpty()) return emptyList()
        val raw = mutableListOf<Pair<Boolean, String>>()
        // 第一阶段：优先识别所有代码围栏；```html/htm 提升为重前端块，其它语言围栏原样保留为普通文本避免被 HTML 扫描误拆
        var cursor = 0
        for (m in anyFenceRe.findAll(text)) {
            if (m.range.first > cursor) {
                raw += scanInlineHtml(text.substring(cursor, m.range.first))
            }
            val lang = m.groupValues[1].trim().lowercase()
            val inner = m.groupValues[2].trim()
            if ((lang == "html" || lang == "htm") && htmlTagHintRe.containsMatchIn(inner)) {
                raw += (true to inner)
            } else {
                appendText(raw, m.value)
            }
            cursor = m.range.last + 1
        }
        if (cursor < text.length) {
            raw += scanInlineHtml(text.substring(cursor))
        }
        return consolidate(raw)
    }

    private fun isSelfClosingTag(openTag: String): Boolean {
        val body = openTag.trimEnd()
        return body.endsWith("/>")
    }

    private fun scanInlineHtml(text: String): List<Pair<Boolean, String>> {
        val out = mutableListOf<Pair<Boolean, String>>()
        var cursor = 0
        while (cursor < text.length) {
            val codeHit = inlineCodeRe.find(text, cursor)
            val docHit = doctypeStartRe.find(text, cursor)
            val blockHit = blockStartRe.find(text, cursor)
            val earliestHtmlPos =
                listOfNotNull(docHit?.range?.first, blockHit?.range?.first).minOrNull()
            if (codeHit != null && (earliestHtmlPos == null || codeHit.range.first < earliestHtmlPos)) {
                val end = codeHit.range.last + 1
                appendText(out, text.substring(cursor, end))
                cursor = end
                continue
            }
            if (docHit != null && (blockHit == null || docHit.range.first <= blockHit.range.first)) {
                val htmlOpen = htmlOpenRe.find(text, docHit.range.last + 1)
                val end =
                    if (htmlOpen != null) {
                        val matched = findMatchingEnd(text, "html", htmlOpen.range.last + 1)
                        if (matched >= 0) matched else text.length
                    } else {
                        htmlCloseRe.find(text, docHit.range.last + 1)?.range?.last?.plus(1)
                            ?: text.length
                    }
                val gap = text.substring(cursor, docHit.range.first)
                if (gap.isNotBlank()) appendText(out, gap)
                out += (true to text.substring(docHit.range.first, end))
                cursor = end
                continue
            }
            val hit = blockHit ?: break
            val openTag = hit.value
            val tagName =
                hit.groupValues[1].ifBlank { hit.groupValues[2] }.ifBlank { "p" }.lowercase()
            val end =
                if (isSelfClosingTag(openTag)) {
                    hit.range.last + 1
                } else {
                    findMatchingEnd(text, tagName, hit.range.last + 1)
                }
            if (end < 0) {
                // 未闭合的残缺标签（例如流式输出尚未结束，或正文中写了孤立 <div）：作为普通文本跳过当前起点
                val nextCursor = hit.range.last + 1
                appendText(out, text.substring(cursor, nextCursor))
                cursor = nextCursor
                continue
            }
            val gap = text.substring(cursor, hit.range.first)
            if (gap.isNotBlank()) appendText(out, gap)
            val fragment = text.substring(hit.range.first, end)
            out += (true to fragment)
            cursor = end
        }
        if (cursor < text.length) {
            appendText(out, text.substring(cursor))
        }
        return out
    }

    private fun appendText(out: MutableList<Pair<Boolean, String>>, chunk: String) {
        if (chunk.isEmpty()) return
        if (out.lastOrNull()?.first == false) {
            out[out.lastIndex] = false to (out.last().second + chunk)
        } else {
            out += (false to chunk)
        }
    }

    private fun findMatchingEnd(text: String, targetTag: String, fromIndex: Int): Int {
        if (targetTag == "script") {
            return scriptCloseRe.find(text, fromIndex)?.range?.last?.plus(1) ?: -1
        }
        if (targetTag == "style") {
            return styleCloseRe.find(text, fromIndex)?.range?.last?.plus(1) ?: -1
        }
        var depth = 1
        var pos = fromIndex
        while (pos < text.length) {
            val m = tagOpenOrCloseRe.find(text, pos) ?: return -1
            if (m.value == "<!--") {
                val endComment = text.indexOf("-->", m.range.last + 1)
                if (endComment < 0) return -1
                pos = endComment + 3
                continue
            }
            val name = m.groupValues[1].lowercase()
            val isClosing = m.value.startsWith("</")
            val isSelfClosing = !isClosing && (isSelfClosingTag(m.value) || name in voidTags)
            // 跳过内部 <script> / <style> 原始文本区域，防止 JS 字符串里的 <div> 破坏层级
            if (!isClosing && !isSelfClosing && name == "script" && targetTag != "script") {
                val close = scriptCloseRe.find(text, m.range.last + 1) ?: return -1
                pos = close.range.last + 1
                continue
            }
            if (!isClosing && !isSelfClosing && name == "style" && targetTag != "style") {
                val close = styleCloseRe.find(text, m.range.last + 1) ?: return -1
                pos = close.range.last + 1
                continue
            }
            if (name == targetTag) {
                if (isClosing) {
                    depth--
                    if (depth == 0) return m.range.last + 1
                } else if (!isSelfClosing) {
                    depth++
                }
            }
            pos = m.range.last + 1
        }
        return -1
    }

    private fun consolidate(raw: List<Pair<Boolean, String>>): List<FrontendSegment> {
        // 1. 合并紧邻的 HTML 片段（允许中间只隔着空白或 HTML 注释）
        val merged = mutableListOf<Pair<Boolean, String>>()
        for ((isHtml, chunk) in raw) {
            if (!isHtml) {
                val stripped = htmlCommentRe.replace(chunk, "").trim()
                if (stripped.isEmpty()) continue
                appendText(merged, chunk)
            } else {
                if (merged.lastOrNull()?.first == true) {
                    merged[merged.lastIndex] = true to (merged.last().second + "\n" + chunk)
                } else {
                    merged += (true to chunk)
                }
            }
        }
        // 2. 提取同消息中孤立的 <style> 与前导/尾随 <script>，合并至视觉 HTML 片段，并重新合并由此相邻的普通文本
        val hoistedStyles = StringBuilder()
        val leadingScripts = StringBuilder()
        val withScriptsAttached = mutableListOf<Pair<Boolean, String>>()
        for ((isHtml, chunk) in merged) {
            if (isHtml && styleOnlyRe.matches(chunk)) {
                hoistedStyles.append(chunk).append('\n')
                continue
            }
            if (isHtml && scriptOnlyRe.matches(chunk)) {
                val lastHtmlIdx = withScriptsAttached.indexOfLast { it.first }
                if (lastHtmlIdx >= 0) {
                    val prev = withScriptsAttached[lastHtmlIdx].second
                    withScriptsAttached[lastHtmlIdx] = true to (prev + "\n" + chunk)
                } else {
                    leadingScripts.append(chunk).append('\n')
                }
                continue
            }
            if (!isHtml) {
                appendText(withScriptsAttached, chunk)
            } else {
                val withLead =
                    if (leadingScripts.isNotEmpty()) {
                        val s = leadingScripts.toString().trim()
                        leadingScripts.setLength(0)
                        "$s\n$chunk"
                    } else chunk
                withScriptsAttached += (true to withLead)
            }
        }
        if (leadingScripts.isNotEmpty()) {
            withScriptsAttached += (true to leadingScripts.toString().trim())
        }
        val extraCss = hoistedStyles.toString().trim()
        return withScriptsAttached.mapNotNull { (isHtml, chunk) ->
            if (!isHtml) {
                if (chunk.isBlank()) null else FrontendSegment(isHtml = false, content = chunk)
            } else {
                val fullDoc =
                    doctypeStartRe.containsMatchIn(chunk) || htmlOpenRe.containsMatchIn(chunk)
                val finalHtml =
                    if (extraCss.isNotEmpty() && !fullDoc) "$extraCss\n$chunk" else chunk
                val heavy =
                    fullDoc ||
                        heavyHintRe.containsMatchIn(finalHtml) ||
                        (finalHtml.length > 1400 &&
                            finalHtml.contains("<style", ignoreCase = true))
                val invisibleScript =
                    !fullDoc &&
                        styleOrScriptOnlyRe.matches(finalHtml) &&
                        finalHtml.contains("<script", ignoreCase = true)
                FrontendSegment(
                    isHtml = true,
                    content = finalHtml,
                    isFullDocument = fullDoc,
                    isHeavy = heavy,
                    isInvisibleScriptOnly = invisibleScript,
                )
            }
        }
    }
}
