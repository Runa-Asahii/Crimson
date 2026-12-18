package com.barroute.engine

import com.barroute.engine.cardio.CardCodec
import com.barroute.engine.frontend.*
import com.barroute.engine.model.*
import com.barroute.engine.model.MessageRole.*
import com.barroute.engine.pipeline.*
import com.barroute.engine.regex.RegexEngine
import kotlin.random.Random
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.*
import org.junit.Test

class FrontendAndSlashTest {

    @Test
    fun extractsFencedAndFullDocumentHeavyFrontends() {
        val fenced =
            """
            旁白开始。
            ```html
            <!DOCTYPE html>
            <html>
            <head><style>.hud{color:#fff}</style></head>
            <body>
              <div id="app">状态栏</div>
              <script>
                const tpl = '<div>inside js string</div>';
                document.getElementById('app').innerHTML += tpl;
                TavernHelper.triggerSlash('/echo hi');
              </script>
            </body>
            </html>
            ```
            后续正文。
            """.trimIndent()
        val segments = FrontendHtmlExtractor.extract(fenced)
        assertEquals(3, segments.size)
        assertFalse(segments[0].isHtml)
        assertTrue(segments[1].isHtml)
        assertTrue(segments[1].isFullDocument)
        assertTrue(segments[1].isHeavy)
        assertTrue(segments[1].content.contains("TavernHelper.triggerSlash"))
        assertFalse(segments[2].isHtml)
    }

    @Test
    fun scriptContainingHtmlStringsDoesNotBreakTagMatchingAndStylesHoist() {
        val msg =
            """
            <style>.card{border:1px solid #ee7596}</style>
            普通正文段落。
            <div class="card"><span id="v">0</span></div>
            <script>
            const fake = "</div><div>";
            document.getElementById("v").textContent = fake.length;
            </script>
            """.trimIndent()
        val segments = FrontendHtmlExtractor.extract(msg)
        assertEquals(2, segments.size)
        assertFalse(segments[0].isHtml)
        assertTrue(segments[0].content.contains("普通正文段落"))
        assertTrue(segments[1].isHtml)
        assertTrue(segments[1].isHeavy)
        assertTrue(segments[1].content.contains("<style>.card"))
        assertTrue(segments[1].content.contains("const fake = \"</div><div>\""))
    }

    @Test
    fun heavyRegexScriptOver100KbAndMatchMacroAndTrimStrings() {
        val bigCss = "/*".padEnd(90_000, 'a') + "*/"
        val heavyScript =
            RegexScript(
                id = "heavy",
                scriptName = "重前端状态栏",
                findRegex = """/<status>([\s\S]*?)<\/status>/gi""",
                replaceString = "<style>$bigCss</style><div class=\"st\">{{match}}|$1</div>",
                trimStrings = listOf("<status>", "</status>"),
            )
        val out = RegexEngine.apply("正文<status>HP:99</status>", listOf(heavyScript), RegexPlacement.AI_OUTPUT, 0, false)
        assertTrue(out.length > 90_000)
        assertTrue(out.contains("<div class=\"st\">HP:99|HP:99</div>"))
    }

    @Test
    fun regexSubstituteMacrosAndMultilineOptions() {
        val script =
            RegexScript(
                id = "sub",
                scriptName = "macro",
                findRegex = "/{{char}}/",
                replaceString = "【$&】",
                substituteRegex = 2,
            )
        val res =
            RegexEngine.apply(
                "凌夜(v2)笑了",
                listOf(script),
                RegexPlacement.AI_OUTPUT,
                0,
                false,
                mapOf("char" to "凌夜(v2)"),
            )
        assertEquals("【凌夜(v2)】笑了", res)

        val (body, opts) =
            RegexEngine.splitOptions("剧情正文\n<options>\n1. 推开木门\n2. 询问店长\n3. 转身离开\n</options>")
        assertEquals("剧情正文", body)
        assertEquals(listOf("推开木门", "询问店长", "转身离开"), opts)
    }

    @Test
    fun slashCommandsAndMvuDeepVariableMerge() {
        val res =
            SlashCommandEngine.execute(
                """/setvar key=hp 80 | /addvar key=hp 15 | /getvar hp | /echo 当前生命 {{pipe}} | /send 向前探索""",
                initialVariables = emptyMap(),
                random = Random(42),
            )
        assertEquals("95", res.updatedVariables["hp"])
        assertTrue(res.effects.any { it is SlashEffect.Echo && it.message == "当前生命 95" })
        assertTrue(res.effects.any { it is SlashEffect.SendUserMessage && it.text == "向前探索" })

        val base = mapOf("stat_data" to """{"char":{"affection":10,"mood":"calm"}}""")
        val merged = VariableStoreHelper.mergePatch(base, """{"stat_data":{"char":{"affection":25},"day":2}}""")
        val parsed = VariableStoreHelper.toJsonObject(merged)["stat_data"]!!.jsonObject
        assertEquals("25", parsed["char"]!!.jsonObject["affection"]!!.jsonPrimitive.content)
        assertEquals("calm", parsed["char"]!!.jsonObject["mood"]!!.jsonPrimitive.content)
        assertEquals("2", parsed["day"]!!.jsonPrimitive.content)
    }

