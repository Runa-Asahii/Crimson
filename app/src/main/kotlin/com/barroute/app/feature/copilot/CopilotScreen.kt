package com.barroute.app.feature.copilot

import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import com.barroute.app.Ui
import com.barroute.app.designsystem.Action
import com.barroute.app.designsystem.Caption
import com.barroute.app.designsystem.Chip
import com.barroute.app.designsystem.Field
import com.barroute.app.designsystem.Glass
import com.barroute.app.designsystem.Item
import com.barroute.app.designsystem.Label
import com.barroute.app.designsystem.Page
import com.barroute.app.designsystem.Pick
import com.barroute.app.designsystem.Title
import com.barroute.app.designsystem.ink
import com.barroute.app.navigation.Route.CharacterDetail
import com.barroute.app.navigation.Route.Connections
import com.barroute.app.navigation.Route.CopilotHub
import com.barroute.app.navigation.Route.PresetEditor
import com.barroute.app.service.ask
import com.barroute.engine.cardio.CardCodec
import com.barroute.engine.copilot.ConnectionDoctor
import com.barroute.engine.copilot.Copilot
import com.barroute.engine.model.ConfigSnapshot
import com.barroute.engine.model.PromptBlock
import com.barroute.engine.model.PromptBlockMarker
import com.barroute.engine.model.encode
import com.barroute.engine.model.newId
import com.barroute.engine.model.now
import com.barroute.engine.model.str
import com.barroute.network.provider.asAppError
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

private val safeErrorSummaryRe = Regex("""[a-zA-Z0-9_ .:/-]{1,64}""")

