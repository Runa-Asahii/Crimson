package com.barroute.app.feature.studio

import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import com.barroute.app.Ui
import com.barroute.app.designsystem.Action
import com.barroute.app.designsystem.Caption
import com.barroute.app.designsystem.Chip
import com.barroute.app.designsystem.Field
import com.barroute.app.designsystem.FlowPills
import com.barroute.app.designsystem.Glass
import com.barroute.app.designsystem.Item
import com.barroute.app.designsystem.Label
import com.barroute.app.designsystem.Numeric
import com.barroute.app.designsystem.Page
import com.barroute.app.designsystem.Pick
import com.barroute.app.designsystem.Sheet
import com.barroute.app.designsystem.Strip
import com.barroute.app.designsystem.Toggle
import com.barroute.app.designsystem.ink
import com.barroute.app.designsystem.tags
import com.barroute.app.navigation.Route.CopilotHub
import com.barroute.app.navigation.Route.LanScanner
import com.barroute.data.repository.activate
import com.barroute.data.seed.Seeds
import com.barroute.engine.copilot.ConnectionDoctor
import com.barroute.engine.model.AppError
import com.barroute.engine.model.CompletionMode
import com.barroute.engine.model.ConnectionProfile
import com.barroute.engine.model.ProviderType
import com.barroute.engine.model.decode
import com.barroute.engine.model.encode
import com.barroute.engine.model.newId
import com.barroute.engine.model.now
import com.barroute.engine.model.obj
import com.barroute.engine.pipeline.PromptPipeline
import com.barroute.network.discovery.LanNode
import com.barroute.network.discovery.LanScannerEngine
import com.barroute.network.provider.asAppError
import com.barroute.network.provider.providers
import com.barroute.network.security.PrivateNetworkSecurityInterceptor
import java.net.Inet4Address
import java.net.URI
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun Ui.Scan() {
    var extra by remember { mutableStateOf("") }
    var nodes by remember { mutableStateOf(listOf<LanNode>()) }
    var progress by remember { mutableFloatStateOf(0f) }
    var status by remember { mutableStateOf("仅扫描当前 Wi-Fi 所在的私有网段。") }
    var scanning by remember { mutableStateOf(false) }
    LaunchedEffect(scanning) {
        if (!scanning) return@LaunchedEffect
        try {
            val cm = repo.context.getSystemService(ConnectivityManager::class.java)
            val network = cm.activeNetwork
            val address =
                cm.getLinkProperties(network)?.linkAddresses?.find { it.address is Inet4Address }
            val host = address?.address?.hostAddress
            if (
                host.isNullOrBlank() ||
                    cm.getNetworkCapabilities(network)
                        ?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) != true
            ) {
                status = "请先连接电脑所在的 Wi-Fi。"
                return@LaunchedEffect
            }
            nodes = emptyList()
            progress = 0f
            LanScannerEngine.scan(
                    host,
                    address.prefixLength,
                    extra.tags().mapNotNull { it.toIntOrNull() },
                )
                .collect { step ->
                    step.found?.let { nodes = nodes + it }
                    progress =
                        maxOf(progress, step.finished.toFloat() / step.total.coerceAtLeast(1))
                    status = "正在查找本地模型   ${(progress*100).toInt()}%"
                }
            status = "扫描完成，发现 ${nodes.size} 个模型服务。"
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            status = "无法扫描。请确认已连接私有 Wi-Fi。"
        } finally {
            scanning = false
        }
    }
    Page("局域网扫描") {
        Caption("请只在你有权限的网络上使用。探测 Ollama、KoboldCpp 和 OpenAI 兼容模型接口。")
        Field("附加端口 · 用逗号分隔", extra) { extra = it }
        Action(if (scanning) "停止扫描" else "扫描电脑本地模型") { scanning = !scanning }
        if (scanning)
            LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
        Caption(status)
        nodes.forEach { n ->
            Glass {
                Label(n.profile.name)
                Caption(n.profile.baseUrl + "   ·   ${n.profile.lastLatencyMs} ms")
                n.models.forEach { model ->
                    Chip(model) {
                        act {
                            repo.update { activate(n.profile.copy(modelId = model)) }
                            back()
                        }
                    }
                }
                Action("连接并设为默认") {
                    act {
                        repo.update { activate(n.profile) }
                        back()
                    }
                }
            }
        }
        Item("连线医生", "没有找到电脑？") { go(CopilotHub("连线医生")) }
    }
}

fun summary(e: AppError): String =
    when (e) {
        is AppError.AuthFailed -> e.httpCode.toString()
        is AppError.EndpointNotFound -> "404"
        is AppError.UnsupportedParameter -> "400 " + e.badParam.orEmpty()
        is AppError.Unknown ->
            listOfNotNull(e.httpCode?.toString(), e.rawDetail?.takeIf { it.isNotBlank() })
                .joinToString(": ")
                .ifBlank { "Unknown" }
        else ->
            if (e is AppError.NetworkUnreachable) e.rawDetail.orEmpty() else e.javaClass.simpleName
    }

