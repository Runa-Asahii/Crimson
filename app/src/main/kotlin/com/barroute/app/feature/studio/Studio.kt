package com.barroute.app.feature.studio

import android.graphics.Typeface
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.material.icons.rounded.SystemUpdate
import com.barroute.app.service.AppUpdateEntryPoint
import com.barroute.app.service.UpdatePhase
import dagger.hilt.android.EntryPointAccessors
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.barroute.app.Ui
import com.barroute.app.designsystem.Action
import com.barroute.app.designsystem.Caption
import com.barroute.app.designsystem.Chip
import com.barroute.app.designsystem.CompactPill
import com.barroute.app.designsystem.Confirm
import com.barroute.app.designsystem.Field
import com.barroute.app.designsystem.FlowPills
import com.barroute.app.designsystem.Glass
import com.barroute.app.designsystem.IconKey
import com.barroute.app.designsystem.Item
import com.barroute.app.designsystem.Label
import com.barroute.app.designsystem.Numeric
import com.barroute.app.designsystem.Page
import com.barroute.app.designsystem.Pick
import com.barroute.app.designsystem.Sheet
import com.barroute.app.designsystem.Strip
import com.barroute.app.designsystem.Toggle
import com.barroute.app.designsystem.ink
import com.barroute.app.designsystem.shape
import com.barroute.app.designsystem.themeNames
import com.barroute.app.designsystem.themes
import com.barroute.app.feature.chat.ChatBackdropCanvas
import com.barroute.app.feature.chat.backdropPresetNames
import com.barroute.app.navigation.Route.Appearance
import com.barroute.app.navigation.Route.BackupAndTrash
import com.barroute.app.navigation.Route.Connections
import com.barroute.app.navigation.Route.CopilotHub
import com.barroute.app.navigation.Route.Extensions
import com.barroute.app.navigation.Route.ImageProfiles
import com.barroute.app.navigation.Route.Lorebooks
import com.barroute.app.navigation.Route.Personas
import com.barroute.app.navigation.Route.Presets
import com.barroute.app.navigation.Route.QuickReplies
import com.barroute.app.navigation.Route.RegexScripts
import com.barroute.app.readFile
import com.barroute.app.writer
import com.barroute.data.repository.purge
import com.barroute.engine.model.CharacterCard
import com.barroute.engine.model.ChatSession
import com.barroute.engine.model.Persona
import com.barroute.engine.model.QuickReply
import com.barroute.engine.model.newId
import com.barroute.engine.model.now
import java.io.File
import java.text.DateFormat
import java.util.Date
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun Ui.Studio() {
    Column(Modifier.fillMaxSize().background(ink.bg)) {
        Row(
            Modifier.fillMaxWidth().height(46.dp).padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "Crimson",
                fontFamily = FontFamily.Serif,
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                color = ink.text,
            )
            Text(
                "  ·  工坊",
                Modifier.weight(1f),
                fontSize = 13.sp,
                color = ink.muted,
            )
            CompactPill(
                if (pref.expert) "详情展开" else "清爽视图",
                chosen = pref.expert,
                icon = if (pref.expert) Icons.Rounded.Verified else Icons.Rounded.Tune,
            ) {
                val next = !pref.expert
                preference { it.copy(expert = next) }
                toast(
                    if (next) "已切为详情展开：显示消息 Token/耗时，并默认展开高级参数"
                    else "已切为清爽视图：隐藏消息 Token 角标，高级参数默认折叠"
                )
            }
        }
        HorizontalDivider(thickness = 0.5.dp, color = ink.stroke)
        Column(
            Modifier.weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Glass(
                Modifier.background(
                        Brush.linearGradient(
                            listOf(ink.primary.copy(alpha = .14f), Color.Transparent)
                        )
                    )
                    .clickable { go(CopilotHub()) }
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(20.dp), tint = ink.primary)
                    Label("AI 调校助手")
                }
                Caption("用自然语言排查连接、生成角色卡或微调文风。")
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listOf("连线医生" to "连线医生", "AI 捏卡" to "捏卡", "文风调优" to "文风调优").forEach {
                        (label, routeTool) ->
                        CompactPill(label, mod = Modifier.weight(1f)) { go(CopilotHub(routeTool)) }
                    }
                }
            }

            AppUpdateSection()

            // 全部酒馆核心引擎永远常驻可见，绝不为了极简削减或藏死任何功能
            Caption("酒馆核心引擎（完整兼容 ST）")
            Glass {
                Item(
                    "扩展中心（安装 Git 扩展 · 全功能扩展）",
                    "${pref.installedExtensions.count { it.enabled }} 个第三方扩展 · 总结 / 向量 / 翻译 / 多模态 / TTS",
                    Icons.Rounded.Extension,
                ) {
                    go(Extensions)
                }
                Item("模型配置档", l.profile()?.name ?: "添加 API 或扫描局域网", Icons.Rounded.Hub) {
                    go(Connections)
                }
                Item(
                    "提示词预设",
                    "${l.preset().name} · ${l.presets.size} 套（支持导入导出 ST JSON）",
                    Icons.Rounded.Layers,
                ) {
                    go(Presets)
                }
                Item(
                    "世界书（Lorebook）",
                    "${l.books.size} 本 · ${l.books.count { it.isGlobal }} 本全局生效",
                    Icons.Rounded.AutoStories,
                ) {
                    go(Lorebooks)
                }
                Item(
                    "正则脚本（含重/轻前端）",
                    "${l.scripts.size} 条 · ${l.scripts.count { !it.disabled }} 条启用",
                    Icons.Rounded.Code,
                ) {
                    go(RegexScripts)
                }
            }

            Caption("角色、指令与生图")
            Glass {
                Item("我的人设（Persona）", l.persona().name, Icons.Rounded.AccountCircle) {
                    go(Personas)
                }
                Item("快捷指令（Quick Reply）", "${l.replies.size} 条 · 支持 /斜杠命令与宏", Icons.Rounded.Bolt) {
                    go(QuickReplies)
                }
                Item(
                    "AI 生图接口配置",
                    if (pref.imageProfiles.isEmpty()) "默认复用对话 API / 局域网 SD WebUI / ComfyUI"
                    else "${pref.imageProfiles.size} 个独立生图配置",
                    Icons.Rounded.Image,
                ) {
                    go(ImageProfiles)
                }
            }

            Caption("界面美化与数据")
            Glass {
                Item(
                    "美化、壁纸、排版与重前端",
                    "${themeNames.getOrElse(pref.theme) { themeNames.first() }} · ${"%.1f".format(pref.fontSize)}sp",
                    Icons.Rounded.Palette,
                ) {
                    go(Appearance)
                }
                Item(
                    "双端同 Wi-Fi 同步（Windows / Android）",
                    if (pref.syncServerEnabled) "监听中 · 端口 ${pref.syncPort}" else "未开启 · 点击配对或手动同步",
                    Icons.Rounded.Sync,
                ) {
                    go(com.barroute.app.navigation.Route.LanSync)
                }
                Item("备份、导入与回收站", icon = Icons.Rounded.Inventory2) { go(BackupAndTrash) }
                Toggle("默认展开高阶采样器与消息 Token 角标", pref.expert) { v ->
                    preference { it.copy(expert = v) }
                }
                Caption("所有酒馆功能始终可用；该开关仅决定进入编辑器/对话设置时是否自动展开 19 项底层采样参数及消息耗材统计。")
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
fun Ui.People() {
    var edit by remember { mutableStateOf<Persona?>(null) }
    Page(
        "我的人设",
        actions = {
            IconKey(Icons.Rounded.Add, "新增") { edit = Persona(newId(), "", updatedAt = now()) }
        },
    ) {
        l.personas.forEach { p ->
            Glass {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    p.avatarPath?.let { path ->
                        AsyncImage(
                            File(path),
                            p.name,
                            Modifier.size(54.dp).clip(CircleShape),
                            contentScale = ContentScale.Crop,
                        )
                    }
                    Item((if (p.isDefault) "★ " else "") + p.name, p.description) { edit = p }
                }
            }
        }
    }
    edit?.let { p ->
        val image =
            readFile("image/*", successMessage = "已更新人设头像") { b ->
                val f = repo.media(b)
                withContext(Dispatchers.Main) { edit = edit?.copy(avatarPath = f) }
            }
        Sheet("编辑人设", { edit = null }) {
            Field("名称", p.name) { edit = p.copy(name = it) }
            Field("人设描述", p.description, 4) { edit = p.copy(description = it) }
            Chip(if (p.avatarPath == null) "选择头像" else "更换头像", click = image)
            Toggle("默认人设", p.isDefault) { edit = p.copy(isDefault = it) }
            Action("保存", p.name.isNotBlank()) {
                val trimmed = p.copy(name = p.name.trim(), updatedAt = now())
                update {
                    copy(
                            personas =
                                personas.map { if (trimmed.isDefault) it.copy(isDefault = false) else it }
                        )
                        .put(trimmed)
                }
                edit = null
            }
            if (l.personas.size > 1)
                TextButton({
                    update {
                        val remaining = without(p)
                        if (p.isDefault && remaining.personas.none { it.isDefault } && remaining.personas.isNotEmpty()) {
                            remaining.put(remaining.personas.first().copy(isDefault = true))
                        } else {
                            remaining
                        }
                    }
                    edit = null
                }) {
                    Text("删除人设")
                }
        }
    }
}

