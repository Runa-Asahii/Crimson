package com.barroute.app.feature.studio

import android.graphics.BitmapFactory
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.barroute.app.Ui
import com.barroute.app.designsystem.Action
import com.barroute.app.designsystem.Caption
import com.barroute.app.designsystem.CompactPill
import com.barroute.app.designsystem.Field
import com.barroute.app.designsystem.FlowPills
import com.barroute.app.designsystem.Glass
import com.barroute.app.designsystem.Item
import com.barroute.app.designsystem.Label
import com.barroute.app.designsystem.Numeric
import com.barroute.app.designsystem.Page
import com.barroute.app.designsystem.Pick
import com.barroute.app.designsystem.Portrait
import com.barroute.app.designsystem.Sheet
import com.barroute.app.designsystem.coverStyleNames
import com.barroute.app.designsystem.ink
import com.barroute.app.designsystem.shape
import com.barroute.app.navigation.Route.ImageProfiles
import com.barroute.app.readFile
import com.barroute.app.service.ask
import com.barroute.engine.model.CharacterCard
import com.barroute.engine.model.ImageProviderProfile
import com.barroute.engine.model.ImageProviderType
import com.barroute.engine.model.newId
import com.barroute.engine.model.now
import com.barroute.network.discovery.LanScannerEngine
import com.barroute.network.image.ImageGenRequest
import com.barroute.network.image.ImageGeneratorEngine
import com.barroute.network.provider.ProviderException
import java.net.Inet4Address
import java.net.URI
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val stylePresets =
    listOf(
        "日系厚涂" to "anime illustration, painterly shading, cinematic lighting, high detail, atmospheric",
        "暗夜赛博" to "cyberpunk anime art, neon reflections, midnight rain, moody dark aesthetic, detailed",
        "唯美古风" to "chinese fantasy ink-wash anime style, flowing silk, moonlight, ethereal glow, delicate",
        "轻小说插画" to "light novel cover illustration, expressive eyes, dramatic backlight, rich colors",
        "电影写实" to "cinematic portrait photography, dramatic rim lighting, shallow depth of field, moody film grain",
    )

private val ratios =
    listOf(
        Triple("立绘 3:4", 768, 1024),
        Triple("聊天背景 9:16", 768, 1344),
        Triple("方图 1:1", 1024, 1024),
    )

private val imageProfileTemplates =
    listOf(
        ImageProviderProfile(
            "tpl_siliconflow",
            "硅基流动 FLUX",
            ImageProviderType.OPENAI_IMAGES,
            "https://api.siliconflow.cn/v1",
            modelId = "black-forest-labs/FLUX.1-schnell",
        ),
        ImageProviderProfile(
            "tpl_openai_img",
            "OpenAI 生图兼容",
            ImageProviderType.OPENAI_IMAGES,
            "https://api.openai.com/v1",
            modelId = "gpt-image-1",
        ),
        ImageProviderProfile(
            "tpl_sd_webui",
            "局域网 SD WebUI / Forge",
            ImageProviderType.SD_WEBUI,
            "http://192.168.1.x:7860",
        ),
        ImageProviderProfile(
            "tpl_comfyui",
            "局域网 ComfyUI",
            ImageProviderType.COMFY_UI,
            "http://192.168.1.x:8188",
            modelId = "v1-5-pruned-emaonly.safetensors",
        ),
    )

