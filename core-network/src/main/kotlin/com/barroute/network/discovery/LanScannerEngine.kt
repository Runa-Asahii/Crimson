package com.barroute.network.discovery

import com.barroute.engine.model.CompletionMode
import com.barroute.engine.model.ConnectionProfile
import com.barroute.engine.model.ImageProviderProfile
import com.barroute.engine.model.ImageProviderType
import com.barroute.engine.model.ProviderType
import com.barroute.engine.model.listAt
import com.barroute.engine.model.newId
import com.barroute.engine.model.now
import com.barroute.engine.model.safeObj
import com.barroute.engine.model.str
import com.barroute.network.security.PrivateNetworkSecurityInterceptor
import com.barroute.network.security.safeClient
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.TimeUnit.MILLISECONDS
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import okhttp3.Request

data class LanNode(val profile: ConnectionProfile, val models: List<String>)

data class LanScanProgress(val finished: Int, val total: Int, val found: LanNode? = null)

object LanScannerEngine {
    private val client by lazy {
        safeClient().newBuilder().callTimeout(1500, MILLISECONDS).build()
    }

    private fun subnetHosts(self: String, prefix: Int): List<String>? {
        val parts = self.trim().split('.')
        if (
            parts.size != 4 ||
                parts.any { it.toIntOrNull() !in 0..255 || it.toInt().toString() != it }
        ) {
            return null
        }
        if (!PrivateNetworkSecurityInterceptor.local(self) || parts[0] == "127") return null
        val size = 1 shl (32 - prefix.coerceIn(24, 32))
        val first = parts[3].toInt() / size * size
        val basePrefix = "${parts[0]}.${parts[1]}.${parts[2]}"
        return (first + 1 until first + size - 1)
            .map { "$basePrefix.$it" }
            .filterNot { it == self }
    }

    private fun isPortOpen(host: String, port: Int): Boolean =
        runCatching { Socket().use { it.connect(InetSocketAddress(host, port), 350) } }.isSuccess

    private fun probe(base: String, port: Int, path: String): LanNode? =
        runCatching {
                val startNs = System.nanoTime()
                client.newCall(Request.Builder().url(base + path).build()).execute().use { r ->
                    if (!r.isSuccessful) return null
                    val raw = r.peekBody(1_048_576).string()
                    val o = raw.safeObj() ?: return null
                    val (type, models) =
                        when (path) {
                            "/api/tags" ->
                                ProviderType.OLLAMA to
                                    o.listAt("models").mapNotNull {
                                        (it as? JsonObject)?.str("name")
                                    }
                            "/api/v1/model" -> ProviderType.KOBOLD_CPP to listOf(o.str("result"))
                            else ->
                                ProviderType.OPENAI_COMPAT to
                                    o.listAt("data").mapNotNull {
                                        (it as? JsonObject)?.str("id")
                                    }
                        }
                    val validEmpty =
                        (path == "/api/tags" && o["models"] is JsonArray) ||
                            (path == "/v1/models" && o["data"] is JsonArray)
                    if (models.none { it.isNotBlank() } && !validEmpty) return null
                    val fingerprint = raw + " " + r.header("Server").orEmpty()
                    val label =
                        when (type) {
                            ProviderType.OLLAMA -> "Ollama"
                            ProviderType.KOBOLD_CPP -> "KoboldCpp"
                            else ->
                                listOf("llama.cpp", "Strata", "LM Studio", "vLLM", "TabbyAPI")
                                    .firstOrNull { fingerprint.contains(it, true) }
                                    ?: when (port) {
                                        8080 -> "llama.cpp / Strata"
                                        1234 -> "LM Studio"
                                        8000 -> "vLLM"
                                        5000 -> "TabbyAPI"
                                        else -> "OpenAI 兼容"
                                    }
                        }
                    val latencyMs = ((System.nanoTime() - startNs) / 1_000_000L).toInt().coerceAtLeast(1)
                    val ts = now()
                    LanNode(
                        ConnectionProfile(
                            newId(),
                            label,
                            type,
                            base + if (path == "/v1/models") "/v1" else "",
                            modelId = models.firstOrNull { it.isNotBlank() }.orEmpty(),
                            completionMode =
                                if (type == ProviderType.KOBOLD_CPP) CompletionMode.TEXT_INSTRUCT
                                else CompletionMode.CHAT,
                            lastLatencyMs = latencyMs,
                            isDefault = true,
                            createdAt = ts,
                            updatedAt = ts,
                        ),
                        models.filter(String::isNotBlank),
                    )
                }
            }
            .getOrNull()

    fun scan(self: String, prefix: Int, extra: List<Int>): Flow<LanScanProgress> = channelFlow {
        val hosts = requireNotNull(subnetHosts(self, prefix)) { "无效的局域网 IPv4 地址：$self" }
        val ports =
            (listOf(8080, 11434, 1234, 5001, 5000, 8000, 3000) + extra.filter { it in 1..65535 })
                .distinct()
        val done = AtomicInteger()
        val limit = Semaphore(64)
        val total = hosts.size * ports.size
        send(LanScanProgress(0, total))
        hosts.forEach { host ->
            ports.forEach { port ->
                launch(Dispatchers.IO) {
                    limit.withPermit {
                        ensureActive()
                        val node =
                            if (!isPortOpen(host, port)) null
                            else
                                coroutineScope {
                                    listOf("/api/tags", "/api/v1/model", "/v1/models")
                                        .map { path ->
                                            async { probe("http://$host:$port", port, path) }
                                        }
                                        .awaitAll()
                                        .firstOrNull { it != null }
                                }
                        send(LanScanProgress(done.incrementAndGet(), total, node))
                    }
                }
            }
        }
    }

    fun scanImageServers(self: String, prefix: Int): Flow<ImageProviderProfile> = channelFlow {
        val hosts = subnetHosts(self, prefix) ?: return@channelFlow
        val limit = Semaphore(64)
        hosts.forEach { host ->
            listOf(7860, 8188).forEach { port ->
                launch(Dispatchers.IO) {
                    limit.withPermit {
                        ensureActive()
                        if (!isPortOpen(host, port)) return@withPermit
                        val base = "http://$host:$port"
                        if (port == 7860) {
                            val ok =
                                runCatching {
                                        client
                                            .newCall(
                                                Request.Builder()
                                                    .url("$base/sdapi/v1/sd-models")
                                                    .build()
                                            )
                                            .execute()
                                            .use { r ->
                                                r.isSuccessful &&
                                                    r.peekBody(65536)
                                                        .string()
                                                        .trimStart()
                                                        .startsWith("[")
                                            }
                                    }
                                    .getOrDefault(false)
                            if (ok) {
                                send(
                                    ImageProviderProfile(
                                        newId(),
                                        "局域网 SD WebUI ($host)",
                                        ImageProviderType.SD_WEBUI,
                                        base,
                                    )
                                )
                            }
                        } else {
                            val ok =
                                runCatching {
                                        client
                                            .newCall(
                                                Request.Builder().url("$base/system_stats").build()
                                            )
                                            .execute()
                                            .use { r ->
                                                r.isSuccessful &&
                                                    r.peekBody(65536)
                                                        .string()
                                                        .safeObj()
                                                        ?.containsKey("system") == true
                                            }
                                    }
                                    .getOrDefault(false)
                            if (ok) {
                                send(
                                    ImageProviderProfile(
                                        newId(),
                                        "局域网 ComfyUI ($host)",
                                        ImageProviderType.COMFY_UI,
                                        base,
                                    )
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
