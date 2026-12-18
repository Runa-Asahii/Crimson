package com.barroute.engine.copilot

import com.barroute.engine.model.elem
import com.barroute.engine.model.obj
import com.barroute.engine.model.patch
import com.barroute.engine.model.str
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

data class Diagnosis(val reason: String, val command: String = "", val fix: String = "")

object ConnectionDoctor {
    private val code404Re = Regex("""\b404\b""")
    private val codeAuthRe = Regex("""\b(?:401|403)\b""")
    private val codeBadReqRe = Regex("""\b(?:400|422)\b""")
    private val badParamRe = Regex("""^400\s+([a-zA-Z0-9_.-]+)$""")

    fun diagnose(summary: String, privateHost: Boolean = true): Diagnosis {
        val trimmed = summary.trim()
        return when {
            summary.contains("ECONNREFUSED", true) || summary.contains("ConnectException", true) ->
                if (privateHost)
                    Diagnosis(
                        "电脑端模型服务未监听局域网或被防火墙拦截。请仅在可信局域网重启服务并在 Windows 防火墙放行对应端口。Ollama 可设置 OLLAMA_HOST=0.0.0.0。",
                        "llama-server -m 模型.gguf --host 0.0.0.0 --port 8080",
                    )
                else Diagnosis("服务拒绝连接，请核对域名和端口。")
            summary.contains("timeout", true) ->
                Diagnosis("连接超时，请确认手机与电脑连接在同一 Wi-Fi 网段且未开启手机 VPN 或电脑隔离代理。")
            code404Re.containsMatchIn(summary) -> Diagnosis("路径缺少 /v1 或接口地址有误。", "/v1", "v1")
            codeAuthRe.containsMatchIn(summary) -> Diagnosis("API Key 无效、过期或余额不足。")
            badParamRe.matches(trimmed) ->
                Diagnosis(
                    "当前服务不支持采样参数 " + trimmed.substringAfter("400").trim(),
                    "",
                    "parameter",
                )
            codeBadReqRe.containsMatchIn(summary) ->
                Diagnosis(
                    "服务端拒绝了请求（" +
                        trimmed.take(160) +
                        "）。请检查模型 ID、消息交替规则（提示词后处理）或请求参数。"
                )
            else -> Diagnosis("请核对服务地址、模型权限和运行状态。可将脱敏错误类型交由 AI 分析。")
        }
    }
}

object Copilot {
    private val thinkRe = Regex("""(?is)<think>.*?</think>""")
    private val fencedJsonRe = Regex("""(?is)\x60{3}(?:json)?\s*(\{.*?\})\s*\x60{3}""")
    private val trailingCommaRe = Regex("""("[^"\\]*(?:\\.[^"\\]*)*")|,\s*(?=[\}\]])""")

    val fields =
        mapOf(
            "捏卡" to listOf("name", "description", "personality", "scenario", "first_mes"),
            "文风调优" to listOf("main", "temperature"),
            "连线医生" to listOf("cause", "solution"),
        )

    fun request(tool: String, idea: String): String {
        val required = fields.getValue(tool)
        val numericHint = if ("temperature" in required) "temperature 为 0 到 2 的数字，" else ""
        val optional =
            when (tool) {
                "捏卡" -> "可选补充字段：tags（中文标签数组）、alternate_greetings（1-2条不同路线的备选开场白数组）。"
                "文风调优" -> "可选补充字段：post_history（历史后指令字符串）、min_p（0到1的数字）、repetition_penalty（1到1.5的数字）。"
                else -> ""
            }
        return "请完成「$tool」。只输出一个 JSON 对象，必须包含字段 " +
            required.joinToString() +
            "。${numericHint}其余必填项为非空中文字符串。" +
            optional +
            "\n" +
            idea
    }

    private fun extractTopLevelJson(text: String): String? {
        val cleaned = thinkRe.replace(text, "").trim()
        fencedJsonRe.find(cleaned)?.let { return it.groupValues[1] }
        val start = cleaned.indexOf('{')
        if (start < 0) return null
        var depth = 0
        var inString = false
        var escaped = false
        for (i in start until cleaned.length) {
            val ch = cleaned[i]
            if (inString) {
                if (escaped) {
                    escaped = false
                } else if (ch == '\\') {
                    escaped = true
                } else if (ch == '"') {
                    inString = false
                }
            } else {
                when (ch) {
                    '"' -> inString = true
                    '{' -> depth++
                    '}' -> {
                        depth--
                        if (depth == 0) return cleaned.substring(start, i + 1)
                    }
                }
            }
        }
        val end = cleaned.lastIndexOf('}')
        return if (end > start) cleaned.substring(start, end + 1) else null
    }

    fun parse(tool: String, text: String): JsonObject {
        val body = requireNotNull(extractTopLevelJson(text)) { "未找到有效 JSON 对象" }
        val o = trailingCommaRe.replace(body) { it.groupValues[1] }.obj()
        fields.getValue(tool).forEach { k ->
            if (k == "temperature") {
                val t = o.str(k).toDoubleOrNull()
                require(t != null && t.isFinite() && t in 0.0..2.0) { "temperature 必须在 0 到 2 之间" }
            } else {
                val prim = o[k] as? JsonPrimitive
                require(prim != null && prim.isString && prim.content.isNotBlank()) {
                    "字段 $k 必须为非空字符串"
                }
            }
        }
        // 兼容模型把 tags 写成逗号分隔字符串的情况，规范化为 JSON 数组
        val rawTags = o["tags"]
        if (tool == "捏卡" && rawTags is JsonPrimitive && rawTags.isString) {
            val split =
                rawTags.content
                    .split(',', '，', '、', '\n')
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
            return o.patch { put("tags", elem(split)) }
        }
        return o
    }

    fun diff(old: JsonObject, new: JsonObject): Map<String, Pair<String, String>> {
        fun formatVal(obj: JsonObject, key: String): String =
            when (val el = obj[key]) {
                null -> ""
                is JsonPrimitive -> el.contentOrNull.orEmpty()
                else -> el.toString()
            }
        return (old.keys + new.keys)
            .filter { old[it] != new[it] }
            .associateWith { formatVal(old, it) to formatVal(new, it) }
    }
}