@Composable
fun Ui.Replies() {
    var edit by remember { mutableStateOf<QuickReply?>(null) }
    Page(
        "快捷指令",
        actions = {
            IconKey(Icons.Rounded.Add, "新增") {
                edit = QuickReply(newId(), "", "", order = l.replies.size)
            }
        },
    ) {
        Caption("输入框上方显示的快捷操作，支持 {{char}}、{{user}}、聊天变量以及 /send /setvar /roll 等酒馆斜杠命令。")
        Caption("一键添加内置约束指令（默认填入输入框，可随时改为直接发送）")
        com.barroute.app.designsystem.FlowPills {
            com.barroute.engine.model.BuiltinDirectives.all.forEach { d ->
                val exists = l.replies.any { it.label == d.label }
                Chip(if (exists) "✓ ${d.label}" else "＋ ${d.label}", exists) {
                    if (exists) {
                        toast("已添加「${d.label}」快捷指令")
                    } else {
                        save(
                            QuickReply(
                                id = newId(),
                                label = d.label,
                                promptText = d.content,
                                order = l.replies.size,
                                autoSend = false,
                            )
                        )
                        toast("已添加「${d.label}」到快捷指令栏")
                    }
                }
            }
        }
        l.replies
            .sortedBy { it.order }
            .forEach { p -> Glass { Item(p.label, p.promptText) { edit = p } } }
    }
    edit?.let { p ->
        Sheet("快捷指令", { edit = null }) {
            Field("按钮名称", p.label) { edit = p.copy(label = it) }
            Field("内容（支持宏或 /斜杠命令）", p.promptText, 3) { edit = p.copy(promptText = it) }
            Numeric("排序", p.order) { edit = p.copy(order = it) }
            Toggle("直接发送 / 执行", p.autoSend) { edit = p.copy(autoSend = it) }
            Action("保存", p.label.isNotBlank() && p.promptText.isNotBlank()) {
                save(p.copy(label = p.label.trim()))
                edit = null
            }
            TextButton({
                update { without(p) }
                edit = null
            }) {
                Text("删除指令")
            }
        }
    }
}

