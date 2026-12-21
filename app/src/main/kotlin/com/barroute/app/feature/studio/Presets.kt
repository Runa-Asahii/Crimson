package com.barroute.app.feature.studio

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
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
import com.barroute.app.designsystem.replace
import com.barroute.app.designsystem.shape
import com.barroute.app.dynamicWriter
import com.barroute.app.navigation.Route.PresetEditor
import com.barroute.app.readFile
import com.barroute.data.seed.Seeds
import com.barroute.engine.cardio.StCodec
import com.barroute.engine.model.BuiltinDirectives
import com.barroute.engine.model.ConfigSnapshot
import com.barroute.engine.model.GenerationSettings
import com.barroute.engine.model.InjectionPosition
import com.barroute.engine.model.MessageRole
import com.barroute.engine.model.PromptBlock
import com.barroute.engine.model.PromptBlockMarker
import com.barroute.engine.model.PromptPostProcessing
import com.barroute.engine.model.PromptPreset
import com.barroute.engine.model.decode
import com.barroute.engine.model.elem
import com.barroute.engine.model.encode
import com.barroute.engine.model.json
import com.barroute.engine.model.newId
import com.barroute.engine.model.now
import com.barroute.engine.model.obj
import com.barroute.engine.model.patch
import com.barroute.engine.model.safeFileName
import com.barroute.engine.model.snake
import java.text.DateFormat
import java.util.Date
import kotlin.math.roundToInt
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

@Composable
fun Ui.PresetList() {
    val load = readFile {
        repo.save(StCodec.preset(it.decodeToString().removePrefix("\uFEFF").obj()))
    }
    val export = dynamicWriter()
    Page("提示词预设") {
        Strip {
            Chip("导入 ST JSON", click = load)
            Chip("＋ 新建") {
                val p = Seeds.preset().copy(name = "新预设", isDefault = false)
                act {
                    repo.save(p)
                    go(PresetEditor(p.id))
                }
            }
        }
        l.presets
            .sortedByDescending { it.isDefault }
            .forEach { p ->
                key(p.id) {
                    Glass {
                        Item(
                            (if (p.isDefault) "★ " else "") + p.name,
                            "${p.blocks.count{it.enabled}} 个积木  ·  ${p.generationSettings.maxContextTokens} 上下文",
                        ) {
                            go(PresetEditor(p.id))
                        }
                        Strip {
                            Chip("设为默认", p.isDefault) {
                                update {
                                    copy(presets = presets.map { it.copy(isDefault = it.id == p.id) })
                                }
                            }
                            Chip("复制") {
                                save(p.copy(id = newId(), name = p.name + " · 副本", isDefault = false))
                            }
                            Chip("导出") {
                                export(p.name.safeFileName("preset") + ".json") {
                                    it.write(StCodec.export(p).toString().toByteArray(Charsets.UTF_8))
                                }
                            }
                            if (l.presets.size > 1)
                                Chip("删除") {
                                    update {
                                        if (presets.size > 1) {
                                            val remaining = without(p)
                                            if (
                                                p.isDefault &&
                                                    remaining.presets.none { it.isDefault } &&
                                                    remaining.presets.isNotEmpty()
                                            ) {
                                                remaining.put(
                                                    remaining.presets.first().copy(isDefault = true)
                                                )
                                            } else {
                                                remaining
                                            }
                                        } else this
                                    }
                                }
                        }
                    }
                }
            }
    }
}

private val samplerLabels =
    mapOf(
        "maxContextTokens" to "最大上下文 Tokens（max_context）",
        "topP" to "Top P 核采样（推荐 0.85–0.95）",
        "topK" to "Top K 候选数（0 停用）",
        "minP" to "Min P 最小概率（本地推荐 0.05）",
        "typicalP" to "Typical P 典型采样（1.0 停用）",
        "tfsZ" to "TFS Z 尾自由采样（1.0 停用）",
        "repetitionPenalty" to "重复惩罚（repeat_penalty，推荐 1.05–1.15）",
        "frequencyPenalty" to "频率惩罚（frequency_penalty）",
        "presencePenalty" to "存在惩罚（presence_penalty）",
        "dryMultiplier" to "DRY 防复读倍率（0 停用）",
        "dryBase" to "DRY 底数（默认 1.75）",
        "dryAllowedLength" to "DRY 允许重复词长（默认 2）",
        "xtcProbability" to "XTC 概率（0 停用）",
        "xtcThreshold" to "XTC 阈值（默认 0.1）",
        "mirostatMode" to "Mirostat 模式（0 停用 / 1 / 2）",
        "mirostatTau" to "Mirostat Tau（默认 5.0）",
        "mirostatEta" to "Mirostat Eta（默认 0.1）",
        "seed" to "随机种子（-1 为随机）",
        "thinkingBudgetTokens" to "思考预算 Tokens",
    )

