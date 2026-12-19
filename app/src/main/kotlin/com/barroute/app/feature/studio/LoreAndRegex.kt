package com.barroute.app.feature.studio

import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.barroute.app.Ui
import com.barroute.app.designsystem.Action
import com.barroute.app.designsystem.Caption
import com.barroute.app.designsystem.Chip
import com.barroute.app.designsystem.Field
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
import com.barroute.app.designsystem.toggle
import com.barroute.app.dynamicWriter
import com.barroute.app.feature.chat.RichText
import com.barroute.app.navigation.Route.LorebookEditor
import com.barroute.app.readFile
import com.barroute.engine.cardio.StCodec
import com.barroute.engine.lorebook.LorebookEngine
import com.barroute.engine.model.LoreEntry
import com.barroute.engine.model.LorePosition
import com.barroute.engine.model.Lorebook
import com.barroute.engine.model.MessageRole
import com.barroute.engine.model.RegexPlacement
import com.barroute.engine.model.RegexScript
import com.barroute.engine.model.SelectiveLogic
import com.barroute.engine.model.json
import com.barroute.engine.model.newId
import com.barroute.engine.model.now
import com.barroute.engine.model.obj
import com.barroute.engine.model.safeFileName
import com.barroute.engine.regex.RegexEngine
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.jsonObject

@Composable
fun Ui.BookList() {
    val load = readFile {
        repo.save(StCodec.lore(it.decodeToString().removePrefix("\uFEFF").obj()))
    }
    val export = dynamicWriter()
    Page("世界书") {
        Strip {
            Chip("导入 ST JSON", click = load)
            Chip("＋ 新建世界书") {
                val b = Lorebook(newId(), "新世界书", updatedAt = now())
                act {
                    repo.save(b)
                    go(LorebookEditor(b.id))
                }
            }
        }
        l.books.forEach { b ->
            key(b.id) {
                Glass {
                    Item(b.name, "${b.entries.size} 条  ·  ${b.tokenBudget} tokens") {
                        go(LorebookEditor(b.id))
                    }
                    Strip {
                        Chip("全局生效", b.isGlobal) {
                            update {
                                books.firstOrNull { it.id == b.id }?.let { fresh ->
                                    put(fresh.copy(isGlobal = !fresh.isGlobal, updatedAt = now()))
                                } ?: this
                            }
                        }
                        Chip("导出 JSON") {
                            export(b.name.safeFileName("lorebook") + ".json") {
                                it.write(StCodec.export(b).toString().toByteArray(Charsets.UTF_8))
                            }
                        }
                        Chip("删除") { update { without(b) } }
                    }
                }
            }
        }
    }
}

