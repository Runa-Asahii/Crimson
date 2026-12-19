package com.barroute.network.image

import com.barroute.engine.model.AppError
import com.barroute.engine.model.ConnectionProfile
import com.barroute.engine.model.ImageProviderProfile
import com.barroute.engine.model.ImageProviderType
import com.barroute.engine.model.ProviderType
import com.barroute.engine.model.listAt
import com.barroute.engine.model.mapAt
import com.barroute.engine.model.obj
import com.barroute.engine.model.str
import com.barroute.engine.model.strings
import com.barroute.network.provider.ProviderException
import com.barroute.network.security.PrivateNetworkSecurityInterceptor
import com.barroute.network.security.safeClient
import java.io.ByteArrayOutputStream
import java.net.URI
import java.net.URLEncoder
import java.util.Base64
import java.util.concurrent.TimeUnit.SECONDS
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response

data class ImageGenRequest(
    val prompt: String,
    val negativePrompt: String = "",
    val width: Int = 768,
    val height: Int = 1024,
    val seed: Long = -1L,
)

private const val MAX_IMAGE_BYTES = 25L * 1024 * 1024
private const val MAX_JSON_BYTES = 16L * 1024 * 1024

object ImageGeneratorEngine {
    /** 携带鉴权头的生图 API 客户端：严格禁用重定向，防止 API Key 在 302 跳转时泄露。 */
    private val authClient by lazy {
        safeClient()
            .newBuilder()
            .followRedirects(false)
            .followSslRedirects(false)
            .connectTimeout(15, SECONDS)
            .readTimeout(150, SECONDS)
            .writeTimeout(30, SECONDS)
            .build()
    }

    /** 公共无鉴权图片拉取客户端（关闭自动重定向，统一经 executePublicRedirects 逐跳校验公网 IP 防 302 SSRF）。 */
    private val publicClient by lazy {
        safeClient()
            .newBuilder()
            .followRedirects(false)
            .followSslRedirects(false)
            .connectTimeout(15, SECONDS)
            .readTimeout(150, SECONDS)
            .build()
    }

    private val redactSecretRe = Regex("""(?i)(bearer\s+|sk-|ant-|AIza)[a-zA-Z0-9._-]{6,}""")
    private val multiSpaceRe = Regex("""\s+""")
    private val newlineRe = Regex("""[\r\n]+""")
    private val comfyPlaceholderRe = Regex("""\{\{(prompt|negative|width|height|seed|checkpoint)\}\}""")
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()
    private val knownImageDomains =
        listOf(
            "siliconflow.cn",
            "siliconflow.com",
            "openai.com",
            "together.xyz",
            "together.ai",
            "fireworks.ai",
            "x.ai",
            "novita.ai",
        )

