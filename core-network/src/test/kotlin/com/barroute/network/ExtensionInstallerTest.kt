package com.barroute.network

import com.barroute.engine.model.*
import com.barroute.engine.pipeline.*
import com.barroute.network.extensions.ExtensionInstaller
import com.barroute.network.provider.*
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.Assert.*
import org.junit.Test

class ExtensionInstallerTest {

    private fun buildSampleExtZip(wrapDir: Boolean = true): ByteArray {
        val prefix = if (wrapDir) "JS-Slash-Runner-main/" else ""
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { z ->
            fun add(path: String, text: String) {
                z.putNextEntry(ZipEntry(prefix + path))
                z.write(text.toByteArray(Charsets.UTF_8))
                z.closeEntry()
            }
            add(
                "manifest.json",
                """{"display_name":"JS-Slash-Runner","js":"dist/index.js","css":"dist/style.css","version":"3.0.0","author":"n0vi028","loading_order":80}""",
            )
            add("dist/index.js", "console.log('loaded');")
            add("dist/style.css", ".demo{color:#ee7596}")
        }
        return baos.toByteArray()
    }

    @Test
    fun installsFromZipAndRemoteArchiveUrlAndDeletesCleanly() = runBlocking {
        val tempRoot = Files.createTempDirectory("br_ext_test").toFile()
        try {
            val zipBytes = buildSampleExtZip(wrapDir = true)
            // 1. Local ZIP install
            val localExt =
                ExtensionInstaller.installFromZipBytes(zipBytes, "JS-Slash-Runner.zip", tempRoot)
                    .getOrThrow()
            assertEquals("JS-Slash-Runner", localExt.displayName)
            assertEquals("dist/index.js", localExt.jsEntry)
            assertEquals("dist/style.css", localExt.cssEntry)
            assertTrue(File(localExt.localDir, "dist/index.js").isFile)

            // 2. Remote HTTP archive download (localhost)
            MockWebServer().use { server ->
                server.start()
                server.enqueue(MockResponse().setBody(Buffer().write(zipBytes)))
                val remoteExt =
                    ExtensionInstaller.installFromGitUrl(
                            server.url("/repo/sample-ext.zip").toString(),
                            "",
                            tempRoot,
                            installForAll = true,
                        )
                        .getOrThrow()
                assertEquals("JS-Slash-Runner", remoteExt.displayName)
                assertTrue(File(remoteExt.localDir, "manifest.json").isFile)
                ExtensionInstaller.deleteExtensionFiles(remoteExt, tempRoot)
                assertFalse(File(remoteExt.localDir).exists())
            }
        } finally {
            tempRoot.deleteRecursively()
        }
    }

