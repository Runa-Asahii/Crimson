package com.barroute.engine.tokenizer

import java.util.concurrent.ConcurrentHashMap
import kotlin.math.ceil

object TokenEstimator {
    private val cache = ConcurrentHashMap<String, Double>()
    private val runs = Regex("""[A-Za-z]+|[0-9]+|\S""")

    fun estimate(text: String, endpoint: String? = null): Int {
        if (text.isEmpty()) return 0
        val count =
            runs.findAll(text).sumOf { m ->
                val first = m.value[0]
                when (first) {
                    in '0'..'9' -> ceil(m.value.length / 3.0)
                    in 'a'..'z',
                    in 'A'..'Z' -> ceil(m.value.length / 3.8)
                    in '\u3400'..'\u9fff',
                    in '\u3040'..'\u30ff',
                    in '\uac00'..'\ud7af' -> 1.35
                    in '\u3000'..'\u303f',
                    in '\uff01'..'\uff60' -> 1.1
                    else -> 1.0
                }
            }
        return ceil(count * (endpoint?.let { cache[it] } ?: 1.0)).toInt()
    }

    fun calibrate(endpoint: String, text: String, tokens: Int) {
        if (tokens <= 0 || endpoint.isBlank()) return
        val estimated = estimate(text)
        if (estimated <= 0) return
        val ratio = (tokens.toDouble() / estimated).coerceIn(0.3, 3.0)
        cache.compute(endpoint) { _, prev ->
            if (prev == null) ratio else (prev * 0.7 + ratio * 0.3).coerceIn(0.3, 3.0)
        }
    }
}
