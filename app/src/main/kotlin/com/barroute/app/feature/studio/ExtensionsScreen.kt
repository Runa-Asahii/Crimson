package com.barroute.app.feature.studio

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Widgets
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.barroute.app.Ui
import com.barroute.app.designsystem.Action
import com.barroute.app.designsystem.Caption
import com.barroute.app.designsystem.CompactPill
import com.barroute.app.designsystem.Field
import com.barroute.app.designsystem.FlowPills
import com.barroute.app.designsystem.Glass
import com.barroute.app.designsystem.IconKey
import com.barroute.app.designsystem.Label
import com.barroute.app.designsystem.Numeric
import com.barroute.app.designsystem.Page
import com.barroute.app.designsystem.Pick
import com.barroute.app.designsystem.Sheet
import com.barroute.app.designsystem.Toggle
import com.barroute.app.designsystem.ink
import com.barroute.app.designsystem.shape
import com.barroute.app.navigation.Route.QuickReplies
import com.barroute.app.navigation.Route.RegexScripts
import com.barroute.app.readFile
import com.barroute.app.sandbox.StExtensionSettingsDialog
import com.barroute.engine.extensions.ExtensionManifestParser
import com.barroute.engine.model.InstalledExtension
import com.barroute.engine.model.MessageRole
import com.barroute.engine.model.TtsEngineType
import com.barroute.engine.model.now
import com.barroute.network.extensions.ExtensionInstaller
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

