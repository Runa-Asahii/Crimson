package com.barroute.app.feature.chat

import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.barroute.app.Ui
import com.barroute.app.designsystem.Caption
import com.barroute.app.designsystem.CompactPill
import com.barroute.app.designsystem.FlowPills
import com.barroute.app.designsystem.Glass
import com.barroute.app.designsystem.Label
import com.barroute.app.designsystem.Toggle
import com.barroute.app.designsystem.ink
import com.barroute.app.designsystem.themeNames
import com.barroute.app.readFile
import com.barroute.data.prefs.PreferencesState
import com.barroute.engine.model.CharacterCard
import com.barroute.engine.model.ReadingMode
import com.barroute.engine.model.now
import java.io.File
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

val backdropPresetNames = listOf("纯色暗场", "夜航微雨", "绯月深殿", "微醺霓虹", "暖阳庭院")

@Composable
fun ChatBackdropLayer(
    card: CharacterCard,
    pref: PreferencesState,
    mode: ReadingMode,
    expressionPath: String? = null,
) {
    if (mode != ReadingMode.IMMERSIVE) {
        Box(Modifier.fillMaxSize().background(ink.bg))
        return
    }
    val resolvedPath =
        expressionPath?.takeIf { pref.expressionsEnabled && File(it).isFile }
            ?: card.chatBackgroundPath
            ?: pref.globalBgPath
            ?: card.avatarPath?.takeIf { pref.useAvatarAsFallbackBg }
    val blurMod =
        if (pref.bgBlurDp > 0 && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
            Modifier.blur(pref.bgBlurDp.dp)
        else Modifier

    Box(Modifier.fillMaxSize().background(ink.bg)) {
        if (resolvedPath != null && File(resolvedPath).isFile) {
            AsyncImage(
                File(resolvedPath),
                null,
                Modifier.fillMaxSize().then(blurMod),
                contentScale = ContentScale.Crop,
            )
        } else {
            ChatBackdropCanvas(pref.defaultBgPreset, Modifier.fillMaxSize().then(blurMod))
        }
        // 独立控制的背景暗化层：默认较通透(24%)，清晰保留背景插画，与半透明阅读框拉开层次
        val dim = pref.bgDim.coerceIn(0f, 0.88f)
        val tintBase = if (pref.theme < 3) Color(0xFF0E0F12) else Color(0xFFF5F3F8)
        Box(
            Modifier.fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            tintBase.copy(alpha = (dim * 0.85f).coerceIn(0f, 0.9f)),
                            tintBase.copy(alpha = dim),
                            tintBase.copy(alpha = (dim * 1.15f).coerceIn(0f, 0.92f)),
                        )
                    )
                )
        )
    }
}

@Composable
fun ChatBackdropCanvas(preset: Int, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        when (preset) {
            0 -> drawObsidianBackdrop()
            2 -> drawCrimsonMoonBackdrop()
            3 -> drawNeonLoungeBackdrop()
            4 -> drawWarmMeadowBackdrop()
            else -> drawNightHarborBackdrop()
        }
    }
}

private fun DrawScope.drawObsidianBackdrop() {
    drawRect(
        Brush.verticalGradient(
            listOf(Color(0xFF1E1C24), Color(0xFF16171B), Color(0xFF121316))
        )
    )
    drawCircle(
        Brush.radialGradient(
            listOf(Color(0x28EE7596), Color.Transparent),
            center = Offset(size.width * 0.78f, size.height * 0.22f),
            radius = size.minDimension * 0.72f,
        ),
        radius = size.minDimension * 0.72f,
        center = Offset(size.width * 0.78f, size.height * 0.22f),
    )
}