@Composable
fun Ui.CopilotScreen(route: CopilotHub) {
    var tool by rememberSaveable { mutableStateOf(route.initialTool ?: "连线医生") }
    val chat = l.chats.find { it.id == route.contextId }
    var presetId by remember { mutableStateOf(l.preset(chat).id) }
    val preset = l.presets.find { it.id == presetId } ?: l.preset(chat)
    val main = preset.blocks.firstOrNull { it.marker == PromptBlockMarker.MAIN }
    val postBlock = preset.blocks.firstOrNull { it.marker == PromptBlockMarker.POST_HISTORY }
    val before = buildJsonObject {
        put("main", main?.content.orEmpty())
        put("temperature", preset.generationSettings.temperature)
        put("post_history", postBlock?.content.orEmpty())
        put("min_p", preset.generationSettings.minP)
        put("repetition_penalty", preset.generationSettings.repetitionPenalty)
    }
    var profileId by remember {
        mutableStateOf((l.profiles.firstOrNull { it.isCopilotDefault } ?: l.profile(chat))?.id)
    }
    val p = l.profiles.find { it.id == profileId } ?: l.profile(chat)
    val scope = rememberCoroutineScope()
    var job by remember { mutableStateOf<Job?>(null) }
    var busy by remember { mutableStateOf(false) }
    Page("AI 调校助手") {
        Pick("选择工具", listOf("连线医生", "捏卡", "文风调优"), tool, { if (it == "捏卡") "一句话捏卡" else it }) {
            if (!busy) tool = it
        }
        var idea by rememberSaveable(tool) {
            mutableStateOf(
                if (tool == "连线医生")
                    route.contextId?.takeUnless { chat != null } ?: "ConnectException"
                else ""
            )
        }
        key(tool, preset.id) {
            var result by remember { mutableStateOf<JsonObject?>(null) }
            var status by remember { mutableStateOf("") }
            var fallback by remember { mutableStateOf(false) }
            var values by remember { mutableStateOf(mapOf<String, String>()) }
            val fields = Copilot.fields[tool].orEmpty()
            val clip = LocalClipboardManager.current
            if (tool == "连线医生") {
                Pick(
                    "常见错误",
                    listOf(
                        "ConnectException",
                        "SocketTimeoutException",
                        "401",
                        "403",
                        "404",
                        "400 top_k",
                        "429",
                        "Unknown",
                    ),
                    idea,
                ) {
                    idea = it
                }
                val d = ConnectionDoctor.diagnose(idea)
                Glass {
                    Label("本地诊断")
                    Text(d.reason)
                    if (d.command.isNotBlank())
                        Chip("复制修复命令") { clip.setText(AnnotatedString(d.command)) }
                    Item("前往模型配置档修复") { go(Connections) }
                }
            } else {
                if (tool == "文风调优")
                    Pick("要修改的预设", l.presets, preset, { it.name }) { if (!busy) presetId = it.id }
                Field(if (tool == "捏卡") "用一句话描述角色" else "你希望怎样调整文风？", idea, 4) { idea = it }
            }
            if (p == null) Item("先连接一个模型", "本地诊断无需模型") { go(Connections) }
            else {
                Pick("助手使用的模型", l.profiles, p, { it.name }) { profileId = it.id }
                val info =
                    when (tool) {
                        "连线医生" ->
                            "错误类型 " +
                                idea
                                    .takeIf { it.matches(safeErrorSummaryRe) }
                                    .orEmpty()
                        "文风调优" -> idea + "\n当前预设 " + before
                        else -> idea
                    }
                val request = Copilot.request(tool, info)
                var show by remember { mutableStateOf(false) }
                Chip("查看发送内容", show) { show = !show }
                if (show) Glass { Text(request) }
                if (busy) OutlinedButton({ job?.cancel() }) { Text("停止") }
                else
                    Action(if (tool == "连线医生") "分析脱敏错误" else "生成预览", idea.isNotBlank()) {
                        busy = true
                        status = ""
                        result = null
                        fallback = false
                        job =
                            scope.launch {
                                try {
                                    for (attempt in 1..2) {
                                        status = "正在生成 · $attempt / 2"
                                        val text =
                                            withContext(Dispatchers.IO) { repo.ask(p, request) }
                                        result =
                                            runCatching { Copilot.parse(tool, text) }.getOrNull()
                                        if (result != null) break
                                    }
                                    if (result == null) {
                                        fallback = true
                                        values = emptyMap()
                                        for (k in fields) {
                                            status = "分步生成 · $k"
                                            val single =
                                                withContext(Dispatchers.IO) {
                                                    repo.ask(
                                                        p,
                                                        "$info\n已有字段 $values\n请完成$tool，仅返回 $k 对应的纯文本值，temperature 只写 0 到 2 的数字。",
                                                    )
                                                }
                                            values = values + (k to single.trim())
                                        }
                                    }
                                    status = ""
                                } catch (e: CancellationException) {
                                    if (!scope.isActive) throw e
                                    status = "已停止"
                                } catch (e: Exception) {
                                    status = e.asAppError(p).userMessage
                                } finally {
                                    busy = false
                                }
                            }
                    }
            }
            if (status.isNotBlank()) Caption(status)
            if (fallback && !busy) {
                Caption("已切换为分步填写，请核对各字段。")
                fields.forEach { k ->
                    Field(k, values[k].orEmpty(), 2) { values = values + (k to it) }
                }
                Action("校验并预览") {
                    result = runCatching { Copilot.parse(tool, encode(values)) }.getOrNull()
                    if (result == null) toast("请检查必填项及温度范围")
                }
            }
            result?.let { o ->
                when (tool) {
                    "连线医生" ->
                        Glass {
                            Label(o.str("cause"))
                            Text(o.str("solution"))
                            Chip("复制建议") { clip.setText(AnnotatedString(o.str("solution"))) }
                        }
                    "捏卡" -> {
                        val card =
                            remember(o) {
                                runCatching { CardCodec.parse(o).card.copy(specVersion = 3) }
                                    .getOrNull()
                            }
                        if (card == null) {
                            Glass { Caption("角色卡字段解析失败，请点击重新生成或分步填写。") }
                        } else {
                            Glass {
                                Title(card.name)
                                if (card.tags.isNotEmpty()) Caption(card.tags.joinToString(" · "))
                                Text(card.description)
                                Caption(card.personality)
                                Text(card.scenario)
                                Text(card.firstMessage)
                                if (card.alternateGreetings.isNotEmpty())
                                    Caption("另含 ${card.alternateGreetings.size} 条备选开场路线")
                            }
                            Action("保存并前往形象工坊 / 详情") {
                                act {
                                    repo.save(card)
                                    go(CharacterDetail(card.id))
                                }
                            }
                        }
                    }
                    else -> {
                        Copilot.diff(before, o)
                            .filter { (k, pair) ->
                                k in o &&
                                    pair.first.toDoubleOrNull()?.let { a ->
                                        pair.second.toDoubleOrNull()?.let { b -> a != b }
                                    } ?: (pair.first != pair.second)
                            }
                            .forEach { (field, pair) ->
                                Glass {
                                    Label(field)
                                    Caption("修改前")
                                    Text(pair.first, color = ink.muted)
                                    Caption("修改后")
                                    Text(pair.second, color = ink.thought)
                                }
                            }
                        Action("应用并保存快照") {
                            act {
                                repo.update {
                                    val fresh = presets.firstOrNull { it.id == preset.id } ?: preset
                                    val freshMain =
                                        fresh.blocks.firstOrNull { it.marker == PromptBlockMarker.MAIN }
                                    val freshPost =
                                        fresh.blocks.firstOrNull { it.marker == PromptBlockMarker.POST_HISTORY }
                                    val newMainText =
                                        o.str("main").ifBlank { freshMain?.content.orEmpty() }
                                    val block =
                                        freshMain?.copy(content = newMainText)
                                            ?: PromptBlock(
                                                "main",
                                                "主提示词",
                                                content = newMainText,
                                                marker = PromptBlockMarker.MAIN,
                                            )
                                    var blocks =
                                        if (freshMain == null) listOf(block) + fresh.blocks
                                        else fresh.blocks.map { if (it == freshMain) block else it }
                                    val newPost =
                                        o.str("post_history").takeIf { "post_history" in o && it.isNotBlank() }
                                    if (newPost != null) {
                                        blocks =
                                            if (freshPost != null)
                                                blocks.map { if (it == freshPost) it.copy(content = newPost) else it }
                                            else
                                                blocks +
                                                    PromptBlock(
                                                        "postHistory",
                                                        "历史后指令",
                                                        content = newPost,
                                                        marker = PromptBlockMarker.POST_HISTORY,
                                                    )
                                    }
                                    val nextMinP =
                                        o.str("min_p").toDoubleOrNull()?.takeIf { it in 0.0..1.0 }
                                            ?: fresh.generationSettings.minP
                                    val nextRep =
                                        o.str("repetition_penalty").toDoubleOrNull()?.takeIf { it in 0.5..2.0 }
                                            ?: fresh.generationSettings.repetitionPenalty
                                    val next =
                                        fresh.copy(
                                            blocks = blocks,
                                            generationSettings =
                                                fresh.generationSettings.copy(
                                                    temperature =
                                                        o.str("temperature")
                                                            .toDoubleOrNull()
                                                            ?.coerceIn(0.0, 2.0)
                                                            ?: fresh.generationSettings.temperature,
                                                    minP = nextMinP,
                                                    repetitionPenalty = nextRep,
                                                ),
                                            updatedAt = now(),
                                        )
                                    put(
                                            ConfigSnapshot(
                                                newId(),
                                                "PRESET",
                                                fresh.id,
                                                "AI 文风调优前备份",
                                                encode(fresh),
                                                now(),
                                            )
                                        )
                                        .put(next)
                                }
                                result = null
                                toast("已应用，可在预设历史快照中回滚")
                            }
                        }
                    }
                }
            }
            if (tool == "文风调优") Item("历史快照与回滚") { go(PresetEditor(preset.id)) }
        }
    }
}
