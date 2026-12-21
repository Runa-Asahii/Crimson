package com.barroute.app.feature.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.RadioButtonChecked
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.sp
import com.barroute.app.Ui
import com.barroute.app.designsystem.Action
import com.barroute.app.designsystem.Caption
import com.barroute.app.designsystem.Chip
import com.barroute.app.designsystem.CompactPill
import com.barroute.app.designsystem.Field
import com.barroute.app.designsystem.FlowPills
import com.barroute.app.designsystem.Glass
import com.barroute.app.designsystem.Item
import com.barroute.app.designsystem.Label
import com.barroute.app.designsystem.Numeric
import com.barroute.app.designsystem.Pick
import com.barroute.app.designsystem.Strip
import com.barroute.app.designsystem.Toggle
import com.barroute.app.designsystem.ink
import com.barroute.app.designsystem.toggle
import com.barroute.app.feature.studio.Settings
import com.barroute.app.navigation.Route.Connections
import com.barroute.app.navigation.Route.CopilotHub
import com.barroute.app.navigation.Route.Extensions
import com.barroute.app.navigation.Route.Lorebooks
import com.barroute.app.navigation.Route.PresetEditor
import com.barroute.app.writer
import com.barroute.data.repository.input
import com.barroute.engine.cardio.JsonlTreeCodec
import com.barroute.engine.extensions.VectorMemoryEngine
import com.barroute.engine.model.BranchBookmark
import com.barroute.engine.model.ChatSession
import com.barroute.engine.model.ChatVariable
import com.barroute.engine.model.MemoryEntry
import com.barroute.engine.model.MessageRole
import com.barroute.engine.model.TreeTraversal
import com.barroute.engine.model.elem
import com.barroute.engine.model.encode
import com.barroute.engine.model.newId
import com.barroute.engine.model.now
import com.barroute.engine.model.safeFileName
import com.barroute.engine.model.safeObj
import com.barroute.engine.pipeline.PromptInspectionSnapshot
import com.barroute.engine.pipeline.PromptPipeline
import com.barroute.engine.regex.RegexEngine
import com.barroute.network.provider.providers
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement

@Composable
fun Ui.ModelPick(chat: ChatSession) {
    val current = l.profile(chat)
    Caption("模型配置档")
    Strip {
        l.profiles.forEach { p ->
            Chip(p.name, p.id == current?.id) {
                update {
                    chats.firstOrNull { it.id == chat.id }?.let {
                        put(it.copy(activeConnectionId = p.id))
                    } ?: this
                }
            }
        }
        Chip("＋ 配置") { go(Connections) }
    }
}

