package com.barroute.app.feature.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.positionChange
import kotlin.math.abs
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.barroute.app.Ui
import com.barroute.app.designsystem.Caption
import com.barroute.app.designsystem.Chip
import com.barroute.app.designsystem.Field
import com.barroute.app.designsystem.Portrait
import com.barroute.app.designsystem.Strip
import com.barroute.app.designsystem.ink
import com.barroute.app.designsystem.shortModelName
import com.barroute.engine.model.CharacterCard
import com.barroute.engine.model.ChatSession
import com.barroute.engine.model.MessageNode
import com.barroute.engine.model.MessageRole.ASSISTANT
import com.barroute.engine.model.MessageRole.SYSTEM
import com.barroute.engine.model.MessageRole.USER
import com.barroute.engine.model.ReadingMode.CLASSIC_IM
import com.barroute.engine.model.ReadingMode.IMMERSIVE
import com.barroute.engine.model.ReadingMode.THEATER
import com.barroute.engine.model.RegexPlacement
import com.barroute.engine.model.RegexScript
import com.barroute.engine.model.now
import com.barroute.engine.regex.RegexEngine
import com.barroute.engine.tokenizer.TokenEstimator
import java.io.File

@Composable
fun Ui.Bubble(
    card: CharacterCard,
    chat: ChatSession,
    node: MessageNode,
    depth: Int,
    scripts: List<RegexScript>,
    siblings: List<MessageNode>,
    greetingTotal: Int,
    greetingIndex: Int,
    translation: String? = null,
    editing: Boolean,
    edit: (Boolean) -> Unit,
    menu: () -> Unit,
    swipe: (Int) -> Unit,
    onGreetingSwipe: (Int) -> Unit,
    onContinue: () -> Unit,
    onSceneImage: () -> Unit,
    input: (String) -> Unit,
    send: (String) -> Unit,
    onSlash: (String) -> String,
) {
    val mode = card.defaultReadingMode
    val user = node.role == USER
    val theater = mode == THEATER
    val last = node.role == ASSISTANT && depth == 0
    val canSwipeGreeting = node.parentId == null && last && greetingTotal > 1
    val persona = l.persona(chat)
    val cardCleanName = card.name.lineSequence().firstOrNull()?.trim().orEmpty()
    val regexMacros =
        remember(card.name, persona.name, persona.description) {
            mapOf("char" to card.name, "user" to persona.name, "persona" to persona.description)
        }
    val body =
        remember(node.content, depth, scripts, regexMacros) {
            val cleaned =
                RegexEngine.splitDrawTags(RegexEngine.splitOptions(node.content).first).first
            val macroExpanded = displayText(cleaned, card, chat)
            val expanded =
                RegexEngine.apply(
                    macroExpanded,
                    scripts,
                    if (user) RegexPlacement.USER_INPUT else RegexPlacement.AI_OUTPUT,
                    depth,
                    false,
                    regexMacros,
                )
            RegexEngine.stripOrphanStatusTags(expanded)
        }
    val limit = with(LocalDensity.current) { 28.dp.toPx() }
    val screen = with(LocalDensity.current) { LocalConfiguration.current.screenWidthDp.dp.toPx() }
    var origin by remember { mutableFloatStateOf(0f) }
    val onEdit by rememberUpdatedState(edit)
    val onMenu by rememberUpdatedState(menu)
    val onSwipe by rememberUpdatedState(swipe)
    val onGreetSwipe by rememberUpdatedState(onGreetingSwipe)
    val gestures =
        Modifier.onGloballyPositioned { origin = it.positionInWindow().x }
            .pointerInput(node.id) {
                detectTapGestures(onDoubleTap = { onEdit(true) }, onLongPress = { onMenu() })
            }
            .then(
                if (last)
                    Modifier.pointerInput(
                        node.id,
                        siblings.size,
                        canSwipeGreeting,
                        greetingIndex,
                        screen,
                    ) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val startX = down.position.x + origin
                            if (startX !in (limit + 1)..(screen - limit - 1)) return@awaitEachGesture
                            val touchSlop = viewConfiguration.touchSlop
                            var totalDx = 0f
                            var totalDy = 0f
                            var horizontalLocked = false
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (!change.pressed) {
                                    if (horizontalLocked && abs(totalDx) > limit * 1.7f) {
                                        val delta = if (totalDx > 0) -1 else 1
                                        if (canSwipeGreeting) onGreetSwipe(delta) else onSwipe(delta)
                                    }
                                    break
                                }
                                val delta = change.positionChange()
                                totalDx += delta.x
                                totalDy += delta.y
                                if (!horizontalLocked) {
                                    if (abs(totalDy) > touchSlop && abs(totalDy) >= abs(totalDx) * 0.8f) {
                                        // 明确为垂直滚动意图时立即放弃，绝不抢占向上/向下滑动
                                        break
                                    }
                                    if (abs(totalDx) > touchSlop && abs(totalDx) > abs(totalDy) * 1.5f) {
                                        horizontalLocked = true
                                        change.consume()
                                    }
                                } else {
                                    change.consume()
                                }
                            }
                        }
                    }
                else Modifier
            )
    val align = if (user && !theater) Arrangement.End else Arrangement.Start
    val cleanSpeaker = node.speakerName.lineSequence().firstOrNull()?.trim().orEmpty()
    val showSpeaker =
        mode == CLASSIC_IM ||
            node.isHidden ||
            node.role == SYSTEM ||
            (!user &&
                cleanSpeaker.isNotBlank() &&
                !cleanSpeaker.equals(cardCleanName, ignoreCase = true))
    val radius = pref.cardRadiusDp.coerceIn(4, 20).dp
    val bubbleShape =
        when {
            theater -> RectangleShape
            user -> RoundedCornerShape(radius, radius, 4.dp, radius)
            else -> RoundedCornerShape(radius)
        }
    val isDarkTheme = pref.theme < 3
    val cardAlpha = pref.cardOpacity.coerceIn(0f, 0.96f)
    val baseGlass = if (isDarkTheme) Color(0xFF0E0F13) else ink.surface
    val surface =
        when {
            theater -> Color.Transparent
            user ->
                if (isDarkTheme)
                    Color(0xFF2D1E27).copy(alpha = (cardAlpha + 0.12f).coerceAtMost(0.95f))
                else ink.primary.copy(alpha = 0.14f)
            mode == IMMERSIVE -> baseGlass.copy(alpha = cardAlpha)
            else -> ink.surface.copy(alpha = (cardAlpha + 0.14f).coerceAtMost(0.96f))
        }
    val showBorder = !theater && (pref.cardBorderVisible || (user && cardAlpha > 0.1f))
    val borderColor =
        when {
            user -> ink.inputBorder.copy(alpha = 0.45f)
            isDarkTheme -> Color(0x1EFFFFFF)
            else -> ink.stroke
        }
    Column(Modifier.fillMaxWidth().alpha(if (node.isHidden) .52f else 1f)) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = align,
        ) {
            if (mode == CLASSIC_IM && !user) {
                Portrait(card, Modifier.size(32.dp).clip(CircleShape))
                Spacer(Modifier.width(7.dp))
            }
            Column(
                Modifier.then(
                        when {
                            theater -> Modifier.fillMaxWidth()
                            user -> Modifier.widthIn(max = 268.dp)
                            mode == CLASSIC_IM -> Modifier.fillMaxWidth(0.84f)
                            else -> Modifier.fillMaxWidth()
                        }
                    )
                    .clip(bubbleShape)
                    .background(surface)
                    .then(
                        if (showBorder) Modifier.border(0.6.dp, borderColor, bubbleShape)
                        else Modifier
                    )
                    .then(if (editing) Modifier else gestures)
                    .padding(
                        horizontal = if (theater) 3.dp else 11.dp,
                        vertical =
                            when {
                                theater -> 3.dp
                                user -> 8.dp
                                else -> 9.dp
                            },
                    ),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                if (showSpeaker)
                    Text(
                        cleanSpeaker + if (node.isHidden) " · 已隐藏" else "",
                        color = if (user) ink.primary else ink.accent,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                node.reasoningContent?.let { thought ->
                    var open by remember(node.id) { mutableStateOf(false) }
                    val formattedThought =
                        remember(thought, scripts, depth, regexMacros) {
                            RegexEngine.apply(
                                thought,
                                scripts,
                                RegexPlacement.REASONING,
                                depth,
                                false,
                                regexMacros,
                            )
                        }
                    Text(
                        "💭 思考过程  " + if (open) "⌃" else "⌄",
                        Modifier.clickable { open = !open },
                        color = ink.thought,
                        fontSize = 11.5.sp,
                    )
                    if (open) Caption(formattedThought)
                }
                if (node.imagePaths.isNotEmpty()) {
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        node.imagePaths.forEach { imgPath ->
                            val imgFile = remember(imgPath) { File(imgPath).takeIf { it.isFile } }
                            if (imgFile != null) {
                                AsyncImage(
                                    imgFile,
                                    "附带图片",
                                    Modifier.height(110.dp)
                                        .widthIn(min = 76.dp, max = 180.dp)
                                        .clip(RoundedCornerShape(8.dp)),
                                    contentScale = ContentScale.Crop,
                                )
                            }
                        }
                    }
                }
                if (editing) {
                    var raw by remember(node.id, editing, node.content) { mutableStateOf(node.content) }
                    Field("编辑消息", raw, 3) { raw = it }
                    Strip {
                        Chip("取消") { edit(false) }
                        Chip("保存") {
                            save(
                                node.copy(
                                    content = raw,
                                    tokenCount = TokenEstimator.estimate(raw),
                                    updatedAt = now(),
                                )
                            )
                            edit(false)
                        }
                    }
                } else {
                    val showOnlyTrans =
                        !translation.isNullOrBlank() &&
                            pref.translateConfig.enabled &&
                            !pref.translateConfig.showBilingual
                    if (showOnlyTrans) {
                        RichText(translation!!, node.chatId, theater, input, send, onSlash)
                    } else {
                        RichText(body, node.chatId, theater, input, send, onSlash)
                        if (!translation.isNullOrBlank()) {
                            HorizontalDivider(
                                Modifier.padding(vertical = 2.dp),
                                thickness = 0.5.dp,
                                color = ink.stroke,
                            )
                            Text(
                                "🌐 $translation",
                                color = ink.thought,
                                fontSize = (pref.fontSize - 0.5f).coerceIn(11f, 18f).sp,
                                lineHeight = (pref.fontSize * pref.lineHeightMultiplier).sp,
                            )
                        }
                    }
                }
                if (pref.expert)
                    Text(
                        "${node.tokenCount} tok · ${node.generationTimeMs ?: 0} ms " +
                            shortModelName(node.modelName.orEmpty(), ""),
                        fontSize = 10.5.sp,
                        color = ink.muted,
                    )
            }
            if (mode == CLASSIC_IM && user)
                l.personas
                    .find { it.name == node.speakerName }
                    ?.avatarPath
                    ?.takeIf { File(it).isFile }
                    ?.let {
                        AsyncImage(
                            File(it),
                            node.speakerName,
                            Modifier.padding(start = 6.dp).size(32.dp).clip(CircleShape),
                            contentScale = ContentScale.Crop,
                        )
                    }
        }
        // Meimodu 风格：4 个精致圆形操作图标贴合在卡片左下外侧，右侧显示 Swipe / 多开场路线翻页
        if (last) {
            val actionBg = if (isDarkTheme) Color(0xAD1A1B20) else ink.surface.copy(alpha = 0.92f)
            val actionBorder = if (isDarkTheme) Color(0x28FFFFFF) else ink.stroke
            val actionTint = if (isDarkTheme) Color(0xFFE4E6EC) else ink.text
            val pagerBg = if (isDarkTheme) Color(0x99202126) else ink.surface.copy(alpha = 0.9f)
            Row(
                Modifier.fillMaxWidth().padding(top = 6.dp, start = 2.dp, end = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    listOf(
                            Triple(Icons.Rounded.Refresh, "重生成") { swipe(Int.MAX_VALUE) },
                            Triple(Icons.Rounded.Edit, "编辑") { edit(true) },
                            Triple(Icons.AutoMirrored.Rounded.Redo, "续写", onContinue),
                            Triple(Icons.Rounded.Image, "场景配图", onSceneImage),
                        )
                        .forEach { (icon, desc, action) ->
                            Box(
                                Modifier.size(28.dp)
                                    .clip(CircleShape)
                                    .background(actionBg)
                                    .border(0.6.dp, actionBorder, CircleShape)
                                    .clickable(onClick = action),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(icon, desc, Modifier.size(15.dp), tint = actionTint)
                            }
                        }
                }
                val showPager = canSwipeGreeting || siblings.size > 1
                if (showPager) {
                    val curIndex =
                        if (canSwipeGreeting) greetingIndex
                        else siblings.indexOf(node).coerceAtLeast(0)
                    val totalCount = if (canSwipeGreeting) greetingTotal else siblings.size
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Box(
                            Modifier.size(24.dp)
                                .clip(CircleShape)
                                .background(pagerBg)
                                .clickable {
                                    if (canSwipeGreeting) onGreetingSwipe(-1) else swipe(-1)
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                Icons.Rounded.ChevronLeft,
                                "上一条",
                                Modifier.size(15.dp),
                                tint = ink.muted,
                            )
                        }
                        Text(
                            "${if (canSwipeGreeting) "开场 " else ""}${curIndex + 1}/$totalCount",
                            fontSize = 11.sp,
                            color = ink.text.copy(alpha = 0.78f),
                        )
                        Box(
                            Modifier.size(24.dp)
                                .clip(CircleShape)
                                .background(pagerBg)
                                .clickable {
                                    if (canSwipeGreeting) onGreetingSwipe(1) else swipe(1)
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                Icons.Rounded.ChevronRight,
                                "下一条",
                                Modifier.size(15.dp),
                                tint = ink.muted,
                            )
                        }
                    }
                }
            }
        }
    }
}
