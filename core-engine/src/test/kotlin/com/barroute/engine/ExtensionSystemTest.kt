package com.barroute.engine

import com.barroute.engine.extensions.*
import com.barroute.engine.model.*
import com.barroute.engine.model.MessageRole.*
import com.barroute.engine.model.PromptBlockMarker.*
import com.barroute.engine.pipeline.*
import org.junit.Assert.*
import org.junit.Test

class ExtensionSystemTest {

    @Test
    fun resolvesGithubGitlabGiteeUrlsAndParsesManifest() {
        val gh = ExtensionManifestParser.resolveGitUrl("https://github.com/n0vi028/JS-Slash-Runner")
        assertEquals("JS-Slash-Runner", gh.slug)
        assertEquals("https://github.com/n0vi028/JS-Slash-Runner", gh.normalizedRepoUrl)
        assertTrue(gh.candidateArchiveUrls.any { it.endsWith("/archive/refs/heads/main.zip") })
        assertTrue(gh.candidateArchiveUrls.any { it.endsWith("/archive/refs/heads/master.zip") })

        val gl =
            ExtensionManifestParser.resolveGitUrl(
                "https://gitlab.com/novi028/JS-Slash-Runner.git",
                requestedBranch = "v3.2",
            )
        assertEquals("JS-Slash-Runner", gl.slug)
        assertEquals("v3.2", gl.branchLabel)
        assertTrue(
            gl.candidateArchiveUrls.first().contains("/-/archive/v3.2/JS-Slash-Runner-v3.2.zip")
        )

        val gitee = ExtensionManifestParser.resolveGitUrl("https://gitee.com/demo/st-ext.git")
        assertEquals("st-ext", gitee.slug)
        assertTrue(gitee.candidateArchiveUrls.any { it.contains("gitee.com/demo/st-ext/repository/archive/") })

        val gitcode = ExtensionManifestParser.resolveGitUrl("https://gitcode.com/demo/st-ext")
        assertEquals("st-ext", gitcode.slug)
        assertTrue(gitcode.candidateArchiveUrls.any { it.contains("gitcode.com/demo/st-ext/") && it.endsWith(".zip") })

        val manifest =
            ExtensionManifestParser.parseManifest(
                """{"display_name":"JS-Slash-Runner","js":"dist/index.js","css":"dist/style.css","author":"n0vi028","version":"3.1.0","loading_order":50}""",
                "fallback",
            )
        assertEquals("JS-Slash-Runner", manifest.displayName)
        assertEquals("dist/index.js", manifest.jsEntry)
        assertEquals("dist/style.css", manifest.cssEntry)
        assertEquals(50, manifest.loadingOrder)
        assertTrue(
            ExtensionManifestParser.isJsSlashRunner(
                InstalledExtension("JS-Slash-Runner", manifest.displayName, gh.normalizedRepoUrl)
            )
        )
    }

    @Test
    fun vectorMemoryEngineRecallsRelevantOlderPlotAndExtraDocs() {
        val history =
            listOf(
                MessageNode("1", "c", null, role = ASSISTANT, speakerName = "凌夜", content = "吧台角落里放着一把刻有北纬三十度坐标的深蓝旧雨伞。", createdAt = 0, updatedAt = 0),
                MessageNode("2", "c", "1", role = USER, speakerName = "你", content = "今天晚上的爵士黑胶唱片很好听。", createdAt = 0, updatedAt = 0),
                MessageNode("3", "c", "2", role = ASSISTANT, speakerName = "凌夜", content = "窗外的雨停了，霓虹照在河面上。", createdAt = 0, updatedAt = 0),
                MessageNode("4", "c", "3", role = USER, speakerName = "你", content = "我点了一杯柠檬苏打水。", createdAt = 0, updatedAt = 0),
            )
        val hits =
            VectorMemoryEngine.search(
                queryText = "那把深蓝雨伞上刻着的坐标是什么",
                history = history,
                extraDocs = listOf("隐藏设定：深蓝旧雨伞曾属于十年前的船长。"),
                config = VectorStorageConfig(enabled = true, topK = 2, minScore = 0.08, protectRecentMessages = 2),
            )
        assertEquals(2, hits.size)
        assertTrue(hits.any { "雨伞" in it.text && "坐标" in it.text })
        assertTrue(hits.any { "船长" in it.text })
    }