@Composable
fun Ui.AppearanceScreen() {
    val picker = readFile(successMessage = "已应用自定义字体") { b ->
        val f = repo.media(b, true)
        repo.prefs.change { it.copy(fontPath = f) }
    }
    val bgPicker = readFile("image/*", successMessage = "已设为全局背景图") { b ->
        val f = repo.media(b)
        repo.prefs.change { it.copy(globalBgPath = f) }
    }
    Page("美化、排版与沉浸设置") {
        Label("配色主题")
        themeNames.forEachIndexed { i, title ->
            val c = themes[i]
            Row(
                Modifier.fillMaxWidth()
                    .clip(shape)
                    .background(c.surface)
                    .clickable { preference { it.copy(theme = i) } }
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(title, Modifier.weight(1f), color = c.text)
                listOf(c.primary, c.accent, c.dialogue, c.thought).forEach {
                    Box(Modifier.padding(end = 4.dp).size(18.dp).clip(CircleShape).background(it))
                }
                if (pref.theme == i) Icon(Icons.Rounded.Check, null, tint = c.primary)
            }
        }

        Label("聊天背景与阅读框分层")
        Glass {
            FlowPills {
                CompactPill("相册选全局背景图", icon = Icons.Rounded.Image, click = bgPicker)
                if (pref.globalBgPath != null)
                    CompactPill("清除全局背景图") { preference { it.copy(globalBgPath = null) } }
                CompactPill("一键恢复默认配置") {
                    preference { it.resetAppearance() }
                    toast("已恢复默认配置")
                }
            }
            Toggle("无专属背景时复用角色立绘", pref.useAvatarAsFallbackBg) { v ->
                preference { it.copy(useAvatarAsFallbackBg = v) }
            }
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                backdropPresetNames.forEachIndexed { idx, name ->
                    val active = pref.defaultBgPreset == idx && pref.globalBgPath == null
                    Column(
                        Modifier.width(74.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .border(
                                if (active) 1.5.dp else 0.7.dp,
                                if (active) ink.primary else ink.stroke,
                                RoundedCornerShape(10.dp),
                            )
                            .clickable {
                                preference { it.copy(globalBgPath = null, defaultBgPreset = idx) }
                            },
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        ChatBackdropCanvas(idx, Modifier.fillMaxWidth().height(50.dp))
                        Text(name, Modifier.padding(vertical = 4.dp), fontSize = 10.5.sp, color = if (active) ink.primary else ink.text)
                    }
                }
            }
            var bgDim by remember(pref.bgDim) { mutableFloatStateOf(pref.bgDim) }
            Text("背景暗度遮罩  ${(bgDim * 100).roundToInt()}%", fontSize = 12.5.sp)
            Slider(bgDim, { bgDim = it }, valueRange = 0f..0.85f, onValueChangeFinished = { preference { it.copy(bgDim = bgDim) } })

            var cardOpacity by remember(pref.cardOpacity) { mutableFloatStateOf(pref.cardOpacity) }
            Text("阅读框透明度  ${(cardOpacity * 100).roundToInt()}%", fontSize = 12.5.sp)
            Slider(cardOpacity, { cardOpacity = it }, valueRange = 0f..0.95f, onValueChangeFinished = { preference { it.copy(cardOpacity = cardOpacity) } })

            Toggle("显示阅读框细边框", pref.cardBorderVisible) { v ->
                preference { it.copy(cardBorderVisible = v) }
            }
        }

        Label("字号、行距与字体")
        Glass {
            var size by remember(pref.fontSize) { mutableFloatStateOf(pref.fontSize) }
            Text("正文大小  ${"%.1f".format(size)} sp", fontSize = 12.5.sp)
            Slider(
                size,
                { size = (it * 2f).roundToInt() / 2f },
                valueRange = 11f..20f,
                onValueChangeFinished = { preference { it.copy(fontSize = size) } },
            )
            var lh by remember(pref.lineHeightMultiplier) { mutableFloatStateOf(pref.lineHeightMultiplier) }
            Text("行距倍数  ${"%.2f".format(lh)}x", fontSize = 12.5.sp)
            Slider(
                lh,
                { lh = (it * 20f).roundToInt() / 20f },
                valueRange = 1.30f..1.80f,
                onValueChangeFinished = { preference { it.copy(lineHeightMultiplier = lh) } },
            )
            Toggle("紧凑段落（消除多余双空行）", pref.paragraphCompact) { v ->
                preference { it.copy(paragraphCompact = v) }
            }
            val family =
                remember(pref.fontPath) {
                    pref.fontPath?.let {
                        runCatching { FontFamily(Typeface.createFromFile(it)) }.getOrNull()
                    }
                }
            val previewCardBg =
                if (pref.theme >= 3) ink.surface.copy(alpha = pref.cardOpacity.coerceAtLeast(0.25f))
                else Color(0xFF0E0F13).copy(alpha = pref.cardOpacity)
            Box(
                Modifier.fillMaxWidth()
                    .clip(RoundedCornerShape(pref.cardRadiusDp.dp))
                    .background(previewCardBg)
                    .padding(11.dp)
            ) {
                Text(
                    "她停了一下，睫毛垂了半秒。\n“今晚的月亮，像一枚落在杯底的银币。”",
                    fontFamily = family,
                    color = ink.dialogue,
                    fontSize = size.sp,
                    lineHeight = (size * lh).sp,
                )
            }
            FlowPills {
                Chip("导入本地字体 · TTF / OTF", click = picker)
                if (pref.fontPath != null) Chip("还原系统字体") { preference { it.copy(fontPath = null) } }
            }
        }

        Label("交互、选项与酒馆前端兼容")
        Glass {
            Toggle("默认每轮自动生成行动选项", pref.autoOptionsEnabled) { v ->
                preference { it.copy(autoOptionsEnabled = v) }
            }
            if (pref.autoOptionsEnabled) {
                Pick("默认选项数量", listOf(2, 3, 4, 5), pref.autoOptionsCount, { "$it 项" }) { count ->
                    preference { it.copy(autoOptionsCount = count) }
                }
            }
            Toggle("新路线开场剧场动画与初始选择", pref.openingCurtain) { v ->
                preference { it.copy(openingCurtain = v) }
            }
            Toggle("聊天右侧悬浮快捷条默认展开", pref.rightDockExpanded) { v ->
                preference { it.copy(rightDockExpanded = v) }
            }
            Toggle("允许酒馆重前端加载外部 CDN 资源", pref.allowFrontendExternalCdn) { v ->
                preference { it.copy(allowFrontendExternalCdn = v) }
            }
            Caption("部分重前端酒馆卡依赖外部 CSS/JS CDN；关闭时 100% 离线沙箱拦截，开启后允许重前端加载外部字体与脚本。")
            Toggle("允许免 Key 公共 Flux 试玩生图", pref.enablePublicFlux) { v ->
                preference { it.copy(enablePublicFlux = v) }
            }
        }
    }
}