@Composable
fun Ui.ExtensionsScreen() {
    var showInstallSheet by remember { mutableStateOf(false) }
    var showManageSheet by remember { mutableStateOf(false) }
    var showLogsSheet by remember { mutableStateOf(false) }
    var openSettingsExtId by remember { mutableStateOf<String?>(null) }
    var openSection by remember { mutableStateOf("") }
    var updatingIds by remember { mutableStateOf(setOf<String>()) }

    val hostLogs by coordinator.extensionHost.logs.collectAsStateWithLifecycle()
    val loadedIds by coordinator.extensionHost.loadedIds.collectAsStateWithLifecycle()
    val injections by coordinator.extensionHost.injections.collectAsStateWithLifecycle()

    fun toggleExtension(ext: InstalledExtension, on: Boolean) {
        if (!on) coordinator.extensionHost.unloadExtension(ext.id)
        preference { st ->
            val next = st.installedExtensions.map { if (it.id == ext.id) it.copy(enabled = on) else it }
            if (next.none { it.enabled }) coordinator.extensionHost.clearInjections()
            st.copy(installedExtensions = next)
        }
    }

    fun uninstallExtension(ext: InstalledExtension) {
        act {
            withContext(Dispatchers.IO) { ExtensionInstaller.deleteExtensionFiles(ext, repo.root) }
            coordinator.extensionHost.unloadExtension(ext.id)
            repo.prefs.change { st ->
                val remaining = st.installedExtensions.filterNot { it.id == ext.id }
                if (remaining.none { it.enabled }) coordinator.extensionHost.clearInjections()
                st.copy(installedExtensions = remaining)
            }
            if (openSettingsExtId == ext.id) openSettingsExtId = null
            toast("已卸载 ${ext.displayName}")
        }
    }

    val zipImporter =
        readFile("*/*", successMessage = null) { bytes ->
            val res = ExtensionInstaller.installFromZipBytes(bytes, "local_ext_${now()}", repo.root)
            withContext(Dispatchers.Main) {
                res
                    .onSuccess { ext ->
                        preference { st ->
                            st.copy(
                                installedExtensions =
                                    st.installedExtensions.filterNot { it.id == ext.id } + ext
                            )
                        }
                        toast("已安装本地扩展：${ext.displayName}")
                    }
                    .onFailure { err -> toast(err.message ?: "ZIP 扩展安装失败") }
            }
        }

    Page(
        "酒馆扩展中心",
        actions = {
            IconKey(Icons.Rounded.CloudDownload, "安装扩展") { showInstallSheet = true }
            IconKey(Icons.Rounded.Extension, "管理扩展") { showManageSheet = true }
        },
    ) {
        // 顶部复刻 SillyTavern 扩展管理动作条
        Glass {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CompactPill(
                    "安装扩展 (Git URL)",
                    chosen = true,
                    icon = Icons.Rounded.CloudDownload,
                    mod = Modifier.weight(1f),
                ) {
                    showInstallSheet = true
                }
                CompactPill(
                    "管理扩展 (${pref.installedExtensions.size})",
                    icon = Icons.Rounded.Widgets,
                    mod = Modifier.weight(1f),
                ) {
                    showManageSheet = true
                }
            }
            FlowPills {
                CompactPill("导入本地 ZIP 扩展", icon = Icons.Rounded.FolderZip, click = zipImporter)
                CompactPill("运行日志 (${hostLogs.size})", icon = Icons.Rounded.Terminal) {
                    showLogsSheet = true
                }
            }
            Toggle("在扩展更新时通知", pref.checkExtensionUpdates) { v ->
                preference { it.copy(checkExtensionUpdates = v) }
            }
            Toggle("允许扩展 / 重前端加载外部 CDN 资源", pref.allowFrontendExternalCdn) { v ->
                preference { it.copy(allowFrontendExternalCdn = v) }
            }
        }

        // 已安装的第三方 Git 扩展速览
        if (pref.installedExtensions.isNotEmpty()) {
            Label("已安装的第三方扩展（${pref.installedExtensions.count { it.enabled }}/${pref.installedExtensions.size} 启用）")
            pref.installedExtensions.forEach { ext ->
                val isHelper = ExtensionManifestParser.isJsSlashRunner(ext)
                Glass {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Label(ext.displayName)
                                if (ext.version.isNotBlank()) Caption("v${ext.version}")
                            }
                            Caption(
                                buildString {
                                    if (isHelper) append("原生 TavernHelper 引擎协同加速 · ")
                                    if (ext.id in loadedIds) append("运行中 · ")
                                    append(ext.sourceUrl.ifBlank { "本地 ZIP" })
                                }
                            )
                        }
                        Switch(ext.enabled, { on -> toggleExtension(ext, on) })
                    }
                    FlowPills {
                        if (ext.jsEntry.isNotBlank())
                            CompactPill("打开扩展设置面板", icon = Icons.Rounded.Tune) {
                                openSettingsExtId = ext.id
                            }
                        if (ext.sourceUrl.startsWith("http")) {
                            val isUpdating = ext.id in updatingIds
                            CompactPill(
                                if (isUpdating) "更新中…" else "在线更新",
                                icon = Icons.Rounded.Refresh,
                            ) {
                                if (isUpdating) return@CompactPill
                                updatingIds = updatingIds + ext.id
                                act {
                                    try {
                                        toast("正在更新 ${ext.displayName}…")
                                        val res =
                                            ExtensionInstaller.installFromGitUrl(
                                                ext.sourceUrl,
                                                ext.branch,
                                                repo.root,
                                                ext.installForAll,
                                                ext.settingsJson,
                                            )
                                        res
                                            .onSuccess { updated ->
                                                val preserved = updated.copy(enabled = ext.enabled)
                                                repo.prefs.change { st ->
                                                    st.copy(
                                                        installedExtensions =
                                                            st.installedExtensions.map {
                                                                if (it.id == ext.id) preserved else it
                                                            }
                                                    )
                                                }
                                                toast("${preserved.displayName} 已更新")
                                            }
                                            .onFailure { err -> toast(err.message ?: "更新失败") }
                                    } finally {
                                        updatingIds = updatingIds - ext.id
                                    }
                                }
                            }
                        }
                        CompactPill("卸载", icon = Icons.Rounded.DeleteOutline) {
                            uninstallExtension(ext)
                        }
                    }
                }
            }
        }

        // 酒馆内置核心扩展手风琴列表（完全对应 SillyTavern 顶部扩展栏）
        Label("酒馆内置核心扩展")

        // 1. 快速回复 (Quick Reply)
        ExtensionAccordion(
            title = "快速回复（Quick Reply）",
            summary = "${l.replies.size} 条指令 · 支持 /斜杠命令与宏",
            open = openSection == "qr",
            onToggle = { openSection = if (openSection == "qr") "" else "qr" },
        ) {
            Caption("在聊天输入框上方显示一键快捷操作，支持 {{char}}、{{user}}、变量以及 /send /setvar /roll 等酒馆斜杠命令。")
            CompactPill("管理快速回复指令", chosen = true, icon = Icons.Rounded.Bolt) {
                go(QuickReplies)
            }
        }

        // 2. 聊天翻译 (Chat Translate)
        val tr = pref.translateConfig
        ExtensionAccordion(
            title = "聊天翻译（Chat Translate）",
            summary = if (tr.enabled) "已启用 · 目标：${tr.targetLanguage}" else "未启用",
            open = openSection == "tr",
            onToggle = { openSection = if (openSection == "tr") "" else "tr" },
        ) {
            Toggle("启用聊天翻译扩展", tr.enabled) { v ->
                preference { it.copy(translateConfig = it.translateConfig.copy(enabled = v)) }
            }
            Toggle("自动翻译 AI 回复", tr.autoTranslateIncoming) { v ->
                preference { it.copy(translateConfig = it.translateConfig.copy(autoTranslateIncoming = v)) }
            }
            Toggle("发送前自动翻译我的输入", tr.autoTranslateOutgoing) { v ->
                preference { it.copy(translateConfig = it.translateConfig.copy(autoTranslateOutgoing = v)) }
            }
            Toggle("双语对照显示（关闭则仅显示译文）", tr.showBilingual) { v ->
                preference { it.copy(translateConfig = it.translateConfig.copy(showBilingual = v)) }
            }
            BufferedPrefField("AI 回复目标语言", tr.targetLanguage) { v ->
                preference { it.copy(translateConfig = it.translateConfig.copy(targetLanguage = v)) }
            }
            BufferedPrefField("用户输入目标语言（外语模型常用）", tr.outgoingLanguage) { v ->
                preference { it.copy(translateConfig = it.translateConfig.copy(outgoingLanguage = v)) }
            }
            BufferedPrefField("翻译提示词模板（{{lang}} / {{text}}）", tr.promptTemplate, 3) { v ->
                preference { it.copy(translateConfig = it.translateConfig.copy(promptTemplate = v)) }
            }
        }

        // 3. 图像描述与多模态发图 (Image Captioning)
        val cap = pref.captionConfig
        ExtensionAccordion(
            title = "图像描述与多模态（Image Captioning）",
            summary = if (cap.preferNativeVision) "原生多模态直传" else "自动转文字描述注入",
            open = openSection == "cap",
            onToggle = { openSection = if (openSection == "cap") "" else "cap" },
        ) {
            Toggle("启用聊天发图与图像理解", cap.enabled) { v ->
                preference { it.copy(captionConfig = it.captionConfig.copy(enabled = v)) }
            }
            Toggle("直传多模态模型（Vision API）", cap.preferNativeVision) { v ->
                preference { it.copy(captionConfig = it.captionConfig.copy(preferNativeVision = v)) }
            }
            Caption("开启时直接以多模态图像载荷发送给 OpenAI / Claude / Gemini / Ollama；关闭时先自动生成中文图片描述注入纯文本上下文。")
            BufferedPrefField("图像描述提示词", cap.captionPrompt, 2) { v ->
                preference { it.copy(captionConfig = it.captionConfig.copy(captionPrompt = v)) }
            }
        }

        // 4. 总结 (Summarize)
        val sum = pref.summarizeConfig
        ExtensionAccordion(
            title = "总结（Summarize · 剧情长期记忆）",
            summary =
                if (sum.enabled)
                    if (sum.autoEveryTurns > 0) "已启用 · 每 ${sum.autoEveryTurns} 轮自动总结"
                    else "已启用 · 聊天内一键手动总结"
                else "未启用",
            open = openSection == "sum",
            onToggle = { openSection = if (openSection == "sum") "" else "sum" },
        ) {
            Toggle("注入剧情总结到上下文", sum.enabled) { v ->
                preference { it.copy(summarizeConfig = it.summarizeConfig.copy(enabled = v)) }
            }
            Numeric("自动总结间隔轮数（0 = 仅手动触发）", sum.autoEveryTurns, 0..200) { v ->
                preference { it.copy(summarizeConfig = it.summarizeConfig.copy(autoEveryTurns = v)) }
            }
            Pick(
                "注入位置",
                listOf(2, 0, 1),
                sum.position,
                {
                    when (it) {
                        2 -> "系统提示词最前"
                        0 -> "角色设定之后"
                        else -> "聊天历史内 @深度"
                    }
                },
            ) { v ->
                preference { it.copy(summarizeConfig = it.summarizeConfig.copy(position = v)) }
            }
            if (sum.position == 1) {
                Numeric("注入深度 @D", sum.depth, 0..100) { v ->
                    preference { it.copy(summarizeConfig = it.summarizeConfig.copy(depth = v)) }
                }
            }
            Pick("注入角色", MessageRole.entries, sum.role) { v ->
                preference { it.copy(summarizeConfig = it.summarizeConfig.copy(role = v)) }
            }
            Numeric("建议总结字数上限", sum.maxSummaryChars, 100..4000) { v ->
                preference { it.copy(summarizeConfig = it.summarizeConfig.copy(maxSummaryChars = v)) }
            }
            BufferedPrefField("总结生成指令（{{max}}）", sum.promptTemplate, 3) { v ->
                preference { it.copy(summarizeConfig = it.summarizeConfig.copy(promptTemplate = v)) }
            }
            BufferedPrefField("注入上下文模板（{{summary}}）", sum.injectionTemplate, 2) { v ->
                preference { it.copy(summarizeConfig = it.summarizeConfig.copy(injectionTemplate = v)) }
            }
        }

        // 5. 正则 (Regex)
        ExtensionAccordion(
            title = "正则（Regex · 轻/重前端渲染）",
            summary = "${l.scripts.count { !it.disabled }} / ${l.scripts.size} 条启用",
            open = openSection == "regex",
            onToggle = { openSection = if (openSection == "regex") "" else "regex" },
        ) {
            Caption("完整支持 SillyTavern 正则脚本导入导出、4MB 重前端 HTML/JS 替换、trimStrings、substituteRegex 与 {{match}}。")
            CompactPill("打开正则脚本管理", chosen = true, icon = Icons.Rounded.Code) {
                go(RegexScripts)
            }
        }

        // 6. 向量存储 (Vector Storage / RAG)
        val vec = pref.vectorConfig
        ExtensionAccordion(
            title = "向量存储（Vector Storage · 本地 RAG）",
            summary = if (vec.enabled) "已启用 · 召回 Top-${vec.topK} · @D=${vec.depth}" else "未启用",
            open = openSection == "vec",
            onToggle = { openSection = if (openSection == "vec") "" else "vec" },
        ) {
            Toggle("启用本地语义向量长期记忆召回", vec.enabled) { v ->
                preference { it.copy(vectorConfig = it.vectorConfig.copy(enabled = v)) }
            }
            Caption("100% 离线中英文 TF-IDF 向量检索：自动对超出近期保护窗口的早期对话和自定义文档建立索引，按语义相关性召回注入上下文。")
            Numeric("每次召回条数（Top-K）", vec.topK, 1..12) { v ->
                preference { it.copy(vectorConfig = it.vectorConfig.copy(topK = v)) }
            }
            Numeric("保护最近 N 条不重复召回", vec.protectRecentMessages, 0..100) { v ->
                preference { it.copy(vectorConfig = it.vectorConfig.copy(protectRecentMessages = v)) }
            }
            Numeric("注入深度 @D", vec.depth, 0..100) { v ->
                preference { it.copy(vectorConfig = it.vectorConfig.copy(depth = v)) }
            }
            BufferedPrefField("召回注入模板（{{text}}）", vec.injectionTemplate, 2) { v ->
                preference { it.copy(vectorConfig = it.vectorConfig.copy(injectionTemplate = v)) }
            }
        }

        // 7. 语音朗读 (TTS)
        val tts = pref.ttsConfig
        ExtensionAccordion(
            title = "语音朗读（TTS）",
            summary =
                if (tts.enabled)
                    (if (tts.engineType == TtsEngineType.ANDROID_OFFLINE) "系统离线语音" else "OpenAI TTS") +
                        if (tts.autoSpeakAi) " · 自动朗读" else ""
                else "未启用",
            open = openSection == "tts",
            onToggle = { openSection = if (openSection == "tts") "" else "tts" },
        ) {
            Toggle("启用语音朗读扩展", tts.enabled) { v ->
                preference { it.copy(ttsConfig = it.ttsConfig.copy(enabled = v)) }
            }
            Toggle("AI 回复完成后自动朗读", tts.autoSpeakAi) { v ->
                preference { it.copy(ttsConfig = it.ttsConfig.copy(autoSpeakAi = v)) }
            }
            Toggle("仅朗读引号内对白", tts.dialogueOnly) { v ->
                preference { it.copy(ttsConfig = it.ttsConfig.copy(dialogueOnly = v)) }
            }
            Pick(
                "语音引擎",
                TtsEngineType.entries,
                tts.engineType,
                { if (it == TtsEngineType.ANDROID_OFFLINE) "Android 离线语音" else "OpenAI 兼容 TTS API" },
            ) { v ->
                preference { it.copy(ttsConfig = it.ttsConfig.copy(engineType = v)) }
            }
            if (tts.engineType == TtsEngineType.OPENAI_COMPAT) {
                var ttsKeyInput by remember { mutableStateOf("") }
                BufferedPrefField("TTS Base URL", tts.openAiBaseUrl) { v ->
                    preference { it.copy(ttsConfig = it.ttsConfig.copy(openAiBaseUrl = v.trim())) }
                }
                BufferedPrefField("模型（如 tts-1）", tts.openAiModel) { v ->
                    preference { it.copy(ttsConfig = it.ttsConfig.copy(openAiModel = v.trim())) }
                }
                BufferedPrefField("音色（如 alloy / nova）", tts.openAiVoice) { v ->
                    preference { it.copy(ttsConfig = it.ttsConfig.copy(openAiVoice = v.trim())) }
                }
                Field(
                    if (tts.encryptedApiKey == null) "TTS API Key" else "已存密钥 · 输入新值覆盖",
                    ttsKeyInput,
                    secret = true,
                ) { ttsKeyInput = it }
                if (ttsKeyInput.isNotBlank()) {
                    CompactPill("保存 TTS 密钥") {
                        act {
                            val enc = withContext(Dispatchers.IO) { repo.crypto.encrypt(ttsKeyInput.trim()) }
                            repo.prefs.change { it.copy(ttsConfig = it.ttsConfig.copy(encryptedApiKey = enc)) }
                            ttsKeyInput = ""
                            toast("已保存 TTS 密钥")
                        }
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CompactPill("试听朗读", chosen = true, icon = Icons.AutoMirrored.Rounded.VolumeUp) {
                    coordinator.ttsManager.speak(
                        "“欢迎来到 Crimson，今晚想开启哪一段故事？”",
                        tts,
                    ) { err -> toast(err) }
                }
                CompactPill("停止", icon = Icons.Rounded.Stop) {
                    coordinator.ttsManager.stop()
                }
            }
        }

        // 8. 情绪差分立绘 (Expressions)
        ExtensionAccordion(
            title = "角色情绪差分立绘（Expressions）",
            summary = if (pref.expressionsEnabled) "已启用 · 自动匹配 .charx 表情立绘" else "已关闭",
            open = openSection == "expr",
            onToggle = { openSection = if (openSection == "expr") "" else "expr" },
        ) {
            Toggle("根据 AI 最新回复情绪自动切换差分立绘", pref.expressionsEnabled) { v ->
                preference { it.copy(expressionsEnabled = v) }
            }
            Caption("导入包含 emotion / x_custom 差分资产的 CCv3 / .charx 角色卡后，聊天时会自动识别开心、害羞、生气、惊讶、悲伤等情绪并切换立绘。")
        }

        // 9. 酒馆助手 & 第三方运行时注入监控
        if (injections.isNotEmpty()) {
            Glass {
                Label("当前生效的第三方扩展 Prompt 注入 (${injections.size})")
                injections.values.forEach { inj ->
                    Caption("${inj.key} (@D=${inj.depth}): ${inj.value.take(80)}")
                }
                CompactPill("清空临时注入") { coordinator.extensionHost.clearInjections() }
            }
        }
    }

    // 复刻酒馆截图的「输入扩展程序的 Git URL 以安装」弹窗
    if (showInstallSheet) {
        var gitUrl by remember { mutableStateOf("") }
        var branch by remember { mutableStateOf("") }
        var installing by remember { mutableStateOf(false) }
        var installError by remember { mutableStateOf("") }

        fun doInstall(forAll: Boolean) {
            if (installing || gitUrl.isBlank()) return
            installing = true
            installError = ""
            act {
                try {
                    val res =
                        ExtensionInstaller.installFromGitUrl(
                            rawUrl = gitUrl,
                            branch = branch,
                            appFilesRoot = repo.root,
                            installForAll = forAll,
                        )
                    res
                        .onSuccess { ext ->
                            repo.prefs.change { st ->
                                st.copy(
                                    installedExtensions =
                                        st.installedExtensions.filterNot { it.id == ext.id } + ext
                                )
                            }
                            showInstallSheet = false
                            toast("扩展「${ext.displayName}」安装成功！")
                        }
                        .onFailure { err ->
                            installError = err.message ?: "下载或解析扩展失败，请检查链接和网络"
                        }
                } finally {
                    installing = false
                }
            }
        }

        Sheet("输入扩展程序的 Git URL 以安装", { if (!installing) showInstallSheet = false }) {
            Caption("免责声明：外部扩展可能包含第三方脚本与安全隐患，请仅安装你信任来源的扩展。支持 GitHub / GitLab / Gitee 仓库 URL 或直接 ZIP 链接。")
            Caption("常用酒馆扩展一键填入：")
            FlowPills {
                CompactPill("JS-Slash-Runner (GitHub)") {
                    gitUrl = "https://github.com/n0vi028/JS-Slash-Runner"
                }
                CompactPill("JS-Slash-Runner (GitLab)") {
                    gitUrl = "https://gitlab.com/novi028/JS-Slash-Runner"
                }
            }
            Field("Git URL（例：https://github.com/author/extension-name）", gitUrl) { gitUrl = it }
            Field("Branch or tag name (可选，留空自动探测 main / master)", branch) { branch = it }
            if (installError.isNotBlank()) Text(installError, color = ink.primary, fontSize = 12.5.sp)
            if (installing) {
                LinearProgressIndicator(Modifier.fillMaxWidth(), color = ink.primary)
                Caption("正在下载仓库归档并校验 manifest.json…")
            }
            val canInstall = !installing && gitUrl.isNotBlank()
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    Modifier.weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (canInstall) ink.primary else ink.pill)
                        .clickable(enabled = canInstall) { doInstall(true) }
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "为所有用户安装",
                        color = if (canInstall) Color.White else ink.muted,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Box(
                    Modifier.weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(ink.pill)
                        .border(0.8.dp, ink.stroke, RoundedCornerShape(10.dp))
                        .clickable(enabled = canInstall) { doInstall(false) }
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("仅为我安装", color = if (canInstall) ink.text else ink.muted, fontSize = 13.sp)
                }
            }
            CompactPill("或从手机本地导入 .zip 扩展包", icon = Icons.Rounded.FolderZip) {
                showInstallSheet = false
                zipImporter()
            }
        }
    }

    if (showManageSheet) {
        Sheet("管理已安装扩展", { showManageSheet = false }) {
            if (pref.installedExtensions.isEmpty()) {
                Caption("尚未安装任何第三方 Git 扩展。点击右上角「安装扩展」即可粘贴 GitHub / GitLab 地址安装。")
                Action("立即安装扩展") {
                    showManageSheet = false
                    showInstallSheet = true
                }
            } else {
                pref.installedExtensions.forEach { ext ->
                    Glass {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Label(ext.displayName)
                                Caption("ID: ${ext.id} · 入口: ${ext.jsEntry.ifBlank { "无" }}")
                            }
                            Switch(ext.enabled, { on -> toggleExtension(ext, on) })
                        }
                        FlowPills {
                            if (ext.jsEntry.isNotBlank()) {
                                CompactPill("设置面板") {
                                    showManageSheet = false
                                    openSettingsExtId = ext.id
                                }
                            }
                            CompactPill("卸载") { uninstallExtension(ext) }
                        }
                    }
                }
            }
        }
    }

    if (showLogsSheet) {
        Sheet("扩展运行日志", { showLogsSheet = false }) {
            if (hostLogs.isEmpty()) Caption("暂无扩展运行日志。启用第三方扩展进入聊天室或打开设置面板后将在此显示加载详情。")
            else {
                CompactPill("清空日志") { coordinator.extensionHost.clearLogs() }
                hostLogs.asReversed().forEach { line ->
                    Text(line, fontSize = 11.5.sp, color = ink.muted)
                }
            }
        }
    }

    openSettingsExtId?.let { id ->
        pref.installedExtensions.firstOrNull { it.id == id }?.let { ext ->
            StExtensionSettingsDialog(ext) { openSettingsExtId = null }
        }
    }
}

