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
        assertEquals(
            "正文" to emptyList<String>(),
            RegexEngine.splitOptions("正文\n</Options>"),
        )
        assertEquals(
            "正文" to listOf("甲", "乙"),
            RegexEngine.splitOptions("正文\n<options type=\"act\">甲|乙"),
        )
        assertEquals(
            "正文" to listOf("甲", "乙"),
            RegexEngine.splitOptions("正文\n<Options>甲|乙</Options>\n</options>"),
        )
        assertEquals(
            "正文",
            RegexEngine.stripOrphanStatusTags("正文\n[/STATUS]"),
        )
        assertEquals(
            "[STATUS]HP:100[/STATUS]",
            RegexEngine.stripOrphanStatusTags("[STATUS]HP:100[/STATUS]"),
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

    @Test
    fun redteamNamedCapturesGetvarRollThinkLoreAndGitBranch() {
        val me =
            com.barroute.engine.macro.MacroEngine(
                mapOf("char" to "凌夜"),
                mapOf("hp" to "99"),
            )
        val script =
            RegexScript(
                id = "named_cap",
                scriptName = "named",
                findRegex = """/(?<k>\w+):(\d+)/g""",
                replaceString = "$<k>=$2({{getvar::hp}})",
            )
        assertEquals(
            "atk=5(99)",
            RegexEngine.apply("atk:5", listOf(script), AI_OUTPUT, 0, false, macroEngine = me),
        )
        assertEquals("5", me.expand("{{roll::1d1+4}}"))
        assertEquals(
            "hello",
            com.barroute.engine.macro.DisplayMacroExpander.preview("<think>secret</think>hello", "A", "B"),
        )
        assertEquals(
            100,
            com.barroute.engine.cardio.StCodec.lore(
                    Json.parseToJsonElement(
                            """{"name":"B","entries":[{"uid":1,"key":["k"],"content":"c","useProbability":false,"probability":0}]}"""
                        )
                        .jsonObject
                )
                .entries[0]
                .probability,
        )
        assertThrows(IllegalArgumentException::class.java) {
            com.barroute.engine.extensions.ExtensionManifestParser.resolveGitUrl(
                "https://github.com/a/b",
                "../../other/repo",
            )
        }
        // SO-P1-03: substituteRegex == 2 escapes only macro values, not the whole regex
        val escMe = com.barroute.engine.macro.MacroEngine(mapOf("char" to "A.B"))
        val escScript =
            RegexScript(
                id = "esc_sub",
                scriptName = "esc",
                findRegex = """/\b{{char}}\b/gi""",
                replaceString = "Hero",
                substituteRegex = 2,
            )
        assertEquals(
            "Hi Hero and AXB",
            RegexEngine.apply("Hi A.B and AXB", listOf(escScript), AI_OUTPUT, 0, false, macroEngine = escMe),
        )
        // R2-SO-P2-02: nested macro expansion with substituteRegex == 2 must not double-wrap \Q...\E
        val nestedMe =
            com.barroute.engine.macro.MacroEngine(
                mapOf("char" to "A.B"),
                mapOf("alias" to "{{char}}"),
            )
        val nestedScript =
            RegexScript(
                id = "nested_esc",
                scriptName = "nestedEsc",
                findRegex = """/{{getvar::alias}}/""",
                replaceString = "Hit",
                substituteRegex = 2,
            )
        assertEquals(
            "Hit and AXB",
            RegexEngine.apply("A.B and AXB", listOf(nestedScript), AI_OUTPUT, 0, false, macroEngine = nestedMe),
        )
        // R2-SO-P3-03: extensions.useProbability=false must be updated to true when exported probability < 100
        val probBook =
            com.barroute.engine.cardio.StCodec.lore(
                Json.parseToJsonElement(
                        """{"name":"P","entries":[{"uid":1,"key":["k"],"content":"v","probability":100,"extensions":{"useProbability":false}}]}"""
                    )
                    .jsonObject
            )
        val probExported =
            com.barroute.engine.cardio.StCodec.export(
                probBook.copy(entries = probBook.entries.map { it.copy(probability = 40) })
            )
        assertEquals(
            40,
            com.barroute.engine.cardio.StCodec.lore(probExported).entries[0].probability,
        )
        // SO-P3-04: unclosed $< must not swallow subsequent $1
        val unclosed = RegexScript("u", "u", "/(hi)/g", "$<open $1 <div>")
        assertEquals("$<open hi <div>", RegexEngine.apply("hi", listOf(unclosed), AI_OUTPUT, 0, false))
        // SO-P2-03 & SO-P3-05: Android lorebook export syncs camelCase globals + useProbability:true
        val imported =
            com.barroute.engine.cardio.StCodec.lore(
                Json.parseToJsonElement(
                        """{"name":"B","scanDepth":4,"tokenBudget":2048,"recursiveScanning":true,"entries":[{"uid":1,"key":["k"],"content":"v","useProbability":false,"probability":30}]}"""
                    )
                    .jsonObject
            )
        val edited =
            imported.copy(
                scanDepth = 10,
                tokenBudget = 4096,
                recursiveScanning = false,
                entries = imported.entries.map { it.copy(probability = 50) },
            )
        val exported = com.barroute.engine.cardio.StCodec.export(edited)
        assertEquals(10, exported["scanDepth"]?.jsonPrimitive?.int)
        assertEquals(4096, exported["tokenBudget"]?.jsonPrimitive?.int)
        assertEquals(false, exported["recursiveScanning"]?.jsonPrimitive?.boolean)
        assertEquals(true, exported["entries"]?.jsonArray?.get(0)?.jsonObject?.get("useProbability")?.jsonPrimitive?.boolean)
        // BF1-P1-03: STRICT + assistantPrefill with trailing ASSISTANT must not emit consecutive ASSISTANT
        val card = CharacterCard(id = "c", name = "凌夜", createdAt = 0, updatedAt = 0)
        val persona = Persona("p", "玩家", isDefault = true, updatedAt = 0)
        val preset =
            PromptPreset(
                "pr",
                "P",
                blocks =
                    listOf(
                        PromptBlock("main", "M", MessageRole.SYSTEM, "SYS", true, PromptBlockMarker.MAIN),
                        PromptBlock("hist", "H", MessageRole.SYSTEM, "", true, PromptBlockMarker.CHAT_HISTORY),
                    ),
                generationSettings =
                    GenerationSettings(
                        postProcessing = PromptPostProcessing.STRICT,
                        assistantPrefill = "<think>",
                    ),
                isDefault = true,
                updatedAt = 0,
            )
        val chat = ChatSession(id = "h", characterId = "c", title = "t", activeLeafNodeId = "n1", createdAt = 0, updatedAt = 0)
        val msgs = listOf(MessageNode("n1", "h", null, 0, MessageRole.ASSISTANT, "凌夜", content = "开场", createdAt = 0, updatedAt = 0))
        val prof = ConnectionProfile("cp", "CP", ProviderType.CLAUDE, "https://api.anthropic.com", createdAt = 0, updatedAt = 0)
        val assembled =
            com.barroute.engine.pipeline.PromptPipeline.assemble(
                com.barroute.engine.pipeline.PromptAssemblyInput(card, persona, preset, chat, msgs, emptyList(), emptyList(), emptyMap(), prof)
            )
        assembled.messages.zipWithNext().forEach { (a, b) ->
            assertFalse("consecutive ASSISTANT found", a.role == MessageRole.ASSISTANT && b.role == MessageRole.ASSISTANT)
        }
    }
}