@Composable
fun Ui.ImageForgeSheet(
    card: CharacterCard,
    sceneHint: String = "",
    onDismiss: () -> Unit,
) {
    var mode by remember { mutableStateOf("AI") } // "AI" or "COVER"
    val chatProfile = l.profile()
    val reusable = ImageGeneratorEngine.canReuseChatProfile(chatProfile)
    val availableProfiles =
        remember(pref.imageProfiles, pref.enablePublicFlux, reusable, chatProfile?.id) {
            buildList {
                if (reusable && chatProfile != null)
                    add(
                        ImageProviderProfile(
                            "__reuse__",
                            "复用 ${chatProfile.name}",
                            ImageProviderType.AUTO_REUSE_CHAT,
                            chatProfile.baseUrl,
                            modelId = ImageGeneratorEngine.reusedModelHint(chatProfile),
                        )
                    )
                if (pref.enablePublicFlux)
                    add(
                        ImageProviderProfile(
                            "__public_flux__",
                            "免 Key 公共 Flux",
                            ImageProviderType.PUBLIC_FLUX,
                        )
                    )
                addAll(pref.imageProfiles)
            }
        }
    var selectedId by remember(availableProfiles) {
        mutableStateOf(availableProfiles.firstOrNull()?.id.orEmpty())
    }
    val chosen = availableProfiles.find { it.id == selectedId } ?: availableProfiles.firstOrNull()
    var styleIdx by remember { mutableIntStateOf(0) }
    var ratioIdx by remember { mutableIntStateOf(if (sceneHint.isNotBlank()) 1 else 0) }
    var prompt by remember(card.id, sceneHint) {
        mutableStateOf(
            if (sceneHint.isNotBlank()) sceneHint
            else
                buildString {
                    append(card.name)
                    if (card.tags.isNotEmpty()) append(", ", card.tags.joinToString(", "))
                    if (card.description.isNotBlank())
                        append(", ", card.description.take(120).replace('\n', ' '))
                }
        )
    }
    var drafting by remember { mutableStateOf(false) }
    var generating by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf("") }
    var generatedBytes by remember { mutableStateOf<ByteArray?>(null) }
    val previewBitmap by
        produceState<ImageBitmap?>(initialValue = null, generatedBytes) {
            value =
                generatedBytes?.let { b ->
                    withContext(Dispatchers.Default) {
                        runCatching {
                                val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                                BitmapFactory.decodeByteArray(b, 0, b.size, opts)
                                var sample = 1
                                while (maxOf(opts.outWidth, opts.outHeight) / sample > 1280) {
                                    sample *= 2
                                }
                                opts.inJustDecodeBounds = false
                                opts.inSampleSize = sample
                                BitmapFactory.decodeByteArray(b, 0, b.size, opts)?.asImageBitmap()
                            }
                            .getOrNull()
                    }
                }
        }
    val albumPick =
        readFile("image/*", successMessage = "已更新角色立绘") { bytes ->
            val path = repo.media(bytes)
            repo.update {
                cards.firstOrNull { it.id == card.id }?.let { fresh ->
                    put(fresh.copy(avatarPath = path, updatedAt = now()))
                } ?: this
            }
            withContext(Dispatchers.Main) { onDismiss() }
        }

    Sheet("形象与背景工坊", onDismiss) {
        FlowPills {
            CompactPill("✨ AI 生成", mode == "AI") { mode = "AI" }
            CompactPill("🎨 本地美学封面", mode == "COVER") { mode = "COVER" }
            CompactPill("🖼 从相册选立绘") { albumPick() }
        }
        if (mode == "COVER") {
            Caption("纯本地离线排版封面，无需任何接口。选择一种质感风格：")
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Portrait(
                    card.copy(avatarPath = null),
                    Modifier.width(96.dp).height(124.dp),
                )
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FlowPills {
                        coverStyleNames.forEachIndexed { idx, label ->
                            CompactPill(label, card.coverStyle == idx) {
                                update {
                                    cards.firstOrNull { it.id == card.id }?.let { fresh ->
                                        put(fresh.copy(coverStyle = idx, updatedAt = now()))
                                    } ?: this
                                }
                            }
                        }
                    }
                    if (card.avatarPath != null)
                        CompactPill("清除图片，改用美学封面") {
                            update {
                                cards.firstOrNull { it.id == card.id }?.let { fresh ->
                                    put(fresh.copy(avatarPath = null, updatedAt = now()))
                                } ?: this
                            }
                            toast("已切换为美学封面")
                        }
                }
            }
        } else {
            if (chosen == null) {
                Glass {
                    Label("尚未启用生图画笔")
                    Caption("你可以开启「外观 → 免 Key 公共 Flux 试玩」、接入 Gemini / 硅基流动等对话模型，或在进阶配置中连接电脑 SD WebUI / ComfyUI。")
                    CompactPill("配置生图接口") {
                        onDismiss()
                        go(ImageProfiles)
                    }
                }
            } else {
                Caption("画笔通道")
                FlowPills {
                    availableProfiles.forEach { ip ->
                        CompactPill(ip.name, ip.id == chosen.id) { selectedId = ip.id }
                    }
                    CompactPill("＋ 进阶接口") {
                        onDismiss()
                        go(ImageProfiles)
                    }
                }
                if (chosen.type == ImageProviderType.PUBLIC_FLUX)
                    Caption("提示：免 Key 公共 Flux 无需配置即可出图，但绘画提示词会经公网发送至第三方公共服务。")
                else if (chosen.type == ImageProviderType.AUTO_REUSE_CHAT)
                    Caption("自动复用你已填好的对话 API Key，默认模型：${chosen.modelId}")

                Caption("画风预设")
                FlowPills {
                    stylePresets.forEachIndexed { i, (label, _) ->
                        CompactPill(label, styleIdx == i) { styleIdx = i }
                    }
                }
                Caption("画幅")
                FlowPills {
                    ratios.forEachIndexed { i, (label, _, _) ->
                        CompactPill(label, ratioIdx == i) { ratioIdx = i }
                    }
                }
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Caption("绘画提示词（中英文皆可）")
                    if (chatProfile != null)
                        CompactPill(
                            if (drafting) "提词中…" else "✨ 让大模型自动写词",
                            icon = Icons.Rounded.AutoFixHigh,
                        ) {
                            if (drafting) return@CompactPill
                            drafting = true
                            errorMsg = ""
                            act {
                                try {
                                    val src =
                                        if (sceneHint.isNotBlank()) "剧情场景：$sceneHint"
                                        else
                                            "角色名：${card.name}\n人设：${card.description}\n性格：${card.personality}\n场景：${card.scenario}"
                                    val skillPrompt =
                                        "你是专业二次元/电影插画提示词师。请根据以下信息，写出一段 40-80 词的高质量英文绘画提示词（描述人物外貌、神态、服饰、光影与环境，不要出现文字水印），只输出英文提示词本身，不要任何解释。\n$src"
                                    val drafted =
                                        withContext(Dispatchers.IO) { repo.ask(chatProfile, skillPrompt) }
                                    prompt = drafted.trim().removeSurrounding("\"")
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (_: Exception) {
                                    errorMsg = "自动提词失败，可直接修改下方描述后生图"
                                } finally {
                                    drafting = false
                                }
                            }
                        }
                }
                Field("画面描述", prompt, 3) { prompt = it }
                if (errorMsg.isNotBlank()) Text(errorMsg, color = ink.primary, fontSize = 13.sp)
                Action(
                    if (generating) "正在绘制中，请稍候…" else "✨ 生成图像",
                    enabled = !generating && !drafting && prompt.isNotBlank(),
                ) {
                    generating = true
                    errorMsg = ""
                    val (_, w, h) = ratios[ratioIdx]
                    act {
                        try {
                            // 公共 Flux 对纯英文短提示词稳定性高得多；若用户写了中文且连了对话模型，自动静默翻译成精炼英文词
                            val hasCjk = prompt.any { it in '\u4e00'..'\u9fff' }
                            val effectivePrompt =
                                if (hasCjk && chosen.type == ImageProviderType.PUBLIC_FLUX && chatProfile != null) {
                                    try {
                                        withContext(Dispatchers.IO) {
                                            repo.ask(
                                                chatProfile,
                                                "Translate the following character/scene description into concise comma-separated English image generation tags (max 45 words, no quotes, no explanation): $prompt",
                                            )
                                        }
                                            .trim()
                                            .takeIf { it.isNotBlank() } ?: prompt.trim()
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (_: Exception) {
                                        prompt.trim()
                                    }
                                } else prompt.trim()
                            val fullPrompt = "$effectivePrompt, ${stylePresets[styleIdx].second}"
                            val imgKey =
                                withContext(Dispatchers.IO) { repo.crypto.decrypt(chosen.encryptedApiKey) }
                            val chatKey =
                                withContext(Dispatchers.IO) {
                                    chatProfile?.encryptedApiKey?.let { repo.crypto.decrypt(it) }
                                }
                            val res =
                                ImageGeneratorEngine.generate(
                                    chosen,
                                    imgKey,
                                    ImageGenRequest(fullPrompt, chosen.negativePrompt, w, h),
                                    chatProfile,
                                    chatKey,
                                )
                            res
                                .onSuccess { generatedBytes = it }
                                .onFailure { err ->
                                    val detail = (err as? ProviderException)?.error?.rawDetail
                                    errorMsg = detail ?: err.message ?: "生图失败，请切换画笔通道或稍后重试"
                                }
                        } finally {
                            generating = false
                        }
                    }
                }
                val bmp = previewBitmap
                val rawImg = generatedBytes
                if (bmp != null && rawImg != null) {
                    Image(
                        bmp,
                        "生成预览",
                        Modifier.fillMaxWidth()
                            .heightIn(max = 320.dp)
                            .clip(shape)
                            .border(0.8.dp, ink.stroke, shape),
                        contentScale = ContentScale.Fit,
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CompactPill("设为角色立绘", chosen = true, mod = Modifier.weight(1f)) {
                            act {
                                val path = withContext(Dispatchers.IO) { repo.media(rawImg) }
                                repo.update {
                                    cards.firstOrNull { it.id == card.id }?.let { fresh ->
                                        put(fresh.copy(avatarPath = path, updatedAt = now()))
                                    } ?: this
                                }
                                toast("已更新角色立绘")
                                onDismiss()
                            }
                        }
                        CompactPill("设为聊天背景", mod = Modifier.weight(1f)) {
                            act {
                                val path = withContext(Dispatchers.IO) { repo.media(rawImg) }
                                repo.update {
                                    cards.firstOrNull { it.id == card.id }?.let { fresh ->
                                        put(fresh.copy(chatBackgroundPath = path, updatedAt = now()))
                                    } ?: this
                                }
                                toast("已更新专属聊天背景")
                                onDismiss()
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun Ui.ImageProfileList() {
    var editing by remember { mutableStateOf<ImageProviderProfile?>(null) }
    var scanning by remember { mutableStateOf(false) }
    var found by remember { mutableStateOf<List<ImageProviderProfile>>(emptyList()) }

    LaunchedEffect(scanning) {
        if (!scanning) return@LaunchedEffect
        try {
            val cm = repo.context.getSystemService(ConnectivityManager::class.java)
            val net = cm.activeNetwork
            val addr = cm.getLinkProperties(net)?.linkAddresses?.find { it.address is Inet4Address }
            val host = addr?.address?.hostAddress
            if (
                host.isNullOrBlank() ||
                    cm.getNetworkCapabilities(net)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) !=
                        true
            ) {
                toast("请先连接与电脑相同的 Wi-Fi")
                return@LaunchedEffect
            }
            found = emptyList()
            LanScannerEngine.scanImageServers(host, addr.prefixLength).collect {
                found = found + it
            }
            toast("扫描完成，发现 ${found.size} 个本地生图服务")
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            toast("无法扫描，请确认已连接私有局域网 Wi-Fi")
        } finally {
            scanning = false
        }
    }

    Page("进阶生图接口") {
        Caption("普通用户无需配置此处（可直接复用对话 Key 或使用公共 Flux）。这里用于对接独立生图 API 或电脑局域网 SD WebUI / ComfyUI。")
        Action(if (scanning) "正在扫描局域网 :7860 / :8188…" else "扫描电脑本地生图服务", !scanning) {
            scanning = true
        }
        found.forEach { ip ->
            Glass {
                Item(ip.name, ip.baseUrl, Icons.Rounded.Wifi) {
                    preference {
                        it.copy(
                            imageProfiles =
                                it.imageProfiles.filterNot { existing -> existing.baseUrl == ip.baseUrl } + ip
                        )
                    }
                    toast("已添加 ${ip.name}")
                }
            }
        }
        if (pref.imageProfiles.isNotEmpty()) Label("已保存接口")
        pref.imageProfiles.forEach { ip ->
            Glass { Item(ip.name, "${ip.type.name} · ${ip.baseUrl}") { editing = ip } }
        }
        Label("从模板新建")
        imageProfileTemplates.forEach { tpl ->
            Item(tpl.name, tpl.baseUrl, Icons.Rounded.Add) { editing = tpl.copy(id = newId()) }
        }
    }

    editing?.let { initial ->
        key(initial.id) {
            var p by remember { mutableStateOf(initial) }
            var keyInput by remember { mutableStateOf("") }
            Sheet("编辑生图接口", { editing = null }) {
                Field("名称", p.name) { p = p.copy(name = it) }
                Pick(
                    "接口类型",
                    listOf(
                        ImageProviderType.OPENAI_IMAGES,
                        ImageProviderType.SD_WEBUI,
                        ImageProviderType.COMFY_UI,
                    ),
                    p.type,
                ) {
                    p = p.copy(type = it)
                }
                Field("服务地址 · Base URL", p.baseUrl) { p = p.copy(baseUrl = it) }
                Field(
                    if (p.encryptedApiKey == null) "API Key · 本地可留空" else "已有密钥 · 留空保留",
                    keyInput,
                    secret = true,
                ) {
                    keyInput = it
                }
                Field("模型名 / Checkpoint", p.modelId) { p = p.copy(modelId = it) }
                if (p.type == ImageProviderType.SD_WEBUI || p.type == ImageProviderType.COMFY_UI) {
                    Field("负向提示词", p.negativePrompt, 2) { p = p.copy(negativePrompt = it) }
                    Numeric("采样步数", p.steps, 4..80) { p = p.copy(steps = it) }
                }
                if (p.type == ImageProviderType.COMFY_UI)
                    Field("自定义 ComfyUI API Workflow JSON（留空用内置）", p.comfyWorkflowJson, 4) {
                        p = p.copy(comfyWorkflowJson = it)
                    }
                Action("保存接口", p.name.isNotBlank() && p.baseUrl.isNotBlank()) {
                    val trimmedUrl = p.baseUrl.trim().trimEnd('/')
                    val uri = runCatching { URI(trimmedUrl) }.getOrNull()
                    val host = uri?.host
                    if (
                        host.isNullOrBlank() ||
                            uri.scheme?.lowercase() !in listOf("http", "https") ||
                            uri.userInfo != null ||
                            host.endsWith(".x", ignoreCase = true)
                    ) {
                        toast("请输入有效的 HTTP(S) 服务地址，并将 x 替换为实际 IP")
                        return@Action
                    }
                    act {
                        val enc =
                            if (keyInput.isBlank()) p.encryptedApiKey
                            else withContext(Dispatchers.IO) { repo.crypto.encrypt(keyInput.trim()) }
                        val saved =
                            p.copy(
                                name = p.name.trim(),
                                baseUrl = trimmedUrl,
                                modelId = p.modelId.trim(),
                                encryptedApiKey = enc,
                            )
                        repo.prefs.change { st ->
                            st.copy(
                                imageProfiles =
                                    st.imageProfiles.filterNot { it.id == saved.id } + saved
                            )
                        }
                        editing = null
                        toast("已保存生图接口")
                    }
                }
                if (pref.imageProfiles.any { it.id == p.id })
                    TextButton({
                        preference { st ->
                            st.copy(imageProfiles = st.imageProfiles.filterNot { it.id == p.id })
                        }
                        editing = null
                    }) {
                        Text("删除接口")
                    }
            }
        }
    }
}
