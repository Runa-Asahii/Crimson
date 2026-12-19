package com.barroute.network.extensions

import com.barroute.engine.model.AppError
import com.barroute.engine.model.TtsConfig
import com.barroute.network.provider.ProviderException
import com.barroute.network.security.safeClient
import java.io.ByteArrayOutputStream
import java.util.concurrent.TimeUnit.SECONDS
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

private const val MAX_TTS_AUDIO_BYTES = 25L * 1024 * 1024

/** OpenAI 兼容 `/v1/audio/speech` TTS 语音合成客户端（默认禁用重定向防止鉴权头泄漏，严格限制响应体积）。 */
object OpenAiTtsClient {
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()
    private val client by lazy {
        safeClient()
            .newBuilder()
            .followRedirects(false)
            .followSslRedirects(false)
            .connectTimeout(15, SECONDS)
            .readTimeout(60, SECONDS)
            .build()
    }

    suspend fun synthesize(
        config: TtsConfig,
        apiKey: String?,
        text: String,
    ): Result<ByteArray> =
        withContext(Dispatchers.IO) {
            runCatching {
                    val base = config.openAiBaseUrl.trim().trimEnd('/')
                    require(base.startsWith("http://", true) || base.startsWith("https://", true)) {
                        "TTS 接口地址必须以 http:// 或 https:// 开头"
                    }
                    val endpoint =
                        if (base.endsWith("/audio/speech")) base else "$base/audio/speech"
                    val body = buildJsonObject {
                        put("model", config.openAiModel.ifBlank { "tts-1" })
                        put("input", text.take(4096))
                        put("voice", config.openAiVoice.ifBlank { "alloy" })
                        put("response_format", "mp3")
                        put("speed", config.speechRate.toDouble().coerceIn(0.25, 4.0))
                    }
                    val builder =
                        Request.Builder()
                            .url(endpoint)
                            .post(body.toString().toRequestBody(jsonMedia))
                    val trimmedKey = apiKey?.trim().orEmpty()
                    if (trimmedKey.isNotEmpty()) {
                        builder.header("Authorization", "Bearer $trimmedKey")
                    }
                    val call = client.newCall(builder.build())
                    val cancelWatch =
                        launch(
                            Dispatchers.Default,
                            start = CoroutineStart.UNDISPATCHED,
                        ) {
                            try {
                                awaitCancellation()
                            } finally {
                                call.cancel()
                            }
                        }
                    try {
                        call.execute().use { r ->
                            if (!r.isSuccessful) {
                                throw ProviderException(
                                    AppError.Unknown(r.code, "TTS 语音接口返回 HTTP ${r.code}")
                                )
                            }
                            val stream =
                                r.body?.byteStream()
                                    ?: throw ProviderException(AppError.InvalidFormat("TTS 未返回音频数据"))
                            val out = ByteArrayOutputStream()
                            val buf = ByteArray(16384)
                            var total = 0L
                            stream.use { ins ->
                                while (true) {
                                    val n = ins.read(buf)
                                    if (n < 0) break
                                    total += n
                                    require(total <= MAX_TTS_AUDIO_BYTES) { "TTS 返回音频超过 25MB 上限" }
                                    out.write(buf, 0, n)
                                }
                            }
                            out.toByteArray()
                        }
                    } finally {
                        cancelWatch.cancel()
                    }
                }
                .onFailure {
                    coroutineContext.ensureActive()
                    if (it is CancellationException) throw it
                }
        }
}