    private fun readBoundedBytes(r: Response, maxBytes: Long): ByteArray {
        val stream =
            r.body?.byteStream() ?: throw ProviderException(AppError.InvalidFormat("服务端未返回有效内容"))
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16384)
        var total = 0L
        stream.use { ins ->
            while (true) {
                val n = ins.read(buf)
                if (n < 0) break
                total += n
                require(total <= maxBytes) { "响应体积超过安全上限" }
                out.write(buf, 0, n)
            }
        }
        return out.toByteArray()
    }

    private fun sanitizeDetail(raw: String): String {
        val trimmed = raw.trim()
        val text =
            if (trimmed.startsWith("<")) "服务端返回网页错误页"
            else
                trimmed
                    .replace(redactSecretRe, "[已脱敏]")
                    .replace(multiSpaceRe, " ")
                    .take(180)
        return text.ifBlank { "未知生图错误" }
    }

    private fun hostMatchesDomain(host: String, domain: String): Boolean =
        host == domain || host.endsWith(".$domain")

    /** 仅对已知提供生图接口的云端服务开放零配置复用，避免误把请求发给本机纯文本 llama.cpp / Ollama / DeepSeek 报 404。 */
    fun canReuseChatProfile(p: ConnectionProfile?): Boolean {
        if (p == null || p.baseUrl.isBlank()) return false
        if (p.providerType == ProviderType.GEMINI) return true
        if (p.providerType != ProviderType.OPENAI_COMPAT) return false
        val host =
            runCatching { URI(p.baseUrl.trim()).host.orEmpty().lowercase() }.getOrDefault("")
        if (host.isBlank() || PrivateNetworkSecurityInterceptor.local(host)) return false
        return knownImageDomains.any { hostMatchesDomain(host, it) }
    }

    fun reusedModelHint(p: ConnectionProfile): String {
        val host = runCatching { URI(p.baseUrl.trim()).host.orEmpty().lowercase() }.getOrDefault("")
        return when {
            p.providerType == ProviderType.GEMINI -> "gemini-2.0-flash-exp-image-generation"
            hostMatchesDomain(host, "siliconflow.cn") || hostMatchesDomain(host, "siliconflow.com") ->
                "black-forest-labs/FLUX.1-schnell"
            hostMatchesDomain(host, "openai.com") -> "gpt-image-1"
            else -> "flux"
        }
    }

    fun publicFluxUrl(req: ImageGenRequest, model: String = "flux"): String {
        val seed = if (req.seed >= 0) req.seed else (100000..9999999).random().toLong()
        val safePrompt =
            req.prompt
                .replace(newlineRe, ", ")
                .replace('/', ' ')
                .trim()
                .take(360)
        val encoded = URLEncoder.encode(safePrompt, "UTF-8").replace("+", "%20")
        return "https://image.pollinations.ai/prompt/$encoded?width=${req.width}&height=${req.height}&model=$model&nologo=true&seed=$seed"
    }

    suspend fun generate(
        profile: ImageProviderProfile,
        apiKey: String?,
        req: ImageGenRequest,
        chatFallback: ConnectionProfile? = null,
        chatApiKey: String? = null,
    ): Result<ByteArray> =
        withContext(Dispatchers.IO) {
            runCatching {
                    when (profile.type) {
                        ImageProviderType.PUBLIC_FLUX -> fetchPublicFlux(req)
                        ImageProviderType.AUTO_REUSE_CHAT -> {
                            val chat =
                                chatFallback
                                    ?: throw ProviderException(
                                        AppError.InvalidFormat(
                                            "未找到可复用的对话配置档，请切换公共 Flux 或添加生图配置"
                                        )
                                    )
                            if (chat.providerType == ProviderType.GEMINI)
                                generateGemini(
                                    chat,
                                    chatApiKey,
                                    profile.modelId.ifBlank { reusedModelHint(chat) },
                                    req,
                                )
                            else
                                generateOpenAiImages(
                                    chat.baseUrl,
                                    chatApiKey,
                                    profile.modelId.ifBlank { reusedModelHint(chat) },
                                    req,
                                    chat.allowInsecurePublicHttp,
                                )
                        }
                        ImageProviderType.OPENAI_IMAGES ->
                            generateOpenAiImages(
                                profile.baseUrl,
                                apiKey,
                                profile.modelId.ifBlank { "black-forest-labs/FLUX.1-schnell" },
                                req,
                                profile.allowInsecurePublicHttp,
                            )
                        ImageProviderType.SD_WEBUI -> generateSdWebUi(profile, apiKey, req)
                        ImageProviderType.COMFY_UI -> generateComfyUi(profile, apiKey, req)
                    }
                }
                .onFailure { if (it is CancellationException) throw it }
        }

    private fun tagProfile(url: String, allowHttp: Boolean) =
        ConnectionProfile(
            "img",
            "img",
            ProviderType.OPENAI_COMPAT,
            url,
            allowInsecurePublicHttp = allowHttp,
            createdAt = 0,
            updatedAt = 0,
        )

    private suspend fun fetchPublicFlux(req: ImageGenRequest): ByteArray {
        val attempts =
            listOf(
                "flux" to req,
                "flux" to req.copy(width = 768, height = 1024),
                "turbo" to req.copy(width = 768, height = 1024),
            )
        var lastCode = 0
        for ((idx, pair) in attempts.withIndex()) {
            currentCoroutineContext().ensureActive()
            val (model, r0) = pair
            val url = publicFluxUrl(r0, model)
            val request =
                Request.Builder()
                    .url(url)
                    .header("User-Agent", "Mozilla/5.0 (Linux; Android 15) Crimson/1.3")
                    .header("Accept", "image/*")
                    .build()
            val result =
                runCatching {
                        PrivateNetworkSecurityInterceptor.executePublicRedirects(publicClient, request).use { r ->
                            lastCode = r.code
                            val ctype = r.header("Content-Type").orEmpty()
                            if (r.isSuccessful && (ctype.startsWith("image/") || ctype.isBlank())) {
                                val bytes = readBoundedBytes(r, MAX_IMAGE_BYTES)
                                if (bytes.size > 1024) return@use bytes
                            }
                            null
                        }
                    }
                    .onFailure { if (it is CancellationException) throw it }
                    .getOrNull()
            if (result != null) return result
            if (idx < attempts.lastIndex) delay(1200)
        }
        throw ProviderException(
            AppError.Unknown(
                lastCode.takeIf { it > 0 },
                "免 Key 公共 Flux 通道当前拥堵（HTTP $lastCode），建议先点「✨ 让大模型自动写词」转英文后重试，或在进阶接口配置硅基流动/本地 SD。",
            )
        )
    }

    private fun generateOpenAiImages(
        baseUrl: String,
        apiKey: String?,
        model: String,
        req: ImageGenRequest,
        allowHttp: Boolean,
    ): ByteArray {
        val base = baseUrl.trim().trimEnd('/')
        val endpoint =
            if (base.endsWith("/images/generations")) base else "$base/images/generations"
        val apiHost = runCatching { URI(endpoint).host.orEmpty().lowercase() }.getOrDefault("")
        val isSilicon =
            hostMatchesDomain(apiHost, "siliconflow.cn") ||
                hostMatchesDomain(apiHost, "siliconflow.com")
        val lowerModel = model.lowercase()
        val isGptImage = lowerModel.startsWith("gpt-image-")
        val isDalle3 = lowerModel == "dall-e-3"
        val size =
            when {
                req.width == req.height -> "1024x1024"
                isGptImage -> if (req.width < req.height) "1024x1536" else "1536x1024"
                isDalle3 -> if (req.width < req.height) "1024x1792" else "1792x1024"
                else -> if (req.width < req.height) "768x1024" else "1024x768"
            }
        val body = buildJsonObject {
            put("model", model)
            put("prompt", req.prompt)
            if (isSilicon) {
                put("image_size", size)
                put("batch_size", 1)
            } else {
                put("n", 1)
                put("size", size)
                if (!isGptImage) put("response_format", "b64_json")
            }
        }
        val builder =
            Request.Builder()
                .url(endpoint)
                .tag(ConnectionProfile::class.java, tagProfile(endpoint, allowHttp))
                .post(body.toString().toRequestBody(jsonMedia))
        val trimmedKey = apiKey?.trim().orEmpty()
        if (trimmedKey.isNotEmpty()) {
            if (!trimmedKey.all { it.code in 0x21..0x7E }) {
                throw ProviderException(AppError.InvalidFormat("生图 API Key 包含非法字符"))
            }
            builder.header("Authorization", "Bearer $trimmedKey")
        }
        return authClient.newCall(builder.build()).execute().use { r ->
            if (!r.isSuccessful)
                throw ProviderException(
                    AppError.Unknown(r.code, sanitizeDetail(r.peekBody(4096).string()))
                )
            val root = readBoundedBytes(r, MAX_JSON_BYTES).decodeToString().obj()
            val item =
                (root.listAt("data").firstOrNull() as? JsonObject)
                    ?: (root.listAt("images").firstOrNull() as? JsonObject)
                    ?: throw ProviderException(AppError.InvalidFormat("生图接口未返回图像字段"))
            val b64 = item.str("b64_json")
            if (b64.isNotBlank()) Base64.getMimeDecoder().decode(b64)
            else {
                val imgUrl = item.str("url")
                require(imgUrl.startsWith("https://", true) || imgUrl.startsWith("http://", true)) {
                    "未返回图像 URL 或 Base64"
                }
                val baseUri = runCatching { URI(baseUrl.trim()) }.getOrNull()
                val sameLanOrigin =
                    if (
                        baseUri != null &&
                            !baseUri.host.isNullOrBlank() &&
                            PrivateNetworkSecurityInterceptor.local(baseUri.host)
                    ) {
                        val port =
                            if (baseUri.port > 0) baseUri.port
                            else if (baseUri.scheme.equals("https", true)) 443 else 80
                        Triple(baseUri.scheme.lowercase(), baseUri.host.lowercase(), port)
                    } else null
                val imgReq =
                    Request.Builder()
                        .url(imgUrl)
                        .tag(ConnectionProfile::class.java, tagProfile(imgUrl, allowHttp))
                        .build()
                PrivateNetworkSecurityInterceptor.executePublicRedirects(
                        publicClient,
                        imgReq,
                        allowSameLanOrigin = sameLanOrigin,
                    )
                    .use { dl ->
                        if (!dl.isSuccessful)
                            throw ProviderException(AppError.Unknown(dl.code, "下载生成图像失败"))
                        readBoundedBytes(dl, MAX_IMAGE_BYTES)
                    }
            }
        }
    }

    private fun generateGemini(
        chat: ConnectionProfile,
        apiKey: String?,
        model: String,
        req: ImageGenRequest,
    ): ByteArray {
        val base = chat.baseUrl.trim().trimEnd('/')
        val prefix = if (base.endsWith("/v1beta")) base else "$base/v1beta"
        val endpoint = "$prefix/models/${model.trim().removePrefix("models/")}:generateContent"
        val body = buildJsonObject {
            put(
                "contents",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put("role", "user")
                            put(
                                "parts",
                                buildJsonArray {
                                    add(
                                        buildJsonObject {
                                            put(
                                                "text",
                                                "Generate an illustration with aspect ratio ${req.width}:${req.height}. ${req.prompt}",
                                            )
                                        }
                                    )
                                },
                            )
                        }
                    )
                },
            )
            put(
                "generationConfig",
                buildJsonObject {
                    put("responseModalities", buildJsonArray { add("TEXT"); add("IMAGE") })
                },
            )
        }
        val builder =
            Request.Builder()
                .url(endpoint)
                .tag(ConnectionProfile::class.java, chat)
                .post(body.toString().toRequestBody(jsonMedia))
        val trimmedKey = apiKey?.trim().orEmpty()
        if (trimmedKey.isNotEmpty()) {
            if (!trimmedKey.all { it.code in 0x21..0x7E }) {
                throw ProviderException(AppError.InvalidFormat("Gemini API Key 包含非法字符"))
            }
            builder.header("x-goog-api-key", trimmedKey)
        }
        return authClient.newCall(builder.build()).execute().use { r ->
            if (!r.isSuccessful)
                throw ProviderException(
                    AppError.Unknown(r.code, sanitizeDetail(r.peekBody(4096).string()))
                )
            val root = readBoundedBytes(r, MAX_JSON_BYTES).decodeToString().obj()
            val parts =
                (root.listAt("candidates").firstOrNull() as? JsonObject)
                    ?.mapAt("content")
                    ?.listAt("parts")
                    .orEmpty()
            val data =
                parts.firstNotNullOfOrNull { p ->
                    val partObj = p as? JsonObject ?: return@firstNotNullOfOrNull null
                    val inline =
                        partObj.mapAt("inlineData").ifEmpty { partObj.mapAt("inline_data") }
                    JsonObject(inline).str("data").takeIf { it.isNotBlank() }
                }
                    ?: throw ProviderException(
                        AppError.InvalidFormat("Gemini 模型未返回图像内容，请确认所选模型支持生图")
                    )
            Base64.getMimeDecoder().decode(data)
        }
    }

    private fun generateSdWebUi(
        profile: ImageProviderProfile,
        apiKey: String?,
        req: ImageGenRequest,
    ): ByteArray {
        val base = profile.baseUrl.trim().trimEnd('/')
        val endpoint = "$base/sdapi/v1/txt2img"
        val body = buildJsonObject {
            put("prompt", req.prompt)
            put("negative_prompt", req.negativePrompt.ifBlank { profile.negativePrompt })
            put("width", req.width)
            put("height", req.height)
            put("steps", profile.steps.coerceIn(4, 80))
            put("cfg_scale", profile.cfgScale)
            if (req.seed >= 0) put("seed", req.seed)
            if (profile.modelId.isNotBlank()) {
                put(
                    "override_settings",
                    buildJsonObject { put("sd_model_checkpoint", profile.modelId.trim()) },
                )
            }
        }
        val builder =
            Request.Builder()
                .url(endpoint)
                .tag(
                    ConnectionProfile::class.java,
                    tagProfile(endpoint, profile.allowInsecurePublicHttp),
                )
                .post(body.toString().toRequestBody(jsonMedia))
        val trimmedKey = apiKey?.trim().orEmpty()
        if (trimmedKey.isNotEmpty()) {
            if (!trimmedKey.all { it.code in 0x21..0x7E }) {
                throw ProviderException(AppError.InvalidFormat("生图 API Key 包含非法字符"))
            }
            builder.header("Authorization", "Bearer $trimmedKey")
        }
        return authClient.newCall(builder.build()).execute().use { r ->
            if (!r.isSuccessful)
                throw ProviderException(
                    AppError.Unknown(r.code, sanitizeDetail(r.peekBody(4096).string()))
                )
            val b64 =
                readBoundedBytes(r, MAX_JSON_BYTES)
                    .decodeToString()
                    .obj()
                    .strings("images")
                    .firstOrNull()
                    ?.substringAfter("base64,")
                    .orEmpty()
            require(b64.isNotBlank()) { "SD WebUI 未返回图像" }
            Base64.getMimeDecoder().decode(b64)
        }
    }

    private fun jsonEscapeInner(s: String): String =
        JsonPrimitive(s).toString().removeSurrounding("\"")

    private suspend fun generateComfyUi(
        profile: ImageProviderProfile,
        apiKey: String?,
        req: ImageGenRequest,
    ): ByteArray {
        val base = profile.baseUrl.trim().trimEnd('/')
        val seed = if (req.seed >= 0) req.seed else (1L..999_999_999L).random()
        val workflowTemplate =
            profile.comfyWorkflowJson.trim().ifBlank { defaultComfyWorkflow(profile.modelId) }
        val escPrompt = jsonEscapeInner(req.prompt)
        val escNeg = jsonEscapeInner(req.negativePrompt.ifBlank { profile.negativePrompt })
        val escCkpt = jsonEscapeInner(profile.modelId.trim().ifEmpty { "v1-5-pruned-emaonly.safetensors" })
        val rendered =
            comfyPlaceholderRe.replace(workflowTemplate) { m ->
                when (m.groupValues[1]) {
                    "prompt" -> escPrompt
                    "negative" -> escNeg
                    "width" -> req.width.toString()
                    "height" -> req.height.toString()
                    "seed" -> seed.toString()
                    "checkpoint" -> escCkpt
                    else -> m.value
                }
            }
        val payload = buildJsonObject { put("prompt", rendered.obj()) }
        val tag = tagProfile(base, profile.allowInsecurePublicHttp)
        val trimmedKey = apiKey?.trim().orEmpty()
        if (trimmedKey.isNotEmpty() && !trimmedKey.all { it.code in 0x21..0x7E }) {
            throw ProviderException(AppError.InvalidFormat("ComfyUI API Key 包含非法字符"))
        }
        fun Request.Builder.withAuth(): Request.Builder = apply {
            if (trimmedKey.isNotEmpty()) header("Authorization", "Bearer $trimmedKey")
        }
        val submit =
            Request.Builder()
                .url("$base/prompt")
                .tag(ConnectionProfile::class.java, tag)
                .withAuth()
                .post(payload.toString().toRequestBody(jsonMedia))
                .build()
        val promptId =
            authClient.newCall(submit).execute().use { r ->
                if (!r.isSuccessful)
                    throw ProviderException(
                        AppError.Unknown(r.code, sanitizeDetail(r.peekBody(4096).string()))
                    )
                readBoundedBytes(r, MAX_JSON_BYTES).decodeToString().obj().str("prompt_id")
            }
        require(promptId.isNotBlank()) { "ComfyUI 未返回 prompt_id" }
        val encodedPromptId = URLEncoder.encode(promptId, "UTF-8")
        var filename = ""
        var subfolder = ""
        var fileType = "output"
        for (attempt in 0 until 90) {
            currentCoroutineContext().ensureActive()
            delay(1000)
            val poll =
                Request.Builder()
                    .url("$base/history/$encodedPromptId")
                    .tag(ConnectionProfile::class.java, tag)
                    .withAuth()
                    .build()
            authClient.newCall(poll).execute().use { r ->
                if (r.code == 401 || r.code == 403 || r.code == 404) {
                    throw ProviderException(AppError.Unknown(r.code, "ComfyUI 轮询失败（HTTP ${r.code}）"))
                }
                if (r.isSuccessful) {
                    val entry =
                        readBoundedBytes(r, MAX_JSON_BYTES)
                            .decodeToString()
                            .obj()
                            .mapAt(promptId)
                    val statusStr = entry.mapAt("status").str("status_str")
                    if (statusStr.equals("error", ignoreCase = true)) {
                        throw ProviderException(
                            AppError.InvalidFormat("ComfyUI 工作流执行出错，请检查模型名与节点参数")
                        )
                    }
                    val outputs = entry.mapAt("outputs")
                    val img =
                        outputs.values.firstNotNullOfOrNull { node ->
                            (node as? JsonObject)?.listAt("images")?.firstOrNull() as? JsonObject
                        }
                    if (img != null) {
                        filename = img.str("filename")
                        subfolder = img.str("subfolder")
                        fileType = img.str("type", "output")
                    }
                }
            }
            if (filename.isNotBlank()) break
        }
        require(filename.isNotBlank()) { "ComfyUI 生图超时，请检查工作流或模型名称" }
        val viewUrl =
            "$base/view?filename=${URLEncoder.encode(filename, "UTF-8")}&subfolder=${URLEncoder.encode(subfolder, "UTF-8")}&type=${URLEncoder.encode(fileType, "UTF-8")}"
        return authClient
            .newCall(
                Request.Builder()
                    .url(viewUrl)
                    .tag(ConnectionProfile::class.java, tag)
                    .withAuth()
                    .build()
            )
            .execute()
            .use { r ->
                if (!r.isSuccessful)
                    throw ProviderException(AppError.Unknown(r.code, "获取 ComfyUI 图像失败"))
                readBoundedBytes(r, MAX_IMAGE_BYTES)
            }
    }

    fun defaultComfyWorkflow(checkpoint: String): String {
        val ckptJson =
            JsonPrimitive(checkpoint.ifBlank { "v1-5-pruned-emaonly.safetensors" }).toString()
        return """
        {
          "3": {"class_type": "KSampler", "inputs": {"seed": {{seed}}, "steps": 20, "cfg": 7, "sampler_name": "euler_ancestral", "scheduler": "normal", "denoise": 1, "model": ["4", 0], "positive": ["6", 0], "negative": ["7", 0], "latent_image": ["5", 0]}},
          "4": {"class_type": "CheckpointLoaderSimple", "inputs": {"ckpt_name": $ckptJson}},
          "5": {"class_type": "EmptyLatentImage", "inputs": {"width": {{width}}, "height": {{height}}, "batch_size": 1}},
          "6": {"class_type": "CLIPTextEncode", "inputs": {"text": "{{prompt}}", "clip": ["4", 1]}},
          "7": {"class_type": "CLIPTextEncode", "inputs": {"text": "{{negative}}", "clip": ["4", 1]}},
          "8": {"class_type": "VAEDecode", "inputs": {"samples": ["3", 0], "vae": ["4", 2]}},
          "9": {"class_type": "SaveImage", "inputs": {"filename_prefix": "Crimson", "images": ["8", 0]}}
        }
        """.trimIndent()
    }
}