@Composable
fun Ui.Controls(chat: ChatSession, show: (String) -> Unit) {
    val preset = l.preset(chat)
    var local by remember(chat.id) { mutableStateOf(chat) }
    var g by remember(preset.id, preset.updatedAt) { mutableStateOf(preset.generationSettings) }
    var optCustomDraft by remember(pref.autoOptionsCustomPrompt) { mutableStateOf(pref.autoOptionsCustomPrompt) }
    val extraPresetId =
        l.variables
            .firstOrNull {
                it.chatId == chat.id &&
                    it.key == com.barroute.engine.model.BuiltinDirectives.EXTRA_PRESET_KEY
            }
            ?.value
            ?.trim()
            .orEmpty()
    val otherPresets = l.presets.filter { it.id != preset.id }
    var showAdvancedSamplers by remember(chat.id) { mutableStateOf(pref.expert) }
    var showAdvancedNote by
        remember(chat.id) {
            mutableStateOf(
                pref.expert || local.authorNote.isNotBlank() || local.linkedLorebookIds.isNotEmpty()
            )
        }

    ModelPick(chat)
    Pick("提示词预设", l.presets, preset, { it.name }) { v ->
        update {
            var next =
                chats.firstOrNull { it.id == chat.id }?.let { put(it.copy(activePresetId = v.id)) }
                    ?: this
            if (extraPresetId == v.id) {
                next =
                    next.copy(
                        variables =
                            next.variables.filterNot {
                                it.chatId == chat.id &&
                                    it.key == com.barroute.engine.model.BuiltinDirectives.EXTRA_PRESET_KEY
                            }
                    )
            }
            next
        }
    }
    if (otherPresets.isNotEmpty()) {
        Caption("叠加副预设（可选 · 仅叠加正文规则，采样以主预设为准）")
        FlowPills {
            Chip("无叠加", extraPresetId.isEmpty() || otherPresets.none { it.id == extraPresetId }) {
                update {
                    copy(
                        variables =
                            variables.filterNot {
                                it.chatId == chat.id &&
                                    it.key == com.barroute.engine.model.BuiltinDirectives.EXTRA_PRESET_KEY
                            }
                    )
                }
            }
            otherPresets.forEach { op ->
                Chip(op.name, extraPresetId == op.id) {
                    update {
                        put(
                            ChatVariable(
                                chat.id,
                                com.barroute.engine.model.BuiltinDirectives.EXTRA_PRESET_KEY,
                                op.id,
                            )
                        )
                    }
                }
            }
        }
    }
    Pick("我的人设", l.personas, l.persona(chat), { it.name }) { v ->
        update {
            chats.firstOrNull { it.id == chat.id }?.let { put(it.copy(activePersonaId = v.id)) }
                ?: this
        }
    }

    val effectiveAutoOptions =
        local.autoOptionsOverride ?: (pref.autoOptionsEnabled || g.enableOptionsHintInjection)
    Glass {
        Toggle("每轮自动附带行动选项", effectiveAutoOptions) { v ->
            local = local.copy(autoOptionsOverride = v)
        }
        Caption("开启后每次回复末尾自动附带可点按行动选项；若使用自带重前端选项系统的酒馆卡，可为本对话单独关闭。")
        if (effectiveAutoOptions) {
            Pick("选项数量", listOf(2, 3, 4, 5), pref.autoOptionsCount, { "$it 项" }) { count ->
                preference { it.copy(autoOptionsCount = count) }
            }
            Caption("选项长度")
            FlowPills {
                com.barroute.engine.model.OptionsPromptPresets.lengthChoices.forEach { (len, label) ->
                    Chip(label, pref.autoOptionsMaxChars == len) {
                        preference { it.copy(autoOptionsMaxChars = len) }
                    }
                }
            }
            Caption("选项生成倾向（同步影响每轮选项与「换一批灵感」）")
            FlowPills {
                com.barroute.engine.model.OptionsPromptPresets.all.forEach { style ->
                    Chip(style.label, pref.autoOptionsStyle == style.id) {
                        preference { it.copy(autoOptionsStyle = style.id) }
                    }
                }
            }
            com.barroute.engine.model.OptionsPromptPresets.all
                .firstOrNull { it.id == pref.autoOptionsStyle }
                ?.hint
                ?.let { Caption(it) }
            if (pref.autoOptionsStyle == "custom") {
                Field("自定义选项倾向指令", optCustomDraft, 3) { optCustomDraft = it }
                Chip("应用自定义倾向") {
                    preference { it.copy(autoOptionsCustomPrompt = optCustomDraft.trim()) }
                    toast("已更新选项生成倾向")
                }
            }
            Caption("叠加「选择指令」中的约束（可多选，与上方倾向叠加生效）")
            FlowPills {
                com.barroute.engine.model.BuiltinDirectives.all.forEach { d ->
                    val picked = d.id in pref.autoOptionsDirectiveIds
                    Chip(d.label, picked) {
                        preference { p ->
                            p.copy(autoOptionsDirectiveIds = p.autoOptionsDirectiveIds.toggle(d.id))
                        }
                    }
                }
                l.replies.sortedBy { it.order }.forEach { q ->
                    val qKey = "qr:${q.id}"
                    val picked = qKey in pref.autoOptionsDirectiveIds
                    Chip(q.label, picked) {
                        preference { p ->
                            p.copy(autoOptionsDirectiveIds = p.autoOptionsDirectiveIds.toggle(qKey))
                        }
                    }
                }
            }
            if (pref.autoOptionsDirectiveIds.isNotEmpty()) {
                Caption("提示：所选指令原文会一并传给选项生成；若选中含长篇字数要求的指令，建议搭配较长选项或自定义要求。")
            }
        }
    }

    // 完整酒馆核心面板入口，绝不隐藏任何功能
    FlowPills {
        Chip("界面美化") { show("界面美化") }
        Chip("总结与记忆") { show("记忆与变量") }
        Chip("剧情分支") { show("剧情分支") }
        Chip("Prompt 透视镜") { show("Prompt 透视镜") }
        Chip("酒馆扩展中心") {
            show("")
            go(Extensions)
        }
    }

    Glass {
        Field("作者注释（Author's Note）", local.authorNote, 3) { local = local.copy(authorNote = it) }
        Toggle("展开酒馆注入深度 / 频率 / 世界书绑定", showAdvancedNote) { showAdvancedNote = it }
        if (showAdvancedNote) {
            Numeric("注入深度（Depth）", local.authorNoteDepth) {
                local = local.copy(authorNoteDepth = it)
            }
            Numeric("每 N 轮注入（Frequency，0=停用）", local.authorNoteFrequency, 0..10000) {
                local = local.copy(authorNoteFrequency = it)
            }
            Pick("注入角色", MessageRole.entries, local.authorNoteRole) {
                local = local.copy(authorNoteRole = it)
            }
            Caption("对话绑定世界书")
            if (l.books.isEmpty()) Chip("前往创建世界书") { go(Lorebooks) }
            else
                l.books.forEach { b ->
                    Toggle(
                        b.name + if (b.isGlobal) "（全局已启用）" else "",
                        b.id in local.linkedLorebookIds,
                    ) {
                        local = local.copy(linkedLorebookIds = local.linkedLorebookIds.toggle(b.id))
                    }
                }
        }
    }

    Label("采样设置 · " + preset.name)
    Glass {
        Caption("最大上下文 Tokens（过小会导致早期历史被裁剪、失忆或场景跳转）")
        FlowPills {
            listOf(8192 to "8K", 16384 to "16K", 32768 to "32K", 65536 to "64K", 131072 to "128K")
                .forEach { (tokens, label) ->
                    Chip(label, g.maxContextTokens == tokens) {
                        g = g.copy(maxContextTokens = tokens)
                    }
                }
        }
        Settings(g, showAdvancedSamplers) { g = it }
        Toggle(
            if (showAdvancedSamplers) "收起完整 19 项酒馆采样器"
            else "展开完整 19 项酒馆采样器（Top-K / Min-P / DRY / XTC / Mirostat / 预填充 / 后处理）",
            showAdvancedSamplers,
        ) {
            showAdvancedSamplers = it
        }
    }

    Action("保存对话配置与采样参数") {
        if (optCustomDraft.trim() != pref.autoOptionsCustomPrompt) {
            preference { it.copy(autoOptionsCustomPrompt = optCustomDraft.trim()) }
        }
        update {
            val latestChat = chats.firstOrNull { it.id == chat.id } ?: return@update this
            val latestPreset = presets.firstOrNull { it.id == preset.id } ?: preset
            put(
                    latestChat.copy(
                        authorNote = local.authorNote,
                        authorNoteDepth = local.authorNoteDepth,
                        authorNoteFrequency = local.authorNoteFrequency,
                        authorNoteRole = local.authorNoteRole,
                        linkedLorebookIds = local.linkedLorebookIds,
                        autoOptionsOverride = local.autoOptionsOverride,
                    )
                )
                .put(latestPreset.copy(generationSettings = g, updatedAt = now()))
        }
        toast("已保存对话与采样设置")
        show("")
    }

    FlowPills {
        Chip("编辑当前预设积木") {
            show("")
            go(PresetEditor(preset.id))
        }
        Chip("文风不对？AI 调优") {
            show("")
            go(CopilotHub("文风调优", chat.id))
        }
        val export =
            writer(chat.title.safeFileName("chat") + ".jsonl") {
                val lib = repo.current
                val latest = lib.chats.firstOrNull { c -> c.id == chat.id } ?: chat
                val charName = lib.cards.firstOrNull { c -> c.id == latest.characterId }?.name.orEmpty()
                it.write(
                    JsonlTreeCodec.write(
                            latest,
                            lib.nodes,
                            lib.persona(latest).name,
                            charName,
                        )
                        .toByteArray(Charsets.UTF_8)
                )
            }
        Chip("导出 ST 对话 JSONL", click = export)
    }
}

