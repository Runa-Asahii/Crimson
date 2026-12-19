package com.barroute.engine.frontend

import com.barroute.engine.model.MessageRole
import com.barroute.engine.model.json
import java.math.BigDecimal
import kotlin.random.Random
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject

sealed class SlashEffect {
    data class SendUserMessage(val text: String, val triggerGeneration: Boolean = true) : SlashEffect()
    data class SendAs(val speaker: String, val text: String, val role: MessageRole) : SlashEffect()
    data class SetInput(val text: String) : SlashEffect()
    data class SetVariable(val key: String, val value: String) : SlashEffect()
    data class DeleteVariable(val key: String) : SlashEffect()
    data class Echo(val message: String) : SlashEffect()
    data class SetHidden(val index: Int, val hidden: Boolean) : SlashEffect()
    data object TriggerGeneration : SlashEffect()
}

data class SlashExecutionResult(
    val effects: List<SlashEffect>,
    val pipeOutput: String,
    val updatedVariables: Map<String, String>,
)

/**
 * SillyTavern Slash Command & MVU 变量引擎：
 * 既支持用户在聊天框/快捷指令中直接输入 `/send` `/setvar` `/roll` 等指令，
 * 也驱动重前端卡片中的 `triggerSlash(...)` 与 `TavernHelper.getVariables/insertOrAssignVariables`。
 */
object SlashCommandEngine {
    private val keyArgRe =
        Regex("""^key=(?:"([^"]*)"|'([^']*)'|(\S+))\s*(.*)$""", RegexOption.DOT_MATCHES_ALL)
    private val nameArgRe =
        Regex("""^name=(?:"([^"]*)"|'([^']*)'|(\S+))\s*(.*)$""", RegexOption.DOT_MATCHES_ALL)
    private val diceRe = Regex("""^(\d*)d(\d+)([+-]\d+)?$""", RegexOption.IGNORE_CASE)

    private fun formatDecimal(value: BigDecimal): String {
        if (value.compareTo(BigDecimal.ZERO) == 0) return "0"
        val stripped = value.stripTrailingZeros()
        return (if (stripped.scale() < 0) stripped.setScale(0) else stripped).toPlainString()
    }

    fun isSlashCommand(text: String): Boolean {
        val t = text.trimStart()
        return t.startsWith("/") && t.length >= 2 && t[1].isLetter()
    }

