package com.barroute.app

import android.os.Looper
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.barroute.app.service.GenerationForegroundService
import com.barroute.app.service.Request
import com.barroute.data.db.readAllSafe
import com.barroute.data.repository.*
import com.barroute.engine.model.*
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.serialization.*
import kotlinx.serialization.json.*
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AndroidFlowTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private fun await(text: String): SemanticsNodeInteraction {
        try {
            ui.waitUntil(9000) {
                shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(32))
                ui.waitForIdle()
                val errors = ui.onAllNodesWithText("操作未完成", substring = true).fetchSemanticsNodes()
                if (errors.isNotEmpty())
                    throw AssertionError(
                        errors
                            .first()
                            .config[androidx.compose.ui.semantics.SemanticsProperties.Text]
                            .first()
                            .text
                    )
                ui.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()
            }
        } catch (e: ComposeTimeoutException) {
            val names = listOf("先跳过", "前往角色库", "角色", "故事", "写下回应", "未完成", "凌夜", "控制面板", "无法打开")
            val visible =
                names.filter {
                    ui.onAllNodesWithText(it, substring = true).fetchSemanticsNodes().isNotEmpty()
                }
            val repository = ui.activity.repo
            val ready =
                runBlocking(Dispatchers.IO) {
                    withTimeoutOrNull(3000) { repository.prefs.flow.first().ready }
                }
            throw AssertionError(
                "Waiting for $text, ready=$ready, visible=$visible, cards=" +
                    ui.activity.repo.state.value?.cards?.size,
                e,
            )
        }
        return ui.onAllNodesWithText(text, substring = true).onFirst()
    }

    @Test
    fun onboardingCardChatAndBackup() {
        await("先跳过").assertExists()
        ui.onNode(isToggleable()).performScrollTo().performClick()
        ui.onNode(isToggleable()).assertIsOn()
        await("先跳过").performScrollTo().performClick()
        await("前往角色库").performClick()
        await("凌夜").performClick()
        // Verify raw {{user}} macro does not leak in Character Detail opening route preview
        await("开始这段路线").assertExists()
        assertTrue(ui.onAllNodesWithText("{{user}}", substring = true).fetchSemanticsNodes().isEmpty())
        await("开始这段路线").performScrollTo().performClick()
        // Verify Opening Curtain plays with initial choices and enters chat on click
        await("自动选项").assertExists()
        await("跳过").performClick()
        await("快来聊天吧").assertExists()
        // Right floating dock is expanded by default (Meimodu layout, vertical text)
        await("美\n化").assertExists()
        // Verify SillyTavern Extensions Center opens from top-bar puzzle icon with Git URL installer & built-in extensions
        ui.onNodeWithContentDescription("酒馆扩展中心").performClick()
        await("安装扩展 (Git URL)").assertExists()
        await("向量存储").assertExists()
        await("聊天翻译").assertExists()
        ui.onNodeWithContentDescription("返回").performClick()
        await("快来聊天吧").assertExists()
        ui.onNodeWithContentDescription("控制面板").performClick()
        await("保存对话配置与采样参数").assertExists()
        val repo = ui.activity.repo
        val backup = ui.activity.backup
        // Full SillyTavern features (Prompt 透视镜, JSONL export) are ALWAYS accessible
        await("Prompt 透视镜").assertExists()
        await("导出 ST 对话 JSONL").assertExists()
        runBlocking(Dispatchers.IO) {
            val first = repo.current
            assertEquals(1, first.cards.size)
            assertEquals(1, first.chats.size)
            assertEquals(2, first.books.single().entries.size)
            assertEquals(1, first.nodes.size)
            // Verify globalBgPath survives backup export & restore
            val sampleBg = repo.media(java.io.File(first.cards.single().avatarPath!!).readBytes())
            repo.prefs.change { it.copy(globalBgPath = sampleBg) }
            val bytes = ByteArrayOutputStream()
            backup.export(bytes, false)
            repo.update { purge(cards.single()) }
            repo.prefs.change { it.copy(globalBgPath = null) }
            assertTrue(repo.current.nodes.isEmpty())
            backup.restore(bytes.toByteArray().inputStream())
            assertEquals(first.nodes, repo.current.nodes)
            assertTrue(java.io.File(repo.current.cards.single().avatarPath!!).isFile)
            val restoredBg = repo.prefs.flow.first().globalBgPath
            assertNotNull(restoredBg)
            assertTrue(java.io.File(restoredBg!!).isFile)
            // Verify >2.5MB heavy frontend card row with 4-byte UTF-8 emojis survives SQLite 2MB CursorWindow limit via chunked readAllSafe()
            val giantScript =
                RegexScript(
                    id = newId(),
                    scriptName = "超大重前端测试",
                    findRegex = "/x/",
                    replaceString = "<div>" + "🔥🌟a".repeat(700_000) + "</div>",
                )
            repo.save(giantScript)
            val reread = repo.db.readAllSafe()
            val recovered = reread.scripts.firstOrNull { it.id == giantScript.id }
            assertNotNull(recovered)
            assertEquals(giantScript.replaceString, recovered!!.replaceString)
            repo.update { without(giantScript) }

            // Verify TTS text preparation strips <style>, <script>, <options>, and HTML tags cleanly
            val ttsCleaned =
                com.barroute.app.service.TtsManager.prepareText(
                    """<style>.a{color:red}</style>旁白“你好世界”<script>alert(1)</script><options>A|B</options>""",
                    dialogueOnly = false,
                )
            assertFalse(ttsCleaned.contains("color:red"))
            assertFalse(ttsCleaned.contains("alert"))
            assertFalse(ttsCleaned.contains("A|B"))
            assertTrue(ttsCleaned.contains("你好世界"))
            // Verify double export/restore doesn't nest media/media/ prefixes
            val bytes2 = ByteArrayOutputStream()
            backup.export(bytes2, false)
            val names =
                java.util.zip.ZipInputStream(bytes2.toByteArray().inputStream()).use { z ->
                    generateSequence { z.nextEntry?.name }.toList()
                }
            assertTrue(names.none { it.startsWith("media/media/") })
        }
        MockWebServer().use { mock ->
            mock.start()
            mock.enqueue(
                MockResponse()
                    .setBody(
                        "data: {\"choices\":[{\"delta\":{\"content\":\"<think>reason</think>response\"}}]}\n\ndata: [DONE]\n\n"
                    )
            )
            val profile =
                ConnectionProfile(
                    newId(),
                    "Mock",
                    ProviderType.OPENAI_COMPAT,
                    mock.url("/v1").toString(),
                    modelId = "mock",
                    createdAt = 0,
                    updatedAt = 0,
                )
            runBlocking(Dispatchers.IO) { repo.save(profile) }
            val coordinator = ui.activity.coordinator
            val chatId = repo.current.chats.single().id
            val service = Robolectric.buildService(GenerationForegroundService::class.java).create()
            try {
                coordinator.start(Request(chatId, text = "question"))
                service.get().onStartCommand(android.content.Intent(), 0, 1)
                ui.waitUntil(10000) { !coordinator.state.value.running }
                assertNull(coordinator.state.value.error)
                val chain = repo.current.chain(repo.current.chats.single())
                assertEquals(3, chain.size)
                assertEquals("response", chain.last().content)
                assertEquals("reason", chain.last().reasoningContent)
                assertNotNull(chain.last().inspectionJson)
            } finally {
                service.destroy()
            }
        }
    }
}
