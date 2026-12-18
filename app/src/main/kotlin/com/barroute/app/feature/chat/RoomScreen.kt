package com.barroute.app.feature.chat

import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AddComment
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Summarize
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.barroute.app.Ui
import com.barroute.app.designsystem.Action
import com.barroute.app.designsystem.Caption
import com.barroute.app.designsystem.Chip
import com.barroute.app.designsystem.IconKey
import com.barroute.app.designsystem.Item
import com.barroute.app.designsystem.Portrait
import com.barroute.app.designsystem.Sheet
import com.barroute.app.designsystem.Strip
import com.barroute.app.designsystem.Title
import com.barroute.app.designsystem.ink
import com.barroute.app.designsystem.shortModelName
import com.barroute.app.feature.studio.Doctor
import com.barroute.app.feature.studio.ImageForgeSheet
import com.barroute.app.navigation.Route.CharacterDetail
import com.barroute.app.navigation.Route.Connections
import com.barroute.app.navigation.Route.Extensions
import com.barroute.app.navigation.Route.QuickReplies
import com.barroute.app.readFile
import com.barroute.app.sandbox.StExtensionHostView
import com.barroute.app.service.Live
import com.barroute.app.service.Request
import com.barroute.app.service.Task
import com.barroute.app.service.ask
import com.barroute.data.repository.append
import com.barroute.data.repository.branch
import com.barroute.data.repository.input
import com.barroute.data.repository.removeNode
import com.barroute.engine.extensions.ExpressionMatcher
import com.barroute.engine.frontend.SlashCommandEngine
import com.barroute.engine.frontend.SlashEffect
import com.barroute.engine.model.CharacterCard
import com.barroute.engine.model.ChatVariable
import com.barroute.engine.model.MemoryEntry
import com.barroute.engine.model.MessageNode
import com.barroute.engine.model.MessageRole
import com.barroute.engine.model.MessageRole.ASSISTANT
import com.barroute.engine.model.MessageRole.SYSTEM
import com.barroute.engine.model.MessageRole.USER
import com.barroute.engine.model.TreeTraversal
import com.barroute.engine.model.decode
import com.barroute.engine.model.encode
import com.barroute.engine.model.newId
import com.barroute.engine.model.now
import com.barroute.engine.pipeline.PromptInspectionSnapshot
import com.barroute.engine.pipeline.PromptPipeline
import com.barroute.engine.regex.RegexEngine
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private data class DockSpec(
    val glyph: String,
    val label: String,
    val top: Color,
    val bottom: Color,
    val action: () -> Unit,
)

@Composable
private fun Ui.RoomTopBar(
    card: CharacterCard,
    onOpenCharacter: () -> Unit,
    onOpenExtensions: () -> Unit,
    onOpenBranches: () -> Unit,
    onToggleFavorite: () -> Unit,
    onRetryLast: () -> Unit,
    onOpenControls: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth()
            .height(46.dp)
            .background(ink.bg.copy(alpha = 0.92f))
            .padding(start = 4.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        IconKey(Icons.AutoMirrored.Rounded.ArrowBack, "返回") { back() }
        Portrait(
            card,
            Modifier.size(28.dp).clip(CircleShape).clickable(onClick = onOpenCharacter),
        )
        Text(
            card.name.lineSequence().firstOrNull()?.trim().orEmpty(),
            Modifier.weight(1f).clickable(onClick = onOpenCharacter),
            maxLines = 1,
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium,
            color = ink.text,
            overflow = TextOverflow.Ellipsis,
        )
        IconButton(onOpenExtensions, Modifier.size(34.dp)) {
            Icon(
                Icons.Rounded.Extension,
                "酒馆扩展中心",
                Modifier.size(19.dp),
                tint = ink.text.copy(alpha = 0.85f),
            )
        }
        IconButton(onOpenBranches, Modifier.size(34.dp)) {
            Icon(
                Icons.Rounded.ChatBubbleOutline,
                "剧情分支",
                Modifier.size(18.dp),
                tint = ink.text.copy(alpha = 0.85f),
            )
        }
        IconButton(onToggleFavorite, Modifier.size(34.dp)) {
            Icon(
                if (card.isFavorite) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                "收藏",
                Modifier.size(20.dp),
                tint = if (card.isFavorite) ink.primary else ink.text.copy(alpha = 0.85f),
            )
        }
        IconButton(onRetryLast, Modifier.size(34.dp)) {
            Icon(
                Icons.Rounded.Refresh,
                "重生成",
                Modifier.size(19.dp),
                tint = ink.text.copy(alpha = 0.85f),
            )
        }
        IconButton(onOpenControls, Modifier.size(34.dp)) {
            Icon(
                Icons.Rounded.Tune,
                "控制面板",
                Modifier.size(19.dp),
                tint = ink.text.copy(alpha = 0.85f),
            )
        }
    }
    HorizontalDivider(thickness = 0.5.dp, color = ink.stroke.copy(alpha = 0.7f))
}