    @Test
    fun cardDepthPromptRoundtripAndPipelineInjection() {
        val raw =
            """
            {
              "spec": "chara_card_v2",
              "spec_version": "2.0",
              "data": {
                "name": "测试卡",
                "description": "描述",
                "first_mes": "你好",
                "extensions": {
                  "depth_prompt": {
                    "prompt": "每次回复末尾更新 MVU 状态栏",
                    "depth": 1,
                    "role": "system"
                  }
                }
              }
            }
            """.trimIndent().obj()
        val parsed = CardCodec.parse(raw)
        assertEquals("每次回复末尾更新 MVU 状态栏", parsed.card.depthPrompt)
        assertEquals(1, parsed.card.depthPromptDepth)
        assertEquals(SYSTEM, parsed.card.depthPromptRole)

        val exported = CardCodec.export(parsed, 2)
        val reParsed = CardCodec.parse(exported)
        assertEquals(parsed.card.depthPrompt, reParsed.card.depthPrompt)
        assertEquals(parsed.card.depthPromptDepth, reParsed.card.depthPromptDepth)

        val preset =
            PromptPreset(
                "p",
                "p",
                listOf(PromptBlock("h", "h", marker = PromptBlockMarker.CHAT_HISTORY)),
                GenerationSettings(postProcessing = PromptPostProcessing.NONE),
                updatedAt = 0,
            )
        val assembled =
            PromptPipeline.assemble(
                PromptAssemblyInput(
                    character = parsed.card,
                    persona = Persona("u", "你", updatedAt = 0),
                    preset = preset,
                    chat = ChatSession("c", parsed.card.id, title = "t", activeLeafNodeId = "2", createdAt = 0, updatedAt = 0),
                    activeMessageChain =
                        listOf(
                            MessageNode("1", "c", null, role = ASSISTANT, speakerName = "测试卡", content = "开场", createdAt = 0, updatedAt = 0),
                            MessageNode("2", "c", "1", role = USER, speakerName = "你", content = "回应", createdAt = 0, updatedAt = 0),
                        ),
                    lorebooks = emptyList(),
                    regexScripts = emptyList(),
                    variables = emptyMap(),
                    connectionProfile = ConnectionProfile("p", "p", ProviderType.OPENAI_COMPAT, "http://localhost", createdAt = 0, updatedAt = 0),
                )
            )
        assertEquals(listOf("开场", "每次回复末尾更新 MVU 状态栏", "回应"), assembled.messages.map { it.content })
    }

    @Test
    fun invisibleScriptStyledSpanIntegerDepthRoleAndCopilotTagsString() {
        // Case A: styled <span> merges trailing <script> into the same interactive HTML segment
        val mergedSegs =
            FrontendHtmlExtractor.extract(
                """正文 <span style="color:#ee7596">HP 100</span> 结束 <script>window.x=1;</script>"""
            )
        assertTrue(
            mergedSegs.any {
                it.isHtml &&
                    it.content.contains("<span style=") &&
                    it.content.contains("window.x=1;") &&
                    !it.isInvisibleScriptOnly
            }
        )
        // Case B: standalone MVU <script> with no visual DOM renders invisibly (0dp)
        val scriptOnlySegs =
            FrontendHtmlExtractor.extract(
                """纯文本正文。<script>TavernHelper.insertOrAssignVariables({day:2});</script>"""
            )
        assertTrue(scriptOnlySegs.any { it.isHtml && it.isInvisibleScriptOnly })

        val cardWithIntRole =
            CardCodec.parse(
                """{"spec":"chara_card_v2","data":{"name":"A","extensions":{"depth_prompt":{"prompt":"P","depth":2,"role":1}}}}""".obj()
            ).card
        assertEquals(USER, cardWithIntRole.depthPromptRole)

        val parsed =
            com.barroute.engine.copilot.Copilot.parse(
                "捏卡",
                """{"name":"林","description":"描述","personality":"性格","scenario":"场景","first_mes":"你好","tags":"奇幻，校园, 轻小说"}""",
            )
        assertEquals(listOf("奇幻", "校园", "轻小说"), parsed.strings("tags"))
    }

    @Test
    fun slashEdgeCasesAndCodeFenceHtmlSafety() {
        // || breaks pipe; apostrophe in text does not swallow later pipe; /send | /trigger deduplicates
        val pipeBreak =
            SlashCommandEngine.execute(
                """/setvar key=a 1 || /echo pipe=[{{pipe}}] | /echo don't stop | /send hello | /trigger""",
                initialVariables = emptyMap(),
                random = Random(7),
            )
        assertEquals("1", pipeBreak.updatedVariables["a"])
        assertTrue(pipeBreak.effects.any { it is SlashEffect.Echo && it.message == "pipe=[]" })
        assertTrue(pipeBreak.effects.any { it is SlashEffect.Echo && it.message == "don't stop" })
        assertEquals(1, pipeBreak.effects.count { it is SlashEffect.SendUserMessage })
        assertEquals(0, pipeBreak.effects.count { it is SlashEffect.TriggerGeneration })

        // /roll d20+5 preserves '+' sign and stays in 6..25
        val roll = SlashCommandEngine.execute("/roll d20+5", random = Random(1))
        val rollEcho = roll.effects.filterIsInstance<SlashEffect.Echo>().single().message
        assertTrue(rollEcho.contains("d20+5") && rollEcho.contains("+5)"))
        assertTrue(roll.pipeOutput.toInt() in 6..25)

        // Non-HTML code fence stays plain markdown, and '>' inside quoted attribute does not break HTML tag
        val codeFence = "示例：\n```js\nconst s = '<div>not html</div>';\n```"
        assertTrue(FrontendHtmlExtractor.extract(codeFence).none { it.isHtml })
        val quotedAttr = """前文<div title="a>b">卡片内容</div>后文"""
        val attrSegs = FrontendHtmlExtractor.extract(quotedAttr)
        assertTrue(attrSegs.any { it.isHtml && it.content == """<div title="a>b">卡片内容</div>""" })
    }
}