@Composable
fun Ui.Doctor(
    error: AppError,
    p: ConnectionProfile,
    onRaiseTokens: (() -> Unit)? = null,
    onDisableThinking: (() -> Unit)? = null,
    nextTokenTarget: Int = 4096,
    fix: (ConnectionProfile) -> Unit,
) {
    val s = summary(error)
    val thinkingOnly = error.userMessage.contains("思考过程")
    val d =
        ConnectionDoctor.diagnose(
            s,
            runCatching { PrivateNetworkSecurityInterceptor.local(URI(p.baseUrl).host) }
                .getOrDefault(false),
        )
    val clip = LocalClipboardManager.current
    Glass {
        Label("连线医生")
        Text(error.userMessage, color = ink.accent)
        error.rawDetail?.takeIf { it.isNotBlank() }?.let { Caption("服务端返回：$it") }
        if (thinkingOnly) {
            Caption("当前模型的思考过程占满了回复长度（max_tokens）。可一键调大回复长度或关闭思考后重试：")
            FlowPills {
                onRaiseTokens?.let { raise ->
                    Chip("调大回复长度至 $nextTokenTarget 并重试", true) { raise() }
                }
                onDisableThinking?.let { off ->
                    Chip("关闭思考并重试") { off() }
                }
            }
        } else {
            Caption(d.reason)
            if (d.command.isNotEmpty())
                Chip("复制 " + d.command) { clip.setText(AnnotatedString(d.command)) }
            if (
                p.providerType == ProviderType.OPENAI_COMPAT &&
                    d.fix == "v1" &&
                    !p.baseUrl.trimEnd('/').endsWith("/v1")
            )
                Chip("补全 /v1 并重试") { fix(p.copy(baseUrl = p.baseUrl.trimEnd('/') + "/v1")) }
            if (error is AppError.UnsupportedParameter)
                error.badParam?.let { k ->
                    Chip("停用 $k 并重试") { fix(p.copy(disabledParameters = p.disabledParameters + k)) }
                }
            Chip("交给 AI 分析脱敏错误") { go(CopilotHub("连线医生", s)) }
        }
    }
}

@Composable
fun Ui.ConnectionList() {
    var profile by remember { mutableStateOf<ConnectionProfile?>(null) }
    Page("模型配置档") {
        Glass { Item("扫描电脑本地模型", "同一 Wi-Fi 下自动发现", Icons.Rounded.Wifi) { go(LanScanner) } }
        if (l.profiles.isNotEmpty()) Label("已保存")
        l.profiles
            .sortedByDescending { it.isDefault }
            .forEach { p ->
                Glass {
                    Item(
                        (if (p.isDefault) "★ " else "") + p.name,
                        p.modelId + "   " + (p.lastLatencyMs?.let { "$it ms" } ?: ""),
                    ) {
                        profile = p
                    }
                }
            }
        Label("从模板新建")
        Seeds.templates.forEach { p ->
            Item(p.name, p.baseUrl, Icons.Rounded.Add) {
                profile = p.copy(id = newId(), isDefault = l.profiles.isEmpty())
            }
        }
        Item("连线医生") { go(CopilotHub("连线医生")) }
    }
    profile?.let { v -> key(v.id) { ConnectionEditor(v) { profile = null } } }
}