@Composable
fun Ui.Memories(chat: ChatSession, onSummarize: () -> Unit = {}) {
    var summaryDraft by remember(chat.id, chat.summaryText) { mutableStateOf(chat.summaryText) }
    var editingSummary by remember(chat.id) { mutableStateOf(false) }
    var sumEnabled by remember(pref.summarizeConfig.enabled) { mutableStateOf(pref.summarizeConfig.enabled) }
    var autoEnabled by remember(pref.summarizeConfig.autoEveryTurns) { mutableStateOf(pref.summarizeConfig.autoEveryTurns > 0) }
    var autoTurnsText by remember(pref.summarizeConfig.autoEveryTurns) {
        mutableStateOf((pref.summarizeConfig.autoEveryTurns.takeIf { it > 0 } ?: 8).toString())
    }
    var maxChars by remember(pref.summarizeConfig.maxSummaryChars) {
        mutableStateOf(pref.summarizeConfig.maxSummaryChars.coerceIn(200, 10000))
    }
    var selectedProfileId by remember(pref.summarizeConfig.profileId) { mutableStateOf(pref.summarizeConfig.profileId) }
    var selectedPresetId by remember(pref.summarizeConfig.promptPresetId) { mutableStateOf(pref.summarizeConfig.promptPresetId) }
    var customPrompt by remember(pref.summarizeConfig.promptTemplate) { mutableStateOf(pref.summarizeConfig.promptTemplate) }
    var showAdvanced by remember(chat.id) { mutableStateOf(false) }
    var memory by remember(chat.id) { mutableStateOf("") }
    var docInput by remember(chat.id) { mutableStateOf("") }
    var ragQuery by remember(chat.id) { mutableStateOf("") }
    var k by remember(chat.id) { mutableStateOf("") }
    var v by remember(chat.id) { mutableStateOf("") }

    val prevSummary =
        remember(l.variables, chat.id) {
            l.variables
                .firstOrNull {
                    it.chatId == chat.id &&
                        it.key == com.barroute.engine.model.BuiltinDirectives.PREV_SUMMARY_KEY
                }
                ?.value
                .orEmpty()
        }
    val pinnedList = remember(l.memories, chat.id) { l.memories.filter { it.chatId == chat.id } }
    val pinnedChars = remember(pinnedList) { pinnedList.sumOf { it.text.length } }
    val isDark = pref.theme < 3
    val cardBg = if (isDark) Color(0xFF1A1B20) else ink.surface
    val cardStroke = if (isDark) Color(0x22FFFFFF) else ink.stroke

    fun saveAll() {
        val parsedTurns = autoTurnsText.trim().toIntOrNull()?.coerceIn(4, 30) ?: 8
        val nextCfg =
            pref.summarizeConfig.copy(
                enabled = sumEnabled,
                autoEveryTurns = if (autoEnabled) parsedTurns else 0,
                maxSummaryChars = maxChars,
                profileId = selectedProfileId,
                promptPresetId = selectedPresetId,
                promptTemplate = customPrompt.trim().ifBlank { pref.summarizeConfig.promptTemplate },
            )
        val trimmedSummary = summaryDraft.trim()
        preference { it.copy(summarizeConfig = nextCfg) }
        update {
            val ch = chats.firstOrNull { it.id == chat.id } ?: return@update this
            var next = this
            if (trimmedSummary != ch.summaryText && ch.summaryText.isNotBlank()) {
                next =
                    next.put(
                        ChatVariable(
                            chat.id,
                            com.barroute.engine.model.BuiltinDirectives.PREV_SUMMARY_KEY,
                            ch.summaryText,
                        )
                    )
            }
            next.put(ch.copy(summaryText = trimmedSummary, updatedAt = now()))
        }
        editingSummary = false
        toast("已保存记忆设置")
    }

    // 1. 记忆总结主开关卡片
    Row(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(cardBg)
            .border(0.6.dp, cardStroke, RoundedCornerShape(14.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(Icons.Rounded.Psychology, null, Modifier.size(26.dp), tint = ink.primary)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("记忆总结", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = ink.text)
            Text(
                if (sumEnabled) "已开启 · 对话将注入记忆内容（深度 @${pref.summarizeConfig.depth}）"
                else "已关闭 · 对话不注入剧情总结",
                fontSize = 11.5.sp,
                color = ink.muted,
            )
        }
        Switch(sumEnabled, { sumEnabled = it })
    }

    // 2. 自动总结与轮数提醒卡片
    Row(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(cardBg)
            .border(0.6.dp, cardStroke, RoundedCornerShape(14.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(Icons.Rounded.Sync, null, Modifier.size(24.dp), tint = ink.accent)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("自动总结", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = ink.text)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text("每", fontSize = 12.sp, color = ink.muted)
                BasicTextField(
                    value = autoTurnsText,
                    onValueChange = { raw -> autoTurnsText = raw.filter { it.isDigit() }.take(2) },
                    modifier =
                        Modifier.width(46.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(ink.bg)
                            .border(0.7.dp, cardStroke, RoundedCornerShape(6.dp))
                            .padding(vertical = 4.dp),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    textStyle = TextStyle(color = ink.text, fontSize = 12.5.sp, textAlign = TextAlign.Center),
                    cursorBrush = SolidColor(ink.primary),
                )
                Text("轮触发（关闭时改为底部提醒）", fontSize = 11.5.sp, color = ink.muted)
            }
            Text("建议轮数区间：6~10 轮（本地模型调用，无额外费用）", fontSize = 10.5.sp, color = ink.muted.copy(alpha = 0.8f))
        }
        Switch(autoEnabled, { autoEnabled = it })
    }

    // 3. 总结内容大卡片（字数计数 / 编辑 / 恢复上一次 / 立即总结）
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("总结内容", Modifier.weight(1f), fontSize = 13.5.sp, fontWeight = FontWeight.Medium, color = ink.text)
        Text("${summaryDraft.length}/$maxChars 字", fontSize = 11.5.sp, color = ink.muted)
    }
    Column(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(cardBg)
            .border(0.6.dp, cardStroke, RoundedCornerShape(14.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (editingSummary) {
            Field("编辑剧情总结", summaryDraft, 6) { summaryDraft = it }
        } else {
            Text(
                summaryDraft.ifBlank { "暂无总结内容，点击下方「立即总结」自动提炼当前剧情。" },
                color = if (summaryDraft.isBlank()) ink.muted else ink.text,
                fontSize = 13.sp,
                lineHeight = 20.sp,
            )
        }
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
        ) {
            Row(
                Modifier.clip(CircleShape)
                    .clickable {
                        editingSummary = !editingSummary
                        if (!editingSummary) toast("编辑完成，记得点击底部保存设置")
                    }
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(Icons.Rounded.Edit, null, Modifier.size(14.dp), tint = ink.text)
                Text(if (editingSummary) "完成编辑" else "编辑", fontSize = 12.sp, color = ink.text)
            }
            Row(
                Modifier.clip(CircleShape)
                    .clickable(enabled = prevSummary.isNotBlank()) {
                        if (prevSummary.isNotBlank()) {
                            summaryDraft = prevSummary
                            toast("已恢复上一版总结，点保存生效")
                        }
                    }
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(
                    Icons.Rounded.Restore,
                    null,
                    Modifier.size(14.dp),
                    tint = if (prevSummary.isNotBlank()) ink.text else ink.muted.copy(alpha = 0.45f),
                )
                Text(
                    "恢复上一次",
                    fontSize = 12.sp,
                    color = if (prevSummary.isNotBlank()) ink.text else ink.muted.copy(alpha = 0.45f),
                )
            }
            CompactPill("立即总结", chosen = true, icon = Icons.Rounded.AutoAwesome) {
                saveAll()
                onSummarize()
            }
        }
    }

    // 4. 总结字数上限档位
    Label("总结字数上限")
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(500 to "简洁", 1000 to "均衡", 2000 to "详尽", 4000 to "长篇").forEach { (limit, tag) ->
            val picked = maxChars == limit
            Column(
                Modifier.weight(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (picked) ink.primary.copy(alpha = 0.16f) else cardBg)
                    .border(
                        if (picked) 1.dp else 0.6.dp,
                        if (picked) ink.primary else cardStroke,
                        RoundedCornerShape(10.dp),
                    )
                    .clickable { maxChars = limit }
                    .padding(vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    "$limit",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (picked) ink.primary else ink.text,
                )
                Text(tag, fontSize = 10.5.sp, color = ink.muted)
            }
        }
    }

    // 5. 总结模型选择（纯本地模型配置档）
    Label("总结模型")
    Column(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(cardBg)
            .border(0.6.dp, cardStroke, RoundedCornerShape(14.dp))
            .padding(6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        @Composable
        fun ModelChoiceRow(title: String, sub: String, picked: Boolean, onClick: () -> Unit) {
            Row(
                Modifier.fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (picked) ink.primary.copy(alpha = 0.14f) else Color.Transparent)
                    .border(
                        if (picked) 0.8.dp else 0.dp,
                        if (picked) ink.primary else Color.Transparent,
                        RoundedCornerShape(10.dp),
                    )
                    .clickable(onClick = onClick)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Text(title, fontSize = 13.5.sp, color = ink.text)
                    if (sub.isNotBlank()) Text(sub, fontSize = 11.sp, color = ink.muted, maxLines = 1)
                }
                Icon(
                    if (picked) Icons.Rounded.RadioButtonChecked else Icons.Rounded.RadioButtonUnchecked,
                    null,
                    Modifier.size(20.dp),
                    tint = if (picked) ink.primary else ink.muted,
                )
            }
        }
        ModelChoiceRow(
            "跟随当前对话模型",
            l.profile(chat)?.modelId.orEmpty().ifBlank { "未配置默认模型" },
            selectedProfileId.isBlank(),
        ) { selectedProfileId = "" }
        l.profiles.forEach { prof ->
            ModelChoiceRow(prof.name, prof.modelId, selectedProfileId == prof.id) {
                selectedProfileId = prof.id
            }
        }
    }

    // 6. 总结提示词模板选择
    Label("总结提示词")
    Column(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(cardBg)
            .border(0.6.dp, cardStroke, RoundedCornerShape(14.dp))
            .padding(6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        com.barroute.engine.model.SummaryPromptPresets.all.forEach { preset ->
            val picked = selectedPresetId == preset.id
            Row(
                Modifier.fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (picked) ink.primary.copy(alpha = 0.14f) else Color.Transparent)
                    .border(
                        if (picked) 0.8.dp else 0.dp,
                        if (picked) ink.primary else Color.Transparent,
                        RoundedCornerShape(10.dp),
                    )
                    .clickable { selectedPresetId = preset.id }
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(preset.label, Modifier.weight(1f), fontSize = 13.5.sp, color = ink.text)
                Icon(
                    Icons.AutoMirrored.Rounded.HelpOutline,
                    "说明",
                    Modifier.size(18.dp).clickable { toast(preset.hint) },
                    tint = ink.muted,
                )
                Icon(
                    if (picked) Icons.Rounded.RadioButtonChecked else Icons.Rounded.RadioButtonUnchecked,
                    null,
                    Modifier.size(20.dp),
                    tint = if (picked) ink.primary else ink.muted,
                )
            }
        }
        if (selectedPresetId == "custom") {
            Box(Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
                Field("自定义总结提示词（支持 {{max}}）", customPrompt, 4) { customPrompt = it }
            }
        }
    }

    // 7. 记忆锚点（原钉选记忆）
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.PushPin, null, Modifier.size(16.dp), tint = ink.primary)
        Text(" 记忆锚点", Modifier.weight(1f), fontSize = 13.5.sp, fontWeight = FontWeight.Medium, color = ink.text)
        Text("${pinnedList.size} 条 · $pinnedChars 字", fontSize = 11.5.sp, color = ink.muted)
    }
    Caption("始终注入每次请求的上下文，适合锁死关键设定与重要承诺。")
    pinnedList.forEach { m ->
        key(m.id) {
            var text by remember(m.text) { mutableStateOf(m.text) }
            Glass {
                Field("记忆锚点", text, 2) { text = it }
                Strip {
                    Chip("更新") { save(m.copy(text = text)) }
                    Chip("移除") { update { without(m) } }
                }
            }
        }
    }
    Field("新记忆锚点", memory, 2) { memory = it }
    Chip("＋ 添加锚点") {
        if (memory.isNotBlank()) {
            save(MemoryEntry(newId(), chat.id, memory))
            memory = ""
        }
    }

    // 8. 底部保存设置主按钮
    Box(
        Modifier.fillMaxWidth()
            .padding(top = 6.dp)
            .height(44.dp)
            .clip(CircleShape)
            .background(ink.primary)
            .clickable { saveAll() },
        contentAlignment = Alignment.Center,
    ) {
        Text("保存设置", color = Color.White, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
    }

    // 高级区折叠：向量存储 RAG + 聊天变量（保持 100% 酒馆全功能不削减）
    Toggle("展开向量记忆与聊天变量（高级）", showAdvanced) { showAdvanced = it }
    if (!showAdvanced) return

    Label("向量存储长期记忆（Vector Storage）")
    Glass {
        Toggle("启用本地语义向量召回", pref.vectorConfig.enabled) { on ->
            preference { it.copy(vectorConfig = it.vectorConfig.copy(enabled = on)) }
        }
        Caption("自动索引早期对话与下方附加知识片段，每轮按相似度召回 Top-${pref.vectorConfig.topK}。")
        chat.vectorExtraDocs.forEachIndexed { idx, doc ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(doc, Modifier.weight(1f), fontSize = 12.sp, color = ink.muted, maxLines = 2)
                TextButton({
                    update {
                        chats.firstOrNull { it.id == chat.id }?.let { ch ->
                            put(
                                ch.copy(
                                    vectorExtraDocs =
                                        ch.vectorExtraDocs.filterIndexed { i, _ -> i != idx },
                                    updatedAt = now(),
                                )
                            )
                        } ?: this
                    }
                }) { Text("删") }
            }
        }
        Field("添加附加向量记忆片段", docInput, 2) { docInput = it }
        CompactPill("＋ 加入向量索引") {
            val cleaned = docInput.trim()
            if (cleaned.isNotBlank()) {
                update {
                    chats.firstOrNull { it.id == chat.id }?.let { ch ->
                        put(
                            ch.copy(
                                vectorExtraDocs = ch.vectorExtraDocs + cleaned,
                                updatedAt = now(),
                            )
                        )
                    } ?: this
                }
                docInput = ""
                toast("已加入本地向量库")
            }
        }
        Field("测试语义检索召回", ragQuery) { ragQuery = it }
        if (ragQuery.isNotBlank()) {
            val hits =
                remember(ragQuery, chat.vectorExtraDocs, l.nodes) {
                    VectorMemoryEngine.search(
                        ragQuery,
                        l.chain(chat),
                        chat.vectorExtraDocs,
                        pref.vectorConfig.copy(protectRecentMessages = 0, minScore = 0.08),
                    )
                }
            Caption("命中 ${hits.size} 条")
            hits.forEach { h ->
                Text(
                    "[${h.source} · ${"%.2f".format(h.score)}] ${h.text.take(80)}",
                    fontSize = 11.5.sp,
                    color = ink.thought,
                )
            }
        }
    }

    Label("聊天变量（与酒馆宏 & MVU 重前端实时互通）")
    l.variables
        .filter { it.chatId == chat.id && !it.key.startsWith("__br_") }
        .forEach { x ->
            Glass {
                Item(x.key, x.value) {
                    k = x.key
                    v = x.value
                }
                Chip("删除") { update { without(x) } }
            }
        }
    Field("变量名", k) { k = it }
    Field("值（支持纯文本或 MVU JSON）", v, 2) { v = it }
    Action("写入变量", k.isNotBlank()) {
        save(ChatVariable(chat.id, k.trim(), v))
        k = ""
        v = ""
    }
}