@Composable
private fun RoomRightDock(
    dockOpen: Boolean,
    modifier: Modifier,
    onToggle: () -> Unit,
    onBeautify: () -> Unit,
    onImageForge: () -> Unit,
    onMemories: () -> Unit,
    onBranches: () -> Unit,
) {
    Column(
        modifier.padding(end = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        if (dockOpen) {
            val pillShape = RoundedCornerShape(16.dp)
            val dockItems =
                listOf(
                    DockSpec("•", "美化", Color(0xD6A6808E), Color(0xC2664C56), onBeautify),
                    DockSpec("✦", "生图", Color(0xD6996A7E), Color(0xC25A3C4C), onImageForge),
                    DockSpec("◈", "记忆", Color(0xD6535E75), Color(0xC230374A), onMemories),
                    DockSpec("⑂", "分支", Color(0xD6947A5E), Color(0xC2584735), onBranches),
                )
            dockItems.forEach { item ->
                Column(
                    Modifier.width(30.dp)
                        .clip(pillShape)
                        .background(Brush.verticalGradient(listOf(item.top, item.bottom)))
                        .border(0.6.dp, Color(0x45FFFFFF), pillShape)
                        .clickable(onClick = item.action)
                        .padding(vertical = 9.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        item.glyph,
                        color = Color(0xDDFDF6FA),
                        fontSize = 9.5.sp,
                        lineHeight = 10.sp,
                    )
                    Text(
                        item.label.toCharArray().joinToString("\n"),
                        color = Color(0xFFF7F4F9),
                        fontSize = 10.5.sp,
                        lineHeight = 13.sp,
                        fontWeight = FontWeight.Medium,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
        Box(
            Modifier.size(22.dp)
                .clip(CircleShape)
                .background(Color(0x88202126))
                .border(0.5.dp, Color(0x28FFFFFF), CircleShape)
                .clickable(onClick = onToggle),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                if (dockOpen) Icons.Rounded.ChevronRight else Icons.Rounded.ChevronLeft,
                if (dockOpen) "收起快捷条" else "展开快捷条",
                Modifier.size(13.dp),
                tint = Color(0xFFC2C4CC),
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Ui.RoomScreen(id: String, showIntro: Boolean = false) {
    val chat = l.chats.firstOrNull { it.id == id } ?: return
    val card = l.cards.firstOrNull { it.id == chat.characterId } ?: return
    val mode = card.defaultReadingMode
    val isDarkTheme = pref.theme < 3
    val chain = remember(l.nodes, chat.activeLeafNodeId) { l.chain(chat) }
    val state = rememberLazyListState()
    val current by coordinator.state.collectAsStateWithLifecycle()
    val live = if (current.request?.chatId == id) current else Live()
    val p = l.profile(chat)
    val preset = l.preset(chat)
    val effectiveAutoOptions =
        chat.autoOptionsOverride
            ?: (pref.autoOptionsEnabled || preset.generationSettings.enableOptionsHintInjection)
    val allGreetings =
        remember(card.firstMessage, card.alternateGreetings) {
            listOf(card.firstMessage) + card.alternateGreetings
        }
    val cardScripts =
        remember(l.scripts, card.id) {
            l.scripts.filter { it.scopedCharacterId == null || it.scopedCharacterId == card.id }
        }
    val lastSiblings =
        remember(l.nodes, chain.lastOrNull()?.id) {
            chain.lastOrNull()?.let { TreeTraversal.siblings(l.nodes, it) }.orEmpty()
        }
    val hasRegeneratedOpening =
        lastSiblings.any { it.parentId == null && it.siblingOrder >= allGreetings.size }
    val currentGreetingIndex =
        (chain.firstOrNull()?.siblingOrder ?: 0).coerceIn(0, allGreetings.lastIndex.coerceAtLeast(0))

    var introVisible by rememberSaveable(id) { mutableStateOf(showIntro && pref.openingCurtain) }
    var dockOpen by rememberSaveable(id) { mutableStateOf(pref.rightDockExpanded) }
    var imageScene by remember(id) { mutableStateOf<String?>(null) }
    var draft by rememberSaveable(id) { mutableStateOf(chat.draftText) }
    var sheet by rememberSaveable(id) { mutableStateOf("") }
    var editing by rememberSaveable(id) { mutableStateOf<String?>(null) }
    var target by remember(id) { mutableStateOf<MessageNode?>(null) }
    var inspect by remember(id) { mutableStateOf<PromptInspectionSnapshot?>(null) }
    var pending by rememberSaveable(id) { mutableStateOf<String?>(null) }
    var attachedImages by remember(id) { mutableStateOf<List<String>>(emptyList()) }
    val clipboard = LocalClipboardManager.current
    val ttsSpeaking by coordinator.ttsManager.speaking.collectAsStateWithLifecycle()

    val pickAttachImage =
        readFile("image/*", successMessage = null) { bytes ->
            val path = repo.media(bytes)
            withContext(Dispatchers.Main) {
                attachedImages = (attachedImages + path).takeLast(4)
                toast("已附加图片（共 ${attachedImages.size} 张）")
            }
        }

    LaunchedEffect(id) {
        coordinator.extensionHost.emitEvent("chat_id_changed", """{"chatId":"$id"}""")
    }

    val notify =
        rememberLauncherForActivityResult(RequestPermission()) {
            pending?.let { raw ->
                runCatching { decode<Request>(raw) }.getOrNull()?.let { coordinator.start(it) }
            }
            pending = null
        }

    fun run(req: Request) {
        if (current.running) {
            toast("已有生成任务进行中")
            return
        }
        if (p == null) {
            go(Connections)
            return
        }
        sheet = ""
        if (req.task == Task.SEND) draft = ""
        if (Build.VERSION.SDK_INT >= 33 && !pref.notificationAsked) {
            preference { it.copy(notificationAsked = true) }
            pending = encode(req)
            notify.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        } else coordinator.start(req)
    }

    fun retryFromError(req: Request): Request =
        if (req.task == Task.SEND && live.userMessagePersisted) {
            req.copy(task = Task.RETRY, text = "")
        } else {
            req
        }

    fun executeSlash(rawCmd: String): String {
        val lib = repo.current
        val vars = lib.variables.filter { it.chatId == id }.associate { it.key to it.value }
        val res = SlashCommandEngine.execute(rawCmd, vars)
        act {
            var sendText: String? = null
            var triggerGen = false
            // 所有写库副作用串行在同一事务中先提交，再决定是否启动模型生成，避免竞态读到旧变量
            repo.update {
                var acc = this
                res.effects.forEach { eff ->
                    when (eff) {
                        is SlashEffect.SetVariable -> acc = acc.put(ChatVariable(id, eff.key, eff.value))
                        is SlashEffect.DeleteVariable ->
                            acc =
                                acc.copy(
                                    variables =
                                        acc.variables.filterNot {
                                            it.chatId == id && it.key == eff.key
                                        }
                                )
                        is SlashEffect.SendUserMessage -> {
                            if (eff.triggerGeneration) sendText = eff.text
                            else {
                                val ch = acc.chats.firstOrNull { it.id == id }
                                if (ch != null) acc = acc.append(ch, eff.text, USER)
                            }
                        }
                        is SlashEffect.SendAs -> {
                            val ch = acc.chats.firstOrNull { it.id == id }
                            if (ch != null) {
                                acc =
                                    acc.append(ch, eff.text, eff.role) { n ->
                                        n.copy(speakerName = eff.speaker)
                                    }
                            }
                        }
                        is SlashEffect.SetHidden -> {
                            val ch = acc.chats.firstOrNull { it.id == id }
                            val curChain = ch?.let { acc.chain(it) }.orEmpty()
                            curChain.getOrNull(eff.index)?.let { targetNode ->
                                acc = acc.put(targetNode.copy(isHidden = eff.hidden))
                            }
                        }
                        SlashEffect.TriggerGeneration -> triggerGen = true
                        is SlashEffect.SetInput,
                        is SlashEffect.Echo -> Unit
                    }
                }
                acc
            }
            res.effects.forEach { eff ->
                when (eff) {
                    is SlashEffect.SetInput -> draft = eff.text
                    is SlashEffect.Echo -> toast(eff.message)
                    else -> Unit
                }
            }
            if (sendText != null) run(Request(id, text = sendText!!))
            else if (triggerGen) run(Request(id, Task.SEND, text = ""))
        }
        return res.pipeOutput
    }

    fun send(text: String) {
        val trimmed = text.trim()
        val imgs = attachedImages
        if (trimmed.isEmpty() && imgs.isEmpty()) return
        if (imgs.isEmpty() && SlashCommandEngine.isSlashCommand(trimmed)) {
            draft = ""
            executeSlash(trimmed)
            return
        }
        attachedImages = emptyList()
        run(Request(id, text = text, imagePaths = imgs))
    }

    fun translateNode(n: MessageNode) {
        val profile =
            p
                ?: run {
                    go(Connections)
                    return
                }
        act {
            toast("正在翻译…")
            val trCfg = pref.translateConfig
            val trPrompt =
                trCfg.promptTemplate
                    .replace("{{lang}}", trCfg.targetLanguage, true)
                    .replace("{{text}}", RegexEngine.splitOptions(n.content).first, true)
            val translated = withContext(Dispatchers.IO) { repo.ask(profile, trPrompt) }.trim()
            if (translated.isNotBlank()) {
                repo.update {
                    val ch = chats.firstOrNull { it.id == id } ?: return@update this
                    put(ch.copy(translations = ch.translations + (n.id to translated)))
                }
                toast("翻译完成")
            }
        }
    }

    fun retry(n: MessageNode) {
        run(Request(id, Task.RETRY, target = n.id))
    }

    fun silent(role: MessageRole) {
        val text = draft
        if (text.isBlank()) return
        draft = ""
        sheet = ""
        update {
            val ch = chats.firstOrNull { it.id == id } ?: return@update this
            append(ch, text, role)
        }
    }

    fun swipe(n: MessageNode, by: Int) {
        if (live.running) return
        val siblings = TreeTraversal.siblings(l.nodes, n)
        if (siblings.isEmpty()) return
        val i = siblings.indexOf(n).coerceAtLeast(0)
        if (by == Int.MAX_VALUE || i + by >= siblings.size) {
            retry(n)
            return
        }
        val next = siblings.getOrNull(i + by) ?: siblings.last()
        val leaf = TreeTraversal.latest(l.nodes, next)
        update {
            val latestChat = chats.firstOrNull { it.id == id } ?: return@update this
            put(latestChat.copy(activeLeafNodeId = leaf.id, updatedAt = now()))
                .put(leaf.copy(updatedAt = now()))
        }
    }

    fun swipeGreeting(delta: Int) {
        if (live.running || allGreetings.size <= 1) return
        val nextIdx = (currentGreetingIndex + delta + allGreetings.size) % allGreetings.size
        act { repo.switchOpeningGreeting(id, nextIdx) }
    }

    val draftAtExit by rememberUpdatedState(draft)
    DisposableEffect(id) {
        onDispose {
            val saved = draftAtExit
            update { chats.find { it.id == id }?.let { put(it.copy(draftText = saved)) } ?: this }
        }
    }
    LaunchedEffect(id, draft) {
        delay(500)
        val saved = draft
        runCatching {
            repo.update {
                chats
                    .find { it.id == id }
                    ?.takeIf { it.draftText != saved }
                    ?.let { put(it.copy(draftText = saved)) } ?: this
            }
        }
    }
    LaunchedEffect(live.suggestion) {
        live.suggestion?.let {
            draft = it
            coordinator.clear()
        }
    }
    LaunchedEffect(chat.activeLeafNodeId, live.running) {
        if (chain.isNotEmpty())
            state.scrollToItem(if (live.running) chain.size else chain.lastIndex)
    }
    LaunchedEffect(live.content.length / 36) {
        if (
            live.running &&
                !state.isScrollInProgress &&
                state.layoutInfo.visibleItemsInfo.lastOrNull()?.index == chain.size
        )
            state.scrollBy(10000f)
    }

    val hints =
        live.hints.ifEmpty {
            chain
                .lastOrNull()
                ?.takeIf { it.role == ASSISTANT }
                ?.let { RegexEngine.splitOptions(it.content).second }
                .orEmpty()
        }

    val matchedExpressionPath =
        remember(chain.lastOrNull()?.content, card.assets, pref.expressionsEnabled) {
            if (!pref.expressionsEnabled || card.assets.isEmpty()) null
            else
                chain
                    .lastOrNull { it.role == ASSISTANT }
                    ?.let { ExpressionMatcher.matchAsset(it.content, card.assets)?.localPath }
        }

    Box(Modifier.fillMaxSize().background(ink.bg)) {
        // 隐藏运行已启用的第三方酒馆扩展宿主（驱动 setExtensionPrompt / 事件监听 / 斜杠命令）
        if (pref.installedExtensions.any { it.enabled }) {
            StExtensionHostView(
                extensions = pref.installedExtensions,
                chatId = id,
                settingsMode = false,
                modifier = Modifier.size(0.dp),
            )
        }
        // 独立背景图层（支持情绪差分立绘 / 插画壁纸 / 角色专属背景 / 全局背景 + 独立暗化与虚化）
        ChatBackdropLayer(
            card = card,
            pref = pref,
            mode = mode,
            expressionPath = matchedExpressionPath,
        )

        Column(Modifier.fillMaxSize().navigationBarsPadding()) {
            RoomTopBar(
                card = card,
                onOpenCharacter = { go(CharacterDetail(card.id)) },
                onOpenExtensions = { go(Extensions) },
                onOpenBranches = { sheet = "剧情分支" },
                onToggleFavorite = { save(card.copy(isFavorite = !card.isFavorite)) },
                onRetryLast = { chain.lastOrNull { it.role == ASSISTANT }?.let(::retry) },
                onOpenControls = { sheet = "控制面板" },
            )

            Box(Modifier.weight(1f).fillMaxWidth()) {
                LazyColumn(
                    Modifier.fillMaxSize(),
                    state = state,
                    contentPadding =
                        PaddingValues(
                            start = 10.dp,
                            end = if (dockOpen) 42.dp else 10.dp,
                            top = 8.dp,
                            bottom = 10.dp,
                        ),
                    verticalArrangement = Arrangement.spacedBy(9.dp),
                ) {
                    itemsIndexed(chain, key = { _, n -> n.id }) { i, n ->
                        val depth = chain.lastIndex - i
                        Bubble(
                            card = card,
                            chat = chat,
                            node = n,
                            depth = depth,
                            scripts = cardScripts,
                            siblings = if (depth == 0) lastSiblings else emptyList(),
                            greetingTotal =
                                if (chain.size == 1 && n.parentId == null && !hasRegeneratedOpening)
                                    allGreetings.size
                                else 1,
                            greetingIndex = currentGreetingIndex,
                            translation = chat.translations[n.id],
                            editing = editing == n.id,
                            edit = { editing = if (it) n.id else null },
                            menu = {
                                target = n
                                sheet = "消息操作"
                            },
                            swipe = { swipe(n, it) },
                            onGreetingSwipe = { swipeGreeting(it) },
                            onContinue = { run(Request(id, Task.CONTINUE, target = n.id)) },
                            onSceneImage = {
                                val drawPrompts = RegexEngine.splitDrawTags(n.content).second
                                imageScene =
                                    drawPrompts.firstOrNull()
                                        ?: previewText(n.content, card, chat).take(140)
                            },
                            input = { draft = it },
                            send = { send(it) },
                            onSlash = ::executeSlash,
                        )
                    }

                    // Meimodu 同款全宽精致行动选项按钮区
                    if (hints.isNotEmpty() && !live.running) {
                        item(key = "__route_hints__") {
                            val hintCardBg =
                                (if (isDarkTheme) Color(0xFF0E0F13) else ink.surface).copy(
                                    alpha = (pref.cardOpacity * 0.92f).coerceIn(0.35f, 0.92f)
                                )
                            val hintBtnBg =
                                if (isDarkTheme) Color(0x881A2422) else ink.primary.copy(alpha = 0.08f)
                            val hintBtnBorder =
                                if (isDarkTheme) Color(0x456FA394) else ink.primary.copy(alpha = 0.35f)
                            val hintBtnText = if (isDarkTheme) Color(0xFFEBEFF0) else ink.text
                            Column(
                                Modifier.fillMaxWidth()
                                    .clip(RoundedCornerShape(pref.cardRadiusDp.coerceIn(4, 20).dp))
                                    .background(hintCardBg)
                                    .padding(horizontal = 10.dp, vertical = 9.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Row(
                                    Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        "▾ 行动选项",
                                        Modifier.weight(1f),
                                        fontSize = 11.sp,
                                        color = ink.thought,
                                        fontWeight = FontWeight.Medium,
                                    )
                                    Text(
                                        "换一批",
                                        Modifier.clip(CircleShape)
                                            .clickable { run(Request(id, Task.HINTS)) }
                                            .padding(horizontal = 6.dp, vertical = 2.dp),
                                        fontSize = 10.5.sp,
                                        color = ink.muted,
                                    )
                                }
                                hints.forEach { hint ->
                                    Box(
                                        Modifier.fillMaxWidth()
                                            .clip(RoundedCornerShape(7.dp))
                                            .background(hintBtnBg)
                                            .border(0.7.dp, hintBtnBorder, RoundedCornerShape(7.dp))
                                            .combinedClickable(
                                                onClick = { send(hint) },
                                                onLongClick = {
                                                    draft = hint
                                                    toast("已填入输入框，可继续编辑")
                                                },
                                            )
                                            .padding(horizontal = 12.dp, vertical = 9.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            displayText(hint, card, chat),
                                            color = hintBtnText,
                                            fontSize = (pref.fontSize - 0.5f).coerceIn(11.5f, 15f).sp,
                                            textAlign = TextAlign.Center,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (live.running)
                        item {
                            val radius = pref.cardRadiusDp.coerceIn(4, 20).dp
                            val streamBg =
                                (if (isDarkTheme) Color(0xFF0E0F13) else ink.surface).copy(
                                    alpha = pref.cardOpacity.coerceIn(0.4f, 0.95f)
                                )
                            Column(
                                Modifier.fillMaxWidth()
                                    .clip(RoundedCornerShape(radius))
                                    .background(streamBg)
                                    .padding(horizontal = 11.dp, vertical = 9.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                LinearProgressIndicator(
                                    Modifier.fillMaxWidth().height(2.dp),
                                    color = ink.primary,
                                )
                                if (live.reasoning.isNotBlank())
                                    Caption("💭 思考过程  ·  ${live.reasoning.length} 字")
                                Text(
                                    RegexEngine.splitOptions(live.content).first.ifEmpty { "正在生成…" },
                                    color = ink.text,
                                    fontSize = pref.fontSize.sp,
                                    lineHeight = (pref.fontSize * pref.lineHeightMultiplier).sp,
                                )
                            }
                        }

                    if (live.error != null && p != null)
                        item {
                            Doctor(live.error, p) { fixed ->
                                act {
                                    repo.save(fixed)
                                    live.request?.let { coordinator.start(retryFromError(it)) }
                                }
                            }
                            Strip {
                                Chip("重试") {
                                    live.request?.let { run(retryFromError(it)) }
                                }
                                Chip("关闭提示") { coordinator.clear() }
                            }
                        }
                }

                // Meimodu 右侧柔光渐变悬浮竖胶囊（美化打开完整背景/框/字号实时调校面板）
                RoomRightDock(
                    dockOpen = dockOpen,
                    modifier = Modifier.align(Alignment.CenterEnd),
                    onToggle = { dockOpen = !dockOpen },
                    onBeautify = { sheet = "界面美化" },
                    onImageForge = { imageScene = "" },
                    onMemories = { sheet = "记忆与变量" },
                    onBranches = { sheet = "剧情分支" },
                )
            }

            if (live.error != null && p == null)
                Row(
                    Modifier.fillMaxWidth().background(ink.bg).padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        live.error.userMessage,
                        Modifier.weight(1f),
                        maxLines = 2,
                        fontSize = 12.sp,
                        color = ink.primary,
                    )
                    TextButton({ go(Connections) }) { Text("去配置") }
                }

            // Meimodu 风格底部双层精致控制区
            val shortModel = shortModelName(p?.modelId.orEmpty(), p?.name ?: "模型设置")
            val miniBgIdle = if (isDarkTheme) Color(0xFF232429) else ink.pill
            val miniIconIdle = if (isDarkTheme) Color(0xFFD0D2DA) else ink.muted
            val miniTextActive = if (isDarkTheme) Color(0xFFFFD8E4) else ink.primary
            val miniTextIdle = if (isDarkTheme) Color(0xFFE0E2E8) else ink.text
            Column(
                Modifier.fillMaxWidth()
                    .background(ink.bg.copy(alpha = 0.96f))
                    .padding(top = 6.dp, bottom = 7.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    @Composable
                    fun MiniAction(
                        text: String,
                        icon: ImageVector,
                        active: Boolean = false,
                        click: () -> Unit,
                    ) {
                        Row(
                            Modifier.height(27.dp)
                                .clip(CircleShape)
                                .background(if (active) ink.primary.copy(alpha = 0.22f) else miniBgIdle)
                                .then(
                                    if (active)
                                        Modifier.border(
                                            0.7.dp,
                                            ink.primary.copy(alpha = 0.65f),
                                            CircleShape,
                                        )
                                    else Modifier
                                )
                                .clickable(onClick = click)
                                .padding(horizontal = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                icon,
                                null,
                                Modifier.size(12.5.dp),
                                tint = if (active) ink.primary else miniIconIdle,
                            )
                            Text(
                                text,
                                color = if (active) miniTextActive else miniTextIdle,
                                fontSize = 11.sp,
                                maxLines = 1,
                            )
                        }
                    }
                    MiniAction(shortModel, Icons.Rounded.Settings) { sheet = "切换模型" }
                    MiniAction("对话设置", Icons.Rounded.Tune) { sheet = "控制面板" }
                    MiniAction(
                        if (effectiveAutoOptions) "自动选项·开" else "自动选项·关",
                        Icons.Rounded.Checklist,
                        active = effectiveAutoOptions,
                    ) {
                        val next = !effectiveAutoOptions
                        update {
                            chats.firstOrNull { it.id == id }?.let {
                                put(it.copy(autoOptionsOverride = next))
                            } ?: this
                        }
                        toast(if (next) "已开启自动附带行动选项" else "已关闭自动行动选项")
                    }
                    MiniAction("生成选项", Icons.Rounded.AutoAwesome) {
                        run(Request(id, Task.HINTS))
                    }
                    MiniAction("总结剧情", Icons.Rounded.Summarize) { sheet = "记忆与变量" }
                    MiniAction("扩展", Icons.Rounded.Extension) { go(Extensions) }
                    MiniAction("新开局", Icons.Rounded.AddComment) { go(CharacterDetail(card.id)) }
                    l.replies
                        .sortedBy { it.order }
                        .forEach { q ->
                            MiniAction(q.label, Icons.Rounded.Bolt) {
                                val macros = PromptPipeline.macros(l.input(chat))
                                val text = macros.expand(q.promptText)
                                act {
                                    repo.update {
                                        macros.variables.entries.fold(this) { acc, (k, v) ->
                                            acc.put(ChatVariable(id, k, v))
                                        }
                                    }
                                    if (q.autoSend) send(text) else draft += text
                                }
                            }
                        }
                }
                if (attachedImages.isNotEmpty()) {
                    Row(
                        Modifier.fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        attachedImages.forEachIndexed { idx, imgPath ->
                            Box(Modifier.size(52.dp)) {
                                AsyncImage(
                                    File(imgPath),
                                    "待发图片",
                                    Modifier.fillMaxSize().clip(RoundedCornerShape(8.dp)),
                                    contentScale = ContentScale.Crop,
                                )
                                Box(
                                    Modifier.align(Alignment.TopEnd)
                                        .size(18.dp)
                                        .clip(CircleShape)
                                        .background(Color(0xCC111214))
                                        .clickable {
                                            attachedImages =
                                                attachedImages.filterIndexed { i, _ -> i != idx }
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        Icons.Rounded.Close,
                                        "移除图片",
                                        Modifier.size(12.dp),
                                        tint = Color.White,
                                    )
                                }
                            }
                        }
                    }
                }
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        Modifier.size(30.dp)
                            .clip(CircleShape)
                            .clickable {
                                if (draft.isNotBlank()) run(Request(id, Task.POLISH, draft))
                                else run(Request(id, Task.HINTS))
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            if (draft.isNotBlank()) Icons.Rounded.AutoFixHigh
                            else Icons.Rounded.Lightbulb,
                            if (draft.isNotBlank()) "润色扩写" else "灵感选项",
                            Modifier.size(21.dp),
                            tint =
                                if (draft.isNotBlank()) ink.primary
                                else if (isDarkTheme) Color(0xFFE8D5DD) else ink.muted,
                        )
                    }
                    var vertical by remember { mutableFloatStateOf(0f) }
                    val boxShape = RoundedCornerShape(11.dp)
                    val inputBg = if (isDarkTheme) Color(0xFF1C1D22) else ink.surface
                    val sendIconTint =
                        if (live.running || draft.isNotBlank() || attachedImages.isNotEmpty())
                            if (isDarkTheme) Color(0xFFF4F1FA) else ink.primary
                        else ink.muted
                    val addBtnTint = if (isDarkTheme) Color(0xFFD0D3DC) else ink.muted
                    Row(
                        Modifier.weight(1f)
                            .heightIn(min = 42.dp)
                            .clip(boxShape)
                            .background(inputBg)
                            .border(
                                1.dp,
                                Brush.horizontalGradient(
                                    listOf(
                                        if (draft.isNotBlank()) ink.primary else Color(0xFFCB688C),
                                        Color(0xFF7B4A62),
                                    )
                                ),
                                boxShape,
                            )
                            .pointerInput(Unit) {
                                detectVerticalDragGestures(
                                    onDragStart = { vertical = 0f },
                                    onDragEnd = { if (vertical < -38.dp.toPx()) sheet = "写作器" },
                                ) { _, dy ->
                                    vertical += dy
                                }
                            }
                            .padding(start = 12.dp, end = 5.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                            if (draft.isEmpty())
                                Text("快来聊天吧~（支持 /指令）", fontSize = 13.5.sp, color = ink.muted)
                            BasicTextField(
                                value = draft,
                                onValueChange = { draft = it },
                                modifier = Modifier.fillMaxWidth(),
                                textStyle =
                                    TextStyle(
                                        color = ink.text,
                                        fontSize = 13.5.sp,
                                        lineHeight = 19.sp,
                                    ),
                                cursorBrush = SolidColor(ink.primary),
                                maxLines = 5,
                            )
                        }
                        Box(
                            Modifier.size(30.dp)
                                .clip(CircleShape)
                                .combinedClickable(
                                    onClick = { if (live.running) coordinator.stop() else send(draft) },
                                    onLongClick = { sheet = "发送方式" },
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                if (live.running) Icons.Rounded.Stop
                                else Icons.AutoMirrored.Rounded.Send,
                                if (live.running) "停止" else "发送",
                                Modifier.size(18.dp),
                                tint = sendIconTint,
                            )
                        }
                    }
                    Box(
                        Modifier.size(29.dp)
                            .clip(CircleShape)
                            .border(1.2.dp, addBtnTint, CircleShape)
                            .clickable { sheet = "附加操作" },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.Add, "附加操作", Modifier.size(18.dp), tint = addBtnTint)
                    }
                }
            }
        }

        // 带初始选择的电影感开场序幕
        AnimatedVisibility(
            visible = introVisible,
            exit = fadeOut(tween(340)) + scaleOut(targetScale = 1.03f, animationSpec = tween(340)),
        ) {
            val routeTitles =
                remember(allGreetings, card.greetingTitles) {
                    allGreetings.indices.map { idx -> card.greetingTitles[idx] ?: "路线 ${idx + 1}" }
                }
            val openingTeaser =
                remember(chain.firstOrNull()?.content, card.firstMessage, l.persona(chat).name) {
                    val raw = chain.firstOrNull()?.content ?: card.firstMessage
                    displayText(RegexEngine.splitOptions(raw).first, card, chat)
                }
            OpeningCurtain(
                card = card,
                chat = chat,
                routeIndex = currentGreetingIndex,
                routeTitles = routeTitles,
                teaser = openingTeaser,
                autoOptionsOn = effectiveAutoOptions,
                onSelectRoute = { idx -> act { repo.switchOpeningGreeting(id, idx) } },
                onSelectPersona = { pid ->
                    update {
                        chats.firstOrNull { it.id == id }?.let { put(it.copy(activePersonaId = pid)) }
                            ?: this
                    }
                },
                onToggleAutoOptions = { v ->
                    update {
                        chats.firstOrNull { it.id == id }?.let {
                            put(it.copy(autoOptionsOverride = v))
                        } ?: this
                    }
                },
                onEnter = { introVisible = false },
            )
        }
    }

    imageScene?.let { scene ->
        ImageForgeSheet(card, sceneHint = scene) { imageScene = null }
    }

    if (sheet == "写作器")
        Dialog({ sheet = "" }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Surface(Modifier.fillMaxSize()) {
                Column(Modifier.systemBarsPadding().imePadding().padding(16.dp)) {
                    Title("写作器")
                    OutlinedTextField(draft, { draft = it }, Modifier.weight(1f).fillMaxWidth())
                    Strip {
                        Chip("收起") { sheet = "" }
                        Chip("润色扩写") { run(Request(id, Task.POLISH, draft)) }
                        Chip("发送") { send(draft) }
                    }
                }
            }
        }
    else if (sheet.isNotBlank())
        Sheet(sheet, { sheet = "" }) {
            when (sheet) {
                "切换模型" -> ModelPick(chat)
                "控制面板" ->
                    Controls(chat) {
                        inspect = null
                        sheet = it
                    }
                "记忆与变量" ->
                    Memories(chat) {
                        sheet = ""
                        run(Request(id, Task.SUMMARIZE))
                    }
                "剧情分支" -> Branches(chat) { sheet = "" }
                "Prompt 透视镜" -> Inspection(chat, inspect ?: live.prompt?.takeIf { live.running })
                "界面美化" ->
                    ChatBeautifyContent(
                        card = card,
                        onOpenImageForge = { imageScene = "" },
                        onDone = { sheet = "" },
                    )
                "连线医生" -> {
                    if (live.error != null && p != null)
                        Doctor(live.error, p) { fixed ->
                            act {
                                repo.save(fixed)
                                sheet = ""
                                live.request?.let { coordinator.start(retryFromError(it)) }
                            }
                        }
                    Item("重试") {
                        sheet = ""
                        live.request?.let { run(retryFromError(it)) }
                    }
                    Item("模型配置档") {
                        sheet = ""
                        go(Connections)
                    }
                    Item("关闭提示") {
                        coordinator.clear()
                        sheet = ""
                    }
                }
                "发送方式",
                "附加操作" -> {
                    Item("发送图片（多模态 / 图像描述）", "从相册选图附带给模型，最多 4 张") {
                        sheet = ""
                        pickAttachImage()
                    }
                    Item("酒馆扩展中心", "安装 Git 扩展 / 总结 / 向量 / 翻译 / TTS") {
                        sheet = ""
                        go(Extensions)
                    }
                    Item("一键生成剧情总结", "提炼当前对话长期记忆并注入上下文") {
                        sheet = ""
                        run(Request(id, Task.SUMMARIZE))
                    }
                    Item("静默发送", "仅写入存档，不请求模型") { silent(USER) }
                    Item("以旁白发送") { silent(SYSTEM) }
                    Item("帮我回复", "生成到输入框") { run(Request(id, Task.IMPERSONATE)) }
                    Item("界面美化（背景 / 框透明 / 字号）") { sheet = "界面美化" }
                    Item("AI 生成立绘 / 聊天背景") {
                        sheet = ""
                        imageScene = ""
                    }
                    Item("全屏写作器") { sheet = "写作器" }
                    Item("Prompt 透视镜", "检查下一次发送的完整提示词与 Payload") { sheet = "Prompt 透视镜" }
                    Item("管理快捷指令") {
                        sheet = ""
                        go(QuickReplies)
                    }
                    Item("重温开场序幕与初始选择") {
                        sheet = ""
                        introVisible = true
                    }
                }
                "消息操作" ->
                    target?.let { n ->
                        Item("复制") {
                            clipboard.setText(AnnotatedString(displayText(n.content, card, chat)))
                            sheet = ""
                        }
                        Item(if (ttsSpeaking) "停止语音朗读" else "语音朗读（TTS）") {
                            if (ttsSpeaking) coordinator.ttsManager.stop()
                            else {
                                coordinator.ttsManager.speak(
                                    displayText(n.content, card, chat),
                                    pref.ttsConfig,
                                ) { err -> toast(err) }
                            }
                            sheet = ""
                        }
                        Item(if (n.id in chat.translations) "清除本条译文" else "翻译此消息") {
                            if (n.id in chat.translations) {
                                update {
                                    val ch = chats.firstOrNull { it.id == id } ?: return@update this
                                    put(ch.copy(translations = ch.translations - n.id))
                                }
                            } else {
                                translateNode(n)
                            }
                            sheet = ""
                        }
                        Item("编辑") {
                            editing = n.id
                            sheet = ""
                        }
                        Item("重生成") { retry(n) }
                        Item("续写") { run(Request(id, Task.CONTINUE, target = n.id)) }
                        Item("创建剧情分支") {
                            update {
                                val ch = chats.firstOrNull { it.id == id } ?: return@update this
                                branch(ch, n.id)
                            }
                            sheet = ""
                        }
                        Item("钉选为记忆") {
                            save(MemoryEntry(newId(), id, n.content))
                            toast("已钉选为长期记忆")
                            sheet = ""
                        }
                        Item(if (n.isHidden) "取消隐藏" else "隐藏（不进上下文）") {
                            save(n.copy(isHidden = !n.isHidden))
                            sheet = ""
                        }
                        Item("查看本次 Prompt 透视镜") {
                            val raw = n.inspectionJson
                            if (raw == null) toast("这条消息没有模型请求记录")
                            else {
                                val parsed =
                                    runCatching { decode<PromptInspectionSnapshot>(raw) }.getOrNull()
                                if (parsed == null) toast("该消息的透视镜记录已损坏或版本不兼容")
                                else {
                                    inspect = parsed
                                    sheet = "Prompt 透视镜"
                                }
                            }
                        }
                        Item("删除本条") {
                            update { removeNode(n, false) }
                            sheet = ""
                        }
                        Item("删除此后所有") { sheet = "确认删除" }
                    }
                "确认删除" -> {
                    Caption("这条消息之后的所有分支都会被删除。")
                    Action("确认删除") {
                        target?.let { v -> update { removeNode(v, true) } }
                        sheet = ""
                    }
                }
            }
        }
}
