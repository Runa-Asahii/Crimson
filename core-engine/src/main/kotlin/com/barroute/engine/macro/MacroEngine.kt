package com.barroute.engine.macro

import java.math.BigDecimal
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlin.random.Random

class MacroEngine(
    val values: Map<String, String>,
    initial: Map<String, String> = emptyMap(),
    val time: LocalDateTime = LocalDateTime.now(),
    val random: Random = Random.Default,
) {
    companion object {
        private val exprRe = Regex("""\{\{([^\{\}]*)\}\}""")
        private val commentRe = Regex("""(?s)\{\{//.*?\}\}""")
        private val trimRe = Regex("""\s*\{\{trim\}\}\s*""", RegexOption.IGNORE_CASE)
        private val diceRe = Regex("""roll:(\d*)d(\d+)([+-]\d+)?""", RegexOption.IGNORE_CASE)
        internal val timeFmt: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
        internal val isoTimeFmt: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss")

        private fun formatDecimal(value: BigDecimal): String {
            if (value.compareTo(BigDecimal.ZERO) == 0) return "0"
            val stripped = value.stripTrailingZeros()
            return (if (stripped.scale() < 0) stripped.setScale(0) else stripped).toPlainString()
        }
    }

    val variables = initial.toMutableMap()
    private val lookup = values.entries.associate { (k, v) -> k.lowercase() to v }

    fun expand(input: String, allowMutation: Boolean = true): String {
        if ("{{" !in input) return input
        var s = input.replace(commentRe, "")
        repeat(3) {
            val trimmed = if ("{{" in s) s.replace(trimRe, "") else s
            val next =
                exprRe.replace(trimmed) { match ->
                    val parts = match.groupValues[1].trim().split("::")
                    val op = parts.first().trim()
                    val key = parts.getOrNull(1)?.trim().orEmpty()
                    val value = parts.drop(2).joinToString("::")
                    when (op.lowercase()) {
                        "time" -> time.format(timeFmt)
                        "date",
                        "isodate" -> time.toLocalDate().toString()
                        "isotime" -> time.format(isoTimeFmt)
                        "weekday" -> time.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.CHINA)
                        "random",
                        "pick" ->
                            if (allowMutation)
                                parts.drop(1).map { it.trim() }.filter { it.isNotEmpty() }.randomOrNull(random).orEmpty()
                            else match.value
                        "setvar",
                        "setglobalvar" -> {
                            if (allowMutation && key.isNotBlank()) variables[key] = value
                            ""
                        }
                        "getvar",
                        "getglobalvar" -> if (key.isNotBlank()) variables[key].orEmpty() else ""
                        "addvar",
                        "incvar",
                        "decvar" -> {
                            if (allowMutation && key.isNotBlank()) {
                                val currentRaw = variables[key].orEmpty()
                                val a = currentRaw.trim().toBigDecimalOrNull()
                                val b =
                                    when (op.lowercase()) {
                                        "incvar" -> BigDecimal.ONE
                                        "decvar" -> BigDecimal.ONE.negate()
                                        else -> value.trim().toBigDecimalOrNull()
                                    }
                                variables[key] =
                                    when {
                                        b == null -> currentRaw + value
                                        currentRaw.isBlank() -> formatDecimal(b)
                                        a != null -> formatDecimal(a.add(b))
                                        else -> currentRaw + value
                                    }
                            }
                            ""
                        }
                        else ->
                            lookup[op.lowercase()]
                                ?: if (allowMutation) {
                                    diceRe.matchEntire(op)?.destructured?.let { (n, m, offset) ->
                                        val faces =
                                            m.toIntOrNull()?.takeIf { it in 1..1_000_000 }
                                                ?: return@let match.value
                                        val count =
                                            (if (n.isEmpty()) 1 else n.toIntOrNull() ?: 0)
                                                .coerceIn(0, 1000)
                                        var sum = offset.toLongOrNull() ?: 0L
                                        repeat(count) { sum += random.nextInt(faces) + 1 }
                                        sum.toString()
                                    } ?: match.value
                                } else {
                                    match.value
                                }
                    }
                }
            if (next == s) return s
            s = next
        }
        return s
    }
}

/**
 * 纯只读界面显示宏展开器：用于角色详情、开场路线、对话列表与气泡兜底渲染，
 * 绝不执行 setvar / addvar / roll 等带副作用的宏，彻底消除非自然语言 {{user}} / {{char}} 泄漏。
 */
object DisplayMacroExpander {
    private val expr = Regex("""\{\{([^\{\}]*)\}\}""")
    private val commentRe = Regex("""(?s)\{\{//.*?\}\}""")
    private val trimRe = Regex("""\s*\{\{trim\}\}\s*""", RegexOption.IGNORE_CASE)
    private val varMacroRe = Regex("""(?is)\{\{(?:setvar|addvar|incvar|decvar|getvar)::[^\{\}]*\}\}""")
    private val optionsRe = Regex("""(?is)<options>.*?</options>""")
    private val drawRe = Regex("""(?is)<draw>.*?</draw>""")
    private val styleRe = Regex("""(?is)<style[^>]*>.*?</style>""")
    private val scriptRe = Regex("""(?is)<script[^>]*>.*?</script>""")
    private val htmlTagRe = Regex("""</?[A-Za-z][A-Za-z0-9-]*(?:\s+[^<>]*)?/?>""")
    private val headerBracketRe = Regex("""^\[[^\]\n]{1,40}\]\s*""")
    private val multiSpaceRe = Regex("""\s+""")

    fun expand(
        input: String,
        charName: String,
        userName: String,
        personaDescription: String = "",
        time: LocalDateTime = LocalDateTime.now(),
    ): String {
        if ("{{" !in input) return input
        return runCatching {
                val values =
                    mapOf(
                        "char" to charName.ifBlank { "角色" },
                        "user" to userName.ifBlank { "你" },
                        "persona" to personaDescription,
                        "time" to time.format(MacroEngine.timeFmt),
                        "date" to time.toLocalDate().toString(),
                        "isodate" to time.toLocalDate().toString(),
                        "isotime" to time.format(MacroEngine.isoTimeFmt),
                        "weekday" to time.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.CHINA),
                    )
                var current = input.replace(commentRe, "")
                repeat(2) {
                    val cleaned = if ("{{" in current) current.replace(trimRe, "") else current
                    val next =
                        expr.replace(cleaned) { match ->
                            val key = match.groupValues[1].trim().lowercase()
                            values[key] ?: match.value
                        }
                    if (next == current) return@runCatching current
                    current = next
                }
                current
            }
            .getOrDefault(input)
    }

    /** 用于对话列表与卡片简介的干净纯文本摘要：展开宏 + 去除 HTML / options / 星号标记。 */
    fun preview(input: String, charName: String, userName: String): String =
        runCatching {
                expand(input, charName, userName)
                    .replace(varMacroRe, "")
                    .replace(optionsRe, "")
                    .replace(drawRe, "")
                    .replace(styleRe, "")
                    .replace(scriptRe, "")
                    .replace(htmlTagRe, " ")
                    .replace(headerBracketRe, "")
                    .replace("*", "")
                    .replace(multiSpaceRe, " ")
                    .trim()
            }
            .getOrDefault(input.trim())
}
