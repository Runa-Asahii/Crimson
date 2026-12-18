package com.barroute.app.feature.chats

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Nightlife
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Style
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.barroute.app.Ui
import com.barroute.app.designsystem.Caption
import com.barroute.app.designsystem.CompactPill
import com.barroute.app.designsystem.Field
import com.barroute.app.designsystem.Glass
import com.barroute.app.designsystem.IconKey
import com.barroute.app.designsystem.InlineSearchBar
import com.barroute.app.designsystem.Item
import com.barroute.app.designsystem.MeimoTopTabBar
import com.barroute.app.designsystem.Portrait
import com.barroute.app.designsystem.Sheet
import com.barroute.app.designsystem.ink
import com.barroute.app.navigation.Route.CharacterDetail
import com.barroute.app.navigation.Route.CharactersTab
import com.barroute.app.navigation.Route.ChatRoom
import com.barroute.engine.model.ChatSession
import com.barroute.engine.model.displayName
import com.barroute.engine.regex.RegexEngine
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Ui.ChatList() {
    val allSessions = l.liveChats()
    var tab by remember { mutableStateOf("recent") }
    var searching by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf<ChatSession?>(null) }
    var group by remember { mutableStateOf<String?>(null) }
    val timeFormat = remember { SimpleDateFormat("MM/dd HH:mm", Locale.CHINA) }
    val cardsById = remember(l.cards) { l.cards.associateBy { it.id } }
    val nodesById = remember(l.nodes) { l.nodes.associateBy { it.id } }
    val sessions =
        allSessions.filter { s ->
            val card = cardsById[s.characterId]
            val tabMatch = tab == "recent" || s.isPinned
            val qMatch =
                query.isBlank() ||
                    (card?.name.orEmpty() + " " + s.title).contains(query, ignoreCase = true)
            tabMatch && qMatch
        }
    Column(Modifier.fillMaxSize().background(ink.bg)) {
        MeimoTopTabBar(
            tabs = listOf("recent" to "最近对话", "pinned" to "已置顶"),
            selectedId = tab,
            onSelect = { tab = it },
            actions = {
                IconKey(Icons.Rounded.Search, "搜索对话") {
                    searching = !searching
                    if (!searching) query = ""
                }
                IconKey(Icons.Rounded.Add, "开始对话") { switchTab(CharactersTab) }
            },
        )
        if (searching) {
            InlineSearchBar(query, "搜索角色名或存档标题", { query = it }) { searching = false }
        }
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (sessions.isEmpty())
                item {
                    Column(
                        Modifier.fillMaxWidth()
                            .padding(top = 56.dp, start = 16.dp, end = 16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            Modifier.size(56.dp)
                                .clip(CircleShape)
                                .background(ink.surface)
                                .border(0.8.dp, ink.stroke, CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                Icons.Rounded.Nightlife,
                                null,
                                Modifier.size(26.dp),
                                tint = ink.primary,
                            )
                        }
                        Text(
                            if (tab == "pinned") "还没有置顶对话" else "今晚，和谁开始故事？",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = ink.text,
                        )
                        Caption("在角色库选择开场路线，或批量导入酒馆 PNG / JSON 角色卡。")
                        Spacer(Modifier.height(4.dp))
                        CompactPill(
                            "前往角色库",
                            chosen = true,
                            icon = Icons.Rounded.Style,
                            mod = Modifier.height(38.dp),
                        ) {
                            switchTab(CharactersTab)
                        }
                    }
                }
            items(sessions.distinctBy { it.characterId }, key = { it.id }) { s ->
                val card = cardsById[s.characterId] ?: return@items
                val all = sessions.filter { it.characterId == card.id }
                val last = nodesById[s.activeLeafNodeId]
                Glass(
                    Modifier.combinedClickable(
                        onClick = { go(ChatRoom(s.id)) },
                        onLongClick = { selected = s },
                    )
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Portrait(card, Modifier.size(62.dp))
                        Column(
                            Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    (if (s.isPinned) "★ " else "") + card.displayName(),
                                    Modifier.weight(1f),
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Caption(timeFormat.format(Date(s.updatedAt)))
                            }
                            Text(
                                previewText(
                                        RegexEngine.splitOptions(last?.content.orEmpty()).first,
                                        card,
                                        s,
                                    )
                                    .ifBlank { "点击继续故事…" },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                color = ink.muted,
                                fontSize = 13.sp,
                            )
                            Text(
                                "${all.size} 个存档   ·   ${l.bookmarks.count{it.chatId==s.id}} 条分支  ⌄",
                                Modifier.clickable {
                                        group = if (group == card.id) null else card.id
                                    }
                                    .padding(vertical = 4.dp),
                                color = ink.primary,
                                fontSize = 13.sp,
                            )
                        }
                    }
                    if (group == card.id)
                        all.forEach { ch ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    ch.title,
                                    Modifier.weight(1f)
                                        .clickable { go(ChatRoom(ch.id)) }
                                        .padding(12.dp),
                                )
                                IconKey(Icons.Rounded.MoreHoriz, "存档管理") { selected = ch }
                            }
                        }
                }
            }
        }
    }
    selected?.let { s ->
        Sheet("管理存档", { selected = null }) {
            var title by remember(s.id) { mutableStateOf(s.title) }
            Field("存档名称", title) { title = it }
            Item("保存名称") {
                val trimmed = title.trim().ifBlank { s.title }
                update {
                    chats.firstOrNull { it.id == s.id }?.let { fresh ->
                        put(fresh.copy(title = trimmed))
                    } ?: this
                }
                selected = null
            }
            Item(if (s.isPinned) "取消置顶" else "置顶") {
                update {
                    chats.firstOrNull { it.id == s.id }?.let { fresh ->
                        put(fresh.copy(isPinned = !fresh.isPinned))
                    } ?: this
                }
                selected = null
            }
            Item("新建存档") {
                go(CharacterDetail(s.characterId))
                selected = null
            }
            Item("删除存档") {
                trash(s)
                selected = null
            }
        }
    }
}
