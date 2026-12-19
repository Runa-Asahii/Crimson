package com.barroute.app.feature.characters

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenMultipleDocuments
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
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
import com.barroute.app.designsystem.InlineSearchBar
import com.barroute.app.designsystem.Item
import com.barroute.app.designsystem.Label
import com.barroute.app.designsystem.MeimoTopTabBar
import com.barroute.app.designsystem.Numeric
import com.barroute.app.designsystem.Page
import com.barroute.app.designsystem.Pick
import com.barroute.app.designsystem.Portrait
import com.barroute.app.designsystem.Sheet
import com.barroute.app.designsystem.Strip
import com.barroute.app.designsystem.Toggle
import com.barroute.app.designsystem.coverStyleNames
import com.barroute.app.designsystem.ink
import com.barroute.app.designsystem.replace
import com.barroute.app.designsystem.shape
import com.barroute.app.designsystem.tags
import com.barroute.app.designsystem.toggle
import com.barroute.app.dynamicWriter
import com.barroute.app.readBytesBounded
import com.barroute.app.feature.chat.RichText
import com.barroute.app.feature.studio.ImageForgeSheet
import com.barroute.app.navigation.Route.CharacterDetail
import com.barroute.app.navigation.Route.CharacterEditor
import com.barroute.app.navigation.Route.ChatRoom
import com.barroute.app.navigation.Route.CopilotHub
import com.barroute.app.navigation.Route.RegexScripts
import com.barroute.app.readFile
import com.barroute.engine.cardio.JsonlTreeCodec
import com.barroute.engine.model.CharacterCard
import com.barroute.engine.model.CharacterCollection
import com.barroute.engine.model.MessageRole
import com.barroute.engine.model.displayName
import com.barroute.engine.model.newId
import com.barroute.engine.model.now
import com.barroute.engine.model.safeFileName
import com.barroute.engine.regex.RegexEngine
import com.barroute.engine.tokenizer.TokenEstimator
import java.io.File
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val greetingTagPrefixRe = Regex("""^\[[^\]\n]{1,40}\]\s*""")

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Ui.Gallery() {
    var query by rememberSaveable { mutableStateOf("") }
    var searching by rememberSaveable { mutableStateOf(false) }
    var filter by rememberSaveable { mutableStateOf("全部") }
    var tagFilter by rememberSaveable { mutableStateOf("") }
    var menu by remember { mutableStateOf(false) }
    var collection by remember { mutableStateOf(false) }
    val cards = l.liveCards()
    val tags = cards.flatMap { it.tags }.distinct()
    val results =
        cards.filter {
            (query.isBlank() ||
                (it.name + it.tags.joinToString() + it.description).contains(query, true)) &&
                when (filter) {
                    "全部" -> true
                    "收藏" -> it.isFavorite
                    else -> filter in it.collectionIds
                } &&
                (tagFilter.isBlank() || tagFilter in it.tags)
        }
    val importer =
        rememberLauncherForActivityResult(OpenMultipleDocuments()) { uris ->
            if (uris.isNotEmpty())
                act {
                    val count =
                        withContext(Dispatchers.IO) {
                            uris
                                .map { uri ->
                                    try {
                                        repo.context.contentResolver
                                            .openInputStream(uri)
                                            ?.use { repo.importCard(it.readBytesBounded()) }
                                            ?: error("无法读取所选文件")
                                        true
                                    } catch (e: kotlinx.coroutines.CancellationException) {
                                        throw e
                                    } catch (_: Exception) {
                                        false
                                    }
                                }
                                .count { it }
                        }
                    filter = "全部"
                    tagFilter = ""
                    query = ""
                    toast("成功导入 $count 张，失败 ${uris.size-count} 张")
                }
        }
    val primaryTabs =
        buildList {
            add("全部" to "全部")
            add("收藏" to "收藏")
            l.collections.sortedBy { it.sortOrder }.forEach { add(it.id to it.name) }
        }
    Column(Modifier.fillMaxSize().background(ink.bg)) {
        // Meimodu 风格顶栏：轻量横排页签 + 右侧搜索/添加图标
        MeimoTopTabBar(
            tabs = primaryTabs,
            selectedId = filter,
            onSelect = { filter = it },
            actions = {
                IconKey(Icons.Rounded.Search, "搜索角色") {
                    searching = !searching
                    if (!searching) query = ""
                }
                IconKey(Icons.Rounded.Add, "添加角色") { menu = true }
            },
        )
        if (searching) {
            InlineSearchBar(query, "搜索角色、标签或简介", { query = it }) { searching = false }
        }
        // Meimodu 次级轻标签栏（仅本地存在标签时展示，绝不出现空分类）
        if (tags.isNotEmpty() || l.collections.isNotEmpty()) {
            Row(
                Modifier.fillMaxWidth()
                    .height(36.dp)
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val allTags = listOf("" to "全部标签") + tags.map { it to it }
                    allTags.forEach { (id, label) ->
                        val active = tagFilter == id
                        Text(
                            label,
                            Modifier.clickable { tagFilter = id }.padding(vertical = 4.dp),
                            color = if (active) ink.primary else ink.muted,
                            fontSize = 12.sp,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                        )
                    }
                }
                Row(
                    Modifier.clickable { collection = true }.padding(start = 8.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Icon(Icons.Rounded.FilterList, "合集", Modifier.size(14.dp), tint = ink.muted)
                    Text("合集", color = ink.muted, fontSize = 12.sp)
                }
            }
        }
        LazyVerticalStaggeredGrid(
            StaggeredGridCells.Fixed(2),
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            verticalItemSpacing = 10.dp,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (results.isEmpty())
                item(span = StaggeredGridItemSpan.FullLine) {
                    Glass {
                        Label(if (cards.isEmpty()) "你的第一张角色卡" else "没有匹配的角色")
                        Caption("支持 PNG、JSON 与 .charx，导入后可选择开场路线。")
                        Action("添加角色") { menu = true }
                    }
                }
            items(results.size, key = { results[it].id }) { idx ->
                val card = results[idx]
                Column(
                    Modifier.fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(ink.surface)
                        .border(0.6.dp, ink.stroke, RoundedCornerShape(12.dp))
                        .combinedClickable(
                            onClick = {
                                val chat =
                                    l.liveChats()
                                        .filter { it.characterId == card.id }
                                        .maxByOrNull { it.updatedAt }
                                go(
                                    if (chat == null) CharacterDetail(card.id)
                                    else ChatRoom(chat.id)
                                )
                            },
                            onLongClick = { go(CharacterDetail(card.id)) },
                        )
                ) {
                    Box(Modifier.fillMaxWidth().aspectRatio(0.84f)) {
                        Portrait(card, Modifier.fillMaxSize())
                        IconButton(
                            {
                                update {
                                    cards.firstOrNull { it.id == card.id }?.let { fresh ->
                                        put(fresh.copy(isFavorite = !fresh.isFavorite, updatedAt = now()))
                                    } ?: this
                                }
                            },
                            Modifier.align(Alignment.TopEnd).size(34.dp),
                        ) {
                            Icon(
                                if (card.isFavorite) Icons.Rounded.Favorite
                                else Icons.Rounded.FavoriteBorder,
                                "收藏",
                                Modifier.size(18.dp),
                                tint = if (card.isFavorite) ink.primary else Color.White.copy(alpha = 0.85f),
                            )
                        }
                    }
                    Column(
                        Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            card.displayName(),
                            fontSize = 14.sp,
                            color = ink.text,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val desc =
                            remember(card.description, card.firstMessage, l.persona().name) {
                                previewText(
                                    card.description.ifBlank { card.firstMessage },
                                    card,
                                )
                            }
                        if (desc.isNotBlank())
                            Text(
                                desc,
                                fontSize = 11.sp,
                                lineHeight = 16.sp,
                                color = ink.muted,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        if (card.tags.isNotEmpty())
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                card.tags.take(3).forEach { tag ->
                                    Box(
                                        Modifier.clip(CircleShape)
                                            .border(0.6.dp, ink.stroke, CircleShape)
                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                    ) {
                                        Text(
                                            tag,
                                            fontSize = 10.sp,
                                            color = ink.muted,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                    }
                }
            }
        }
    }
    if (menu)
        Sheet("添加角色", { menu = false }) {
            Item("批量导入", "PNG / JSON / .charx", Icons.Rounded.FileOpen) {
                menu = false
                importer.launch(arrayOf("*/*"))
            }
            Item("手动新建", icon = Icons.Rounded.Edit) {
                menu = false
                go(CharacterEditor())
            }
            Item("AI 一句话捏卡", icon = Icons.Rounded.AutoAwesome) {
                menu = false
                go(CopilotHub("捏卡"))
            }
        }
    if (collection)
        Sheet("自定义合集", { collection = false }) {
            var name by remember { mutableStateOf("") }
            Field("合集名称", name) { name = it }
            Action("创建合集", name.isNotBlank()) {
                save(CharacterCollection(newId(), name.trim(), l.collections.size))
                collection = false
            }
            Caption("在角色详情中点按合集名称即可加入或移出。")
            l.collections.forEach { set ->
                Item("移除合集 · " + set.name, "角色卡会保留") {
                    update {
                        without(set)
                            .copy(
                                cards =
                                    this.cards.map { c ->
                                        c.copy(collectionIds = c.collectionIds - set.id)
                                    }
                            )
                    }
                    filter = "全部"
                    collection = false
                }
            }
        }
}

@Composable
fun Ui.Detail(id: String) {
    val c = l.cards.find { it.id == id } ?: return
    val routes = listOf(c.firstMessage) + c.alternateGreetings
    val page = rememberPagerState { routes.size }
    var showImageForge by remember { mutableStateOf(false) }
    var showFullImage by remember { mutableStateOf(false) }
    var confirmTrash by remember { mutableStateOf(false) }
    var chosenPersonaId by remember(id) { mutableStateOf(c.defaultPersonaId ?: l.persona().id) }
    var chosenPresetId by remember(id) { mutableStateOf(c.defaultPresetId ?: l.preset().id) }
    var chosenProfileId by remember(id) { mutableStateOf(c.defaultConnectionId ?: l.profile()?.id) }
    var chosenAutoOptions by remember(id) { mutableStateOf(pref.autoOptionsEnabled) }
    var showSetupOptions by remember { mutableStateOf(false) }
    val load = readFile { bytes ->
        val (s, n) = JsonlTreeCodec.read(bytes.decodeToString(), id)
        repo.update { put(s).copy(nodes = nodes + n) }
    }
    Page(
        "角色详情",
        actions = {
            IconKey(Icons.Rounded.Edit, "编辑") { go(CharacterEditor(id)) }
            IconKey(Icons.Rounded.DeleteOutline, "删除") { confirmTrash = true }
        },
    ) {
        // 紧凑横向档案头：不再把大半个屏幕塞满巨图，首屏直达简介与开场路线
        Glass {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Box(Modifier.width(96.dp).height(124.dp)) {
                    Portrait(
                        c,
                        Modifier.fillMaxSize().clickable {
                            if (c.avatarPath != null) showFullImage = true
                            else showImageForge = true
                        },
                    )
                    Box(
                        Modifier.align(Alignment.BottomEnd)
                            .padding(5.dp)
                            .size(26.dp)
                            .clip(CircleShape)
                            .background(Color(0xB817181A))
                            .border(0.6.dp, ink.primary, CircleShape)
                            .clickable { showImageForge = true },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Rounded.AutoAwesome,
                            "形象与生图",
                            Modifier.size(14.dp),
                            tint = ink.primary,
                        )
                    }
                }
                Column(
                    Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            c.displayName(),
                            Modifier.weight(1f),
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            color = ink.text,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        IconButton(
                            {
                                update {
                                    cards.firstOrNull { it.id == c.id }?.let { fresh ->
                                        put(fresh.copy(isFavorite = !fresh.isFavorite, updatedAt = now()))
                                    } ?: this
                                }
                            },
                            Modifier.size(32.dp),
                        ) {
                            Icon(
                                if (c.isFavorite) Icons.Rounded.Favorite
                                else Icons.Rounded.FavoriteBorder,
                                "收藏",
                                Modifier.size(18.dp),
                                tint = if (c.isFavorite) ink.primary else ink.muted,
                            )
                        }
                    }
                    if (c.tags.isNotEmpty())
                        FlowPills {
                            c.tags.take(5).forEach { tag ->
                                Box(
                                    Modifier.clip(CircleShape)
                                        .background(ink.pill)
                                        .padding(horizontal = 8.dp, vertical = 3.dp)
                                ) {
                                    Text(tag, fontSize = 11.sp, color = ink.muted)
                                }
                            }
                        }
                    Caption(
                        "约 ${TokenEstimator.estimate(c.description+c.personality+c.scenario+c.mesExample)} Tokens · ${routes.size} 条路线" +
                            if (c.assets.isNotEmpty()) " · ${c.assets.size} 项资产" else ""
                    )
                    CompactPill(
                        if (c.avatarPath == null) "✨ AI 生成立绘 / 选封面" else "✨ 换图 / AI 生图",
                        icon = Icons.Rounded.Image,
                    ) {
                        showImageForge = true
                    }
                }
            }
        }
        val cleanDesc = remember(c.description, l.persona().name) { displayText(c.description, c) }
        val cleanNotes = remember(c.creatorNotes, l.persona().name) { displayText(c.creatorNotes, c) }
        if (cleanDesc.isNotBlank()) Text(cleanDesc, fontSize = 14.sp, lineHeight = 22.sp)
        if (cleanNotes.isNotBlank()) Caption(cleanNotes)
        Label("开场路线   ${page.currentPage+1} / ${routes.size}")
        HorizontalPager(
            page,
            pageSpacing = 10.dp,
            contentPadding = PaddingValues(end = if (routes.size > 1) 24.dp else 0.dp),
        ) { i ->
            val previewGreeting =
                remember(routes[i], l.persona().name) {
                    val expanded =
                        displayText(RegexEngine.splitOptions(routes[i]).first, c)
                            .replace(greetingTagPrefixRe, "")
                    expanded.ifBlank { "自由开场，由你发送第一句。" }
                }
            Glass {
                Text(
                    c.greetingTitles[i] ?: "路线 ${i+1}",
                    color = ink.primary,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp,
                )
                Box(Modifier.heightIn(max = 200.dp).verticalScroll(rememberScrollState())) {
                    RichText(previewGreeting)
                }
            }
        }
        // 开局初始选择条（我的人设 / 提示词预设 / 模型 / 自动行动选项）
        Glass {
            Row(
                Modifier.fillMaxWidth().clickable { showSetupOptions = !showSetupOptions },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val pName = l.personas.find { it.id == chosenPersonaId }?.name ?: l.persona().name
                val prName = l.presets.find { it.id == chosenPresetId }?.name ?: l.preset().name
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Label("初始开局选择")
                    Caption("身份：$pName · 预设：$prName · 自动选项：${if (chosenAutoOptions) "开" else "关"}")
                }
                Icon(
                    if (showSetupOptions) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    "展开初始选择",
                    tint = ink.muted,
                )
            }
            if (showSetupOptions) {
                Pick(
                    "我的人设",
                    l.personas,
                    l.personas.find { it.id == chosenPersonaId } ?: l.persona(),
                    { it.name },
                ) {
                    chosenPersonaId = it.id
                }
                Pick(
                    "提示词预设",
                    l.presets,
                    l.presets.find { it.id == chosenPresetId } ?: l.preset(),
                    { it.name },
                ) {
                    chosenPresetId = it.id
                }
                if (l.profiles.isNotEmpty()) {
                    Pick(
                        "模型配置档",
                        l.profiles,
                        l.profiles.find { it.id == chosenProfileId } ?: l.profiles.first(),
                        { it.name },
                    ) {
                        chosenProfileId = it.id
                    }
                }
                Toggle("自动生成行动选项", chosenAutoOptions) { chosenAutoOptions = it }
            }
        }
        Action("开始这段路线") {
            open(
                card = c,
                index = page.currentPage,
                showIntro = true,
                personaId = chosenPersonaId,
                connectionId = chosenProfileId,
                presetId = chosenPresetId,
                autoOptionsOverride = chosenAutoOptions,
            )
        }
        if (l.collections.isNotEmpty()) {
            Caption("合集")
            FlowPills {
                l.collections.forEach { set ->
                    Chip(set.name, set.id in c.collectionIds) {
                        update {
                            cards.firstOrNull { it.id == c.id }?.let { fresh ->
                                put(fresh.copy(collectionIds = fresh.collectionIds.toggle(set.id), updatedAt = now()))
                            } ?: this
                        }
                    }
                }
            }
        }
        val saves = l.liveChats().filter { it.characterId == id }
        if (saves.isNotEmpty()) {
            Label("历史存档")
            saves.forEach { s ->
                Item(s.title, DateFormat.getDateTimeInstance().format(Date(s.updatedAt))) {
                    go(ChatRoom(s.id, showIntro = false))
                }
            }
        }
        val export = dynamicWriter()
        val safeName = c.name.safeFileName("character")
        Label("酒馆导入导出与绑定")
        FlowPills {
            Chip("导出 PNG 卡") {
                export("$safeName.png") { it.write(repo.exportCard(c, "png")) }
            }
            Chip("导出 JSON") {
                export("$safeName.json") { it.write(repo.exportCard(c, "json")) }
            }
            Chip("导出 CHARX") {
                export("$safeName.charx") { it.write(repo.exportCard(c, "charx")) }
            }
            Chip("导入 ST 对话 JSONL", click = load)
        }
        Glass {
            Item(
                "绑定世界书",
                l.books
                    .filter { it.id == c.embeddedLorebookId || it.id in c.linkedLorebookIds }
                    .joinToString { it.name }
                    .ifEmpty { "尚未绑定（点击前往设置）" },
            ) {
                go(CharacterEditor(id))
            }
            Item(
                "专属正则脚本（含轻/重前端）",
                l.scripts
                    .filter { it.scopedCharacterId == id }
                    .joinToString { it.scriptName }
                    .ifEmpty { "管理此角色的正则与前端脚本" },
            ) {
                go(RegexScripts)
            }
        }
    }
    if (showImageForge) ImageForgeSheet(c) { showImageForge = false }
    if (confirmTrash)
        Confirm("移入回收站？", "角色卡与关联存档将在回收站保留 7 天，可随时恢复。", { confirmTrash = false }) {
            confirmTrash = false
            back()
            trash(c)
        }
    c.avatarPath?.takeIf { showFullImage }?.let { avatarPath ->
        Dialog(
            { showFullImage = false },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Box(
                Modifier.fillMaxSize()
                    .background(Color(0xEE0D0E10))
                    .clickable { showFullImage = false },
                contentAlignment = Alignment.Center,
            ) {
                AsyncImage(
                    File(avatarPath),
                    c.displayName(),
                    Modifier.fillMaxWidth().padding(16.dp).clip(shape),
                    contentScale = ContentScale.Fit,
                )
            }
        }
    }
}

