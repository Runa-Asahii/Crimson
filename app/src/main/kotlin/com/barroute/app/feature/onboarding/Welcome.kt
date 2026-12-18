package com.barroute.app.feature.onboarding

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudQueue
import androidx.compose.material.icons.rounded.Nightlife
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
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
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.barroute.app.Ui
import com.barroute.app.designsystem.Caption
import com.barroute.app.designsystem.Glass
import com.barroute.app.designsystem.Item
import com.barroute.app.designsystem.ink
import com.barroute.app.designsystem.shape
import com.barroute.app.navigation.Route
import com.barroute.app.navigation.Route.ChatsTab
import com.barroute.app.navigation.Route.Connections
import com.barroute.app.navigation.Route.LanScanner
import com.barroute.app.navigation.Route.Onboarding
import com.barroute.data.repository.addBundle
import com.barroute.data.seed.Seeds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun Ui.Welcome() {
    var demo by rememberSaveable { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    fun proceed(destination: Route?) {
        if (busy) return
        busy = true
        act {
            try {
                if (demo) {
                    val bundle = withContext(Dispatchers.IO) { Seeds.demo(repo.root) }
                    repo.update { addBundle(bundle) }
                }
                repo.prefs.change { it.copy(ready = true) }
                nav.navigate(ChatsTab) { popUpTo<Onboarding> { inclusive = true } }
                destination?.let(::go)
            } finally {
                busy = false
            }
        }
    }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton({ proceed(null) }) { Text("先跳过") }
        }
        Box(
            Modifier.fillMaxWidth()
                .height(174.dp)
                .clip(shape)
                .background(
                    Brush.radialGradient(
                        listOf(ink.primary.copy(alpha = 0.28f), ink.surface, ink.bg),
                        radius = 620f,
                    )
                )
                .border(0.8.dp, ink.stroke, shape)
        ) {
            Icon(
                Icons.Rounded.Nightlife,
                null,
                Modifier.size(132.dp).align(Alignment.TopEnd).rotate(12f),
                tint = ink.primary.copy(alpha = .55f),
            )
            Column(Modifier.align(Alignment.BottomStart).padding(20.dp)) {
                Text(
                    "Bar Route",
                    fontFamily = FontFamily.Serif,
                    fontSize = 40.sp,
                    fontWeight = FontWeight.Bold,
                )
                Text("选一条路线，让故事从这里开始。", fontSize = 14.sp)
            }
        }
        Glass {
            Item("扫描电脑本地模型", "llama.cpp  /  Strata  /  Ollama", Icons.Rounded.Wifi) {
                proceed(LanScanner)
            }
        }
        Glass {
            Item(
                "接入云端 API",
                "DeepSeek  /  OpenRouter  /  Claude  /  Gemini",
                Icons.Rounded.CloudQueue,
            ) {
                proceed(Connections)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(demo, { demo = it })
            Text("导入 1 张互动演示卡\nBar Route 吧台侍者 · 凌夜", fontSize = 14.sp)
        }
        Caption("资料保存在这台设备上。生成时，提示词会发送至你选择的模型服务。")
    }
}
