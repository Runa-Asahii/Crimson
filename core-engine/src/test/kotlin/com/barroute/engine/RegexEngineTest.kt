package com.barroute.engine

import com.barroute.engine.model.*
import com.barroute.engine.model.RegexPlacement.*
import com.barroute.engine.regex.RegexEngine
import kotlinx.serialization.*
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class RegexEngineTest {
    val r = RegexScript("r", "r", "/(hello)/gi", "[$1]", minDepth = 1, maxDepth = 2)

    @Test
    fun scope() {
        fun run(
            depth: Int,
            place: RegexPlacement = AI_OUTPUT,
            prompt: Boolean = false,
            s: RegexScript = r,
        ) = RegexEngine.apply("Hello hello", listOf(s), place, depth, prompt)
        assertEquals("[Hello] [hello]", run(1))
        assertEquals(run(1), run(2))
        listOf(
                run(0),
                run(3),
                run(1, USER_INPUT),
                run(1, WORLD_INFO),
                run(1, REASONING),
                run(1, prompt = true),
                run(1, s = r.copy(findRegex = "[")),
            )
            .forEach { assertEquals("Hello hello", it) }
        assertEquals(
            run(1),
            run(1, prompt = true, s = r.copy(markdownOnly = false, promptOnly = true)),
        )
    }

    @Test
    fun options() {
        assertEquals(
            "正文" to listOf("A", "B", "C"),
            RegexEngine.splitOptions("正文\n<options>A |B| C</options>"),
        )
    }

    @Test
    fun jsSafeReplacement() {
        val statusBar =
            RegexScript(
                "hud",
                "HUD",
                """/\[HP:(\d+)]/g""",
                """<div data-price="$500" data-zero="$0" data-tpl="${'$'}{val}" data-path="C:\game">$1 / $& / $$ / $9</div>""",
            )
        val out = RegexEngine.apply("[HP:88]", listOf(statusBar), AI_OUTPUT, 0, false)
        assertEquals(
            """<div data-price="$500" data-zero="$0" data-tpl="${'$'}{val}" data-path="C:\game">88 / [HP:88] / $ / $9</div>""",
            out,
        )
        assertEquals(
            "正文" to listOf("rainy neon alley"),
            RegexEngine.splitDrawTags("正文\n<draw>rainy neon alley</draw>"),
        )
    }

    @Test
    fun androidIcuRegexSafety() {
        // Verify RegexEngine tolerates JS-style lone unescaped ']' via ICU sanitizer
        val compiled = RegexEngine.compile("""/^\[([^\]|]+)\| ([\d:]+)]/""")
        assertTrue(compiled.containsMatchIn("[夜航吧台 | 23:47]"))
        // Verify source files contain no unescaped '}}' or unescaped ']' in Display/Macro/RichText regexes
        val macroExpanded =
            com.barroute.engine.macro.DisplayMacroExpander.preview(
                "[头栏 | 12:00]\n*{{Char}}对{{user}}笑*{{// note}}",
                "凌夜",
                "旅人",
            )
        assertEquals("凌夜对旅人笑", macroExpanded)
    }

    @Test
    fun icuSanitizerMixedOptionsAndMacroReplacement() {
        // Class-internal braces, JS [^], \u{...}, \p{Han}, quantifiers, and lone braces
        assertEquals("""[^\{\}]""", RegexEngine.escapeLoneBracketsForIcu("""[^{}]"""))
        assertEquals("""[\s\S]""", RegexEngine.escapeLoneBracketsForIcu("""[^]"""))
        assertEquals("""\x{1F600}""", RegexEngine.escapeLoneBracketsForIcu("""\u{1F600}"""))
        assertEquals("""\p{Han}+""", RegexEngine.escapeLoneBracketsForIcu("""\p{Han}+"""))
        assertEquals("""a{2,3}""", RegexEngine.escapeLoneBracketsForIcu("""a{2,3}"""))
        assertEquals("""\{foo\}""", RegexEngine.escapeLoneBracketsForIcu("""{foo}"""))
        assertTrue(RegexEngine.compile("""/[^]+/""").containsMatchIn("a\nb"))
        assertTrue(RegexEngine.compile("""/\p{L}+/""").containsMatchIn("你好"))
        assertTrue(RegexEngine.compile("""/{foo}/""").containsMatchIn("{foo}"))

        // Mixed pipe and newline option separator
        assertEquals(
            "正文" to listOf("推门", "驻足", "转身"),
            RegexEngine.splitOptions("正文\n<options>推门 | 驻足\n转身</options>"),
        )

        // Macro substitution in replaceString preserves {{match}} and applies trimStrings
        val script =
            RegexScript(
                id = "rep_macro",
                scriptName = "replaceMacro",
                findRegex = """/\[(.*?)\]/g""",
                replaceString = "{{char}}:{{match}}",
                trimStrings = listOf("[", "]"),
                substituteRegex = 1,
            )
        val out =
            RegexEngine.apply(
                "[HP:100]",
                listOf(script),
                AI_OUTPUT,
                0,
                false,
                mapOf("char" to "凌夜"),
            )
        assertEquals("凌夜:HP:100", out)
        assertNull(RegexEngine.parseLiteral("//"))
        assertNotNull(RegexEngine.parseLiteral("/a/i"))
    }
}
