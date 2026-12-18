package com.barroute.engine.extensions

import com.barroute.engine.model.MessageNode
import com.barroute.engine.model.VectorStorageConfig
import kotlin.math.ln
import kotlin.math.sqrt

data class VectorRecallHit(
    val source: String,
    val text: String,
    val score: Double,
)

/**
 * 纯本地离线向量存储 / 语义检索引擎（复刻酒馆 Vector Storage 扩展）：
 * - 对中日韩文本自动切分高权重双字词元（bigram）与辅助单字，对英文/数字切分小写词元
 * - 自动剥离 HTML/CSS/JS 前端代码与 `<options>` 标签，防止状态栏样式词污染召回向量
 * - 计算 TF-IDF 权重向量与余弦相似度，毫秒级召回超长对话早期记忆与附加设定文档
 * - 零云端依赖，完全在手机本地离线运行
 */
object VectorMemoryEngine {
    private val styleBlockRe = Regex("""(?is)<style\b[^>]*>.*?</style>""")
    private val scriptBlockRe = Regex("""(?is)<script\b[^>]*>.*?</script>""")
    private val optionsBlockRe = Regex("""(?is)<options>.*?</options>""")
    private val htmlTagRe = Regex("""</?[A-Za-z][A-Za-z0-9-]*(?:\s+[^<>]*)?/?>""")

    private val stopTokens =
        setOf(
            "的", "了", "是", "在", "我", "你", "他", "她", "它", "们", "这", "那", "有", "和", "就",
            "都", "而", "及", "与", "着", "或", "一个", "没有", "我们", "你们", "他们", "什么", "哪里",
            "怎么", "如何", "可以", "还是", "但是", "因为", "所以", "如果", "虽然", "已经", "正在",
            "the", "and", "for", "that", "this", "with", "from", "have", "are", "was", "were",
            "you", "your", "she", "her", "his", "him", "but", "not", "all",
        )

    private fun isCjk(ch: Char): Boolean =
        ch in '\u3400'..'\u9fff' || ch in '\u3040'..'\u30ff' || ch in '\uac00'..'\ud7af'

    private fun stripMarkup(text: String): String =
        if ('<' !in text) text
        else
            text
                .replace(styleBlockRe, " ")
                .replace(scriptBlockRe, " ")
                .replace(optionsBlockRe, " ")
                .replace(htmlTagRe, " ")

    /** 返回 (token, 权重倍率) 列表：CJK 双字词元权重 2.0，英文词元权重 1.5，辅助单字权重 0.55。 */
    fun tokenizeWeighted(text: String): List<Pair<String, Double>> {
        val cleaned = stripMarkup(text)
        val out = mutableListOf<Pair<String, Double>>()
        val latin = StringBuilder()
        val cjk = StringBuilder()

        fun flushLatin() {
            if (latin.length >= 2) {
                val w = latin.toString()
                if (w !in stopTokens) out += (w to 1.5)
            }
            latin.setLength(0)
        }

        fun flushCjk() {
            val run = cjk.toString()
            if (run.isNotEmpty()) {
                if (run.length == 1) {
                    if (run !in stopTokens) out += (run to 1.0)
                } else {
                    for (i in 0 until run.length - 1) {
                        val bi = run.substring(i, i + 2)
                        if (bi !in stopTokens) out += (bi to 2.0)
                    }
                    for (ch in run) {
                        val s = ch.toString()
                        if (s !in stopTokens) out += (s to 0.55)
                    }
                }
            }
            cjk.setLength(0)
        }

        for (rawCh in cleaned) {
            val ch = rawCh.lowercaseChar()
            when {
                isCjk(ch) -> {
                    flushLatin()
                    cjk.append(ch)
                }
                ch in 'a'..'z' || ch in '0'..'9' || ch == '_' -> {
                    flushCjk()
                    latin.append(ch)
                }
                else -> {
                    flushLatin()
                    flushCjk()
                }
            }
        }
        flushLatin()
        flushCjk()
        return out
    }

    fun search(
        queryText: String,
        history: List<MessageNode>,
        extraDocs: List<String> = emptyList(),
        config: VectorStorageConfig = VectorStorageConfig(),
    ): List<VectorRecallHit> {
        if (queryText.isBlank()) return emptyList()
        val protect =
            if (config.protectRecentMessages > 0)
                maxOf(config.protectRecentMessages, config.queryMessages)
            else 0
        val candidates = mutableListOf<Pair<String, String>>()
        val visible = history.filter { !it.isHidden && it.deletedAt == null }
        val older = if (visible.size > protect) visible.dropLast(protect) else emptyList()
        older.forEachIndexed { idx, node ->
            val clean = stripMarkup(node.content).trim()
            if (clean.length >= 6) {
                candidates += ("#${idx + 1} ${node.speakerName}" to clean)
            }
        }
        extraDocs.forEachIndexed { idx, doc ->
            val clean = doc.trim()
            if (clean.isNotEmpty()) {
                candidates += ("知识片段 #${idx + 1}" to clean)
            }
        }
        if (candidates.isEmpty()) return emptyList()

        val queryTokens = tokenizeWeighted(queryText)
        if (queryTokens.isEmpty()) return emptyList()

        val docTokenLists = candidates.map { tokenizeWeighted(it.second) }
        val totalDocs = docTokenLists.size
        val df = mutableMapOf<String, Int>()
        docTokenLists.forEach { list ->
            list.mapTo(mutableSetOf()) { it.first }.forEach { t -> df[t] = (df[t] ?: 0) + 1 }
        }
        fun toVector(tokens: List<Pair<String, Double>>): Map<String, Double> {
            if (tokens.isEmpty()) return emptyMap()
            val tf = mutableMapOf<String, Double>()
            var weightSum = 0.0
            tokens.forEach { (t, w) ->
                tf[t] = (tf[t] ?: 0.0) + w
                weightSum += w
            }
            if (weightSum <= 0.0) return emptyMap()
            return tf.mapValues { (term, wCount) ->
                val idf = ln((totalDocs + 2.0) / ((df[term] ?: 0) + 1.0)) + 1.0
                (wCount / weightSum) * idf
            }
        }
        fun scorePair(q: Map<String, Double>, d: Map<String, Double>): Double {
            if (q.isEmpty() || d.isEmpty()) return 0.0
            var dot = 0.0
            var normQ = 0.0
            var normD = 0.0
            var matchedQ = 0.0
            var totalQ = 0.0
            q.forEach { (k, v) ->
                normQ += v * v
                totalQ += v
                d[k]?.let { dv ->
                    dot += v * dv
                    matchedQ += v
                }
            }
            if (dot <= 0.0) return 0.0
            d.values.forEach { v -> normD += v * v }
            val denom = sqrt(normQ) * sqrt(normD)
            val cos = if (denom > 0.0) dot / denom else 0.0
            val coverage = if (totalQ > 0.0) matchedQ / totalQ else 0.0
            return 0.65 * cos + 0.35 * coverage
        }

        val qVec = toVector(queryTokens)
        return candidates
            .mapIndexedNotNull { idx, (source, text) ->
                val score = scorePair(qVec, toVector(docTokenLists[idx]))
                if (score >= config.minScore) VectorRecallHit(source, text, score) else null
            }
            .sortedByDescending { it.score }
            .take(config.topK.coerceIn(1, 12))
    }
}