@Composable
fun Ui.BackupScreen() {
    var include by rememberSaveable { mutableStateOf(false) }
    var confirm by remember { mutableStateOf<String?>(null) }
    var purge by remember { mutableStateOf<Any?>(null) }
    val export = writer("Crimson-${now()}.zip") { backup.export(it, include) }
    val restore =
        rememberLauncherForActivityResult(OpenDocument()) { uri ->
            if (uri != null)
                act {
                    if (coordinator.state.value.running) {
                        toast("正在生成回复，请先停止后再恢复备份")
                        return@act
                    }
                    withContext(Dispatchers.IO) {
                        repo.context.contentResolver.openInputStream(uri)?.use {
                            backup.restore(it)
                        } ?: error("无法读取备份文件")
                    }
                    toast("备份已恢复")
                }
        }
    Page("备份与回收站") {
        Glass {
            Label("完整 ZIP 备份")
            Caption("包含聊天正文、设置与媒体。默认不包含 API Key 和自定义请求头。备份文件未加密，请妥善保管。")
            Toggle("包含明文密钥和请求头", include) { include = it }
            Action("导出到文件") { if (include) confirm = "keys" else export() }
            Item("恢复备份", "使用可信 ZIP 替换本机数据库") {
                if (coordinator.state.value.running) toast("正在生成回复，请先停止后再恢复备份")
                else confirm = "restore"
            }
        }
        Label("回收站")
        Caption("保留 7 天，过期后在启动时自动清理。")
        val dateFmt = remember { DateFormat.getDateInstance() }
        val deleted =
            l.cards.mapNotNull { c -> c.deletedAt?.let { Triple(c.name, it, c as Any) } } +
                l.chats.mapNotNull { s -> s.deletedAt?.let { Triple(s.title, it, s as Any) } }
        if (deleted.isEmpty()) Caption("没有待清理的内容")
        deleted.forEach { (name, t, v) ->
            Glass {
                Label(name)
                Caption("删除于 " + dateFmt.format(Date(t)))
                Strip {
                    Chip("恢复") {
                        update {
                            if (v is CharacterCard) put(v.copy(deletedAt = null))
                            else {
                                val s = v as ChatSession
                                val restored = put(s.copy(deletedAt = null))
                                cards.firstOrNull { it.id == s.characterId }?.let { owner ->
                                    restored.put(owner.copy(deletedAt = null))
                                } ?: restored
                            }
                        }
                    }
                    Chip("彻底清除") { purge = v }
                }
            }
        }
    }
    if (confirm != null)
        Confirm(
            if (confirm == "keys") "导出明文 API Key？" else "覆盖本机数据？",
            if (confirm == "keys") "拿到 ZIP 的人可以使用你的密钥并产生费用。" else "请先备份本机数据。恢复后会替换现有角色、对话和设置。",
            { confirm = null },
        ) {
            if (confirm == "keys") export() else restore.launch(arrayOf("*/*"))
            confirm = null
        }
    purge?.let { v ->
        Confirm("永久删除？", "相关存档也会被移除，无法撤销。", { purge = null }) {
            update {
                when (v) {
                    is CharacterCard -> purge(v)
                    is ChatSession -> purge(v)
                    else -> without(v)
                }
            }
            purge = null
        }
    }
}