@Composable
fun Ui.EditCharacter(id: String?) {
    val initial = remember(id) {
        id?.let { l.cards.firstOrNull { v -> v.id == id } }
            ?: CharacterCard(newId(), 3, "", createdAt = now(), updatedAt = now())
    }
    var c by remember(id) { mutableStateOf(initial) }
    var tags by remember(id) { mutableStateOf(c.tags.joinToString("，")) }
    var expert by remember(id) { mutableStateOf(true) }
    val choose =
        readFile("image/*", successMessage = "已更新立绘") { b ->
            val file = repo.media(b)
            withContext(Dispatchers.Main) { c = c.copy(avatarPath = file) }
        }
    Page(
        if (id == null) "新建角色卡" else "编辑角色卡",
        actions = {
            TextButton(
                {
                    act {
                        repo.save(
                            c.copy(
                                name = c.name.trim(),
                                tags = tags.tags(),
                                groupOnlyGreetings = c.groupOnlyGreetings.filter { it.isNotBlank() },
                                updatedAt = now(),
                            )
                        )
                        back()
                    }
                },
                enabled = c.name.isNotBlank(),
            ) {
                Text("保存")
            }
        },
    ) {
        Pick("编辑字段视图", listOf(false, true), expert, { if (it) "完整酒馆字段（V1/V2/V3）" else "仅基础字段" }) { expert = it }
        Field("名称", c.name) { c = c.copy(name = it) }
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Portrait(c, Modifier.width(84.dp).height(110.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FlowPills {
                    CompactPill("🖼 从相册选立绘", click = choose)
                    if (c.avatarPath != null) {
                        CompactPill("移除立绘") { c = c.copy(avatarPath = null) }
                    }
                }
                FlowPills {
                    coverStyleNames.forEachIndexed { idx, name ->
                        CompactPill(name, c.avatarPath == null && c.coverStyle == idx) {
                            c = c.copy(coverStyle = idx)
                        }
                    }
                }
            }
        }
        Field(if (expert) "角色描述 · description" else "性格简介", c.description, 3) {
            c = c.copy(description = it)
        }
        Field("开场白", c.firstMessage, 4) { c = c.copy(firstMessage = it) }
        Field("标签 · 用逗号分隔", tags) { tags = it }
        if (expert) {
            Pick("JSON 导出版本", listOf(1, 2, 3), c.specVersion, { "V$it" }) {
                c = c.copy(specVersion = it)
            }
            Field("性格", c.personality, 2) { c = c.copy(personality = it) }
            Field("场景", c.scenario, 2) { c = c.copy(scenario = it) }
            Label("开场路线")
            (listOf(c.firstMessage) + c.alternateGreetings).forEachIndexed { i, s ->
                Glass {
                    Field("路线 ${i+1} 标题", c.greetingTitles[i].orEmpty()) {
                        c = c.copy(greetingTitles = c.greetingTitles + (i to it))
                    }
                    if (i > 0) {
                        Field("开场白", s, 3) {
                            c = c.copy(alternateGreetings = c.alternateGreetings.replace(i - 1, it))
                        }
                        TextButton({
                            c =
                                c.copy(
                                    alternateGreetings =
                                        c.alternateGreetings.toMutableList().apply {
                                            removeAt(i - 1)
                                        },
                                    greetingTitles =
                                        c.greetingTitles
                                            .filterKeys { it != i }
                                            .mapKeys { if (it.key > i) it.key - 1 else it.key },
                                )
                        }) {
                            Text("移除这条路线")
                        }
                    }
                }
            }
            Chip("＋ 开场路线") { c = c.copy(alternateGreetings = c.alternateGreetings + "") }
            Field("示例对话", c.mesExample, 3) { c = c.copy(mesExample = it) }
            Field("系统提示词覆盖 · {{original}}", c.systemPrompt, 2) { c = c.copy(systemPrompt = it) }
            Field("历史后指令", c.postHistoryInstructions, 2) {
                c = c.copy(postHistoryInstructions = it)
            }
            Field("角色深度注释 · depth_prompt", c.depthPrompt, 2) {
                c = c.copy(depthPrompt = it)
            }
            if (c.depthPrompt.isNotBlank()) {
                Numeric("深度注释注入深度", c.depthPromptDepth) {
                    c = c.copy(depthPromptDepth = it.coerceAtLeast(0))
                }
                Pick("深度注释角色", MessageRole.entries, c.depthPromptRole) {
                    c = c.copy(depthPromptRole = it)
                }
            }
            Field("创作者备注", c.creatorNotes, 2) { c = c.copy(creatorNotes = it) }
            Field("创作者", c.creator) { c = c.copy(creator = it) }
            Field("角色版本", c.characterVersion) { c = c.copy(characterVersion = it) }
            Field("群组开场白 · 每行一条", c.groupOnlyGreetings.joinToString("\n"), 2) {
                c = c.copy(groupOnlyGreetings = it.split('\n'))
            }
            Pick(
                "内嵌世界书",
                listOf(null) + l.books.map { it.id },
                c.embeddedLorebookId,
                { k -> l.books.find { it.id == k }?.name ?: "无" },
            ) {
                c = c.copy(embeddedLorebookId = it)
            }
            Caption("绑定世界书")
            Strip {
                l.books.forEach { b ->
                    Chip(b.name, b.id in c.linkedLorebookIds) {
                        c = c.copy(linkedLorebookIds = c.linkedLorebookIds.toggle(b.id))
                    }
                }
            }
            Pick(
                "默认人设",
                listOf(null) + l.personas.map { it.id },
                c.defaultPersonaId,
                { k -> l.personas.find { it.id == k }?.name ?: "跟随全局" },
            ) {
                c = c.copy(defaultPersonaId = it)
            }
            Pick(
                "默认预设",
                listOf(null) + l.presets.map { it.id },
                c.defaultPresetId,
                { k -> l.presets.find { it.id == k }?.name ?: "跟随全局" },
            ) {
                c = c.copy(defaultPresetId = it)
            }
            Pick(
                "默认配置档",
                listOf(null) + l.profiles.map { it.id },
                c.defaultConnectionId,
                { k -> l.profiles.find { it.id == k }?.name ?: "跟随全局" },
            ) {
                c = c.copy(defaultConnectionId = it)
            }
            c.assets.forEach { a -> Caption(a.type + " · " + a.name + "." + a.ext) }
        }
    }
}
