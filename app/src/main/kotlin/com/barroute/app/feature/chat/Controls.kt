package com.barroute.app.feature.chat

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
            chats.firstOrNull { it.id == chat.id }?.let { put(it.copy(activePresetId = v.id)) }
                ?: this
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
    var memory by remember(chat.id) { mutableStateOf("") }
    var docInput by remember(chat.id) { mutableStateOf("") }
    var ragQuery by remember(chat.id) { mutableStateOf("") }
    var k by remember(chat.id) { mutableStateOf("") }
    var v by remember(chat.id) { mutableStateOf("") }

    Label("剧情总结（Summarize 扩展）")
    Glass {
        Caption(
            if (pref.summarizeConfig.enabled)
                "已开启自动注入（深度 @${pref.summarizeConfig.depth}）。可点下方按钮由 AI 一键总结当前剧情，也可手动修订。"
            else "当前总结注入已关闭，可在扩展中心开启。"
        )
        Field("当前存档剧情摘要", summaryDraft, 4) { summaryDraft = it }
        FlowPills {
            CompactPill("✨ AI 一键总结剧情", chosen = true) { onSummarize() }
            CompactPill("保存摘要") {
                val text = summaryDraft.trim()
                update {
                    chats.firstOrNull { it.id == chat.id }?.let {
                        put(it.copy(summaryText = text, updatedAt = now()))
                    } ?: this
                }
                toast("已保存剧情摘要")
            }
            if (summaryDraft.isNotBlank()) {
                CompactPill("清空") {
                    summaryDraft = ""
                    update {
                        chats.firstOrNull { it.id == chat.id }?.let {
                            put(it.copy(summaryText = "", summaryUpToCount = 0, updatedAt = now()))
                        } ?: this
                    }
                }
            }
        }
    }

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

    Label("钉选记忆")
    Caption("钉选记忆会进入每次发送的上下文。")
    l.memories
        .filter { it.chatId == chat.id }
        .forEach { m ->
            key(m.id) {
                var text by remember(m.text) { mutableStateOf(m.text) }
                Glass {
                    Field("记忆", text, 2) { text = it }
                    Strip {
                        Chip("更新") { save(m.copy(text = text)) }
                        Chip("移除") { update { without(m) } }
                    }
                }
            }
        }
    Field("新记忆", memory, 2) { memory = it }
    Chip("＋ 钉选") {
        if (memory.isNotBlank()) {
            save(MemoryEntry(newId(), chat.id, memory))
            memory = ""
        }
    }
    Label("聊天变量（与酒馆宏 & MVU 重前端实时互通）")
    l.variables
        .filter { it.chatId == chat.id }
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