@Composable
fun Ui.EditBook(id: String) {
    val initial = l.books.find { it.id == id } ?: return
    var b by remember(id) { mutableStateOf(initial) }
    var edit by remember { mutableIntStateOf(-1) }
    var sample by remember { mutableStateOf("") }
    var turn by remember { mutableIntStateOf(1) }
    Page(
        "世界书编辑",
        actions = {
            TextButton({
                act {
                    repo.save(
                        b.copy(
                            name = b.name.trim().ifBlank { "未命名世界书" },
                            scanDepth = b.scanDepth.coerceAtLeast(0),
                            tokenBudget = b.tokenBudget.coerceAtLeast(0),
                            maxRecursionSteps = b.maxRecursionSteps.coerceAtLeast(1),
                            updatedAt = now(),
                        )
                    )
                    back()
                }
            }) {
                Text("保存")
            }
        },
    ) {
        Field("名称", b.name) { b = b.copy(name = it) }
        Field("说明", b.description, 2) { b = b.copy(description = it) }
        Toggle("全局生效", b.isGlobal) { b = b.copy(isGlobal = it) }
        Numeric("扫描消息数", b.scanDepth) { b = b.copy(scanDepth = it) }
        Numeric("Token 预算", b.tokenBudget) { b = b.copy(tokenBudget = it) }
        Toggle("递归扫描", b.recursiveScanning) { b = b.copy(recursiveScanning = it) }
        if (b.recursiveScanning)
            Numeric("最大递归次数", b.maxRecursionSteps) { b = b.copy(maxRecursionSteps = it) }
        Glass {
            Label("实时触发测试")
            Field("模拟消息 · 每行一条", sample, 3) { sample = it }
            Numeric("当前轮次", turn) { turn = it }
            val hits =
                remember(b, sample, turn) { LorebookEngine.scan(listOf(b), sample.lines(), turn) }
            Caption("命中 ${hits.hits.size} 条 · ${hits.tokens} tokens")
            hits.hits.forEach { Text(it.comment + " · " + it.content, color = ink.thought) }
        }
        Action("＋ 新条目") {
            b =
                b.copy(
                    entries = b.entries + LoreEntry((b.entries.maxOfOrNull { it.uid } ?: -1) + 1)
                )
            edit = b.entries.lastIndex
        }
        b.entries.forEachIndexed { i, e ->
            Glass {
                Item(
                    e.comment.ifBlank { "条目 ${e.uid}" },
                    e.keys.joinToString() + "  ·  " + e.content,
                ) {
                    edit = i
                }
                Toggle("启用", e.enabled) {
                    b = b.copy(entries = b.entries.replace(i, e.copy(enabled = it)))
                }
            }
        }
    }
    b.entries.getOrNull(edit)?.let { e ->
        fun set(v: LoreEntry) {
            b = b.copy(entries = b.entries.replace(edit, v))
        }
        Sheet("世界书条目", { edit = -1 }) {
            key(e.uid) {
                var primary by remember { mutableStateOf(e.keys.joinToString("\n")) }
                var secondary by remember { mutableStateOf(e.secondaryKeys.joinToString("\n")) }
                Field("标题", e.comment) { set(e.copy(comment = it)) }
                Field("主关键词 · 每行一个", primary, 2) {
                    primary = it
                    set(e.copy(keys = it.lines().filter(String::isNotBlank)))
                }
                Toggle("常驻", e.constant) { set(e.copy(constant = it)) }
                Toggle("组合关键词", e.selective) { set(e.copy(selective = it)) }
                if (e.selective) {
                    Field("次关键词 · 每行一个", secondary, 2) {
                        secondary = it
                        set(e.copy(secondaryKeys = it.lines().filter(String::isNotBlank)))
                    }
                    Pick("逻辑", SelectiveLogic.entries, e.selectiveLogic) {
                        set(e.copy(selectiveLogic = it))
                    }
                }
                Field("注入内容", e.content, 4) { set(e.copy(content = it)) }
                Toggle("正则关键词", e.useRegex) { set(e.copy(useRegex = it)) }
                Toggle("区分大小写", e.caseSensitive) { set(e.copy(caseSensitive = it)) }
                Toggle("匹配全词", e.matchWholeWords) { set(e.copy(matchWholeWords = it)) }
                Pick("注入位置", LorePosition.entries, e.position) { set(e.copy(position = it)) }
                Pick("角色", MessageRole.entries, e.role) { set(e.copy(role = it)) }
                Numeric("注入深度", e.depth, 0..1000) { set(e.copy(depth = it)) }
                Numeric("优先级", e.order) { set(e.copy(order = it)) }
                Numeric("概率 %", e.probability, 0..100) { set(e.copy(probability = it)) }
                Toggle("独立扫描深度", e.scanDepth != null) {
                    set(e.copy(scanDepth = if (it) b.scanDepth else null))
                }
                e.scanDepth?.let { n -> Numeric("扫描消息数", n, 0..1000) { set(e.copy(scanDepth = it)) } }
                Toggle("不被递归触发", e.excludeRecursion) { set(e.copy(excludeRecursion = it)) }
                Toggle("阻止触发其他条目", e.preventRecursion) { set(e.copy(preventRecursion = it)) }
                Numeric("持续轮数", e.sticky, 0..1000) { set(e.copy(sticky = it)) }
                Numeric("冷却轮数", e.cooldown, 0..1000) { set(e.copy(cooldown = it)) }
                Numeric("延迟轮数", e.delay, 0..1000) { set(e.copy(delay = it)) }
                Action("完成") { edit = -1 }
                TextButton({
                    b = b.copy(entries = b.entries.filterIndexed { i, _ -> i != edit })
                    edit = -1
                }) {
                    Text("删除条目")
                }
            }
        }
    }
}

