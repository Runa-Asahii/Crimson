package com.barroute.engine.lorebook

import com.barroute.engine.model.LoreEntry
import com.barroute.engine.model.Lorebook
import com.barroute.engine.model.SelectiveLogic
import com.barroute.engine.regex.RegexEngine
import com.barroute.engine.tokenizer.TokenEstimator
import kotlin.random.Random

data class LoreResult(val hits: List<LoreEntry>, val state: Map<String, Int>, val tokens: Int)

object LorebookEngine {
    private fun Char.isAsciiWord(): Boolean =
        this in 'a'..'z' || this in 'A'..'Z' || this in '0'..'9' || this == '_'

    fun scan(
        books: List<Lorebook>,
        history: List<String>,
        turn: Int,
        state: Map<String, Int> = emptyMap(),
        context: String = "",
        random: Random = Random.Default,
    ): LoreResult {
        val active = mutableListOf<LoreEntry>()
        val next = state.toMutableMap()
        var total = 0
        books
            .distinctBy { it.id }
            .forEach { book ->
                var left = if (book.tokenBudget <= 0) Int.MAX_VALUE else book.tokenBudget
                val seen = mutableSetOf<Int>()
                val extra = mutableListOf<String>()
                val ordered =
                    book.entries
                        .withIndex()
                        .sortedWith(
                            compareByDescending<IndexedValue<LoreEntry>> { it.value.constant }
                                .thenByDescending { it.value.order }
                        )
                val maxSteps =
                    if (book.recursiveScanning) book.maxRecursionSteps.coerceIn(0, ordered.size)
                    else 0
                for (step in 0..maxSteps) {
                    val buffer = extra.joinToString("\n")
                    val before = extra.size
                    val scanCache = HashMap<Int, String>()
                    val uidCounts = ordered.groupingBy { it.value.uid }.eachCount()
                    for ((idx, e) in ordered) {
                        if (
                            !e.enabled ||
                                idx in seen ||
                                turn < e.delay ||
                                (step > 0 && e.excludeRecursion)
                        )
                            continue
                        val stateId =
                            if ((uidCounts[e.uid] ?: 0) > 1) "${book.id}/${e.uid}#$idx"
                            else "${book.id}/${e.uid}"
                        val rawAge = next[stateId]?.let { turn - it }
                        val age =
                            if (rawAge != null && rawAge < 0) {
                                next.remove(stateId)
                                null
                            } else rawAge
                        val sticky = e.sticky > 0 && age != null && age in 1..e.sticky
                        if (!sticky && age != null && age in 1..(e.sticky + e.cooldown)) continue
                        val depth = (e.scanDepth ?: book.scanDepth).coerceAtLeast(0)
                        val text =
                            scanCache.getOrPut(depth) {
                                buildString {
                                    if (context.isNotEmpty()) append(context).append('\n')
                                    if (depth > 0 && history.isNotEmpty()) {
                                        append(history.takeLast(depth).joinToString("\n"))
                                        append('\n')
                                    }
                                    append(buffer)
                                }
                            }
                        fun hit(k: String): Boolean {
                            if (k.isBlank()) return false
                            return runCatching {
                                    val parsed = RegexEngine.parseLiteral(k)
                                    if (parsed == null && !e.useRegex && !e.matchWholeWords) {
                                        return@runCatching text.contains(k, ignoreCase = !e.caseSensitive)
                                    }
                                    val compiled =
                                        when {
                                            parsed != null -> RegexEngine.compile(k)
                                            e.useRegex -> {
                                                val base = RegexEngine.compile(k)
                                                if (e.caseSensitive) base
                                                else Regex(base.pattern, base.options + RegexOption.IGNORE_CASE)
                                            }
                                            else -> {
                                                val escaped = Regex.escape(k)
                                                val pattern =
                                                    if (e.matchWholeWords) {
                                                        val prefix =
                                                            if (k.first().isAsciiWord())
                                                                """(?<![A-Za-z0-9_])"""
                                                            else ""
                                                        val suffix =
                                                            if (k.last().isAsciiWord())
                                                                """(?![A-Za-z0-9_])"""
                                                            else ""
                                                        "$prefix(?:$escaped)$suffix"
                                                    } else escaped
                                                val opts =
                                                    if (e.caseSensitive) emptySet()
                                                    else setOf(RegexOption.IGNORE_CASE)
                                                Regex(pattern, opts)
                                            }
                                        }
                                    compiled.containsMatchIn(text)
                                }
                                .getOrDefault(false)
                        }
                        if (!sticky && !e.constant) {
                            if (!e.keys.any(::hit)) continue
                            val secKeys = e.secondaryKeys.filter { it.isNotBlank() }
                            if (
                                e.selective &&
                                    secKeys.isNotEmpty() &&
                                    !when (e.selectiveLogic) {
                                        SelectiveLogic.AND_ANY -> secKeys.any(::hit)
                                        SelectiveLogic.AND_ALL -> secKeys.all(::hit)
                                        SelectiveLogic.NOT_ANY -> secKeys.none(::hit)
                                        SelectiveLogic.NOT_ALL -> !secKeys.all(::hit)
                                    }
                            )
                                continue
                        }
                        seen += idx
                        if (!sticky && random.nextInt(100) >= e.probability) continue
                        val cost = TokenEstimator.estimate(e.content)
                        if (cost > left) continue
                        active += e
                        if (left != Int.MAX_VALUE) left -= cost
                        total += cost
                        if (!sticky && (e.sticky > 0 || e.cooldown > 0)) next[stateId] = turn
                        if (!e.preventRecursion && e.content.isNotBlank()) extra += e.content
                    }
                    if (before == extra.size) break
                }
            }
        return LoreResult(active.sortedByDescending { it.order }, next, total)
    }
}
