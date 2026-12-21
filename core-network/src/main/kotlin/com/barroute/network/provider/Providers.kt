package com.barroute.network.provider

import com.barroute.engine.model.AppError
import com.barroute.engine.model.CompletionMode
import com.barroute.engine.model.ConnectionProfile
import com.barroute.engine.model.GenerationSettings
import com.barroute.engine.model.MessageRole.ASSISTANT
import com.barroute.engine.model.MessageRole.SYSTEM
import com.barroute.engine.model.MessageRole.USER
import com.barroute.engine.model.ProviderType
import com.barroute.engine.model.ProviderType.CLAUDE
import com.barroute.engine.model.ProviderType.GEMINI
import com.barroute.engine.model.ProviderType.KOBOLD_CPP
import com.barroute.engine.model.ProviderType.OLLAMA
import com.barroute.engine.model.ProviderType.OPENAI_COMPAT
import com.barroute.engine.model.ProviderType.TEXT_GEN_WEBUI
import com.barroute.engine.model.bool
import com.barroute.engine.model.listAt
import com.barroute.engine.model.mapAt
import com.barroute.engine.model.obj
import com.barroute.engine.model.patch
import com.barroute.engine.model.safeObj
import com.barroute.engine.model.str
import com.barroute.engine.pipeline.AssembledPrompt
import com.barroute.engine.pipeline.LlmMessage
import com.barroute.engine.pipeline.PromptPipeline
import com.barroute.engine.tokenizer.TokenEstimator
import com.barroute.network.LlmProvider
import com.barroute.network.StreamEvent
import com.barroute.network.filter.SamplerCapabilityFilter
import com.barroute.network.filter.merge
import com.barroute.network.security.ClearTextBlockedException
import com.barroute.network.security.PrivateNetworkSecurityInterceptor
import com.barroute.network.security.safeClient
import com.barroute.network.sse.SseParser
import com.barroute.network.sse.ThinkTagStreamParser
import java.io.File
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.Base64
import java.util.concurrent.TimeUnit.SECONDS
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import okhttp3.Call
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response

class ProviderException(val error: AppError) : IOException(error.userMessage)

fun Throwable.asAppError(p: ConnectionProfile): AppError {
    val parsedUrl = runCatching { p.baseUrl.trim().toHttpUrl() }.getOrNull()
    return when (this) {
        is ProviderException -> error
        is ClearTextBlockedException -> AppError.ClearTextBlocked(origin)
        is ConnectException,
        is UnknownHostException,
        is SocketTimeoutException ->
            AppError.NetworkUnreachable(
                parsedUrl?.host.orEmpty(),
                parsedUrl?.port ?: 0,
                javaClass.simpleName,
            )
        is IOException -> AppError.StreamInterrupted(javaClass.simpleName)
        else -> AppError.InvalidFormat("接口或数据格式无效", javaClass.simpleName)
    }
}

private val redactSecretRe = Regex("""(?i)(bearer\s+|sk-|ant-|AIza)[a-zA-Z0-9._-]{6,}""")
private val multiSpaceRe = Regex("""\s+""")
private val jsonMedia = "application/json; charset=utf-8".toMediaType()

open class HttpProvider(override val type: ProviderType) : LlmProvider {
    override fun supportedSamplers() = SamplerCapabilityFilter.keys(type)

    private fun endpoint(p: ConnectionProfile, list: Boolean, stream: Boolean): String {
        val base = p.baseUrl.trim().trimEnd('/')
        val text = p.completionMode == CompletionMode.TEXT_INSTRUCT
        val suffix =
            when (type) {
                OPENAI_COMPAT,
                TEXT_GEN_WEBUI ->
                    (if (type == TEXT_GEN_WEBUI && !base.endsWith("/v1")) "/v1" else "") +
                        when {
                            list -> "/models"
                            text -> "/completions"
                            else -> "/chat/completions"
                        }
                CLAUDE ->
                    (if (base.endsWith("/v1")) "" else "/v1") + if (list) "/models" else "/messages"
                GEMINI ->
                    (if (base.endsWith("/v1beta")) "" else "/v1beta") +
                        "/models" +
                        if (list) ""
                        else
                            "/" +
                                p.modelId.trim().removePrefix("models/") +
                                (if (stream) ":streamGenerateContent?alt=sse"
                                else ":generateContent")
                OLLAMA ->
                    when {
                        list -> "/api/tags"
                        text -> "/api/generate"
                        else -> "/api/chat"
                    }
                KOBOLD_CPP ->
                    when {
                        list -> "/api/v1/model"
                        stream -> "/api/extra/generate/stream"
                        else -> "/api/v1/generate"
                    }
            }
        val effectiveBase = if (type == OLLAMA) base.removeSuffix("/api") else base
        return effectiveBase + suffix
    }