@Composable
fun Ui.Scripts() {
    var edit by remember { mutableStateOf<RegexScript?>(null) }
    val load = readFile { bytes ->
        val raw = json.parseToJsonElement(bytes.decodeToString().removePrefix("\uFEFF"))
        val list = if (raw is JsonArray) raw.toList() else listOf(raw)
        repo.update {
            val seenIds = scripts.mapTo(mutableSetOf()) { it.id }
            val imported =
                list.mapIndexed { i, o ->
                    val parsed = StCodec.regex(o.jsonObject, index = scripts.size + i)
                    val unique = if (parsed.id in seenIds) parsed.copy(id = newId()) else parsed
                    seenIds += unique.id
                    unique
                }
            copy(scripts = scripts + imported)
        }
    }
    val export = dynamicWriter()
    Page("正则脚本") {
        Strip {
            Chip("导入 ST JSON", click = load)
            Chip("＋ 新建") { edit = RegexScript(newId(), "", "", "", order = l.scripts.size) }
        }
        l.scripts
            .sortedBy { it.order }
            .forEach { s ->
                key(s.id) {
                    Glass {
                        Item(
                            s.scriptName,
                            (l.cards.find { it.id == s.scopedCharacterId }?.name ?: "全局") +
                                " · " +
                                s.findRegex,
                        ) {
                            edit = s
                        }
                        Strip {
                            Chip(if (s.disabled) "已停用" else "已启用", !s.disabled) {
                                update {
                                    scripts.firstOrNull { it.id == s.id }?.let { fresh ->
                                        put(fresh.copy(disabled = !fresh.disabled))
                                    } ?: this
                                }
                            }
                            Chip("导出 JSON") {
                                export(s.scriptName.safeFileName("regex") + ".json") {
                                    it.write(StCodec.export(s).toString().toByteArray(Charsets.UTF_8))
                                }
                            }
                        }
                    }
                }
            }
    }
    edit?.let { s ->
        Sheet("脚本编辑", { edit = null }) {
            key(s.id) {
                var sample by remember { mutableStateOf("在这里测试替换效果") }
                var depth by remember { mutableIntStateOf(0) }
                var trimRaw by remember { mutableStateOf(s.trimStrings.joinToString("\n")) }
                Field("脚本名称", s.scriptName) { edit = s.copy(scriptName = it) }
                Field("查找 · /pattern/flags", s.findRegex, 2) { edit = s.copy(findRegex = it) }
                Field("替换 · 支持 $1 捕获组", s.replaceString, 3) { edit = s.copy(replaceString = it) }
                Pick(
                    "作用范围",
                    listOf(null) + l.liveCards().map { it.id },
                    s.scopedCharacterId,
                    { k -> l.cards.find { it.id == k }?.name ?: "全局" },
                ) {
                    edit = s.copy(scopedCharacterId = it)
                }
                Strip {
                    RegexPlacement.entries.forEach { p ->
                        Chip(p.name, p in s.placement) {
                            edit = s.copy(placement = s.placement.toList().toggle(p).toSet())
                        }
                    }
                }
                Toggle("仅显示 · markdownOnly", s.markdownOnly) {
                    edit = s.copy(markdownOnly = it, promptOnly = if (it) false else s.promptOnly)
                }
                Toggle("仅提示词 · promptOnly", s.promptOnly) {
                    edit = s.copy(promptOnly = it, markdownOnly = if (it) false else s.markdownOnly)
                }
                Field("最小深度 · 留空不限", s.minDepth?.toString().orEmpty()) {
                    edit = s.copy(minDepth = it.trim().toIntOrNull()?.coerceAtLeast(0))
                }
                Field("最大深度 · 留空不限", s.maxDepth?.toString().orEmpty()) {
                    edit = s.copy(maxDepth = it.trim().toIntOrNull()?.coerceAtLeast(0))
                }
                Field("裁剪子串 · trimStrings（每行一条）", trimRaw, 2) {
                    trimRaw = it
                    edit = s.copy(trimStrings = it.lines().filter(String::isNotEmpty))
                }
                Pick(
                    "正则宏展开 · substituteRegex",
                    listOf(0, 1, 2),
                    s.substituteRegex,
                    {
                        when (it) {
                            1 -> "原样展开 (RAW)"
                            2 -> "转义展开 (ESCAPED)"
                            else -> "不展开 (NONE)"
                        }
                    },
                ) {
                    edit = s.copy(substituteRegex = it)
                }
                Numeric("排序", s.order) { edit = s.copy(order = it) }
                Field("实时预览", sample, 3) { sample = it }
                Numeric("测试深度", depth, 0..1000) { depth = it }
                val valid =
                    remember(s.findRegex) {
                        s.findRegex.isNotEmpty() && runCatching { RegexEngine.compile(s.findRegex) }.isSuccess
                    }
                if (!valid) Text("请填写有效正则", color = ink.accent)
                else
                    s.placement.firstOrNull()?.let { place ->
                        val preview =
                            remember(sample, s, place, depth) {
                                runCatching {
                                        RegexEngine.apply(
                                            sample,
                                            listOf(s.copy(disabled = false)),
                                            place,
                                            depth,
                                            s.promptOnly,
                                        )
                                    }
                                    .getOrElse { "替换表达式预览失败：${it.message.orEmpty()}" }
                            }
                        Glass { RichText(preview) }
                    }
                Action("保存", valid && s.scriptName.isNotBlank() && s.placement.isNotEmpty()) {
                    save(s.copy(scriptName = s.scriptName.trim()))
                    edit = null
                }
                TextButton({
                    update { without(s) }
                    edit = null
                }) {
                    Text("删除脚本")
                }
            }
        }
    }
}