private fun DrawScope.drawNightHarborBackdrop() {
    drawRect(
        Brush.verticalGradient(
            listOf(
                Color(0xFF191933),
                Color(0xFF33264D),
                Color(0xFF5D3554),
                Color(0xFF231D30),
                Color(0xFF14151D),
            )
        )
    )
    // 柔光满月与月晕
    val moonCenter = Offset(size.width * 0.72f, size.height * 0.20f)
    drawCircle(
        Brush.radialGradient(
            listOf(Color(0x66FFE2B8), Color(0x22EE7596), Color.Transparent),
            center = moonCenter,
            radius = size.minDimension * 0.56f,
        ),
        radius = size.minDimension * 0.56f,
        center = moonCenter,
    )
    drawCircle(
        color = Color(0xFFFBE3BE),
        radius = size.minDimension * 0.11f,
        center = moonCenter,
    )
    // 星点与暖色光斑
    for (i in 0 until 36) {
        val x = ((i * 97 + 23) % 100) / 100f * size.width
        val y = ((i * 53 + 11) % 62) / 100f * size.height
        val r = if (i % 4 == 0) 2.6f else 1.5f
        drawCircle(Color(0xBBFFF1D8), radius = r, center = Offset(x, y))
    }
    // 远景建筑剪影与灯窗
    val baseY = size.height * 0.74f
    val count = 12
    val colW = size.width / count
    for (i in 0 until count) {
        val h = size.height * (0.12f + ((i * 37) % 17) / 100f)
        val left = i * colW - 2f
        val top = baseY - h
        drawRect(
            color = Color(0xCC161626),
            topLeft = Offset(left, top),
            size = Size(colW + 4f, h + size.height * 0.28f),
        )
        if (i % 2 == 0) {
            for (wy in 0..3) {
                drawRect(
                    color = Color(0x55F3C18B),
                    topLeft = Offset(left + colW * 0.25f, top + 18f + wy * 26f),
                    size = Size(colW * 0.18f, 9f),
                )
            }
        }
    }
    // 河面霓虹倒影
    drawRect(
        Brush.verticalGradient(
            listOf(Color(0x55422B4A), Color(0xBB14151D)),
            startY = baseY,
            endY = size.height,
        ),
        topLeft = Offset(0f, baseY),
        size = Size(size.width, size.height - baseY),
    )
    for (i in 0 until 14) {
        val y = baseY + 14f + i * (size.height - baseY) / 14f
        val cx = size.width * (0.2f + ((i * 29) % 60) / 100f)
        val w = size.width * (0.12f + (i % 3) * 0.06f)
        drawLine(
            color = if (i % 2 == 0) Color(0x40EE7596) else Color(0x38FFD39C),
            start = Offset(cx - w / 2f, y),
            end = Offset(cx + w / 2f, y),
            strokeWidth = 3f,
        )
    }
}

private fun DrawScope.drawCrimsonMoonBackdrop() {
    drawRect(
        Brush.verticalGradient(
            listOf(
                Color(0xFF1C0E14),
                Color(0xFF3E1622),
                Color(0xFF5D1D2D),
                Color(0xFF241018),
                Color(0xFF110D10),
            )
        )
    )
    val center = Offset(size.width * 0.5f, size.height * 0.26f)
    drawCircle(
        Brush.radialGradient(
            listOf(Color(0x88FF6B8A), Color(0x38B52642), Color.Transparent),
            center = center,
            radius = size.minDimension * 0.72f,
        ),
        radius = size.minDimension * 0.72f,
        center = center,
    )
    drawCircle(
        color = Color(0x55FF9EB0),
        radius = size.minDimension * 0.20f,
        center = center,
    )
    // 哥特尖顶暗影柱
    val pillars = listOf(0.06f, 0.22f, 0.78f, 0.94f)
    pillars.forEach { rx ->
        drawRect(
            color = Color(0xAA160A10),
            topLeft = Offset(size.width * rx - 22f, size.height * 0.14f),
            size = Size(44f, size.height * 0.86f),
        )
    }
    // 飘散绯红余烬光点
    for (i in 0 until 28) {
        val x = ((i * 73 + 17) % 100) / 100f * size.width
        val y = ((i * 61 + 7) % 92) / 100f * size.height
        drawCircle(
            color = if (i % 3 == 0) Color(0x88FF9DB0) else Color(0x55FFD6A5),
            radius = (2f + (i % 4) * 1.4f),
            center = Offset(x, y),
        )
    }
}