@Composable
fun Ui.Branches(chat: ChatSession, close: () -> Unit) {
    val nodes = l.nodes.filter { it.chatId == chat.id && it.deletedAt == null }
    val marks = l.bookmarks.filter { it.chatId == chat.id }
    var title by remember(chat.id) { mutableStateOf("") }
    Field("当前路线书签名称", title) { title = it }
    Chip("＋ 保存当前位置") {
        chat.activeLeafNodeId?.let {
            save(
                BranchBookmark(
                    newId(),
                    chat.id,
                    it,
                    title.ifBlank { "书签 ${marks.size + 1}" },
                    now(),
                )
            )
            title = ""
        }
    }
    fun jump(nodeId: String) {
        update {
            chats.firstOrNull { it.id == chat.id }?.let {
                put(it.copy(activeLeafNodeId = nodeId, updatedAt = now()))
            } ?: this
        }
        close()
    }
    marks.forEach { m ->
        Glass {
            val target = nodes.find { it.id == m.leafNodeId }
            val preview = target?.content?.let { RegexEngine.splitOptions(it).first }.orEmpty()
            Item(m.title, if (target != null) preview else "节点已不存在") {
                if (target != null) jump(m.leafNodeId)
            }
            Chip("删除书签") { update { without(m) } }
        }
    }
    Label("分支树")
    val branchLeaves =
        remember(nodes) {
            val parents = nodes.mapTo(HashSet()) { it.parentId }
            val byId = nodes.associateBy { it.id }
            val childCounts = nodes.groupingBy { it.parentId }.eachCount()
            nodes
                .filter { it.id !in parents }
                .map { leaf ->
                    val path = mutableListOf<com.barroute.engine.model.MessageNode>()
                    var cur: com.barroute.engine.model.MessageNode? = leaf
                    val seen = HashSet<String>()
                    while (cur != null && seen.add(cur.id)) {
                        path.add(cur)
                        cur = cur.parentId?.let { byId[it] }
                    }
                    path.reverse()
                    val route =
                        path
                            .filter { (childCounts[it.parentId] ?: 0) > 1 }
                            .joinToString(" › ") { "${it.siblingOrder + 1}" }
                    Triple(leaf, route, path.size)
                }
        }
    branchLeaves.forEach { (leaf, route, size) ->
        Item(
            "└ " +
                route.ifEmpty { "主线" } +
                "  ·  $size 楼" +
                if (leaf.id == chat.activeLeafNodeId) "  ✓" else "",
            RegexEngine.splitOptions(leaf.content).first,
        ) {
            jump(leaf.id)
        }
    }
}

