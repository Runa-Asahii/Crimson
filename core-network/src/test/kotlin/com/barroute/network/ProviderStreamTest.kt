package com.barroute.network

import com.barroute.engine.model.*
import com.barroute.engine.model.ProviderType.*
import com.barroute.engine.pipeline.*
import com.barroute.network.filter.*
import com.barroute.network.image.*
import com.barroute.network.provider.*
import com.barroute.network.security.*
import com.barroute.network.sse.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.serialization.*
import kotlinx.serialization.json.*
import okhttp3.Request
import okhttp3.mockwebserver.*
import org.junit.Assert.*
import org.junit.Test

class ProviderStreamTest {
    val msgs = listOf(LlmMessage(MessageRole.USER, "hi"))
    val prompt =
        AssembledPrompt(msgs, null, PromptInspectionSnapshot(emptyList(), msgs), emptyMap())

    fun profile(t: ProviderType, url: String) =
        ConnectionProfile("p", "p", t, url, modelId = "m", createdAt = 0, updatedAt = 0)

    @Test
    fun streams() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            for (t in ProviderType.entries) {
                val p = profile(t, server.url("/").toString())
                val frames =
                    listOf("a<thi", "nk>secret</th", "ink>b").joinToString("") { text ->
                        val line =
                            when (t) {
                                OPENAI_COMPAT,
                                TEXT_GEN_WEBUI -> """{"choices":[{"delta":{"content":"$text"}}]}"""
                                OLLAMA -> """{"message":{"content":"$text"}}"""
                                CLAUDE ->
                                    """{"type":"content_block_delta","delta":{"type":"text_delta","text":"$text"}}"""
                                GEMINI ->
                                    """{"candidates":[{"content":{"parts":[{"text":"$text"}]}}]}"""
                                KOBOLD_CPP -> """{"token":"$text"}"""
                            }
                        if (t == OLLAMA) "$line\n" else "event: message\ndata: $line\n\n"
                    }
                server.enqueue(MockResponse().setChunkedBody(frames, 3))
                val events =
                    providers
                        .getValue(t)
                        .streamGenerate(p, null, prompt, GenerationSettings())
                        .toList()
                assertTrue(t.name, events.last() is StreamEvent.Done)
                assertEquals(
                    "ab",
                    events.filterIsInstance<StreamEvent.ContentDelta>().joinToString("") { it.text },
                )
                assertEquals(
                    "secret",
                    events.filterIsInstance<StreamEvent.ThinkingDelta>().joinToString("") {
                        it.text
                    },
                )
                val request = server.takeRequest()
                val path =
                    listOf(
                        "/chat/completions",
                        "/v1/messages",
                        "/v1beta/models/m:streamGenerateContent?alt=sse",
                        "/api/chat",
                        "/api/extra/generate/stream",
                        "/v1/chat/completions",
                    )
                assertEquals(path[t.ordinal], request.path)
                assertTrue(request.body.readUtf8().contains("hi"))
            }
        }
    }

    @Test
    fun nativeThinkingHeadersAndModelLists() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            for (t in listOf(OPENAI_COMPAT, CLAUDE, GEMINI, OLLAMA)) {
                val p =
                    profile(t, server.url("/").toString())
                        .copy(extraHeaders = mapOf("X-Test" to "custom"))
                val response =
                    when (t) {
                        OPENAI_COMPAT ->
                            """{"choices":[{"message":{"reasoning_content":"why","content":"answer"}}],"usage":{"prompt_tokens":3,"completion_tokens":4}}"""
                        CLAUDE ->
                            """{"content":[{"thinking":"why"},{"text":"answer"}],"usage":{"input_tokens":3,"output_tokens":4}}"""
                        GEMINI ->
                            """{"candidates":[{"content":{"parts":[{"text":"why","thought":true},{"text":"answer"}]}}],"usageMetadata":{"promptTokenCount":3,"candidatesTokenCount":4}}"""
                        else ->
                            """{"message":{"thinking":"why","content":"answer"},"prompt_eval_count":3,"eval_count":4}"""
                    }
                server.enqueue(MockResponse().setBody(response))
                val provider = providers.getValue(t)
                val events =
                    provider
                        .streamGenerate(
                            p,
                            "test-only",
                            prompt,
                            GenerationSettings(stream = false, enableThinking = true),
                        )
                        .toList()
                assertEquals(StreamEvent.ThinkingDelta("why"), events[0])
                assertEquals(StreamEvent.ContentDelta("answer"), events[1])
                assertEquals(StreamEvent.Usage(3, 4), events[2])
                val req = server.takeRequest()
                assertEquals("custom", req.getHeader("X-Test"))
                when (t) {
                    CLAUDE -> assertEquals("test-only", req.getHeader("x-api-key"))
                    GEMINI -> assertEquals("test-only", req.getHeader("x-goog-api-key"))
                    else -> assertEquals("Bearer test-only", req.getHeader("Authorization"))
                }
                val models =
                    if (t == OLLAMA || t == GEMINI) """{"models":[{"name":"models/one"}]}"""
                    else """{"data":[{"id":"one"}]}"""
                server.enqueue(MockResponse().setBody(models))
                assertEquals(listOf("one"), provider.listModels(p, null).getOrThrow())
                server.takeRequest()
            }
        }
    }

    @Test
    fun truncatedTag() {
        val parser = ThinkTagStreamParser()
        assertEquals(listOf(StreamEvent.ContentDelta("ok")), parser.feed("ok<thi"))
        assertTrue(parser.finish().isEmpty())
    }

    @Test
    fun everyCharacter() {
        val parser = ThinkTagStreamParser()
        val events = "X<think>思考</think>Y".flatMap { parser.feed(it.toString()) } + parser.finish()
        assertEquals(
            "XY",
            events.filterIsInstance<StreamEvent.ContentDelta>().joinToString("") { it.text },
        )
        assertEquals(
            "思考",
            events.filterIsInstance<StreamEvent.ThinkingDelta>().joinToString("") { it.text },
        )
    }

    @Test
    fun multilineRawJsonFallbackInStreamMode() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(
                MockResponse().setBody(
                    """
                    {
                      "choices": [
                        {
                          "message": {
                            "content": "multiline-ok"
                          }
                        }
                      ]
                    }
                    """.trimIndent()
                )
            )
            val p = profile(OPENAI_COMPAT, server.url("/").toString())
            val events =
                OpenAICompat()
                    .streamGenerate(p, null, prompt, GenerationSettings(stream = true))
                    .toList()
            assertEquals(
                "multiline-ok",
                events.filterIsInstance<StreamEvent.ContentDelta>().joinToString("") { it.text },
            )
            assertTrue(events.last() is StreamEvent.Done)
        }
    }

    @Test
    fun badParameter() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(
                MockResponse()
                    .setResponseCode(400)
                    .setBody("""{"error":{"message":"unknown parameter: 'min_p'"}}""")
            )
            val p = profile(OPENAI_COMPAT, server.url("/").toString())
            val error =
                OpenAICompat().streamGenerate(p, null, prompt, GenerationSettings()).single()
                    as StreamEvent.Error
            assertEquals("min_p", (error.error as AppError.UnsupportedParameter).badParam)
            assertEquals(
                "top_k",
                SamplerCapabilityFilter.unsupported(
                    """{"detail":[{"type":"extra_forbidden","loc":["body","top_k"]}]}"""
                ),
            )
            assertEquals(
                "dry_base",
                SamplerCapabilityFilter.unsupported("unrecognized field 'dry_base'"),
            )
            assertFalse(
                "min_p" in
                    OpenAICompat()
                        .payload(
                            p.copy(disabledParameters = setOf("min_p")),
                            prompt,
                            GenerationSettings(),
                        )
            )
        }
    }

    @Test
    fun safety() {
        for (host in
            listOf(
                "192.168.1.5",
                "100.64.0.2",
                "172.31.1.1",
                "10.0.0.1",
                "127.0.0.2",
                "[::1]",
                "llm.local",
            )) PrivateNetworkSecurityInterceptor.verify(
            Request.Builder().url("http://$host").build()
        )
        for (host in
            listOf("example.com", "172.32.0.1", "100.128.0.1", "192.168.1.5.example.com")) {
            val req = Request.Builder().url("http://$host").build()
            assertThrows(ClearTextBlockedException::class.java) {
                PrivateNetworkSecurityInterceptor.verify(req)
            }
            PrivateNetworkSecurityInterceptor.verify(
                req.newBuilder()
                    .tag(
                        ConnectionProfile::class.java,
                        profile(OPENAI_COMPAT, "http://$host").copy(allowInsecurePublicHttp = true),
                    )
                    .build()
            )
        }
    }

    @Test
    fun deepMerge() {
        val o =
            Ollama()
                .payload(
                    profile(OLLAMA, "http://localhost")
                        .copy(extraBodyJson = """{"options":{"temperature":2}}"""),
                    prompt,
                    GenerationSettings(),
                )
        assertEquals(2, o.mapAt("options").num("temperature"))
        assertEquals(32768, o.mapAt("options").num("num_ctx"))
        assertFalse(
            "min_p" in
                OpenAICompat()
                    .payload(
                        profile(OPENAI_COMPAT, "https://example.com"),
                        prompt,
                        GenerationSettings(),
                    )
        )
        val claudeThinking =
            Claude()
                .payload(
                    profile(CLAUDE, "https://api.anthropic.com"),
                    prompt,
                    GenerationSettings(enableThinking = true, topK = 40),
                )
        assertFalse("top_p" in claudeThinking)
        assertFalse("top_k" in claudeThinking)
        assertEquals(1.0, claudeThinking.str("temperature").toDouble(), 0.001)
    }

    @Test
    fun heartbeatToleranceAndSanitizedErrorDetail() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            val p = profile(OPENAI_COMPAT, server.url("/").toString())
            server.enqueue(
                MockResponse()
                    .setBody(
                        "data: ping\n\ndata: {\"choices\":[{\"delta\":{\"content\":\"ok\"}}]}\n\ndata: [DONE]\n\n"
                    )
            )
            val events = OpenAICompat().streamGenerate(p, null, prompt, GenerationSettings()).toList()
            assertTrue(events.last() is StreamEvent.Done)
            assertEquals(
                "ok",
                events.filterIsInstance<StreamEvent.ContentDelta>().joinToString("") { it.text },
            )
            server.enqueue(
                MockResponse()
                    .setResponseCode(401)
                    .setBody("""{"error":{"message":"Invalid key sk-secret123456789"}}""")
            )
            val err =
                (OpenAICompat().streamGenerate(p, null, prompt, GenerationSettings()).single()
                        as StreamEvent.Error)
                    .error
            assertTrue(err is AppError.AuthFailed)
            assertTrue(err.rawDetail.orEmpty().contains("Invalid key"))
            assertFalse(err.rawDetail.orEmpty().contains("sk-secret123456789"))
        }
    }

    @Test
    fun imageGeneratorBackends() = runBlocking {
        val sampleBytes = byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8)
        val b64 = java.util.Base64.getEncoder().encodeToString(sampleBytes)
        val fluxUrl = ImageGeneratorEngine.publicFluxUrl(ImageGenRequest("moonlit bar", width = 768, height = 1024, seed = 42))
        assertTrue(fluxUrl.startsWith("https://image.pollinations.ai/prompt/moonlit%20bar"))
        assertTrue("model=flux" in fluxUrl && "seed=42" in fluxUrl)
        // Must NOT falsely reuse local llama.cpp or DeepSeek text-only servers
        assertFalse(ImageGeneratorEngine.canReuseChatProfile(profile(OPENAI_COMPAT, "http://192.168.1.5:8080/v1")))
        assertFalse(ImageGeneratorEngine.canReuseChatProfile(profile(OPENAI_COMPAT, "https://api.deepseek.com/v1")))
        assertTrue(ImageGeneratorEngine.canReuseChatProfile(profile(OPENAI_COMPAT, "https://api.siliconflow.cn/v1")))
        assertTrue(ImageGeneratorEngine.canReuseChatProfile(profile(GEMINI, "https://generativelanguage.googleapis.com")))
        MockWebServer().use { server ->
            server.start()
            val base = server.url("/").toString().trimEnd('/')
            // 1. OpenAI-compatible images
            server.enqueue(MockResponse().setBody("""{"data":[{"b64_json":"$b64"}]}"""))
            val oai =
                ImageGeneratorEngine.generate(
                        ImageProviderProfile("i1", "OAI", ImageProviderType.OPENAI_IMAGES, "$base/v1", modelId = "flux"),
                        "k",
                        ImageGenRequest("girl"),
                    )
                    .getOrThrow()
            assertArrayEquals(sampleBytes, oai)
            assertEquals("/v1/images/generations", server.takeRequest().path)
            // 2. Local SD WebUI
            server.enqueue(MockResponse().setBody("""{"images":["$b64"]}"""))
            val sd =
                ImageGeneratorEngine.generate(
                        ImageProviderProfile("i2", "SD", ImageProviderType.SD_WEBUI, base),
                        null,
                        ImageGenRequest("girl"),
                    )
                    .getOrThrow()
            assertArrayEquals(sampleBytes, sd)
            assertEquals("/sdapi/v1/txt2img", server.takeRequest().path)
            // 3. Auto-reuse Gemini native image
            server.enqueue(
                MockResponse()
                    .setBody(
                        """{"candidates":[{"content":{"parts":[{"inlineData":{"mimeType":"image/png","data":"$b64"}}]}}]}"""
                    )
            )
            val gem =
                ImageGeneratorEngine.generate(
                        ImageProviderProfile("i3", "Reuse", ImageProviderType.AUTO_REUSE_CHAT),
                        null,
                        ImageGenRequest("girl"),
                        chatFallback = profile(GEMINI, base),
                        chatApiKey = "gkey",
                    )
                    .getOrThrow()
            assertArrayEquals(sampleBytes, gem)
            val gemReq = server.takeRequest()
            assertEquals("gkey", gemReq.getHeader("x-goog-api-key"))
            assertTrue(gemReq.path.orEmpty().contains(":generateContent"))
        }
    }

    @Test
    fun auditEdgeCasesNullErrorEmptyExtraBodyAndWindowsComfyPath() = runBlocking {
        // 1. Empty baseUrl / blank extraBodyJson must NOT crash payload()
        val blankProfile = profile(OPENAI_COMPAT, "").copy(extraBodyJson = "   ")
        val p = OpenAICompat().payload(blankProfile, prompt, GenerationSettings())
        assertTrue("messages" in p)
        // 2. ComfyUI default workflow must properly JSON-escape Windows backslash checkpoint names
        val wf = ImageGeneratorEngine.defaultComfyWorkflow("""SDXL\anime_v2.safetensors""")
            .replace("{{prompt}}", "test")
            .replace("{{negative}}", "bad")
            .replace("{{width}}", "768")
            .replace("{{height}}", "1024")
            .replace("{{seed}}", "1")
        val parsedWf = wf.obj()
        assertEquals(
            """SDXL\anime_v2.safetensors""",
            parsedWf.mapAt("4").mapAt("inputs").str("ckpt_name"),
        )
        // 3. SSE chunks containing `"error": null` must NOT abort streaming
        MockWebServer().use { server ->
            server.start()
            server.enqueue(
                MockResponse()
                    .setBody(
                        "data: {\"error\":null,\"choices\":[{\"delta\":{\"content\":\"alive\"}}]}\n\ndata: [DONE]\n\n"
                    )
            )
            val events =
                OpenAICompat()
                    .streamGenerate(
                        profile(OPENAI_COMPAT, server.url("/").toString()),
                        null,
                        prompt,
                        GenerationSettings(),
                    )
                    .toList()
            assertTrue(events.last() is StreamEvent.Done)
            assertEquals(
                "alive",
                events.filterIsInstance<StreamEvent.ContentDelta>().joinToString("") { it.text },
            )
        }
    }

    @Test
    fun claudeThinkingMaxTokensSseHeartbeatConcatAndStrayCloseThink() = runBlocking {
        // 1. Claude extended thinking max_tokens must exceed thinking.budget_tokens
        val claudePayload =
            Claude()
                .payload(
                    profile(CLAUDE, "https://api.anthropic.com"),
                    prompt,
                    GenerationSettings(
                        enableThinking = true,
                        thinkingBudgetTokens = 2048,
                        maxResponseTokens = 512,
                    ),
                )
        assertEquals(2048 + 512, claudePayload.num("max_tokens"))

        // 2. ThinkTagStreamParser strips stray unmatched </think> without leaking tag text
        val parser = ThinkTagStreamParser()
        val strayEvents = parser.feed("pre</think>post") + parser.finish()
        assertEquals(
            "prepost",
            strayEvents.filterIsInstance<StreamEvent.ContentDelta>().joinToString("") { it.text },
        )

        // 3. SseParser handles comment lines and back-to-back heartbeat-then-JSON without blank line
        MockWebServer().use { server ->
            server.start()
            server.enqueue(
                MockResponse()
                    .setBody(
                        ": keep-alive\ndata: ping\ndata: {\"choices\":[{\"delta\":{\"content\":\"hi\"}}]}\ndata: [DONE]\n\n"
                    )
            )
            val events =
                OpenAICompat()
                    .streamGenerate(
                        profile(OPENAI_COMPAT, server.url("/").toString()),
                        null,
                        prompt,
                        GenerationSettings(),
                    )
                    .toList()
            assertTrue(events.last() is StreamEvent.Done)
            assertEquals(
                "hi",
                events.filterIsInstance<StreamEvent.ContentDelta>().joinToString("") { it.text },
            )
        }
    }

    @Test
    fun redteamSseKeyAndOllamaGuards() = runBlocking {
        // BF3-P2-01: bounded single line throws cleanly instead of OOM, and 5000 data lines complete linearly
        val hugeLine = okio.Buffer().writeUtf8("data: " + "a".repeat(2 * 1024 * 1024))
        assertThrows(IllegalArgumentException::class.java) {
            SseParser.frames(hugeLine).toList()
        }
        val manyLines = okio.Buffer().writeUtf8("data: x\n".repeat(5000) + "\n")
        assertEquals(1, SseParser.frames(manyLines).toList().size)
        // SO-P2-06: multi-line pretty-printed SSE JSON with inner standalone `{` line
        val pretty =
            okio.Buffer().writeUtf8(
                "data: {\n" +
                    "data:   \"candidates\": [\n" +
                    "data:     {\n" +
                    "data:       \"content\": {\"parts\": [{\"text\": \"Hello\"}]}\n" +
                    "data:     }\n" +
                    "data:   ]\n" +
                    "data: }\n\n"
            )
        val prettyFrames = SseParser.frames(pretty).toList()
        assertEquals(1, prettyFrames.size)
        assertTrue(prettyFrames[0].contains("\"Hello\""))

        // BF3-P2-03: malformed API key with newline must not leak raw key in exception message
        MockWebServer().use { server ->
            server.start()
            val claudeResult =
                runCatching {
                    providers
                        .getValue(CLAUDE)
                        .streamGenerate(
                            profile(CLAUDE, server.url("/").toString()),
                            "sk-ant-secret\n123",
                            prompt,
                            GenerationSettings(),
                        )
                        .toList()
                }
            val errMsg =
                claudeResult.exceptionOrNull()?.message
                    ?: claudeResult.getOrNull()?.filterIsInstance<StreamEvent.Error>()?.firstOrNull()?.error?.toString()
            assertNotNull("malformed API key must fail", errMsg)
            assertFalse("error must not echo API key: $errMsg", errMsg.orEmpty().contains("sk-ant-secret"))

            // BF4-P2-05: Ollama baseUrl ending with /api must not produce /api/api/chat
            server.enqueue(MockResponse().setBody("""{"message":{"content":"ok"}}"""))
            val ollamaOut =
                providers
                    .getValue(OLLAMA)
                    .streamGenerate(
                        profile(OLLAMA, server.url("/api").toString()),
                        null,
                        prompt,
                        GenerationSettings(stream = false),
                    )
                    .toList()
            assertTrue(ollamaOut.any { it is StreamEvent.ContentDelta && it.text == "ok" })
            assertEquals("/api/chat", server.takeRequest().path)
        }
    }
}