    private fun call(
        p: ConnectionProfile,
        key: String?,
        url: String,
        body: JsonObject? = null,
        readTimeoutSec: Int = p.firstTokenTimeoutSec,
    ): Call {
        val req = Request.Builder().url(url).tag(ConnectionProfile::class.java, p)
        if (type == CLAUDE) req.header("anthropic-version", "2023-06-01")
        val trimmedKey = key?.trim().orEmpty()
        if (trimmedKey.isNotEmpty()) {
            if (!trimmedKey.all { it.code in 0x21..0x7E }) {
                throw ProviderException(AppError.InvalidFormat("API Key 包含非法字符（如换行、空格或非 ASCII 字符）"))
            }
            when (type) {
                CLAUDE -> req.header("x-api-key", trimmedKey)
                GEMINI -> req.header("x-goog-api-key", trimmedKey)
                else -> req.header("Authorization", "Bearer $trimmedKey")
            }
        }
        val forbiddenHeaders =
            setOf("host", "content-length", "transfer-encoding", "connection", "keep-alive", "proxy-connection", "te", "upgrade")
        p.extraHeaders.forEach { (name, value) ->
            val trimmedName = name.trim()
            if (trimmedName.isNotEmpty() && trimmedName.lowercase() !in forbiddenHeaders) {
                runCatching { req.header(trimmedName, value.trim()) }
                    .onFailure {
                        throw ProviderException(AppError.InvalidFormat("自定义请求头包含非法字符：$trimmedName"))
                    }
            }
        }
        body?.let { req.post(it.toString().toRequestBody(jsonMedia)) }
        return safeClient()
            .newBuilder()
            .connectTimeout(p.connectTimeoutSec.coerceAtLeast(15).toLong(), SECONDS)
            .readTimeout(readTimeoutSec.coerceAtLeast(1).toLong(), SECONDS)
            .build()
            .newCall(req.build())
    }

    private fun sanitizeDetail(body: String): String? {
        val o = body.safeObj()
        val raw =
            o?.mapAt("error")?.str("message")?.ifBlank {
                o.str("message").ifBlank {
                    o.str("detail").ifBlank {
                        (o.listAt("detail").firstOrNull() as? JsonObject)?.str("msg").orEmpty()
                    }
                }
            }?.takeIf { it.isNotBlank() }
                ?: body.trim().takeIf { it.isNotBlank() && !it.startsWith("<") }
        return raw
            ?.replace(redactSecretRe, "[已脱敏]")
            ?.replace(multiSpaceRe, " ")
            ?.take(200)
    }

    private fun check(r: Response) {
        if (r.isSuccessful) return
        val body = r.peekBody(32768).string()
        val detail = sanitizeDetail(body)
        val field = SamplerCapabilityFilter.unsupported(body)
        throw ProviderException(
            when (r.code) {
                401,
                403 -> AppError.AuthFailed(r.code, detail)
                404 -> AppError.EndpointNotFound(r.request.url.encodedPath, detail)
                429 -> AppError.RateLimited(detail)
                400,
                422 ->
                    when {
                        field != null -> AppError.UnsupportedParameter(field, detail)
                        body.contains("context", true) -> AppError.ContextOverflow(null, null, detail)
                        else -> AppError.Unknown(r.code, detail)
                    }
                else -> AppError.Unknown(r.code, detail)
            }
        )
    }