    @Test
    fun multimodalVisionPayloadAndOpenAiTts() = runBlocking {
        val tmpImg = Files.createTempFile("br_vis_", ".png").toFile()
        try {
            tmpImg.writeBytes(byteArrayOf(-119, 80, 78, 71, 13, 10, 26, 10, 0, 0))
            val msgs = listOf(LlmMessage(MessageRole.USER, "这是什么？", imagePaths = listOf(tmpImg.path)))
            val prompt = AssembledPrompt(msgs, null, PromptInspectionSnapshot(emptyList(), msgs), emptyMap())

            // OpenAI multimodal array
            val oai = OpenAICompat().payload(ConnectionProfile("p", "p", ProviderType.OPENAI_COMPAT, "https://api.openai.com/v1", modelId = "gpt-4o", createdAt = 0, updatedAt = 0), prompt, GenerationSettings())
            val oaiContent = oai.listAt("messages").first().jsonObject["content"]!!.jsonArray
            assertEquals(2, oaiContent.size)
            assertEquals("image_url", oaiContent[1].jsonObject.str("type"))

            // Claude multimodal array
            val claude = Claude().payload(ConnectionProfile("p", "p", ProviderType.CLAUDE, "https://api.anthropic.com", modelId = "claude-3-7-sonnet", createdAt = 0, updatedAt = 0), prompt, GenerationSettings())
            val claudeContent = claude.listAt("messages").first().jsonObject["content"]!!.jsonArray
            assertEquals("image", claudeContent[0].jsonObject.str("type"))

            // Gemini inlineData
            val gemini = Gemini().payload(ConnectionProfile("p", "p", ProviderType.GEMINI, "https://generativelanguage.googleapis.com", modelId = "gemini-2.5-flash", createdAt = 0, updatedAt = 0), prompt, GenerationSettings())
            val gemParts = gemini.listAt("contents").first().jsonObject.listAt("parts")
            assertEquals(2, gemParts.size)
            assertTrue("inlineData" in gemParts[1].jsonObject)

            // Ollama images array
            val ollama = Ollama().payload(ConnectionProfile("p", "p", ProviderType.OLLAMA, "http://127.0.0.1:11434", modelId = "llava", createdAt = 0, updatedAt = 0), prompt, GenerationSettings())
            assertEquals(1, ollama.listAt("messages").first().jsonObject.listAt("images").size)

            // OpenAI TTS synthesis
            MockWebServer().use { server ->
                server.start()
                val fakeMp3 = byteArrayOf(0x49, 0x44, 0x33, 0x03, 0x00)
                server.enqueue(MockResponse().setBody(Buffer().write(fakeMp3)))
                val cfg =
                    TtsConfig(
                        enabled = true,
                        engineType = TtsEngineType.OPENAI_COMPAT,
                        openAiBaseUrl = server.url("/v1").toString(),
                    )
                val audio = ExtensionInstaller.synthesizeOpenAiSpeech(cfg, "sk-test", "你好世界").getOrThrow()
                assertArrayEquals(fakeMp3, audio)
                val req = server.takeRequest()
                assertEquals("/v1/audio/speech", req.path)
                assertEquals("Bearer sk-test", req.getHeader("Authorization"))
            }
        } finally {
            tmpImg.delete()
        }
    }

    @Test
    fun blocksPathTraversalOnInstallAndRefusesToDeleteRoot() = runBlocking {
        val tempRoot = Files.createTempDirectory("br_ext_sec").toFile()
        try {
            val extRoot = File(tempRoot, "extensions").apply { mkdirs() }
            val sentinel = File(extRoot, "keep.txt").apply { writeText("ok") }
            // Attempt to delete the extensions root itself or an outside path must be ignored
            ExtensionInstaller.deleteExtensionFiles(
                InstalledExtension(id = "bad", displayName = "bad", localDir = extRoot.path),
                tempRoot,
            )
            ExtensionInstaller.deleteExtensionFiles(
                InstalledExtension(id = "bad2", displayName = "bad2", localDir = tempRoot.path),
                tempRoot,
            )
            assertTrue(extRoot.exists())
            assertTrue(sentinel.isFile)

            // Malicious slug like ".." or "../escape" stays strictly under extensions/
            val installed =
                ExtensionInstaller.installFromZipBytes(buildSampleExtZip(), "../..", tempRoot)
                    .getOrThrow()
            assertTrue(
                File(installed.localDir).canonicalFile.toPath().startsWith(extRoot.canonicalFile.toPath())
            )
            assertNotEquals(extRoot.canonicalFile, File(installed.localDir).canonicalFile)

            // Malicious ZIP entry "../../evil.txt" must be rejected and never written outside extRoot
            val evilZip = ByteArrayOutputStream()
            ZipOutputStream(evilZip).use { z ->
                z.putNextEntry(ZipEntry("../../evil.txt"))
                z.write("pwned".toByteArray(Charsets.UTF_8))
                z.closeEntry()
            }
            assertTrue(
                "ZIP 路径穿越条目必须被拒绝",
                ExtensionInstaller.installFromZipBytes(evilZip.toByteArray(), "evil.zip", tempRoot).isFailure,
            )
            assertFalse(File(tempRoot, "evil.txt").exists())
            assertFalse(File(tempRoot.parentFile, "evil.txt").exists())
        } finally {
            tempRoot.deleteRecursively()
        }
    }
}
