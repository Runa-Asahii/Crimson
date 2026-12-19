package com.barroute.app.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.barroute.app.Ui
import com.barroute.data.prefs.PreferencesState
import com.barroute.engine.model.CharacterCard
import java.io.File

class Colors(line: String) {
    private val values = line.split(" ").map { Color(android.graphics.Color.parseColor("#$it")) }
    val bg = values[0]
    val surface = values[1]
    val glass = values[2]
    val stroke = values[3]
    val primary = values[4]
    val accent = values[5]
    val text = values[6]
    val muted = values[7]
    val action = values[8]
    val dialogue = values[9]
    val thought = values[10]
    val pill = values.getOrElse(11) { values[1] }
    val inputBorder = values.getOrElse(12) { values[4].copy(alpha = 0.55f) }
}

val themes =
    listOf(
        // 0: 魅夜炭黑 (默认 · 像素级对齐 Meimodu #17181A / #1E1F24 / #EE7596 / 暖焦糖对白 #DFA571)
        Colors("17181A 1E1F24 BD141518 2A2B30 EE7596 D6B283 ECEEF2 9A9CA5 C2C5D0 DFA571 8AD8C8 24252A 9E5C78"),
        // 1: 午夜微醺 (原紫夜玻璃态)
        Colors("0B0A12 161322 AD1A1628 17FFFFFF 8B7CF6 F472B6 F4F1FA A49DB8 C3B8F2 FFE4C4 98DCD0 231E34 6E5FC2"),
        // 2: 绯夜纯黑 (OLED)
        Colors("000000 100F14 E6121118 22FFFFFF EE7596 D6B283 F2F2F5 8E8B99 B8B0E8 FFE0B8 88D0C4 1C1B22 8E5A72"),
        // 3: 晨间清露 (亮色)
        Colors("F7F6FA FFFFFF C7FFFFFF 1A000000 D94E78 EC4899 1B1826 6B657D 5E4DB2 9A3412 0F766E ECEAF2 D94E78"),
        // 4: 羊皮剧场 (暖纸阅读)
        Colors("F3ECDC EBE2CD F3ECDC 1A5C4B32 8C5A3C B07D56 2B2118 6E5D4B 6A5847 1A120B 4E6B66 E2D7BF 9C6F52"),
    )
val themeNames = listOf("魅夜炭黑", "午夜微醺", "绯夜纯黑", "晨间清露", "羊皮剧场")
val LocalColors = staticCompositionLocalOf { themes.first() }
val ink: Colors
    @Composable get() = LocalColors.current
val shape = RoundedCornerShape(14.dp)

@Composable
fun RouteTheme(p: PreferencesState, content: @Composable () -> Unit) {
    val c = themes.getOrElse(p.theme) { themes.first() }
    val dark = p.theme < 3
    val base = if (dark) darkColorScheme() else lightColorScheme()
    CompositionLocalProvider(LocalColors provides c) {
        MaterialTheme(
            colorScheme =
                base.copy(
                    primary = c.primary,
                    secondary = c.accent,
                    surface = c.surface,
                    background = c.bg,
                    onSurface = c.text,
                    onBackground = c.text,
                    onSurfaceVariant = c.muted,
                    surfaceContainer = c.surface,
                    outline = c.muted,
                    secondaryContainer = c.primary.copy(alpha = .22f),
                    onSecondaryContainer = c.text,
                    primaryContainer = c.primary.copy(alpha = .18f),
                    onPrimaryContainer = c.text,
                ),
            content = content,
        )
    }
}

@Composable
fun IconKey(icon: ImageVector, title: String, click: () -> Unit) {
    IconButton(onClick = click) { Icon(icon, title) }
}

@Composable
fun Title(s: String) {
    Text(s, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, letterSpacing = .2.sp)
}

@Composable
fun Caption(s: String) {
    Text(s, fontSize = 13.sp, lineHeight = 20.sp, color = ink.muted)
}

@Composable
fun Label(s: String) {
    Text(s, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, color = ink.text)
}

@Composable
fun Glass(mod: Modifier = Modifier, body: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth()
            .clip(shape)
            .background(ink.surface)
            .border(0.8.dp, ink.stroke, shape)
            .then(mod)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        content = body,
    )
}