    override suspend fun listModels(profile: ConnectionProfile, apiKey: String?) =
        withContext(Dispatchers.IO) {
            runCatching {
                    call(
                            profile,
                            apiKey,
                            endpoint(profile, list = true, stream = false),
                            readTimeoutSec = 15,
                        )
                        .execute()
                        .use { r ->
                            check(r)
                            val o = readBoundedUtf8(r, 8L * 1024 * 1024).obj()
                            when (type) {
                                KOBOLD_CPP -> listOf(o.str("result"))
                                GEMINI,
                                OLLAMA ->
                                    o.listAt("models").mapNotNull {
                                        (it as? JsonObject)?.str("name")?.removePrefix("models/")
                                    }
                                else ->
                                    o.listAt("data").mapNotNull {
                                        (it as? JsonObject)?.str("id")
                                    }
                            }.filter(String::isNotBlank)
                        }
                }
                .onFailure { if (it is CancellationException) throw it }
        }

    suspend fun calibrate(p: ConnectionProfile, key: String?) =
        withContext(Dispatchers.IO) {
            val trimmedBase = p.baseUrl.trim()
            val host = runCatching { trimmedBase.toHttpUrl().host }.getOrDefault("")
            if (type != OPENAI_COMPAT || !PrivateNetworkSecurityInterceptor.local(host))
                return@withContext
            val sample = "夜雨轻敲窗沿，灯光在水面上摇曳。 A quiet night at the bar. 2026"
            runCatching {
                    call(
                            p,
                            key,
                            trimmedBase.trimEnd('/').removeSuffix("/v1") + "/tokenize",
                            buildJsonObject { put("content", sample) },
                            readTimeoutSec = 10,
                        )
                        .execute()
                        .use { r ->
                            if (r.isSuccessful)
                                TokenEstimator.calibrate(
                                    p.baseUrl,
                                    sample,
                                    readBoundedUtf8(r, 8L * 1024 * 1024).obj().listAt("tokens").size,
                                )
                        }
                }
                .onFailure { if (it is CancellationException) throw it }
        }

    private fun readBoundedUtf8(r: Response, maxBytes: Long): String {
        val body = r.body ?: throw ProviderException(AppError.InvalidFormat("服务端响应为空"))
        return readBoundedUtf8(body.source(), maxBytes)
    }

    private fun readBoundedUtf8(src: okio.BufferedSource, maxBytes: Long): String {
        val out = okio.Buffer()
        var total = 0L
        while (true) {
            val n = src.read(out, 16L * 1024)
            if (n < 0) break
            total += n
            if (total > maxBytes) {
                throw ProviderException(AppError.InvalidFormat("服务端响应超过大小上限"))
            }
        }
        return out.readUtf8()
    }

