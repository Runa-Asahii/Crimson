package com.barroute.engine.regex

import com.barroute.engine.model.RegexPlacement
import com.barroute.engine.model.RegexScript

object RegexEngine {
    private const val JS_REGEX_FLAGS = "gimsuydv"
    private val options = Regex("""(?is)<options\b[^>]*>(.*?)</options\s*>""")
    private val unclosedOptions = Regex("""(?is)<options\b[^>]*>(.*)$""")
    private val strayOptionsTag = Regex("""(?is)</?options\b[^>]*>""")
    private val orphanStatusCloseRe = Regex("""(?i)\[/STATUS\]|</STATUS\s*>""")
    private val drawTag = Regex("""(?is)<draw>(.*?)</draw>""")
    private val optionSplitRe = Regex("""[|\r\n]+""")
    private val listPrefix = Regex("""^(?:[-*•·]|\d+[.、)）])\s*""")
    private val quantifierRe = Regex("""^\d+(?:,\d*)?\}""")

    /** 剥离孤立残留的 [/STATUS] / </STATUS> 结束标签（仅当正文不存在对应开标签时触发，避免干扰正规正则卡片）。 */
    fun stripOrphanStatusTags(text: String): String {
        val lower = text.lowercase()
        val hasClose = "[/status]" in lower || "</status" in lower
        if (!hasClose) return text
        val hasOpen = "[status]" in lower || "<status" in lower
        return if (!hasOpen) orphanStatusCloseRe.replace(text, "").trimEnd() else text
    }

    fun splitOptions(text: String): Pair<String, List<String>> {
        val rawItems = mutableListOf<String>()
        fun collect(block: String) {
            optionSplitRe.split(block.trim())
                .map { it.trim().replace(listPrefix, "").trim() }
                .filter { it.isNotEmpty() }
                .forEach { rawItems += it }
        }
        options.findAll(text).forEach { collect(it.groupValues[1]) }
        var cleaned = options.replace(text, "")
        unclosedOptions.find(cleaned)?.let { m ->
            collect(m.groupValues[1])
            cleaned = cleaned.substring(0, m.range.first)
        }
        cleaned = strayOptionsTag.replace(cleaned, "").trimEnd()
        return cleaned to rawItems.distinct()
    }

    fun splitDrawTags(text: String): Pair<String, List<String>> =
        drawTag.replace(text, "").trimEnd() to
            drawTag.findAll(text).map { it.groupValues[1].trim() }.filter { it.isNotEmpty() }.toList()

    /** 解析 JS 风格的 `/pattern/flags` 字面量，无效 flags 返回 null。 */
    fun parseLiteral(expr: String): Pair<String, String>? {
        if (!expr.startsWith('/')) return null
        val end = expr.lastIndexOf('/')
        if (end <= 1) return null
        val flags = expr.substring(end + 1)
        if (flags.any { it !in JS_REGEX_FLAGS }) return null
        return expr.substring(1, end) to flags
    }