private fun DrawScope.drawNeonLoungeBackdrop() {
    drawRect(
        Brush.linearGradient(
            listOf(
                Color(0xFF14182D),
                Color(0xFF281A3D),
                Color(0xFF1B2438),
                Color(0xFF12131B),
            ),
            start = Offset.Zero,
            end = Offset(size.width, size.height),
        )
    )
    val blobs =
        listOf(
            Triple(Offset(size.width * 0.18f, size.height * 0.24f), Color(0x52EE7596), 0.55f),
            Triple(Offset(size.width * 0.84f, size.height * 0.38f), Color(0x4560B8FF), 0.58f),
            Triple(Offset(size.width * 0.48f, size.height * 0.76f), Color(0x40A475FF), 0.62f),
        )
    blobs.forEach { (pt, col, ratio) ->
        val r = size.minDimension * ratio
        drawCircle(
            Brush.radialGradient(listOf(col, Color.Transparent), center = pt, radius = r),
            radius = r,
            center = pt,
        )
    }
    // 轻柔散景圆点
    for (i in 0 until 18) {
        val x = ((i * 89 + 13) % 100) / 100f * size.width
        val y = ((i * 47 + 19) % 95) / 100f * size.height
        val r = 10f + (i % 5) * 8f
        drawCircle(
            color = if (i % 2 == 0) Color(0x18FF8EB5) else Color(0x188AD8FF),
            radius = r,
            center = Offset(x, y),
        )
    }
}

private fun DrawScope.drawWarmMeadowBackdrop() {
    drawRect(
        Brush.verticalGradient(
            listOf(
                Color(0xFF423047),
                Color(0xFF8C535D),
                Color(0xFFD9956A),
                Color(0xFF6B5344),
                Color(0xFF2B2420),
            )
        )
    )
    val sun = Offset(size.width * 0.55f, size.height * 0.34f)
    drawCircle(
        Brush.radialGradient(
            listOf(Color(0x99FFF0C8), Color(0x44FFBA7A), Color.Transparent),
            center = sun,
            radius = size.minDimension * 0.62f,
        ),
        radius = size.minDimension * 0.62f,
        center = sun,
    )
    // 柔缓山丘层次
    drawOval(
        color = Color(0xAA4A3B31),
        topLeft = Offset(-size.width * 0.25f, size.height * 0.64f),
        size = Size(size.width * 1.1f, size.height * 0.55f),
    )
    drawOval(
        color = Color(0xCC2E2822),
        topLeft = Offset(size.width * 0.15f, size.height * 0.72f),
        size = Size(size.width * 1.15f, size.height * 0.5f),
    )
}