    fun payload(p: ConnectionProfile, prompt: AssembledPrompt, s: GenerationSettings): JsonObject {
        val host = runCatching { p.baseUrl.trim().toHttpUrl().host }.getOrDefault("")
        val advanced =
            p.localExtensions || (host.isNotBlank() && PrivateNetworkSecurityInterceptor.local(host))
        val params = SamplerCapabilityFilter.body(type, s, advanced)
        val messages = prompt.messages
        val system = messages.filter { it.role == SYSTEM }.joinToString("\n\n") { it.content }
        val text = prompt.rawTextPrompt
        fun loadImages(paths: List<String>): List<Pair<String, String>> =
            paths.take(4).mapNotNull { path ->
                runCatching {
                        val f = File(path)
                        val maxBytes = if (type == CLAUDE) 3_600_000L else 8L * 1024 * 1024
                        if (!f.isFile || f.length() == 0L || f.length() > maxBytes)
                            return@runCatching null
                        val ext = f.extension.lowercase()
                        val mime =
                            when (ext) {
                                "jpg", "jpeg" -> "image/jpeg"
                                "webp" -> "image/webp"
                                "gif" -> "image/gif"
                                else -> "image/png"
                            }
                        mime to Base64.getEncoder().encodeToString(f.readBytes())
                    }
                    .getOrNull()
            }
        fun chat(ms: List<LlmMessage>) =
            JsonArray(
                ms.map { m ->
                    val imgs = loadImages(m.imagePaths)
                    buildJsonObject {
                        put("role", m.role.name.lowercase())
                        when {
                            imgs.isEmpty() -> put("content", m.content)
                            type == OLLAMA -> {
                                put("content", m.content)
                                put("images", JsonArray(imgs.map { JsonPrimitive(it.second) }))
                            }
                            type == CLAUDE ->
                                put(
                                    "content",
                                    buildJsonArray {
                                        imgs.forEach { (mime, b64) ->
                                            add(
                                                buildJsonObject {
                                                    put("type", "image")
                                                    put(
                                                        "source",
                                                        buildJsonObject {
                                                            put("type", "base64")
                                                            put("media_type", mime)
                                                            put("data", b64)
                                                        },
                                                    )
                                                }
                                            )
                                        }
                                        if (m.content.isNotBlank()) {
                                            add(
                                                buildJsonObject {
                                                    put("type", "text")
                                                    put("text", m.content)
                                                }
                                            )
                                        }
                                    },
                                )
                            else ->
                                put(
                                    "content",
                                    buildJsonArray {
                                        if (m.content.isNotBlank()) {
                                            add(
                                                buildJsonObject {
                                                    put("type", "text")
                                                    put("text", m.content)
                                                }
                                            )
                                        }
                                        imgs.forEach { (mime, b64) ->
                                            add(
                                                buildJsonObject {
                                                    put("type", "image_url")
                                                    put(
                                                        "image_url",
                                                        buildJsonObject {
                                                            put("url", "data:$mime;base64,$b64")
                                                        },
                                                    )
                                                }
                                            )
                                        }
                                    },
                                )
                        }
                    }
                }
            )
        fun parts(t: String, imagePaths: List<String> = emptyList()) = buildJsonObject {
            val imgs = loadImages(imagePaths)
            put(
                "parts",
                buildJsonArray {
                    if (t.isNotEmpty() || imgs.isEmpty()) add(buildJsonObject { put("text", t) })
                    imgs.forEach { (mime, b64) ->
                        add(
                            buildJsonObject {
                                put(
                                    "inlineData",
                                    buildJsonObject {
                                        put("mimeType", mime)
                                        put("data", b64)
                                    },
                                )
                            }
                        )
                    }
                },
            )
        }
        val base = buildJsonObject {
            if (type != KOBOLD_CPP && type != GEMINI) {
                put("model", p.modelId)
                put("stream", s.stream)
            }
            if (type != GEMINI && type != OLLAMA)
                params.forEach { (k, v) ->
                    if (!(type == CLAUDE && s.enableThinking && (k == "top_p" || k == "top_k")))
                        put(k, v)
                }
            when (type) {
                CLAUDE -> {
                    if (system.isNotBlank() && text == null) put("system", system)
                    put(
                        "messages",
                        chat(
                            if (text == null) messages.filter { it.role != SYSTEM }
                            else listOf(LlmMessage(USER, text))
                        ),
                    )
                    if (s.enableThinking) {
                        val budget = s.thinkingBudgetTokens.coerceAtLeast(1024)
                        put(
                            "thinking",
                            buildJsonObject {
                                put("type", "enabled")
                                put("budget_tokens", budget)
                            },
                        )
                        put("max_tokens", budget + s.maxResponseTokens.coerceAtLeast(256))
                        put("temperature", 1.0)
                    }
                }
                GEMINI -> {
                    if (system.isNotBlank() && text == null) put("systemInstruction", parts(system))
                    val contents =
                        if (text == null) messages.filter { it.role != SYSTEM }
                        else listOf(LlmMessage(USER, text))
                    put(
                        "contents",
                        JsonArray(
                            contents.map { m ->
                                parts(m.content, m.imagePaths).patch {
                                    put("role", if (m.role == ASSISTANT) "model" else "user")
                                }
                            }
                        ),
                    )
                    put(
                        "generationConfig",
                        params.patch {
                            if (s.enableThinking)
                                put(
                                    "thinkingConfig",
                                    buildJsonObject {
                                        put("thinkingBudget", s.thinkingBudgetTokens)
                                        put("includeThoughts", true)
                                    },
                                )
                        },
                    )
                    if (p.geminiSafetyOff)
                        put(
                            "safetySettings",
                            JsonArray(
                                listOf(
                                        "HARASSMENT",
                                        "HATE_SPEECH",
                                        "SEXUALLY_EXPLICIT",
                                        "DANGEROUS_CONTENT",
                                    )
                                    .map { c ->
                                        buildJsonObject {
                                            put("category", "HARM_CATEGORY_$c")
                                            put("threshold", "BLOCK_NONE")
                                        }
                                    }
                            ),
                        )
                }
                KOBOLD_CPP ->
                    put("prompt", text ?: PromptPipeline.render(messages, p.instructTemplateId))
                else -> {
                    if (type == OLLAMA) {
                        put("options", params)
                        if (s.enableThinking) put("think", true)
                        if (text != null) put("raw", true)
                    }
                    if (text != null) put("prompt", text) else put("messages", chat(messages))
                }
            }
        }
        fun strip(o: JsonObject): JsonObject =
            JsonObject(
                o.filterKeys { it !in p.disabledParameters }
                    .mapValues { (k, v) ->
                        if (k in listOf("options", "generationConfig") && v is JsonObject) strip(v)
                        else v
                    }
            )
        val extraObj =
            if (p.extraBodyJson.isBlank()) JsonObject(emptyMap())
            else
                p.extraBodyJson.safeObj()
                    ?: throw ProviderException(
                        AppError.InvalidFormat("附加请求体 JSON 格式无效，请检查模型配置")
                    )
        // 先剔除自动禁用的默认采样参数，再深合并用户显式填写的 extraBodyJson，避免覆盖用户手写配置
        return merge(strip(base), extraObj)
    }