    private val regexCache =
        java.util.Collections.synchronizedMap(
            object : LinkedHashMap<String, Regex>(128, 0.75f, true) {
                override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Regex>?): Boolean =
                    size > 128
            }
        )

    fun compile(expr: String): Regex {
        regexCache[expr]?.let { return it }
        val parsed = parseLiteral(expr)
        val raw = parsed?.first ?: expr
        val flags = parsed?.second ?: "g"
        val opts =
            setOfNotNull(
                RegexOption.IGNORE_CASE.takeIf { 'i' in flags },
                RegexOption.MULTILINE.takeIf { 'm' in flags },
                RegexOption.DOT_MATCHES_ALL.takeIf { 's' in flags },
            )
        val compiled =
            runCatching { Regex(raw, opts) }
                .getOrElse { Regex(escapeLoneBracketsForIcu(raw), opts) }
        regexCache[expr] = compiled
        return compiled
    }

    /**
     * 兼容 JS 正则在 Android ICU4C 引擎下的严格语法要求：
     * - 保留 `\p{...}` / `\P{...}` / `\x{...}` / `\N{...}` Unicode 属性转义
     * - 将 JS `\u{XXXX}` 转为 `\x{XXXX}`
     * - 将 JS `[^]` 转为 `[\s\S]`，空 `[]` 转为 `(?!.)`
     * - 转义字符类外孤立的 `]`、`{`、`}` 及字符类内未转义的 `[`、`{`、`}`
     */
    internal fun escapeLoneBracketsForIcu(pattern: String): String {
        val out = StringBuilder(pattern.length + 16)
        var inClass = false
        var classStart = false
        var inQuantifier = false
        var i = 0
        val len = pattern.length
        while (i < len) {
            val ch = pattern[i]
            if (ch == '\\' && i + 1 < len) {
                val next = pattern[i + 1]
                if ((next == 'p' || next == 'P' || next == 'x' || next == 'N' || next == 'u') &&
                    i + 2 < len &&
                    pattern[i + 2] == '{'
                ) {
                    val close = pattern.indexOf('}', i + 3)
                    if (close > i + 2) {
                        if (next == 'u') out.append("\\x") else out.append('\\').append(next)
                        out.append(pattern, i + 2, close + 1)
                        i = close + 1
                        classStart = false
                        continue
                    }
                }
                out.append(ch).append(next)
                i += 2
                classStart = false
                continue
            }
            if (!inClass) {
                when (ch) {
                    '[' -> {
                        if (pattern.startsWith("[^]", i)) {
                            out.append("""[\s\S]""")
                            i += 3
                            continue
                        }
                        if (i + 1 < len && pattern[i + 1] == ']') {
                            out.append("(?!.)")
                            i += 2
                            continue
                        }
                        inClass = true
                        classStart = true
                        out.append('[')
                    }
                    ']' -> out.append("\\]")
                    '{' -> {
                        val prev = out.lastOrNull()
                        val canQuantify = prev != null && prev !in "(|^$"
                        if (canQuantify && quantifierRe.containsMatchIn(pattern.substring(i + 1))) {
                            inQuantifier = true
                            out.append('{')
                        } else {
                            out.append("\\{")
                        }
                    }
                    '}' -> {
                        if (inQuantifier) {
                            inQuantifier = false
                            out.append('}')
                        } else {
                            out.append("\\}")
                        }
                    }
                    else -> {
                        if (inQuantifier && ch !in '0'..'9' && ch != ',') inQuantifier = false
                        out.append(ch)
                    }
                }
            } else {
                when (ch) {
                    '^' -> {
                        out.append('^')
                        // 紧跟 '[' 后的 '^' 之后紧跟的 ']' 仍代表字面 ']'
                    }
                    ']' -> {
                        if (classStart) {
                            out.append("\\]")
                            classStart = false
                        } else {
                            inClass = false
                            out.append(']')
                        }
                    }
                    '[' -> {
                        if (i + 1 < len && (pattern[i + 1] == ':' || pattern[i + 1] == '.')) {
                            out.append('[')
                        } else {
                            out.append("\\[")
                        }
                        classStart = false
                    }
                    '{' -> {
                        out.append("\\{")
                        classStart = false
                    }
                    '}' -> {
                        out.append("\\}")
                        classStart = false
                    }
                    else -> {
                        out.append(ch)
                        classStart = false
                    }
                }
            }
            i++
        }
        return out.toString()
    }

    private fun substituteMacros(
        raw: String,
        macros: Map<String, String>,
        escapeValues: Boolean,
        skipMatchToken: Boolean = false,
    ): String {
        if (macros.isEmpty() || "{{" !in raw) return raw
        var res = raw
        macros.forEach { (k, v) ->
            if (skipMatchToken && k.equals("match", ignoreCase = true)) return@forEach
            val token = "{{$k}}"
            if (res.contains(token, ignoreCase = true)) {
                val rep = if (escapeValues) Regex.escape(v) else v
                res = res.replace(token, rep, ignoreCase = true)
            }
        }
        return res
    }

    private fun substituteFindRegex(
        raw: String,
        mode: Int,
        macros: Map<String, String>,
    ): String =
        if (mode == 0) raw else substituteMacros(raw, macros, escapeValues = (mode == 2))

    fun apply(
        text: String,
        scripts: List<RegexScript>,
        placement: RegexPlacement,
        depth: Int,
        prompt: Boolean,
        macros: Map<String, String> = emptyMap(),
        macroEngine: com.barroute.engine.macro.MacroEngine? = null,
    ): String =
        scripts
            .sortedBy { it.order }
            .fold(text) { value, s ->
                if (
                    s.disabled ||
                        s.findRegex.isEmpty() ||
                        placement !in s.placement ||
                        depth !in (s.minDepth ?: 0)..(s.maxDepth ?: Int.MAX_VALUE) ||
                        (if (prompt) s.markdownOnly && !s.promptOnly
                        else s.promptOnly && !s.markdownOnly) ||
                        value.length > 6_291_456 ||
                        s.findRegex.length > 32_768 ||
                        s.replaceString.length > 4_194_304
                )
                    value
                else
                    runCatching {
                            val effectiveFind =
                                if (s.substituteRegex != 0 && macroEngine != null) {
                                    macroEngine.expand(
                                        s.findRegex,
                                        allowMutation = false,
                                        escapeValues = (s.substituteRegex == 2),
                                    )
                                } else substituteFindRegex(s.findRegex, s.substituteRegex, macros)
                            val parsed = parseLiteral(effectiveFind)
                            val re = compile(effectiveFind)
                            val global = parsed == null || 'g' in parsed.second
                            val effectiveReplace =
                                if (macroEngine != null && "{{" in s.replaceString) {
                                    val sentinel = "\uE000MATCH\uE000"
                                    val masked = s.replaceString.replace("{{match}}", sentinel, ignoreCase = true)
                                    macroEngine.expand(masked, allowMutation = false).replace(sentinel, "{{match}}")
                                } else substituteMacros(
                                    s.replaceString,
                                    macros,
                                    escapeValues = false,
                                    skipMatchToken = true,
                                )
                            val effectiveTrims =
                                if (s.trimStrings.isEmpty()) s.trimStrings
                                else if (macroEngine != null)
                                    s.trimStrings.map { macroEngine.expand(it, allowMutation = false) }
                                else if (macros.isEmpty()) s.trimStrings
                                else
                                    s.trimStrings.map {
                                        substituteMacros(it, macros, escapeValues = false)
                                    }
                            val matcher = re.toPattern().matcher(value)
                            val buffer = StringBuilder(value.length + 1024)
                            var lastEnd = 0
                            var count = 0
                            while (matcher.find()) {
                                require(++count <= 10_000)
                                buffer.append(value, lastEnd, matcher.start())
                                appendJsReplacement(
                                    buffer,
                                    value,
                                    matcher,
                                    effectiveReplace,
                                    effectiveTrims,
                                )
                                lastEnd = matcher.end()
                                require(buffer.length <= 6_291_456)
                                if (!global) break
                            }
                            buffer.append(value, lastEnd, value.length)
                            buffer.toString()
                        }
                        .getOrDefault(value)
            }

    private fun trimMatched(raw: String, trims: List<String>): String {
        if (trims.isEmpty()) return raw
        return trims.fold(raw) { acc, t -> if (t.isEmpty()) acc else acc.replace(t, "") }
    }

    private fun appendJsReplacement(
        out: StringBuilder,
        source: String,
        matcher: java.util.regex.Matcher,
        template: String,
        trimStrings: List<String> = emptyList(),
    ) {
        val groups = matcher.groupCount()
        val matched = trimMatched(matcher.group(0).orEmpty(), trimStrings)
        var i = 0
        while (i < template.length) {
            if (template[i] == '{' && template.startsWith("{{match}}", i, ignoreCase = true)) {
                out.append(matched)
                i += 9
                continue
            }
            val ch = template[i]
            if (ch == '$' && i + 1 < template.length) {
                val next = template[i + 1]
                when {
                    next == '$' -> {
                        out.append('$')
                        i += 2
                    }
                    next == '&' -> {
                        out.append(matched)
                        i += 2
                    }
                    next == '`' -> {
                        out.append(source, 0, matcher.start())
                        i += 2
                    }
                    next == '\'' -> {
                        out.append(source, matcher.end(), source.length)
                        i += 2
                    }
                    next == '<' -> {
                        val close = template.indexOf('>', i + 2)
                        if (close > i + 2 && '<' !in template.substring(i + 2, close)) {
                            val gName = template.substring(i + 2, close)
                            val hit = runCatching { matcher.group(gName) }
                            if (hit.isSuccess) {
                                out.append(trimMatched(hit.getOrNull().orEmpty(), trimStrings))
                            } else {
                                out.append(template, i, close + 1)
                            }
                            i = close + 1
                        } else {
                            out.append('$')
                            i += 1
                        }
                    }
                    next in '0'..'9' -> {
                        val two =
                            if (i + 2 < template.length && template[i + 2] in '0'..'9')
                                template.substring(i + 1, i + 3).toInt()
                            else null
                        val one = next - '0'
                        when {
                            two != null && two in 1..groups -> {
                                out.append(trimMatched(matcher.group(two).orEmpty(), trimStrings))
                                i += 3
                            }
                            one in 1..groups -> {
                                out.append(trimMatched(matcher.group(one).orEmpty(), trimStrings))
                                i += 2
                            }
                            else -> {
                                out.append('$')
                                i += 1
                            }
                        }
                    }
                    else -> {
                        out.append('$')
                        i += 1
                    }
                }
            } else {
                out.append(ch)
                i += 1
            }
        }
    }
}