    @Test
    fun expressionMatcherSelectsEmotionSprite() {
        val assets =
            listOf(
                CharacterAsset("emotion", "happy", "png", "/a/happy.png"),
                CharacterAsset("emotion", "shy", "webp", "/a/shy.webp"),
                CharacterAsset("emotion", "angry", "png", "/a/angry.png"),
                CharacterAsset("emotion", "neutral", "png", "/a/neutral.png"),
            )
        assertEquals("shy", ExpressionMatcher.matchAsset("她耳根发烫，害羞地低下头不敢看你。", assets)?.name)
        assertEquals("angry", ExpressionMatcher.matchAsset("她皱眉冷哼一声，显得十分愤怒。", assets)?.name)
        assertEquals("neutral", ExpressionMatcher.matchAsset("窗外云淡风轻。", assets)?.name)
    }

    @Test
    fun promptPipelineInjectsSummaryVectorAndThirdPartyExtensionPrompts() {
        val preset =
            PromptPreset(
                "p",
                "p",
                listOf(
                    PromptBlock("main", "main", content = "MAIN", marker = MAIN),
                    PromptBlock("wa", "wa", marker = WORLD_INFO_AFTER),
                    PromptBlock("h", "h", marker = CHAT_HISTORY),
                ),
                GenerationSettings(postProcessing = PromptPostProcessing.NONE),
                updatedAt = 0,
            )
        val history =
            listOf(
                MessageNode("1", "s", null, role = ASSISTANT, speakerName = "C", content = "地下室藏着一枚银色怀表密钥。", createdAt = 0, updatedAt = 0),
                MessageNode("2", "s", "1", role = USER, speakerName = "U", content = "我们聊了天气。", createdAt = 0, updatedAt = 0),
                MessageNode("3", "s", "2", role = USER, speakerName = "U", content = "银色怀表在哪里？", createdAt = 0, updatedAt = 0),
            )
        val assembled =
            PromptPipeline.assemble(
                PromptAssemblyInput(
                    character = CharacterCard("c", name = "C", createdAt = 0, updatedAt = 0),
                    persona = Persona("u", "U", updatedAt = 0),
                    preset = preset,
                    chat =
                        ChatSession(
                            "s",
                            "c",
                            title = "t",
                            activeLeafNodeId = "3",
                            summaryText = "双方在雨夜酒吧初次相识。",
                            createdAt = 0,
                            updatedAt = 0,
                        ),
                    activeMessageChain = history,
                    lorebooks = emptyList(),
                    regexScripts = emptyList(),
                    variables = emptyMap(),
                    connectionProfile = ConnectionProfile("p", "p", ProviderType.OPENAI_COMPAT, "http://localhost", createdAt = 0, updatedAt = 0),
                    summarizeConfig = SummarizeConfig(enabled = true, position = 0),
                    vectorConfig = VectorStorageConfig(enabled = true, topK = 1, minScore = 0.08, protectRecentMessages = 1, depth = 1),
                    extensionInjections =
                        listOf(
                            ExtensionPromptInjection("ext_before", "EXT_TOP", position = 2),
                            ExtensionPromptInjection("ext_depth", "EXT_DEPTH", position = 1, depth = 0),
                        ),
                )
            )
        val texts = assembled.messages.map { it.content }
        assertEquals("EXT_TOP", texts.first())
        assertTrue(texts.any { "雨夜酒吧初次相识" in it })
        assertTrue(texts.any { "银色怀表密钥" in it && "相关历史记忆召回" in it })
        assertEquals("EXT_DEPTH", texts.last())
    }
}
