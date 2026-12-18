package com.barroute.engine

import com.barroute.engine.lorebook.*
import com.barroute.engine.model.*
import kotlinx.serialization.*
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class LorebookEngineTest {
    val e = LoreEntry(1, listOf("bar"), content = "night")

    fun scan(
        vararg entries: LoreEntry,
        text: String = "bar",
        turn: Int = 1,
        state: Map<String, Int> = emptyMap(),
        budget: Int = 100,
        recursive: Boolean = true,
    ) =
        LorebookEngine.scan(
            listOf(
                Lorebook(
                    "b",
                    "B",
                    entries = entries.toList(),
                    tokenBudget = budget,
                    recursiveScanning = recursive,
                    updatedAt = 0,
                )
            ),
            listOf(text),
            turn,
            state,
        )

    @Test
    fun logic() {
        for (logic in SelectiveLogic.entries) {
            val x =
                e.copy(selective = true, secondaryKeys = listOf("a1", "a2"), selectiveLogic = logic)
            val counts = listOf("bar", "bar a1", "bar a1 a2").map { scan(x, text = it).hits.size }
            assertEquals(
                when (logic) {
                    SelectiveLogic.AND_ANY -> listOf(0, 1, 1)
                    SelectiveLogic.AND_ALL -> listOf(0, 0, 1)
                    SelectiveLogic.NOT_ALL -> listOf(1, 1, 0)
                    SelectiveLogic.NOT_ANY -> listOf(1, 0, 0)
                },
                counts,
            )
        }
    }

    @Test
    fun matching() {
        assertTrue(scan(e.copy(caseSensitive = true), text = "BAR").hits.isEmpty())
        assertTrue(scan(e.copy(matchWholeWords = true), text = "bark").hits.isEmpty())
        assertEquals(1, scan(e.copy(keys = listOf("b.r"), useRegex = true), text = "BAR").hits.size)
        assertTrue(scan(e.copy(probability = 0)).hits.isEmpty())
        assertTrue(scan(e.copy(scanDepth = 0)).hits.isEmpty())
    }

    @Test
    fun recursionBudgetOrder() {
        val f = e.copy(uid = 2, keys = listOf("night"), content = "bar", order = 200)
        assertEquals(listOf(f, e), scan(e, f).hits)
        assertEquals(listOf(e), scan(e, f, recursive = false).hits)
        assertEquals(listOf(e), scan(e, f.copy(excludeRecursion = true)).hits)
        assertEquals(1, scan(e.copy(preventRecursion = true), f).hits.size)
        assertEquals(listOf(f), scan(e, f, text = "bar night", budget = 1).hits)
    }

    @Test
    fun timer() {
        val item = e.copy(delay = 2, sticky = 1, cooldown = 2)
        assertTrue(scan(item).hits.isEmpty())
        val st = scan(item, turn = 2).state
        assertEquals(1, scan(item, text = "", turn = 3, state = st).hits.size)
        for (t in 4..5) assertTrue(scan(item, turn = t, state = st).hits.isEmpty())
        assertEquals(1, scan(item, turn = 6, state = st).hits.size)
        // sticky = 0 must not force-trigger on same-turn retry when keyword is removed
        val noSticky = e.copy(sticky = 0, cooldown = 0)
        val sameTurnState = scan(noSticky, text = "bar", turn = 1).state
        assertTrue(scan(noSticky, text = "other", turn = 1, state = sameTurnState).hits.isEmpty())
        // slash keyword with invalid regex flags should be matched literally
        val pathKey = e.copy(keys = listOf("/home/user"))
        assertEquals(1, scan(pathKey, text = "open /home/user now").hits.size)
        assertTrue(scan(pathKey, text = "open xhome/user now").hits.isEmpty())
    }

    @Test
    fun cjkWholeWordsUnlimitedBudgetAndConstantPriority() {
        // CJK keywords must match inside Chinese prose even when matchWholeWords=true
        val cjk = e.copy(uid = 10, keys = listOf("魔法"), matchWholeWords = true)
        assertEquals(1, scan(cjk, text = "黑魔法师走了进来").hits.size)
        // ASCII keywords still enforce word boundaries
        val eng = e.copy(uid = 11, keys = listOf("bar"), matchWholeWords = true)
        assertTrue(scan(eng, text = "bark").hits.isEmpty())
        assertEquals(1, scan(eng, text = "at the bar!").hits.size)
        // tokenBudget = 0 means unlimited
        val big1 = e.copy(uid = 12, keys = listOf("go"), content = "alpha ".repeat(50), order = 10)
        val big2 = e.copy(uid = 13, keys = listOf("go"), content = "beta ".repeat(50), order = 20)
        assertEquals(2, scan(big1, big2, text = "go", budget = 0).hits.size)
        // Constant entries prioritized before triggered entries under tight budget
        val constLow = e.copy(uid = 14, keys = emptyList(), constant = true, content = "C", order = 50)
        val trigHigh = e.copy(uid = 15, keys = listOf("go"), content = "T", order = 500)
        assertEquals(listOf(constLow), scan(constLow, trigHigh, text = "go", budget = 1).hits)
    }
}