@Composable
fun Ui.ConnectionEditor(initial: ConnectionProfile, dismiss: () -> Unit) {
    var p by remember { mutableStateOf(initial) }
    var key by remember { mutableStateOf("") }
    var clear by remember { mutableStateOf(false) }
    var headers by remember { mutableStateOf(encode(initial.extraHeaders)) }
    var models by remember { mutableStateOf(listOf<String>()) }
    var error by remember { mutableStateOf<AppError?>(null) }
    var busy by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf("") }
    fun applyConfig(save: Boolean) {
        val uri = runCatching { URI(p.baseUrl.trim()) }.getOrNull()
        val host = uri?.host
        if (
            host.isNullOrBlank() ||
                uri.scheme?.lowercase() !in listOf("https", "http") ||
                uri.userInfo != null ||
                host.endsWith(".x", ignoreCase = true)
        ) {
            note = "请输入有效的 HTTP(S) 地址，并将 x 替换为实际地址。"
            return
        }
        val h =
            runCatching {
                    p.extraBodyJson.obj()
                    decode<Map<String, String>>(headers)
                }
                .getOrNull()
        if (h == null) {
            note = "请求头和附加请求体都需要 JSON 对象。"
            return
        }
        busy = true
        error = null
        note = ""
        act {
            try {
                val q =
                    withContext(Dispatchers.IO) {
                        p.copy(
                            name = p.name.trim(),
                            modelId = p.modelId.trim(),
                            extraHeaders = h,
                            baseUrl = p.baseUrl.trim().trimEnd('/'),
                            updatedAt = now(),
                            encryptedApiKey =
                                when {
                                    clear -> null
                                    key.isBlank() -> p.encryptedApiKey
                                    else -> repo.crypto.encrypt(key.trim())
                                },
                        )
                    }
                if (save) {
                    repo.update { activate(q) }
                    dismiss()
                } else {
                    val provider = providers.getValue(q.providerType)
                    val start = now()
                    val secret =
                        withContext(Dispatchers.IO) { repo.crypto.decrypt(q.encryptedApiKey) }
                    val result = provider.listModels(q, secret)
                    result
                        .onSuccess { list ->
                            models = list
                            p =
                                q.copy(
                                    modelId = q.modelId.ifBlank { list.firstOrNull().orEmpty() },
                                    lastLatencyMs = (now() - start).toInt(),
                                )
                            note = "连接成功 · ${p.lastLatencyMs} ms · ${list.size} 个模型"
                            provider.calibrate(q, secret)
                        }
                        .onFailure { error = it.asAppError(q) }
                }
            } finally {
                busy = false
            }
        }
    }
    Sheet("编辑配置档", dismiss) {
        Field("名称", p.name) { p = p.copy(name = it) }
        Pick("协议", ProviderType.entries, p.providerType) {
            p =
                p.copy(
                    providerType = it,
                    completionMode =
                        if (it == ProviderType.KOBOLD_CPP) CompletionMode.TEXT_INSTRUCT
                        else CompletionMode.CHAT,
                )
        }
        Field("服务地址 · Base URL", p.baseUrl) { p = p.copy(baseUrl = it) }
        Field(
            if (p.encryptedApiKey == null) "API Key · 本地可留空" else "已有密钥 · 留空保留",
            key,
            secret = true,
        ) {
            key = it
            clear = false
        }
        if (p.encryptedApiKey != null) Toggle("移除已存密钥", clear) { clear = it }
        Field("模型 ID", p.modelId) { p = p.copy(modelId = it) }
        Strip { models.forEach { m -> Chip(m, m == p.modelId) { p = p.copy(modelId = m) } } }
        OutlinedButton({ applyConfig(false) }, enabled = !busy) {
            Text(if (busy) "正在连接…" else "测试连接并获取模型")
        }
        if (note.isNotBlank()) Text(note)
        error?.let {
            Doctor(it, p) { q ->
                p = q
                applyConfig(false)
            }
        }
        Toggle("默认对话配置", p.isDefault) { p = p.copy(isDefault = it) }
        Toggle("默认 AI 助手配置", p.isCopilotDefault) { p = p.copy(isCopilotDefault = it) }
        var showAdvanced by remember { mutableStateOf(pref.expert) }
        Toggle("展开高级连接选项（Text Instruct / 超时 / 请求头与请求体）", showAdvanced) { showAdvanced = it }
        if (showAdvanced) {
            if (p.providerType != ProviderType.KOBOLD_CPP)
                Pick("生成方式", CompletionMode.entries, p.completionMode) {
                    p = p.copy(completionMode = it)
                }
            if (p.completionMode == CompletionMode.TEXT_INSTRUCT)
                Pick("Instruct 模板", PromptPipeline.templates, p.instructTemplateId) {
                    p = p.copy(instructTemplateId = it)
                }
            if (p.providerType == ProviderType.GEMINI)
                Toggle("Gemini · BLOCK_NONE", p.geminiSafetyOff) { p = p.copy(geminiSafetyOff = it) }
            Toggle("允许公网明文 HTTP（密钥可能泄露）", p.allowInsecurePublicHttp) {
                p = p.copy(allowInsecurePublicHttp = it)
            }
            if (p.providerType == ProviderType.OPENAI_COMPAT)
                Toggle("启用本地扩展采样器", p.localExtensions) { p = p.copy(localExtensions = it) }
            if (p.disabledParameters.isNotEmpty())
                FlowPills {
                    p.disabledParameters.forEach { k ->
                        Chip("恢复 $k") { p = p.copy(disabledParameters = p.disabledParameters - k) }
                    }
                }
            Numeric("连接超时 · 秒", p.connectTimeoutSec, 1..600) { p = p.copy(connectTimeoutSec = it) }
            Numeric("首字超时 · 秒", p.firstTokenTimeoutSec, 1..3600) {
                p = p.copy(firstTokenTimeoutSec = it)
            }
            Numeric("流空闲超时 · 秒", p.streamIdleTimeoutSec, 1..3600) {
                p = p.copy(streamIdleTimeoutSec = it)
            }
            Field("附加请求头 · JSON", headers, 2) { headers = it }
            Field("附加请求体 · JSON", p.extraBodyJson, 3) { p = p.copy(extraBodyJson = it) }
        }
        Action("保存配置档", !busy && p.name.isNotBlank()) { applyConfig(true) }
        if (l.profiles.any { it.id == p.id })
            TextButton({
                update {
                    var remaining = without(p)
                    if (p.isDefault && remaining.profiles.none { it.isDefault } && remaining.profiles.isNotEmpty()) {
                        remaining = remaining.put(remaining.profiles.first().copy(isDefault = true))
                    }
                    if (p.isCopilotDefault && remaining.profiles.none { it.isCopilotDefault } && remaining.profiles.isNotEmpty()) {
                        remaining = remaining.put(remaining.profiles.first().copy(isCopilotDefault = true))
                    }
                    remaining
                }
                dismiss()
            }) {
                Text("删除配置档")
            }
    }
}