@Composable
fun CompactPill(
    text: String,
    chosen: Boolean = false,
    icon: ImageVector? = null,
    mod: Modifier = Modifier,
    click: () -> Unit,
) {
    val bg = if (chosen) ink.primary.copy(alpha = 0.22f) else ink.pill
    val border = if (chosen) ink.primary else ink.stroke
    val fg = if (chosen) ink.primary else ink.text
    Row(
        mod.height(32.dp)
            .clip(CircleShape)
            .background(bg)
            .border(0.8.dp, border, CircleShape)
            .clickable(onClick = click)
            .padding(horizontal = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
    ) {
        if (icon != null) Icon(icon, null, Modifier.size(14.dp), tint = fg)
        Text(
            text,
            color = fg,
            fontSize = 12.sp,
            fontWeight = if (chosen) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun Strip(body: @Composable RowScope.() -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = body,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FlowPills(body: @Composable () -> Unit) {
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        body()
    }
}

@Composable
fun Chip(text: String, chosen: Boolean = false, click: () -> Unit) {
    CompactPill(text, chosen = chosen, click = click)
}

@Composable
fun Action(text: String, enabled: Boolean = true, click: () -> Unit) {
    val colors = Brush.linearGradient(listOf(ink.primary, ink.accent))
    Box(
        Modifier.fillMaxWidth()
            .heightIn(min = 52.dp)
            .alpha(if (enabled) 1f else .4f)
            .clip(CircleShape)
            .background(colors)
            .clickable(enabled = enabled, onClick = click)
            .padding(14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = Color.White, fontWeight = FontWeight.Bold)
    }
}

@Composable
fun Field(
    title: String,
    value: String,
    lines: Int = 1,
    secret: Boolean = false,
    change: (String) -> Unit,
) {
    OutlinedTextField(
        value,
        change,
        Modifier.fillMaxWidth(),
        label = { Text(title) },
        minLines = lines,
        maxLines = if (lines == 1) 1 else 18,
        singleLine = lines == 1,
        visualTransformation =
            if (secret) PasswordVisualTransformation() else VisualTransformation.None,
        shape = RoundedCornerShape(15.dp),
    )
}

@Composable
fun Toggle(title: String, on: Boolean, change: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { change(!on) },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, Modifier.weight(1f))
        Switch(on, change)
    }
}

@Composable
fun Item(title: String, sub: String = "", icon: ImageVector? = null, click: () -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = click)
            .padding(vertical = 12.dp, horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (icon != null) Icon(icon, null, tint = ink.primary)
        Column(Modifier.weight(1f)) {
            Label(title)
            if (sub.isNotBlank())
                Text(
                    sub,
                    color = ink.muted,
                    fontSize = 13.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
        }
        Icon(Icons.Rounded.ChevronRight, null, tint = ink.muted)
    }
}

@Composable
fun MeimoTopTabBar(
    tabs: List<Pair<String, String>>, // (id, label)
    selectedId: String,
    onSelect: (String) -> Unit,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Column(Modifier.fillMaxWidth().background(ink.bg)) {
        Row(
            Modifier.fillMaxWidth().height(46.dp).padding(start = 14.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(18.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                tabs.forEach { (id, label) ->
                    val active = id == selectedId
                    Column(
                        Modifier.clickable { onSelect(id) }.padding(vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            label,
                            color = if (active) ink.text else ink.muted,
                            fontSize = if (active) 16.sp else 14.sp,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 1,
                        )
                        Spacer(Modifier.height(3.dp))
                        Box(
                            Modifier.width(18.dp)
                                .height(2.5.dp)
                                .clip(CircleShape)
                                .background(if (active) ink.primary else Color.Transparent)
                        )
                    }
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                content = actions,
            )
        }
        HorizontalDivider(thickness = 0.5.dp, color = ink.stroke)
    }
}

@Composable
fun InlineSearchBar(
    value: String,
    placeholder: String,
    onChange: (String) -> Unit,
    onClose: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth()
            .background(ink.bg)
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .height(36.dp)
            .clip(CircleShape)
            .background(ink.surface)
            .border(0.8.dp, ink.stroke, CircleShape)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(Icons.Rounded.Search, null, Modifier.size(16.dp), tint = ink.muted)
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (value.isEmpty()) Text(placeholder, color = ink.muted, fontSize = 13.sp)
            BasicTextField(
                value = value,
                onValueChange = onChange,
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                textStyle = TextStyle(color = ink.text, fontSize = 13.sp),
                cursorBrush = SolidColor(ink.primary),
            )
        }
        Icon(
            Icons.Rounded.Close,
            "关闭搜索",
            Modifier.size(16.dp).clickable {
                onChange("")
                onClose()
            },
            tint = ink.muted,
        )
    }
}

@Composable
fun Ui.Header(
    title: String,
    backButton: Boolean = true,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Column(Modifier.fillMaxWidth().background(ink.bg)) {
        Row(
            Modifier.fillMaxWidth().height(46.dp).padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (backButton) IconKey(Icons.AutoMirrored.Rounded.ArrowBack, "返回") { back() }
            else Spacer(Modifier.width(10.dp))
            Text(
                title,
                Modifier.weight(1f),
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                color = ink.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            actions()
        }
        HorizontalDivider(thickness = 0.5.dp, color = ink.stroke)
    }
}

@Composable
fun Ui.Page(
    title: String,
    backButton: Boolean = true,
    actions: @Composable RowScope.() -> Unit = {},
    body: @Composable ColumnScope.() -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        Header(title, backButton, actions)
        Column(
            Modifier.fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            body()
            Spacer(Modifier.height(24.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Sheet(title: String, dismiss: () -> Unit, body: @Composable ColumnScope.() -> Unit) {
    ModalBottomSheet(
        onDismissRequest = dismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = ink.surface,
    ) {
        Column(
            Modifier.fillMaxWidth()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Title(title)
            body()
            Spacer(Modifier.height(30.dp))
        }
    }
}

@Composable
fun Confirm(title: String, text: String, dismiss: () -> Unit, confirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Label(title) },
        text = { Text(text) },
        confirmButton = { TextButton(onClick = confirm) { Text("确认") } },
        dismissButton = { TextButton(onClick = dismiss) { Text("取消") } },
    )
}

val coverStyleNames = listOf("暗夜微光", "绯红夜幕", "幽蓝雨夜", "鎏金手札", "极简杂志")

private val coverPalettes =
    listOf(
        listOf(Color(0xFF28202E), Color(0xFF17181A), Color(0xFF472536)),
        listOf(Color(0xFF3A1824), Color(0xFF1A1418), Color(0xFF6B2840)),
        listOf(Color(0xFF162436), Color(0xFF141820), Color(0xFF26405A)),
        listOf(Color(0xFF35281C), Color(0xFF1A1714), Color(0xFF5C452C)),
        listOf(Color(0xFF23252B), Color(0xFF17181A), Color(0xFF32343D)),
    )

@Composable
fun Portrait(card: CharacterCard, mod: Modifier) {
    val style = coverPalettes[card.coverStyle.coerceIn(coverPalettes.indices)]
    val avatarFile = remember(card.avatarPath) { card.avatarPath?.let(::File)?.takeIf { it.isFile } }
    Box(
        mod.clip(shape).background(Brush.linearGradient(style)),
        contentAlignment = Alignment.Center,
    ) {
        if (avatarFile != null)
            AsyncImage(
                avatarFile,
                card.name,
                Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        else {
            Box(
                Modifier.fillMaxSize()
                    .background(
                        Brush.radialGradient(
                            listOf(ink.primary.copy(alpha = 0.22f), Color.Transparent),
                            radius = 360f,
                        )
                    )
            )
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.padding(10.dp),
            ) {
                val coverGlyph =
                    card.name.trim().let {
                        if (it.isEmpty()) "R" else String(Character.toChars(it.codePointAt(0)))
                    }
                Text(
                    coverGlyph,
                    fontSize = 36.sp,
                    fontFamily = FontFamily.Serif,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFFF3E6D3),
                )
                if (card.tags.isNotEmpty())
                    Text(
                        card.tags.first(),
                        fontSize = 10.sp,
                        letterSpacing = 1.5.sp,
                        color = Color(0xFFC9C4D0),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
            }
        }
    }
}

@Composable
fun Numeric(title: String, n: Int, range: IntRange = 0..100000, onChange: (Int) -> Unit) {
    var raw by remember(title, range) { mutableStateOf(n.toString()) }
    var focused by remember(title, range) { mutableStateOf(false) }
    LaunchedEffect(n) { if (!focused) raw = n.toString() }
    OutlinedTextField(
        raw,
        { v ->
            raw = v
            v.toIntOrNull()?.takeIf { it in range }?.let(onChange)
        },
        Modifier.fillMaxWidth().onFocusChanged {
            focused = it.isFocused
            if (!focused) raw = n.toString()
        },
        label = { Text(title) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        shape = RoundedCornerShape(15.dp),
    )
}

fun shortModelName(raw: String, fallback: String = "模型"): String {
    val base =
        raw.trim()
            .substringAfterLast('/')
            .substringAfterLast('\\')
            .removeSuffix(".gguf")
            .removeSuffix(".GGUF")
            .removeSuffix(".bin")
            .removeSuffix(".safetensors")
            .trim()
    return base.ifBlank { fallback }.take(14)
}

fun String.tags() = split(',', '，', '\n').map { it.trim() }.filter { it.isNotBlank() }.distinct()

fun <T> List<T>.toggle(v: T) = if (v in this) this - v else this + v

fun <T> List<T>.replace(index: Int, value: T) =
    if (index !in indices) this else toMutableList().apply { set(index, value) }.toList()

@Composable
fun <T> Pick(
    title: String,
    options: List<T>,
    selected: T,
    label: (T) -> String = { it.toString() },
    choose: (T) -> Unit,
) {
    Caption(title)
    FlowPills { options.forEach { CompactPill(label(it), it == selected) { choose(it) } } }
}