    fun execute(
        rawCommand: String,
        initialVariables: Map<String, String> = emptyMap(),
        random: Random = Random.Default,
    ): SlashExecutionResult {
        val vars = initialVariables.toMutableMap()
        val effects = mutableListOf<SlashEffect>()
        var pipe = ""
        val segments = splitPipeline(rawCommand)
        for ((segment, breaksPipe) in segments) {
            if (breaksPipe) pipe = ""
            val trimmed = segment.trim().replace("{{pipe}}", pipe, ignoreCase = true)
            if (trimmed.isEmpty()) continue
            if (!trimmed.startsWith("/")) {
                pipe = trimmed
                continue
            }
            val spaceIdx = trimmed.indexOfFirst { it.isWhitespace() }
            val cmd =
                (if (spaceIdx < 0) trimmed.substring(1) else trimmed.substring(1, spaceIdx))
                    .lowercase()
            val arg = if (spaceIdx < 0) "" else trimmed.substring(spaceIdx + 1).trim()
            when (cmd) {
                "send" -> {
                    val body = arg.ifBlank { pipe }
                    if (body.isNotBlank()) {
                        effects += SlashEffect.SendUserMessage(body, triggerGeneration = true)
                        pipe = body
                    }
                }
                "senda", "sendas" -> {
                    val m = nameArgRe.matchEntire(arg)
                    val speaker =
                        m?.let {
                            it.groupValues[1].ifEmpty {
                                it.groupValues[2].ifEmpty { it.groupValues[3] }
                            }
                        } ?: "旁白"
                    val body = (m?.groupValues?.get(4)?.trim() ?: arg).ifBlank { pipe }
                    if (body.isNotBlank()) {
                        effects += SlashEffect.SendAs(speaker, body, MessageRole.ASSISTANT)
                        pipe = body
                    }
                }
                "sys", "comment" -> {
                    val body = arg.ifBlank { pipe }
                    if (body.isNotBlank()) {
                        effects += SlashEffect.SendAs("旁白", body, MessageRole.SYSTEM)
                        pipe = body
                    }
                }
                "setinput", "input" -> {
                    val body = arg.ifBlank { pipe }
                    effects += SlashEffect.SetInput(body)
                    pipe = body
                }
                "setvar" -> {
                    val (k, v) = parseKeyValue(arg, pipe)
                    if (k.isNotBlank()) {
                        vars[k] = v
                        effects += SlashEffect.SetVariable(k, v)
                        pipe = v
                    }
                }
                "getvar" -> {
                    val (k, _) = parseKeyValue(arg, "")
                    val key = k.ifBlank { arg.trim() }
                    pipe = vars[key].orEmpty()
                }
                "addvar", "incvar", "decvar" -> {
                    val (k, rawVal) = parseKeyValue(arg, pipe)
                    if (k.isNotBlank()) {
                        val prev = vars[k].orEmpty()
                        val a = prev.trim().toBigDecimalOrNull()
                        val b =
                            when (cmd) {
                                "incvar" -> BigDecimal.ONE
                                "decvar" -> BigDecimal.ONE.negate()
                                else -> rawVal.trim().toBigDecimalOrNull()
                            }
                        val next =
                            when {
                                b == null -> prev + rawVal
                                prev.isBlank() -> formatDecimal(b)
                                a != null -> formatDecimal(a.add(b))
                                else -> prev + rawVal
                            }
                        vars[k] = next
                        effects += SlashEffect.SetVariable(k, next)
                        pipe = next
                    }
                }
                "flushvar", "delvar" -> {
                    val key = parseKeyValue(arg, "").first.ifBlank { arg.trim() }
                    if (key.isNotBlank()) {
                        vars.remove(key)
                        effects += SlashEffect.DeleteVariable(key)
                    }
                }
                "echo" -> {
                    val body = arg.ifBlank { pipe }
                    if (body.isNotBlank()) {
                        effects += SlashEffect.Echo(body)
                        pipe = body
                    }
                }
                "roll" -> {
                    val spec = arg.ifBlank { "1d20" }.trim()
                    val m = diceRe.matchEntire(spec)
                    val out =
                        if (m != null) {
                            val rawCount = m.groupValues[1]
                            val count =
                                (if (rawCount.isEmpty()) 1 else rawCount.toIntOrNull() ?: 1)
                                    .coerceIn(1, 200)
                            val faces = m.groupValues[2].toIntOrNull()?.coerceIn(1, 1_000_000) ?: 20
                            val mod = (m.groupValues[3].toLongOrNull() ?: 0L).coerceIn(-1_000_000_000L, 1_000_000_000L)
                            val rolls = List(count) { (random.nextInt(faces) + 1).toLong() }
                            val total = rolls.sum() + mod
                            val modLabel =
                                when {
                                    mod > 0 -> "+$mod"
                                    mod < 0 -> mod.toString()
                                    else -> ""
                                }
                            effects +=
                                SlashEffect.Echo(
                                    "🎲 $spec = $total (${rolls.joinToString("+")}$modLabel)"
                                )
                            total.toString()
                        } else {
                            effects += SlashEffect.Echo("🎲 无效骰子格式：$spec")
                            ""
                        }
                    pipe = out
                }
                "hide" -> {
                    arg.trim().toIntOrNull()?.let { effects += SlashEffect.SetHidden(it, true) }
                }
                "unhide" -> {
                    arg.trim().toIntOrNull()?.let { effects += SlashEffect.SetHidden(it, false) }
                }
                "trigger", "gen" -> {
                    // 若前面已有触发生成的 /send，避免 /send ... | /trigger 重复触发两轮回复
                    val alreadyTriggers =
                        effects.any {
                            (it is SlashEffect.SendUserMessage && it.triggerGeneration) ||
                                it is SlashEffect.TriggerGeneration
                        }
                    if (!alreadyTriggers) {
                        effects += SlashEffect.TriggerGeneration
                    }
                }
            }
        }
        return SlashExecutionResult(effects, pipe, vars)
    }