@Composable
fun Ui.AppUpdateSection() {
    val context = LocalContext.current
    val coordinator =
        remember(context) {
            EntryPointAccessors.fromApplication(
                    context.applicationContext,
                    AppUpdateEntryPoint::class.java,
                )
                .appUpdateCoordinator()
        }
    val state by coordinator.state.collectAsState()
    var showDialog by rememberSaveable { mutableStateOf(false) }
    var awaitingPermission by rememberSaveable { mutableStateOf(false) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer =
            LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME && awaitingPermission && coordinator.canInstall()) {
                    awaitingPermission = false
                    act { coordinator.install() }
                }
            }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(Unit) {
        if (coordinator.check(false)) showDialog = true
    }
    fun startInstall() {
        if (!coordinator.canInstall()) {
            awaitingPermission = true
            coordinator.markPermissionPending()
            runCatching { context.startActivity(coordinator.installPermissionIntent()) }
                .onFailure { toast("无法打开安装权限设置") }
        } else {
            act { coordinator.install() }
        }
    }
    Glass {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Rounded.SystemUpdate, null, Modifier.size(20.dp), tint = ink.primary)
            Label("应用更新")
            Spacer(Modifier.weight(1f))
            Caption("当前版本 " + coordinator.currentVersion)
        }
        if (state.available) {
            Text(
                "发现新版本 " + state.latestVersion + if (state.ignored) "（已忽略）" else "",
                color = ink.primary,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
            )
        } else if (state.message.isNotBlank() && state.phase != UpdatePhase.DOWNLOADING) {
            Caption(state.message)
        }
        Toggle("启动时自动检查更新", pref.autoCheckAppUpdates) { on ->
            preference { it.copy(autoCheckAppUpdates = on) }
        }
        Caption("默认关闭。开启后，应用启动时最多每 24 小时通过 HTTPS 请求一次 GitHub Releases 接口（api.github.com）获取最新版本号；不会上传任何本地数据。")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CompactPill(if (state.phase == UpdatePhase.CHECKING) "检查中…" else "检查更新", chosen = true) {
                act {
                    coordinator.check(true)
                    if (coordinator.state.value.available) showDialog = true
                    else if (coordinator.state.value.message.isNotBlank()) toast(coordinator.state.value.message)
                }
            }
            if (state.available) CompactPill("查看更新") { showDialog = true }
        }
    }
    if (showDialog && state.latestVersion.isNotBlank()) {
        Sheet("发现新版本 " + state.latestVersion, dismiss = { if (state.phase != UpdatePhase.DOWNLOADING) showDialog = false }) {
            Caption("当前版本 " + state.currentVersion + " → 最新版本 " + state.latestVersion + (if (state.assetSize > 0) " · " + String.format(java.util.Locale.ROOT, "%.1f MB", state.assetSize / 1048576.0) else ""))
            Text(
                state.notes.ifBlank { "本次发布未提供更新日志。" },
                color = ink.text,
                fontSize = 13.sp,
                modifier = Modifier.fillMaxWidth(),
            )
            when (state.phase) {
                UpdatePhase.DOWNLOADING -> {
                    LinearProgressIndicator(progress = { state.percent / 100f }, modifier = Modifier.fillMaxWidth())
                    Caption("正在下载更新包… " + state.percent + "%")
                }
                UpdatePhase.VERIFIED -> Caption("SHA-256 校验通过")
                UpdatePhase.NEEDS_INSTALL_PERMISSION -> Caption("需要在系统设置中允许 Crimson「安装未知应用」，授权后返回即可继续安装。")
                UpdatePhase.LAUNCHED -> Caption("已打开系统安装器，请确认安装。")
                UpdatePhase.ERROR -> Text(state.message, color = ink.primary, fontSize = 13.sp)
                else -> Unit
            }
            Caption("下载全程仅通过 HTTPS 访问 GitHub 官方发布地址，安装前强制校验 SHA-256；校验失败会立即删除下载文件。")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                when (state.phase) {
                    UpdatePhase.VERIFIED, UpdatePhase.NEEDS_INSTALL_PERMISSION, UpdatePhase.LAUNCHED ->
                        CompactPill("安装", chosen = true) { startInstall() }
                    UpdatePhase.DOWNLOADING -> CompactPill("下载中…") {}
                    else ->
                        CompactPill("下载并安装", chosen = true) {
                            act {
                                if (coordinator.download()) startInstall()
                            }
                        }
                }
                CompactPill("忽略此版本") {
                    if (state.phase != UpdatePhase.DOWNLOADING) {
                        act {
                            coordinator.ignore()
                            showDialog = false
                            toast("已忽略版本 " + state.latestVersion)
                        }
                    }
                }
            }
        }
    }
}
