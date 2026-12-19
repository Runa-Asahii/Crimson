package com.barroute.app.feature.chat

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.barroute.app.Ui
import com.barroute.app.designsystem.ink
import com.barroute.engine.model.CharacterCard
import com.barroute.engine.model.ChatSession
import java.io.File
import kotlinx.coroutines.delay

private val curtainHeaderBracketRe = Regex("""^\[[^\]\n]{1,40}\]\s*""")

@Composable
fun Ui.OpeningCurtain(
    card: CharacterCard,
    chat: ChatSession,
    routeIndex: Int,
    routeTitles: List<String>,
    teaser: String,
    autoOptionsOn: Boolean,
    onSelectRoute: (Int) -> Unit,
    onSelectPersona: (String) -> Unit,
    onToggleAutoOptions: (Boolean) -> Unit,
    onEnter: () -> Unit,
) {
    var stage by remember { mutableIntStateOf(0) }
    val bgScale by
        animateFloatAsState(
            targetValue = if (stage >= 1) 1.0f else 1.08f,
            animationSpec = tween(durationMillis = 3200, easing = FastOutSlowInEasing),
            label = "curtainScale",
        )
    val eyebrowAlpha by
        animateFloatAsState(
            targetValue = if (stage >= 1) 1f else 0f,
            animationSpec = tween(500),
            label = "eyebrow",
        )
    val titleAlpha by
        animateFloatAsState(
            targetValue = if (stage >= 2) 1f else 0f,
            animationSpec = tween(600),
            label = "title",
        )
    val titleOffset by
        animateDpAsState(
            targetValue = if (stage >= 2) 0.dp else 14.dp,
            animationSpec = tween(600, easing = FastOutSlowInEasing),
            label = "titleOffset",
        )
    val quoteAlpha by
        animateFloatAsState(
            targetValue = if (stage >= 3) 1f else 0f,
            animationSpec = tween(650),
            label = "quote",
        )
    val buttonAlpha by
        animateFloatAsState(
            targetValue = if (stage >= 4) 1f else 0f,
            animationSpec = tween(550),
            label = "btn",
        )

    LaunchedEffect(Unit) {
        stage = 1
        delay(160)
        stage = 2
        delay(220)
        stage = 3
        delay(220)
        stage = 4
    }

    val bgPath =
        card.chatBackgroundPath
            ?: pref.globalBgPath
            ?: card.avatarPath?.takeIf { pref.useAvatarAsFallbackBg }
    val cleanCardName = card.name.lineSequence().firstOrNull()?.trim().orEmpty()
    val currentTitle = routeTitles.getOrElse(routeIndex) { chat.title }.ifBlank { cleanCardName }
    val spacedTitle =
        currentTitle.let { raw ->
            val cps = raw.codePoints().toArray()
            if (cps.size <= 8) cps.joinToString("  ") { String(Character.toChars(it)) } else raw
        }
    val subtitle =
        buildString {
            append("C R I M S O N")
            val tag = card.tags.firstOrNull()
            if (!tag.isNullOrBlank()) {
                val tagSpaced = tag.codePoints().toArray().joinToString(" ") { String(Character.toChars(it)) }
                append("  ·  ", tagSpaced)
            }
        }
    val cleanQuote =
        remember(teaser) {
            val stripped =
                teaser
                    .replace(curtainHeaderBracketRe, "")
                    .replace("*", "")
                    .trim()
            if (stripped.length > 84) stripped.take(84) + "…" else stripped
        }
    val activePersona = l.persona(chat)

    Box(
        Modifier.fillMaxSize()
            .background(Color(0xFF121316))
            .clickable(onClick = { if (stage < 4) stage = 4 })
    ) {
        if (bgPath != null && File(bgPath).isFile) {
            AsyncImage(
                File(bgPath),
                null,
                Modifier.fillMaxSize().graphicsLayer {
                    scaleX = bgScale
                    scaleY = bgScale
                },
                contentScale = ContentScale.Crop,
            )
        } else {
            ChatBackdropCanvas(
                pref.defaultBgPreset,
                Modifier.fillMaxSize().graphicsLayer {
                    scaleX = bgScale
                    scaleY = bgScale
                },
            )
        }
        Box(
            Modifier.fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color(0x9E111214),
                            Color(0x55111214),
                            Color(0x9C111214),
                            Color(0xEB111214),
                        )
                    )
                )
        )
        Column(
            Modifier.fillMaxSize()
                .systemBarsPadding()
                .padding(horizontal = 24.dp, vertical = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                Text(
                    "跳过",
                    Modifier.clip(CircleShape)
                        .background(Color(0x6617181A))
                        .clickable(onClick = onEnter)
                        .padding(horizontal = 12.dp, vertical = 5.dp),
                    color = Color(0xFFC5C7D0),
                    fontSize = 12.sp,
                )
            }
            Spacer(Modifier.weight(1.0f))
            Text(
                subtitle,
                Modifier.alpha(eyebrowAlpha),
                color = Color(0xFFD6B283).copy(alpha = 0.88f),
                fontSize = 11.sp,
                letterSpacing = 1.6.sp,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(12.dp))
            Text(
                spacedTitle,
                Modifier.alpha(titleAlpha).offset(y = titleOffset),
                color = Color(0xFFF6F1E9),
                fontSize = 30.sp,
                fontFamily = FontFamily.Serif,
                fontWeight = FontWeight.Medium,
                textAlign = TextAlign.Center,
                lineHeight = 40.sp,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                cleanCardName.uppercase(),
                Modifier.alpha(titleAlpha * 0.78f),
                color = Color(0xFFD6B283),
                fontSize = 12.sp,
                letterSpacing = 2.8.sp,
            )
            Spacer(Modifier.height(26.dp))
            if (cleanQuote.isNotBlank()) {
                Text(
                    cleanQuote,
                    Modifier.alpha(quoteAlpha).padding(horizontal = 8.dp),
                    color = Color(0xFFEBE8E3),
                    fontSize = 14.sp,
                    lineHeight = 24.sp,
                    textAlign = TextAlign.Center,
                )
            }
            Spacer(Modifier.weight(1.1f))

            // 初始选择区：开场路线 / 我的人设 / 自动行动选项（完全贴近 Meimodu 仪式感与开局定制）
            Column(
                Modifier.fillMaxWidth()
                    .alpha(buttonAlpha)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0x8814151A))
                    .border(0.6.dp, Color(0x2EFFFFFF), RoundedCornerShape(12.dp))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (routeTitles.size > 1) {
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("开场", fontSize = 11.sp, color = Color(0xFFD6B283))
                        routeTitles.forEachIndexed { idx, label ->
                            val picked = idx == routeIndex
                            Box(
                                Modifier.clip(CircleShape)
                                    .background(if (picked) ink.primary.copy(alpha = 0.28f) else Color(0x4424262E))
                                    .border(
                                        0.7.dp,
                                        if (picked) ink.primary else Color(0x30FFFFFF),
                                        CircleShape,
                                    )
                                    .clickable { onSelectRoute(idx) }
                                    .padding(horizontal = 10.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    label,
                                    fontSize = 11.5.sp,
                                    color = if (picked) Color(0xFFFFD8E4) else Color(0xFFD5D7DF),
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (l.personas.size > 1) {
                        Row(
                            Modifier.weight(1f)
                                .clip(CircleShape)
                                .background(Color(0x5524262E))
                                .border(0.6.dp, Color(0x28FFFFFF), CircleShape)
                                .clickable {
                                    val idx =
                                        l.personas
                                            .indexOfFirst { it.id == activePersona.id }
                                            .coerceAtLeast(0)
                                    val next = l.personas[(idx + 1) % l.personas.size]
                                    onSelectPersona(next.id)
                                }
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Icon(Icons.Rounded.Person, null, Modifier.size(13.dp), tint = Color(0xFFD6B283))
                            Text(
                                "身份 · ${activePersona.name}",
                                fontSize = 11.5.sp,
                                color = Color(0xFFEAECEF),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Row(
                        Modifier.clip(CircleShape)
                            .background(if (autoOptionsOn) ink.primary.copy(alpha = 0.24f) else Color(0x5524262E))
                            .border(
                                0.6.dp,
                                if (autoOptionsOn) ink.primary else Color(0x28FFFFFF),
                                CircleShape,
                            )
                            .clickable { onToggleAutoOptions(!autoOptionsOn) }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            Icons.Rounded.AutoAwesome,
                            null,
                            Modifier.size(13.dp),
                            tint = if (autoOptionsOn) ink.primary else Color(0xFFB5B7C0),
                        )
                        Text(
                            if (autoOptionsOn) "自动选项 · 开" else "自动选项 · 关",
                            fontSize = 11.5.sp,
                            color = if (autoOptionsOn) Color(0xFFFFD8E4) else Color(0xFFC5C7D0),
                        )
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            Box(
                Modifier.fillMaxWidth()
                    .alpha(buttonAlpha)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0xCC2C2015))
                    .border(1.dp, Color(0xFF7D6B52), RoundedCornerShape(10.dp))
                    .clickable(onClick = onEnter)
                    .padding(vertical = 14.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        "进  入  剧  情",
                        color = Color(0xFFF5E6C8),
                        fontSize = 15.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 3.sp,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        "开 始 对 话",
                        color = Color(0xFFB5A48A),
                        fontSize = 11.sp,
                        letterSpacing = 3.sp,
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
        }
    }
}