@Composable
fun Ui.Inspection(chat: ChatSession, stored: PromptInspectionSnapshot?) {
    val snapshot =
        remember(
            stored,
            chat,
            l,
            pref.autoOptionsEnabled,
            pref.autoOptionsCount,
            pref.summarizeConfig,
            pref.vectorConfig,
        ) {
            stored
                ?: runCatching {
                        val input =
                            l.input(
                                chat,
                                autoOptionsGlobal = pref.autoOptionsEnabled,
                                autoOptionsCount = pref.autoOptionsCount,
                                summarizeConfig = pref.summarizeConfig,
                                vectorConfig = pref.vectorConfig,
                                extensionInjections =
                                    coordinator.extensionHost.injections.value.values.toList(),
                            )
                        val assembled = PromptPipeline.assemble(input)
                        val p = l.profile(chat)
                        assembled.inspection.copy(
                            payload =
                                p?.let {
                                    providers
                                        .getValue(it.providerType)
                                        .payload(it, assembled, input.generationSettings)
                                        .toString()
                                }
                        )
                    }
                    .getOrNull()
        }
    if (snapshot == null) {
        Caption("无法生成预览，请检查配置。")
        return
    }
    Caption(if (stored == null) "下一次发送预览 · 随机宏会重新求值" else "本次生成记录")
    Caption("未裁剪部分共约 ${snapshot.blocks.filterNot { it.cropped }.sumOf { it.tokens }} tokens")
    snapshot.blocks.forEach { b ->
        Glass {
            Label(
                b.source +
                    " · " +
                    b.message.role.name +
                    " · " +
                    b.tokens +
                    if (b.cropped) " 已裁剪" else ""
            )
            SelectionContainer { Text(b.message.content) }
        }
    }
    Label("最终 Payload")
    val formatter = remember { Json { prettyPrint = true } }
    val pretty =
        remember(snapshot) {
            runCatching {
                    formatter.encodeToString<JsonElement>(
                        snapshot.payload?.safeObj() ?: elem(snapshot.messages)
                    )
                }
                .getOrElse { encode(snapshot.messages) }
        }
    SelectionContainer { Text(pretty, fontFamily = FontFamily.Monospace, fontSize = 13.sp) }
}