    private fun parse(o: JsonObject, parser: ThinkTagStreamParser): List<StreamEvent> = buildList {
        fun content(s: String) {
            if (s.isNotEmpty()) addAll(parser.feed(s))
        }
        fun thought(s: String) {
            if (s.isNotEmpty()) add(StreamEvent.ThinkingDelta(s))
        }
        val errElem = o["error"]
        val hasRealError =
            when (errElem) {
                null,
                is JsonNull -> false
                is JsonPrimitive -> {
                    val v = errElem.contentOrNull?.trim().orEmpty()
                    v.isNotEmpty() && !v.equals("false", ignoreCase = true) && v != "0"
                }
                else -> true
            }
        if (hasRealError) {
            val detail = sanitizeDetail(o.toString()) ?: "StreamError"
            throw ProviderException(AppError.Unknown(null, detail))
        }
        when (type) {
            CLAUDE -> {
                val d = o.mapAt("delta")
                thought(d.str("thinking"))
                content(d.str("text"))
                o.listAt("content").forEach { item ->
                    val block = item as? JsonObject ?: return@forEach
                    thought(block.str("thinking"))
                    content(block.str("text"))
                }
            }
            GEMINI ->
                (o.listAt("candidates").firstOrNull() as? JsonObject)
                    ?.mapAt("content")
                    ?.listAt("parts")
                    ?.forEach { item ->
                        val part = item as? JsonObject ?: return@forEach
                        if (part.bool("thought")) thought(part.str("text"))
                        else content(part.str("text"))
                    }
            OLLAMA -> {
                val m = o.mapAt("message")
                thought(m.str("thinking").ifEmpty { o.str("thinking") })
                content(m.str("content").ifEmpty { o.str("response") })
            }
            KOBOLD_CPP ->
                content(
                    o.str("token").ifEmpty {
                        (o.listAt("results").firstOrNull() as? JsonObject)?.str("text").orEmpty()
                    }
                )
            else -> {
                val choice = o.listAt("choices").firstOrNull() as? JsonObject
                if (choice != null) {
                    val d =
                        choice
                            .mapAt("delta")
                            .ifEmpty { choice.mapAt("message") }
                            .let { JsonObject(it) }
                    thought(d.str("reasoning_content").ifEmpty { d.str("reasoning") })
                    content(d.str("content").ifEmpty { choice.str("text") })
                }
            }
        }
        val usage =
            when (type) {
                GEMINI -> o.mapAt("usageMetadata")
                OLLAMA -> o
                else ->
                    o.mapAt("usage")
                        .ifEmpty { o.mapAt("message").mapAt("usage") }
                        .let { JsonObject(it) }
            }
        fun count(vararg keys: String) = keys.firstNotNullOfOrNull { usage.str(it).toIntOrNull() }
        val a = count("prompt_tokens", "input_tokens", "promptTokenCount", "prompt_eval_count")
        val b = count("completion_tokens", "output_tokens", "candidatesTokenCount", "eval_count")
        if (a != null || b != null) add(StreamEvent.Usage(a, b))
    }

