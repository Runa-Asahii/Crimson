package com.barroute.engine

import com.barroute.engine.macro.DisplayMacroExpander
import com.barroute.engine.macro.MacroEngine
import com.barroute.engine.model.*
import java.time.LocalDateTime
import kotlinx.serialization.*
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class MacroEngineTest {
    val names =
        "char user persona description personality scenario original lastMessage lastUserMessage lastCharMessage"
            .split(" ")
    val e =
        MacroEngine(
            names.associateWith { it.uppercase() },
            time = LocalDateTime.of(2024, 1, 1, 3, 4, 5),
        )

    @Test
    fun datesAndRoles() {
        assertEquals(
            "03:04 2024-01-01 星期一 03:04:05 2024-01-01",
            e.expand("{{time}} {{date}} {{weekday}} {{isotime}} {{isodate}}"),
        )
        names.forEach { assertEquals(it.uppercase(), e.expand("{{$it}}")) }
        assertEquals("CHAR USER LASTMESSAGE", e.expand("{{Char}} {{USER}} {{lastmessage}}"))
    }

    @Test
    fun operations() {
        assertEquals(
            "3/4/3",
            e.expand(
                "{{setvar::x::1}}{{addvar::x::2}}{{getvar::x}}/{{incvar::x}}{{getvar::x}}/{{decvar::x}}{{getvar::x}}"
            ),
        )
        assertEquals("ab", e.expand("a\n {{trim}}  b{{// discard}}"))
        assertEquals("CHAR", e.expand("{{random::{{char}}}}"))
        assertEquals("{{a}}", MacroEngine(mapOf("a" to "{{a}}")).expand("{{a}}"))
        assertEquals(
            "{{d}}",
            MacroEngine(mapOf("a" to "{{b}}", "b" to "{{c}}", "c" to "{{d}}", "d" to "end"))
                .expand("{{a}}"),
        )
    }

    @Test
    fun chance() {
        repeat(100) {
            assertTrue(e.expand("{{random::A::B::C}}") in listOf("A", "B", "C"))
            assertTrue(e.expand("{{roll:2d6+3}}").toInt() in 5..15)
            assertTrue(e.expand("{{roll:1d20}}").toInt() in 1..20)
        }
    }

    @Test
    fun displayMacroExpanderNoLeak() {
        val raw =
            "[夜航吧台 | 23:47]\n*{{Char}}递来毛巾。* “雨这么大，{{user}}，要听故事吗？”{{// hidden}}<options>A|B</options>"
        val expanded = DisplayMacroExpander.expand(raw, "凌夜", "旅人")
        assertFalse("{{user}}" in expanded)
        assertFalse("{{Char}}" in expanded)
        assertTrue("凌夜" in expanded && "旅人" in expanded)
        val preview = DisplayMacroExpander.preview(raw, "凌夜", "旅人")
        assertEquals("凌夜递来毛巾。 “雨这么大，旅人，要听故事吗？”", preview)
    }

    @Test
    fun spacedOpsGlobalVarsAndPick() {
        val m = MacroEngine(mapOf("char" to "A"))
        assertEquals("10/10", m.expand("{{ setvar :: hp ::10 }}{{ getvar :: hp }}/{{ getglobalvar :: hp }}"))
        assertEquals("ok", m.expand("{{ setglobalvar :: mood ::ok }}{{ getglobalvar :: mood }}"))
        assertTrue(m.expand("{{ pick :: red :: blue }}") in listOf("red", "blue"))
        // Regression for [RE-P1-03] & [RE-P3-02]: extreme exponents & dice offset clamp must not OOM or overflow
        assertEquals("", m.expand("{{addvar::big::1e50000000}}"))
        assertTrue(m.variables["big"].orEmpty().isNotEmpty())
        assertEquals("", m.expand("{{addvar::tiny::1e-50000000}}"))
        assertTrue(m.variables["tiny"].orEmpty().isNotEmpty())
        assertEquals("", m.expand("{{setvar::mix::1e10000000}}{{addvar::mix::1}}"))
        assertTrue(m.variables["mix"].orEmpty().isNotEmpty())
        assertTrue(m.expand("{{roll:1d6+9223372036854775807}}").toLong() in 1_000_000_001L..1_000_000_006L)
    }
}