@Composable
fun Settings(g: GenerationSettings, expert: Boolean, change: (GenerationSettings) -> Unit) {
    Label("温度   ${"%.2f".format(g.temperature)}")
    Slider(
        g.temperature.toFloat().coerceIn(0f, 2f),
        { change(g.copy(temperature = (it * 100).roundToInt() / 100.0)) },
        valueRange = 0f..2f,
    )
    Label("回复长度   ${g.maxResponseTokens} tokens")
    Slider(
        g.maxResponseTokens.toFloat().coerceIn(64f, 8192f),
        { change(g.copy(maxResponseTokens = (it / 64).roundToInt() * 64)) },
        valueRange = 64f..8192f,
    )
    Toggle("流式输出", g.stream) { change(g.copy(stream = it)) }
    Toggle("随回复生成灵感选项", g.enableOptionsHintInjection) {
        change(g.copy(enableOptionsHintInjection = it))
    }
    if (g.enableOptionsHintInjection) Caption("回复末尾附上三个可选行动，格式为 <options>选项A|选项B|选项C</options>。")
    Toggle("启用思考", g.enableThinking) { change(g.copy(enableThinking = it)) }
    if (expert) {
        Pick("提示词后处理", PromptPostProcessing.entries, g.postProcessing) {
            change(g.copy(postProcessing = it))
        }
        Field("助手预填充", g.assistantPrefill, 2) { change(g.copy(assistantPrefill = it)) }
        var stopsRaw by remember { mutableStateOf(g.stopStrings.joinToString("\n")) }
        var stopsFocused by remember { mutableStateOf(false) }
        LaunchedEffect(g.stopStrings) {
            if (!stopsFocused) stopsRaw = g.stopStrings.joinToString("\n")
        }
        OutlinedTextField(
            value = stopsRaw,
            onValueChange = { s ->
                stopsRaw = s
                change(g.copy(stopStrings = s.lines().filter { it.isNotBlank() }))
            },
            modifier =
                Modifier.fillMaxWidth().onFocusChanged { st ->
                    stopsFocused = st.isFocused
                    if (!st.isFocused) stopsRaw = g.stopStrings.joinToString("\n")
                },
            label = { Text("停止字符串 · 每行一条") },
            minLines = 2,
            maxLines = 6,
            shape = shape,
        )
        val obj = elem(g).jsonObject
        obj.filter { (k, v) ->
                k !in setOf("temperature", "maxResponseTokens") &&
                    v is JsonPrimitive &&
                    !v.isString &&
                    v.doubleOrNull != null
            }
            .forEach { (k, v) ->
                key(k) {
                    var raw by remember { mutableStateOf(v.jsonPrimitive.content) }
                    var focused by remember { mutableStateOf(false) }
                    LaunchedEffect(v) { if (!focused) raw = v.jsonPrimitive.content }
                    val invalid = raw.trim().toDoubleOrNull()?.isFinite() != true
                    OutlinedTextField(
                        raw,
                        { s ->
                            raw = s
                            val trimmed = s.trim()
                            val n = trimmed.toDoubleOrNull()
                            if (n != null && n.isFinite())
                                runCatching {
                                    val next =
                                        json.decodeFromJsonElement<GenerationSettings>(
                                            obj.patch { put(k, json.parseToJsonElement(trimmed)) }
                                        )
                                    if (next.maxResponseTokens > 0 && next.maxContextTokens > 0)
                                        change(next)
                                }
                        },
                        Modifier.fillMaxWidth().onFocusChanged {
                            focused = it.isFocused
                            if (!focused) raw = v.jsonPrimitive.content
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        label = { Text(samplerLabels[k] ?: k.snake()) },
                        isError = invalid,
                    )
                }
            }
    }
}

@Composable
fun Ui.EditPreset(id: String) {
    val original = l.presets.find { it.id == id } ?: return
    var p by remember(id) { mutableStateOf(original) }
    var edit by remember { mutableIntStateOf(-1) }
    var drag by remember { mutableStateOf<String?>(null) }
    var offset by remember { mutableFloatStateOf(0f) }
    val step = with(LocalDensity.current) { 68.dp.toPx() }
    fun move(from: Int, to: Int) {
        if (to in p.blocks.indices && from in p.blocks.indices)
            p = p.copy(blocks = p.blocks.toMutableList().apply { add(to, removeAt(from)) })
    }
    Page(
        "预设编辑",
        actions = {
            TextButton({
                act {
                    repo.update {
                        val withSnap =
                            if (p != original)
                                put(
                                    ConfigSnapshot(
                                        newId(),
                                        "PRESET",
                                        original.id,
                                        "手动编辑前备份",
                                        encode(original),
                                        now(),
                                    )
                                )
                            else this
                        withSnap.put(
                            p.copy(
                                name = p.name.trim().ifBlank { "未命名预设" },
                                generationSettings =
                                    p.generationSettings.copy(
                                        stopStrings = p.generationSettings.stopStrings.filter { it.isNotBlank() }
                                    ),
                                updatedAt = now(),
                            )
                        )
                    }
                    back()
                }
            }) {
                Text("保存")
            }
        },
    ) {
        Field("名称", p.name) { p = p.copy(name = it) }
        Caption("拖动左侧手柄排序，点按名称编辑积木。")
        Column {
            p.blocks.forEachIndexed { i, b ->
                key(b.identifier) {
                    Row(
                        Modifier.fillMaxWidth()
                            .height(68.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(
                                if (drag == b.identifier) ink.primary.copy(alpha = .2f)
                                else ink.glass
                            ),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            Icons.Rounded.DragHandle,
                            "拖动排序",
                            Modifier.size(48.dp)
                                .pointerInput(b.identifier) {
                                    detectDragGestures(
                                        onDragStart = {
                                            drag = b.identifier
                                            offset = 0f
                                        },
                                        onDragCancel = { drag = null },
                                        onDragEnd = { drag = null },
                                    ) { event, amount ->
                                        event.consume()
                                        offset += amount.y
                                        if (kotlin.math.abs(offset) >= step * .75f) {
                                            val from =
                                                p.blocks.indexOfFirst {
                                                    it.identifier == b.identifier
                                                }
                                            move(from, from + if (offset > 0) 1 else -1)
                                            offset = 0f
                                        }
                                    }
                                }
                                .padding(10.dp),
                        )
                        Text(
                            b.name +
                                (if (b.injectionPosition == InjectionPosition.IN_CHAT_DEPTH)
                                    "  @${b.injectionDepth}"
                                else ""),
                            Modifier.weight(1f).clickable { edit = i }.padding(vertical = 12.dp),
                            maxLines = 2,
                        )
                        Switch(
                            b.enabled,
                            { p = p.copy(blocks = p.blocks.replace(i, b.copy(enabled = it))) },
                        )
                    }
                }
            }
        }
        Chip("＋ 文本积木") {
            p = p.copy(blocks = p.blocks + PromptBlock(newId(), "自定义"))
            edit = p.blocks.lastIndex
        }
        Caption("常用约束模板（点击一键插入到深度 @0，可自由编辑或开关）")
        FlowPills {
            BuiltinDirectives.all.forEach { d ->
                val exists = p.blocks.any { it.identifier == d.id || it.name == d.label }
                Chip(if (exists) "✓ ${d.label}" else "＋ ${d.label}", exists) {
                    if (exists) {
                        toast("已存在「${d.label}」积木")
                    } else {
                        p =
                            p.copy(
                                blocks =
                                    p.blocks +
                                        PromptBlock(
                                            identifier = d.id,
                                            name = d.label,
                                            role = MessageRole.SYSTEM,
                                            content = d.content,
                                            enabled = true,
                                            marker = PromptBlockMarker.NONE,
                                            injectionPosition = InjectionPosition.IN_CHAT_DEPTH,
                                            injectionDepth = 0,
                                        )
                            )
                        toast("已插入「${d.label}」（记得点击右上角保存）")
                    }
                }
            }
        }
        Glass { Settings(p.generationSettings, true) { p = p.copy(generationSettings = it) } }
        Label("历史快照")
        val dateFmt = remember { DateFormat.getDateTimeInstance() }
        l.snapshots
            .filter { it.targetId == id }
            .forEach { s ->
                Item(
                    s.summary,
                    dateFmt.format(Date(s.createdAt)) + " · 点按回滚",
                ) {
                    val restored = runCatching { decode<PromptPreset>(s.payloadJson) }.getOrNull()
                    if (restored != null) {
                        p = restored
                        save(restored)
                        toast("已回滚预设")
                    } else {
                        toast("该历史快照格式不兼容，无法回滚")
                    }
                }
            }
    }
    p.blocks.getOrNull(edit)?.let { b ->
        fun put(next: PromptBlock) {
            p = p.copy(blocks = p.blocks.replace(edit, next))
        }
        Sheet("积木设置", { edit = -1 }) {
            Field("名称", b.name) { put(b.copy(name = it)) }
            Caption(b.marker.name)
            Pick("角色", MessageRole.entries, b.role) { put(b.copy(role = it)) }
            if (
                b.marker in
                    listOf(
                        PromptBlockMarker.NONE,
                        PromptBlockMarker.MAIN,
                        PromptBlockMarker.POST_HISTORY,
                        PromptBlockMarker.NSFW_AUXILIARY,
                    )
            ) {
                Field("提示词", b.content, 5) { put(b.copy(content = it)) }
                Toggle("禁止角色覆盖", b.forbidOverrides) { put(b.copy(forbidOverrides = it)) }
                Toggle("按深度注入", b.injectionPosition == InjectionPosition.IN_CHAT_DEPTH) {
                    put(
                        b.copy(
                            injectionPosition =
                                if (it) InjectionPosition.IN_CHAT_DEPTH
                                else InjectionPosition.RELATIVE
                        )
                    )
                }
                Numeric("深度", b.injectionDepth, 0..1000) { put(b.copy(injectionDepth = it)) }
            }
            Strip {
                Chip("上移") {
                    move(edit, edit - 1)
                    edit = -1
                }
                Chip("下移") {
                    move(edit, edit + 1)
                    edit = -1
                }
                if (b.marker == PromptBlockMarker.NONE)
                    Chip("删除") {
                        p = p.copy(blocks = p.blocks - b)
                        edit = -1
                    }
            }
            Action("完成") { edit = -1 }
        }
    }
}