    private fun parseKeyValue(arg: String, fallbackVal: String): Pair<String, String> {
        val m = keyArgRe.matchEntire(arg)
        if (m != null) {
            val k = m.groupValues[1].ifEmpty { m.groupValues[2].ifEmpty { m.groupValues[3] } }
            val v = m.groupValues[4].trim().ifEmpty { fallbackVal }
            return k to v
        }
        val idx = arg.indexOfFirst { it.isWhitespace() }
        return if (idx < 0) arg.trim() to fallbackVal
        else arg.substring(0, idx).trim() to arg.substring(idx + 1).trim()
    }

    /**
     * 按 SillyTavern Slash 管道规则切分命令：
     * - `|` 传递上一条命令的 `{{pipe}}`
     * - `||` 清空管道（pipe breaker）再执行下一条命令
     * - `\|` 保留字面竖线
     * - 仅在空白或 `=` 之后开启引号，防止英文缩写 `don't` 吞掉后续管道
     */
    private fun splitPipeline(raw: String): List<Pair<String, Boolean>> {
        val result = mutableListOf<Pair<String, Boolean>>()
        val cur = StringBuilder()
        var quote: Char? = null
        var nextBreaksPipe = false
        var i = 0
        while (i < raw.length) {
            val ch = raw[i]
            if (ch == '\\' && i + 1 < raw.length) {
                val next = raw[i + 1]
                if (next == '|' || next == '\\' || next == quote) {
                    cur.append(next)
                    i += 2
                    continue
                }
            }
            if (quote != null) {
                cur.append(ch)
                if (ch == quote) quote = null
            } else {
                when (ch) {
                    '"', '\'' -> {
                        val prev = if (i > 0) raw[i - 1] else ' '
                        if (prev.isWhitespace() || prev == '=') quote = ch
                        cur.append(ch)
                    }
                    '|' -> {
                        val isDouble = i + 1 < raw.length && raw[i + 1] == '|'
                        result += (cur.toString() to nextBreaksPipe)
                        cur.setLength(0)
                        nextBreaksPipe = isDouble
                        if (isDouble) i++
                    }
                    else -> cur.append(ch)
                }
            }
            i++
        }
        if (cur.isNotEmpty()) result += (cur.toString() to nextBreaksPipe)
        return result
    }
}

/**
 * MVU / TavernHelper 变量树深度合并工具：
 * 将扁平 ChatVariable 映射为完整 JSON 对象，并支持 insertOrAssignVariables 的深合并写回。
 */
object VariableStoreHelper {
    fun toJsonObject(variables: Map<String, String>): JsonObject = buildJsonObject {
        variables.forEach { (k, v) ->
            val trimmed = v.trim()
            val elem =
                if (
                    (trimmed.startsWith("{") && trimmed.endsWith("}")) ||
                        (trimmed.startsWith("[") && trimmed.endsWith("]"))
                ) {
                    runCatching { json.parseToJsonElement(trimmed) }.getOrElse { JsonPrimitive(v) }
                } else {
                    JsonPrimitive(v)
                }
            put(k, elem)
        }
    }

    fun mergePatch(current: Map<String, String>, patchJson: String): Map<String, String> {
        val patchObj = runCatching { json.parseToJsonElement(patchJson).jsonObject }.getOrNull()
            ?: return current
        val baseObj = toJsonObject(current)
        val merged = deepMerge(baseObj, patchObj)
        return flattenTopLevel(merged)
    }

    fun replaceAll(newJson: String): Map<String, String>? {
        val obj = runCatching { json.parseToJsonElement(newJson).jsonObject }.getOrNull()
            ?: return null
        return flattenTopLevel(obj)
    }

    private fun deepMerge(base: JsonObject, patch: JsonObject): JsonObject = buildJsonObject {
        base.forEach { (k, v) -> if (k !in patch) put(k, v) }
        patch.forEach { (k, v) ->
            val existing = base[k]
            if (existing is JsonObject && v is JsonObject) {
                put(k, deepMerge(existing, v))
            } else {
                put(k, v)
            }
        }
    }

    private fun flattenTopLevel(obj: JsonObject): Map<String, String> =
        obj.entries.associate { (k, v) ->
            k to
                when (v) {
                    is JsonPrimitive -> v.contentOrNull.orEmpty()
                    else -> v.toString()
                }
        }
}