@Composable
private fun BufferedPrefField(
    label: String,
    value: String,
    lines: Int = 1,
    onCommit: (String) -> Unit,
) {
    var draft by remember { mutableStateOf(value) }
    var focused by remember { mutableStateOf(false) }
    val latestValue by rememberUpdatedState(value)
    val latestDraft by rememberUpdatedState(draft)
    val latestCommit by rememberUpdatedState(onCommit)
    LaunchedEffect(value) { if (!focused) draft = value }
    LaunchedEffect(draft) {
        if (draft != latestValue) {
            delay(350)
            if (draft != latestValue) latestCommit(draft)
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            if (latestDraft != latestValue) latestCommit(latestDraft)
        }
    }
    OutlinedTextField(
        value = draft,
        onValueChange = { draft = it },
        modifier =
            Modifier.fillMaxWidth().onFocusChanged { st ->
                focused = st.isFocused
                if (!st.isFocused && draft != latestValue) latestCommit(draft)
            },
        label = { Text(label) },
        singleLine = lines == 1,
        minLines = lines,
        maxLines = if (lines == 1) 1 else lines + 4,
        shape = shape,
    )
}

@Composable
private fun ExtensionAccordion(
    title: String,
    summary: String,
    open: Boolean,
    onToggle: () -> Unit,
    body: @Composable ColumnScope.() -> Unit,
) {
    Glass {
        Row(
            Modifier.fillMaxWidth().clickable(onClick = onToggle),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    title,
                    color = ink.text,
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    summary,
                    color = ink.muted,
                    fontSize = 11.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                if (open) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                null,
                tint = ink.muted,
            )
        }
        if (open) {
            HorizontalDivider(thickness = 0.5.dp, color = ink.stroke)
            body()
        }
    }
}
