package com.barroute.engine

import com.barroute.engine.model.*
import com.barroute.engine.model.MessageRole.*
import com.barroute.engine.model.PromptBlockMarker.*
import com.barroute.engine.model.PromptPostProcessing.*
import com.barroute.engine.pipeline.*
import kotlinx.serialization.*
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class PromptPipelineTest {
    val preset =
        PromptPreset(
            "p",
            "p",
            listOf(
                PromptBlock("main", "main", content = "M", marker = MAIN),
                PromptBlock("w", "w", marker = WORLD_INFO_BEFORE),
                PromptBlock("h", "h", marker = CHAT_HISTORY),
                PromptBlock(
                    "d",
                    "d",
                    content = "D{{setvar::k::v}}",
                    injectionPosition = InjectionPosition.IN_CHAT_DEPTH,
                    injectionDepth = 1,
                ),
                PromptBlock("post", "post", content = "P", marker = POST_HISTORY),
            ),
            GenerationSettings(postProcessing = PromptPostProcessing.NONE),
            updatedAt = 0,
        )
    val input =
        PromptAssemblyInput(
            CharacterCard(
                "c",
                name = "C",
                systemPrompt = "{{original}}{{user}}",
                createdAt = 0,
                updatedAt = 0,
            ),
            Persona("u", "U", updatedAt = 0),
            preset,
            ChatSession(
                "s",
                "c",
                title = "",
                activeLeafNodeId = "4",
                authorNote = "AN",
                authorNoteDepth = 2,
                createdAt = 0,
                updatedAt = 0,
            ),
            (1..4).map {
                MessageNode(
                    "$it",
                    "s",
                    null,
                    role = USER,
                    speakerName = "U",
                    content = if (it == 4) "{{char}}" else "$it",
                    isHidden = it == 2,
                    createdAt = 0,
                    updatedAt = 0,
                )
            },
            listOf(
                Lorebook(
                    "l",
                    "l",
                    isGlobal = true,
                    entries =
                        listOf(
                            LoreEntry(1, listOf("C"), content = "W{{user}}"),
                            LoreEntry(
                                2,
                                constant = true,
                                position = LorePosition.AT_DEPTH,
                                depth = 0,
                                content = "END",
                            ),
                        ),
                    updatedAt = 0,
                )
            ),
            listOf(
                RegexScript(
                    "r",
                    "r",
                    "C",
                    "X",
                    setOf(RegexPlacement.USER_INPUT),
                    markdownOnly = false,
                )
            ),
            emptyMap(),
            ConnectionProfile(
                "a",
                "a",
                ProviderType.OPENAI_COMPAT,
                "http://localhost",
                createdAt = 0,
                updatedAt = 0,
            ),
            memories = listOf("memo"),
        )

    @Test
    fun stages() {
        val a = PromptPipeline.assemble(input)
        assertEquals(
            listOf("memo", "MU", "WU", "1", "AN", "3", "D", "X", "END", "P"),
            a.messages.map { it.content },
        )
        assertEquals("v", a.updatedVariables["k"])
        assertEquals(a.messages, a.inspection.messages)
        val cost = a.inspection.blocks.sumOf { it.tokens }
        val b =
            PromptPipeline.assemble(
                input.copy(
                    generationSettings =
                        input.generationSettings.copy(
                            maxContextTokens = cost + 9,
                            maxResponseTokens = 10,
                        )
                )
            )
        assertEquals(a.messages.filterNot { it.content == "1" }, b.messages)
        assertEquals("1", b.inspection.blocks.single { it.cropped }.message.content)
    }

    @Test
    fun tokenCalibrationAndFixedBudget() {
        val t = com.barroute.engine.tokenizer.TokenEstimator
        assertEquals(3, t.estimate("测试"))
        assertEquals(2, t.estimate("123456"))
        assertEquals(2, t.estimate("，"))
        assertEquals(2, t.estimate("seven"))
        t.calibrate("test-local-cal", "seven", 3)
        assertEquals(3, t.estimate("seven", "test-local-cal"))
        val constrained =
            input.copy(
                generationSettings =
                    input.generationSettings.copy(
                        maxContextTokens = 1,
                        enableOptionsHintInjection = true,
                    )
            )
        val snapshot = PromptPipeline.assemble(constrained).inspection
        assertEquals(3, snapshot.blocks.count { it.cropped })
        assertEquals(1, snapshot.messages.count { "<options>" in it.content })
        assertTrue(snapshot.messages.any { it.content == "AN" })
        assertTrue(snapshot.messages.any { it.content == "D" })
    }

    @Test
    fun postAndInstruct() {
        val ms =
            listOf(SYSTEM, SYSTEM, ASSISTANT, SYSTEM, USER).mapIndexed { i, r ->
                LlmMessage(r, i.toString(), "Name")
            }
        fun result(mode: PromptPostProcessing) = PromptPipeline.post(ms, mode).map { it.role }
        assertEquals(ms.map { it.role }, result(PromptPostProcessing.NONE))
        assertEquals(listOf(SYSTEM, ASSISTANT, SYSTEM, USER), result(MERGE_CONSECUTIVE))
        assertEquals(listOf(SYSTEM, ASSISTANT, USER), result(SEMI_STRICT))
        assertEquals(listOf(SYSTEM, USER, ASSISTANT, USER), result(STRICT))
        assertTrue(PromptPipeline.post(ms, STRICT)[1].content.contains("[Start a new roleplay]"))
        assertEquals(listOf(USER), result(SINGLE_USER))
        assertTrue(PromptPipeline.post(ms, SINGLE_USER).single().content.startsWith("[Name]: 0"))
        val formats =
            PromptPipeline.templates.map { t ->
                PromptPipeline.assemble(
                        input.copy(
                            connectionProfile =
                                input.connectionProfile.copy(
                                    completionMode = CompletionMode.TEXT_INSTRUCT,
                                    instructTemplateId = t,
                                )
                        )
                    )
                    .rawTextPrompt!!
            }
        assertEquals(6, formats.distinct().size)
        assertTrue(formats.first().endsWith("<|im_start|>assistant\n"))
        assertTrue(formats.all { "memo" in it && "END" in it })
    }

    @Test
    fun imagePreservationHistoryReadOnlyAndOverrides() {
        // 1. post() preserves imagePaths across merges and SINGLE_USER
        val imgMsgs =
            listOf(
                LlmMessage(USER, "first", imagePaths = listOf("/a.png")),
                LlmMessage(USER, "second", imagePaths = listOf("/b.png")),
            )
        assertEquals(
            listOf("/a.png", "/b.png"),
            PromptPipeline.post(imgMsgs, MERGE_CONSECUTIVE).single().imagePaths,
        )
        assertEquals(
            listOf("/a.png", "/b.png"),
            PromptPipeline.post(imgMsgs, SEMI_STRICT).single().imagePaths,
        )
        assertEquals(
            listOf("/a.png", "/b.png"),
            PromptPipeline.post(imgMsgs, SINGLE_USER).single().imagePaths,
        )

        // 2. History macros cannot mutate variables; autoOptionsEnabled=false overrides preset; authorNoteFrequency=0 disables AN
        val injectedHistory =
            input.copy(
                chat = input.chat.copy(authorNoteFrequency = 0),
                activeMessageChain =
                    input.activeMessageChain +
                        MessageNode(
                            "5",
                            "s",
                            "4",
                            role = USER,
                            speakerName = "U",
                            content = "{{setvar::hacked::yes}}hi",
                            createdAt = 0,
                            updatedAt = 0,
                        ),
                generationSettings = input.generationSettings.copy(enableOptionsHintInjection = true),
                autoOptionsEnabled = false,
            )
        val assembled = PromptPipeline.assemble(injectedHistory)
        assertFalse("hacked" in assembled.updatedVariables)
        assertTrue(assembled.messages.none { "<options>" in it.content })
        assertTrue(assembled.messages.none { it.content == "AN" })

        // 3. Pure-image user message (blank content + imagePaths) must NOT be dropped by pipeline
        val imageOnly =
            input.copy(
                activeMessageChain =
                    input.activeMessageChain +
                        MessageNode(
                            "img1",
                            "s",
                            "4",
                            role = USER,
                            speakerName = "U",
                            content = "",
                            imagePaths = listOf("/img.png"),
                            createdAt = 0,
                            updatedAt = 0,
                        )
            )
        val imgAssembled = PromptPipeline.assemble(imageOnly)
        assertTrue(imgAssembled.messages.any { it.role == USER && it.imagePaths == listOf("/img.png") })
    }
}