@Composable
fun Ui.ChatBeautifyContent(
    card: CharacterCard,
    onOpenImageForge: () -> Unit,
    onDone: () -> Unit,
) {
    val updateCard: (CharacterCard.() -> CharacterCard) -> Unit = { transform ->
        update {
            cards.firstOrNull { it.id == card.id }?.let { fresh ->
                put(fresh.transform().copy(updatedAt = now()))
            } ?: this
        }
    }
    val pickCharBg =
        readFile("image/*", successMessage = "已设为本角色专属聊天背景") { bytes ->
            val path = repo.media(bytes)
            repo.update {
                cards.firstOrNull { it.id == card.id }?.let { fresh ->
                    put(fresh.copy(chatBackgroundPath = path, updatedAt = now()))
                } ?: this
            }
        }
    val pickGlobalBg =
        readFile("image/*", successMessage = "已设为全局聊天背景") { bytes ->
            val path = repo.media(bytes)
            repo.prefs.change { it.copy(globalBgPath = path) }
        }

    // 1. 一键推荐排版风格
    Caption("快捷预设（实时生效）")
    FlowPills {
        CompactPill("一键恢复默认配置", chosen = card.defaultReadingMode == ReadingMode.IMMERSIVE && pref.fontSize in 13.0f..14.0f && !pref.cardBorderVisible) {
            updateCard { copy(defaultReadingMode = ReadingMode.IMMERSIVE) }
            preference {
                it.copy(
                    theme = 0,
                    fontSize = 13.5f,
                    lineHeightMultiplier = 1.48f,
                    paragraphCompact = true,
                    cardOpacity = 0.72f,
                    cardBorderVisible = false,
                    cardRadiusDp = 10,
                    bgDim = 0.24f,
                    bgBlurDp = 0,
                )
            }
            toast("已恢复默认配置")
        }
        CompactPill("沉浸立绘", chosen = card.defaultReadingMode == ReadingMode.IMMERSIVE) {
            updateCard { copy(defaultReadingMode = ReadingMode.IMMERSIVE) }
        }
        CompactPill("小说剧场", chosen = card.defaultReadingMode == ReadingMode.THEATER) {
            updateCard { copy(defaultReadingMode = ReadingMode.THEATER) }
        }
        CompactPill("经典 IM", chosen = card.defaultReadingMode == ReadingMode.CLASSIC_IM) {
            updateCard { copy(defaultReadingMode = ReadingMode.CLASSIC_IM) }
        }
    }

    // 2. 聊天背景图片（与角色头像彻底解耦）
    Label("聊天背景图")
    Glass {
        FlowPills {
            CompactPill("相册选本角色背景", icon = Icons.Rounded.Image, click = pickCharBg)
            CompactPill("相册选全局背景", icon = Icons.Rounded.PhotoLibrary, click = pickGlobalBg)
            CompactPill("AI 生成背景", icon = Icons.Rounded.AutoAwesome) {
                onDone()
                onOpenImageForge()
            }
            if (card.chatBackgroundPath != null) {
                CompactPill("清除角色背景", icon = Icons.Rounded.Close) {
                    updateCard { copy(chatBackgroundPath = null) }
                }
            }
            if (pref.globalBgPath != null) {
                CompactPill("清除全局背景", icon = Icons.Rounded.Close) {
                    preference { it.copy(globalBgPath = null) }
                }
            }
        }
        Toggle("无专属背景时复用角色立绘", pref.useAvatarAsFallbackBg) { v ->
            preference { it.copy(useAvatarAsFallbackBg = v) }
        }
        Caption("提示：如果当前角色卡无立绘或立绘太暗，可关闭上方开关并点选内置氛围壁纸，即可让背景图与半透明阅读框清晰分离。")
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            backdropPresetNames.forEachIndexed { idx, name ->
                val selected =
                    card.chatBackgroundPath == null &&
                        pref.globalBgPath == null &&
                        (!pref.useAvatarAsFallbackBg || card.avatarPath == null) &&
                        pref.defaultBgPreset == idx
                Column(
                    Modifier.width(74.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .border(
                            if (selected) 1.5.dp else 0.7.dp,
                            if (selected) ink.primary else ink.stroke,
                            RoundedCornerShape(10.dp),
                        )
                        .clickable {
                            // 点选内置氛围壁纸时，自动切到此壁纸并关闭立绘兜底，所见即所得
                            if (card.chatBackgroundPath != null) {
                                updateCard { copy(chatBackgroundPath = null) }
                            }
                            preference {
                                it.copy(
                                    globalBgPath = null,
                                    useAvatarAsFallbackBg = false,
                                    defaultBgPreset = idx,
                                )
                            }
                        },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    ChatBackdropCanvas(idx, Modifier.fillMaxWidth().height(54.dp))
                    Text(
                        name,
                        Modifier.padding(vertical = 4.dp),
                        fontSize = 10.5.sp,
                        color = if (selected) ink.primary else ink.text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }

    // 3. 背景与阅读框分离调节
    Label("背景与阅读框分层")
    Glass {
        var bgDim by remember(pref.bgDim) { mutableFloatStateOf(pref.bgDim) }
        Text("背景暗度遮罩  ${(bgDim * 100).roundToInt()}%", fontSize = 12.5.sp, color = ink.text)
        Slider(
            value = bgDim,
            onValueChange = { bgDim = it },
            valueRange = 0f..0.85f,
            onValueChangeFinished = { preference { it.copy(bgDim = bgDim) } },
        )

        var cardOpacity by remember(pref.cardOpacity) { mutableFloatStateOf(pref.cardOpacity) }
        Text("阅读框透明度  ${(cardOpacity * 100).roundToInt()}%", fontSize = 12.5.sp, color = ink.text)
        Slider(
            value = cardOpacity,
            onValueChange = { cardOpacity = it },
            valueRange = 0f..0.95f,
            onValueChangeFinished = { preference { it.copy(cardOpacity = cardOpacity) } },
        )

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            var blur by remember(pref.bgBlurDp) { mutableFloatStateOf(pref.bgBlurDp.toFloat()) }
            Text("背景虚化  ${blur.roundToInt()} dp", fontSize = 12.5.sp, color = ink.text)
            Slider(
                value = blur,
                onValueChange = { blur = it },
                valueRange = 0f..20f,
                onValueChangeFinished = { preference { it.copy(bgBlurDp = blur.roundToInt()) } },
            )
        }

        var radius by remember(pref.cardRadiusDp) { mutableFloatStateOf(pref.cardRadiusDp.toFloat()) }
        Text("阅读框圆角  ${radius.roundToInt()} dp", fontSize = 12.5.sp, color = ink.text)
        Slider(
            value = radius,
            onValueChange = { radius = it },
            valueRange = 4f..20f,
            onValueChangeFinished = { preference { it.copy(cardRadiusDp = radius.roundToInt()) } },
        )

        Toggle("显示阅读框细边框", pref.cardBorderVisible) { v ->
            preference { it.copy(cardBorderVisible = v) }
        }
    }

    // 4. 文字与排版
    Label("字号与排版")
    Glass {
        var fontSize by remember(pref.fontSize) { mutableFloatStateOf(pref.fontSize) }
        Text("正文字号  ${"%.1f".format(fontSize)} sp", fontSize = 12.5.sp, color = ink.text)
        Slider(
            value = fontSize,
            onValueChange = { fontSize = (it * 2f).roundToInt() / 2f },
            valueRange = 11f..20f,
            onValueChangeFinished = { preference { it.copy(fontSize = fontSize) } },
        )

        var lh by remember(pref.lineHeightMultiplier) { mutableFloatStateOf(pref.lineHeightMultiplier) }
        Text("行距倍数  ${"%.2f".format(lh)}x", fontSize = 12.5.sp, color = ink.text)
        Slider(
            value = lh,
            onValueChange = { lh = (it * 20f).roundToInt() / 20f },
            valueRange = 1.30f..1.80f,
            onValueChangeFinished = { preference { it.copy(lineHeightMultiplier = lh) } },
        )

        Toggle("紧凑段落（消除多余双空行）", pref.paragraphCompact) { v ->
            preference { it.copy(paragraphCompact = v) }
        }
    }

    // 5. 配色主题与重前端外部资源
    Label("配色与重前端")
    Glass {
        FlowPills {
            themeNames.forEachIndexed { idx, name ->
                CompactPill(name, chosen = pref.theme == idx) {
                    preference { it.copy(theme = idx) }
                }
            }
        }
        Toggle("允许酒馆重前端加载外部 CDN 资源", pref.allowFrontendExternalCdn) { v ->
            preference { it.copy(allowFrontendExternalCdn = v) }
        }
        Caption("部分酒馆重前端卡会引用 jsDelivr/字体图标 CDN；默认离线拦截，按需开启。")
    }
}