    private fun extractFinishReason(o: JsonObject): String? =
        (o.listAt("choices").firstOrNull() as? JsonObject)?.str("finish_reason")?.ifEmpty { null }
            ?: o.str("done_reason").ifEmpty { null }
            ?: o.mapAt("delta").str("stop_reason").ifEmpty { null }
            ?: o.mapAt("message").str("stop_reason").ifEmpty { null }
            ?: (o.listAt("candidates").firstOrNull() as? JsonObject)
                ?.str("finishReason")
                ?.ifEmpty { null }
            ?: o.mapAt("promptFeedback").str("blockReason").ifEmpty { null }

    override fun streamGenerate(
        profile: ConnectionProfile,
        apiKey: String?,
        prompt: AssembledPrompt,
        settings: GenerationSettings,
    ): Flow<StreamEvent> =
        channelFlow {
                val p = profile
                val call =
                    call(
                        p,
                        apiKey,
                        endpoint(p, list = false, stream = settings.stream),
                        payload(p, prompt, settings),
                    )
                val cancel =
                    launch(Dispatchers.Default, start = CoroutineStart.UNDISPATCHED) {
                        try {
                            awaitCancellation()
                        } finally {
                            call.cancel()
                        }
                    }
                try {
                    call.execute().use { r ->
                        check(r)
                        val body = r.body ?: throw ProviderException(AppError.InvalidFormat("服务端响应为空"))
                        val src = body.source()
                        val parser = ThinkTagStreamParser()
                        var received = false
                        var idleTimeoutApplied = false
                        var reason: String? = null
                        val frames =
                            if (settings.stream) SseParser.frames(src)
                            else sequenceOf(readBoundedUtf8(src, 16L * 1024 * 1024))
                        for (frame in frames) {
                            ensureActive()
                            if (frame.trim() == "[DONE]") break
                            if (frame.isBlank()) continue
                            val o = frame.safeObj() ?: continue
                            reason = extractFinishReason(o) ?: reason
                            for (e in parse(o, parser)) {
                                if (e !is StreamEvent.Usage) {
                                    received = true
                                    if (!idleTimeoutApplied) {
                                        idleTimeoutApplied = true
                                        src.timeout()
                                            .timeout(
                                                p.streamIdleTimeoutSec.coerceAtLeast(1).toLong(),
                                                SECONDS,
                                            )
                                    }
                                }
                                send(e)
                            }
                        }
                        for (e in parser.finish()) {
                            send(e)
                            received = true
                        }
                        if (!received) {
                            val hint =
                                if (reason != null) "未收到模型正文（终止原因：$reason）。"
                                else "未收到模型正文，请检查接口和模型。"
                            throw ProviderException(AppError.InvalidFormat(hint))
                        }
                        send(StreamEvent.Done(reason))
                    }
                } finally {
                    cancel.cancel()
                }
            }
            .catch { err ->
                if (err is CancellationException) throw err
                emit(StreamEvent.Error(err.asAppError(profile)))
            }
            .flowOn(Dispatchers.IO)
}

class OpenAICompat : HttpProvider(OPENAI_COMPAT)

class Claude : HttpProvider(CLAUDE)

class Gemini : HttpProvider(GEMINI)

class Ollama : HttpProvider(OLLAMA)

class KoboldCpp : HttpProvider(KOBOLD_CPP)

class TextGenWebUI : HttpProvider(TEXT_GEN_WEBUI)

val providers =
    listOf(OpenAICompat(), Claude(), Gemini(), Ollama(), KoboldCpp(), TextGenWebUI()).associateBy {
        it.type
    }
