package com.barroute.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.Style
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.barroute.app.designsystem.CompactPill
import com.barroute.app.designsystem.RouteTheme
import com.barroute.app.designsystem.ink
import com.barroute.app.feature.characters.Detail
import com.barroute.app.feature.characters.EditCharacter
import com.barroute.app.feature.characters.Gallery
import com.barroute.app.feature.chat.RoomScreen
import com.barroute.app.feature.chats.ChatList
import com.barroute.app.feature.copilot.CopilotScreen
import com.barroute.app.feature.onboarding.Welcome
import com.barroute.app.feature.studio.SyncScreen
import com.barroute.app.service.SyncCoordinator
import com.barroute.app.feature.studio.AppearanceScreen
import com.barroute.app.feature.studio.BackupScreen
import com.barroute.app.feature.studio.BookList
import com.barroute.app.feature.studio.ConnectionList
import com.barroute.app.feature.studio.EditBook
import com.barroute.app.feature.studio.EditPreset
import com.barroute.app.feature.studio.ExtensionsScreen
import com.barroute.app.feature.studio.ImageProfileList
import com.barroute.app.feature.studio.People
import com.barroute.app.feature.studio.PresetList
import com.barroute.app.feature.studio.Replies
import com.barroute.app.feature.studio.Scan
import com.barroute.app.feature.studio.Scripts
import com.barroute.app.feature.studio.Studio
import com.barroute.app.navigation.Route
import com.barroute.app.navigation.Route.Appearance
import com.barroute.app.navigation.Route.BackupAndTrash
import com.barroute.app.navigation.Route.CharacterDetail
import com.barroute.app.navigation.Route.CharacterEditor
import com.barroute.app.navigation.Route.CharactersTab
import com.barroute.app.navigation.Route.ChatRoom
import com.barroute.app.navigation.Route.ChatsTab
import com.barroute.app.navigation.Route.Connections
import com.barroute.app.navigation.Route.CopilotHub
import com.barroute.app.navigation.Route.Extensions
import com.barroute.app.navigation.Route.ImageProfiles
import com.barroute.app.navigation.Route.LanScanner
import com.barroute.app.navigation.Route.LorebookEditor
import com.barroute.app.navigation.Route.Lorebooks
import com.barroute.app.navigation.Route.Onboarding
import com.barroute.app.navigation.Route.Personas
import com.barroute.app.navigation.Route.PresetEditor
import com.barroute.app.navigation.Route.Presets
import com.barroute.app.navigation.Route.QuickReplies
import com.barroute.app.navigation.Route.RegexScripts
import com.barroute.app.navigation.Route.StudioTab
import com.barroute.app.service.GenerationCoordinator
import com.barroute.data.db.Library
import com.barroute.data.prefs.PreferencesState
import com.barroute.data.repository.BackupRepository
import com.barroute.data.repository.Repository
import com.barroute.engine.macro.DisplayMacroExpander
import com.barroute.engine.model.CharacterCard
import com.barroute.engine.model.ChatSession
import com.barroute.engine.model.now
import dagger.hilt.android.AndroidEntryPoint
import java.io.OutputStream
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject lateinit var sync: SyncCoordinator
    @Inject lateinit var repo: Repository
    @Inject lateinit var backup: BackupRepository
    @Inject lateinit var coordinator: GenerationCoordinator

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val prefs = repo.prefs.flow.collectAsStateWithLifecycle(null)
            val data = repo.state.collectAsStateWithLifecycle()
            var failureDetail by remember { mutableStateOf<String?>(null) }
            var retryNonce by remember { mutableIntStateOf(0) }
            LaunchedEffect(retryNonce) {
                failureDetail = null
                try {
                    repo.start()
                    sync.start()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    failureDetail =
                        "${e.javaClass.simpleName}: ${e.message?.take(220).orEmpty()}"
                }
            }
            RouteTheme(prefs.value ?: PreferencesState.freshDefault()) {
                Surface(Modifier.fillMaxSize(), color = ink.bg) {
                    if (data.value == null || prefs.value == null)
                        Box(
                            Modifier.fillMaxSize().padding(24.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (failureDetail != null) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Text(
                                        "无法打开本地数据，请检查存储空间或重试。",
                                        color = ink.text,
                                        fontSize = 15.sp,
                                    )
                                    Text(
                                        failureDetail.orEmpty(),
                                        color = ink.muted,
                                        fontSize = 12.sp,
                                    )
                                    CompactPill("重试打开", chosen = true) { retryNonce++ }
                                }
                            } else CircularProgressIndicator()
                        }
                    else {
                        val nav = rememberNavController()
                        val scope = rememberCoroutineScope()
                        val ui =
                            remember(nav, scope) {
                                Ui(repo, backup, coordinator, scope, nav, data, prefs, sync)
                            }
                        ui.Shell()
                    }
                }
            }
        }
    }
}

class Ui(
    val repo: Repository,
    val backup: BackupRepository,
    val coordinator: GenerationCoordinator,
    val scope: CoroutineScope,
    val nav: NavHostController,
    private val data: State<Library?>,
    private val prefs: State<PreferencesState?>,
    val sync: SyncCoordinator,
) {
    val l: Library
        get() = requireNotNull(data.value)

    val pref: PreferencesState
        get() = requireNotNull(prefs.value)

    val snack = SnackbarHostState()

    fun go(route: Route) {
        nav.navigate(route) { launchSingleTop = true }
    }

    fun switchTab(route: Route) {
        nav.navigate(route) {
            popUpTo<ChatsTab> { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    fun back() {
        nav.popBackStack()
    }

    fun act(block: suspend () -> Unit) =
        scope.launch(Dispatchers.Main.immediate) {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                toast("操作未完成，请检查数据格式、文件权限或配置（" + e.javaClass.simpleName + "）")
            }
        }

    fun toast(msg: String) {
        scope.launch(Dispatchers.Main.immediate) {
            snack.currentSnackbarData?.dismiss()
            snack.showSnackbar(msg)
        }
    }

    fun save(v: Any) {
        act { repo.save(v) }
    }

    fun update(f: Library.() -> Library) {
        act { repo.update(f) }
    }

    fun preference(f: (PreferencesState) -> PreferencesState) {
        act { repo.prefs.change(f) }
    }

    fun open(
        card: CharacterCard,
        index: Int = 0,
        showIntro: Boolean = true,
        personaId: String? = null,
        connectionId: String? = null,
        presetId: String? = null,
        autoOptionsOverride: Boolean? = null,
    ) {
        act {
            go(
                ChatRoom(
                    repo.begin(
                        card,
                        index,
                        personaId = personaId,
                        connectionId = connectionId,
                        presetId = presetId,
                        autoOptionsOverride = autoOptionsOverride,
                    ),
                    showIntro && pref.openingCurtain,
                )
            )
        }
    }

    fun displayText(raw: String, card: CharacterCard, chat: ChatSession? = null): String {
        val persona = l.persona(chat)
        return DisplayMacroExpander.expand(raw, card.name, persona.name, persona.description)
    }

    fun previewText(raw: String, card: CharacterCard, chat: ChatSession? = null): String {
        val persona = l.persona(chat)
        return DisplayMacroExpander.preview(raw, card.name, persona.name)
    }

    fun trash(v: Any) {
        act {
            repo.save(
                when (v) {
                    is CharacterCard -> v.copy(deletedAt = now())
                    is ChatSession -> v.copy(deletedAt = now())
                    else -> error("无法删除")
                }
            )
            snack.currentSnackbarData?.dismiss()
            val result =
                withTimeoutOrNull(5000) {
                    snack.showSnackbar("已移至回收站", "撤销", duration = SnackbarDuration.Indefinite)
                }
            if (result == SnackbarResult.ActionPerformed) repo.save(v)
        }
    }
}

fun java.io.InputStream.readBytesBounded(maxBytes: Long = 64L * 1024 * 1024): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    val buf = ByteArray(16384)
    var total = 0L
    while (true) {
        val n = read(buf)
        if (n < 0) break
        total += n
        require(total <= maxBytes) { "所选文件超过 ${maxBytes / (1024 * 1024)}MB 安全体积上限" }
        out.write(buf, 0, n)
    }
    return out.toByteArray()
}

@Composable
fun Ui.readFile(
    mime: String = "*/*",
    successMessage: String? = "导入成功",
    consume: suspend (ByteArray) -> Unit,
): () -> Unit {
    val launcher =
        rememberLauncherForActivityResult(OpenDocument()) { uri ->
            if (uri != null)
                act {
                    withContext(Dispatchers.IO) {
                        val stream =
                            repo.context.contentResolver.openInputStream(uri)
                                ?: error("无法读取所选文件")
                        stream.use { consume(it.readBytesBounded()) }
                    }
                    if (!successMessage.isNullOrBlank()) toast(successMessage)
                }
        }
    return { launcher.launch(arrayOf(mime)) }
}

@Composable
fun Ui.writer(name: String, produce: suspend (OutputStream) -> Unit): () -> Unit {
    val launcher =
        rememberLauncherForActivityResult(CreateDocument("application/octet-stream")) { uri ->
            if (uri != null)
                act {
                    withContext(Dispatchers.IO) {
                        val stream =
                            repo.context.contentResolver.openOutputStream(uri, "wt")
                                ?: error("无法写入目标文件")
                        stream.use { produce(it) }
                    }
                    toast("已导出 $name")
                }
        }
    return { launcher.launch(name) }
}

@Composable
fun Ui.dynamicWriter(): (String, suspend (OutputStream) -> Unit) -> Unit {
    var pending by remember { mutableStateOf<Pair<String, suspend (OutputStream) -> Unit>?>(null) }
    val launcher =
        rememberLauncherForActivityResult(CreateDocument("application/octet-stream")) { uri ->
            val job = pending
            pending = null
            if (uri != null && job != null)
                act {
                    withContext(Dispatchers.IO) {
                        val stream =
                            repo.context.contentResolver.openOutputStream(uri, "wt")
                                ?: error("无法写入目标文件")
                        stream.use { job.second(it) }
                    }
                    toast("已导出 ${job.first}")
                }
        }
    return { name, produce ->
        pending = name to produce
        launcher.launch(name)
    }
}

@Composable
fun Ui.Shell() {
    val entry by nav.currentBackStackEntryAsState()
    val dest = entry?.destination
    val active =
        when {
            dest?.hasRoute<ChatsTab>() == true -> 0
            dest?.hasRoute<CharactersTab>() == true -> 1
            dest?.hasRoute<StudioTab>() == true -> 2
            else -> -1
        }
    val start = remember { if (pref.ready) ChatsTab else Onboarding }
    val appCtx = repo.context.applicationContext
    val updateCoordinator = remember(appCtx) {
        dagger.hilt.android.EntryPointAccessors.fromApplication(
            appCtx,
            com.barroute.app.service.AppUpdateEntryPoint::class.java,
        ).appUpdateCoordinator()
    }
    val updateState by updateCoordinator.state.collectAsState()
    LaunchedEffect(updateCoordinator) {
        updateCoordinator.check(false)
    }
    Scaffold(
        Modifier.fillMaxSize().statusBarsPadding().imePadding(),
        containerColor = ink.bg,
        contentWindowInsets = WindowInsets(0),
        snackbarHost = { SnackbarHost(snack) },
        bottomBar = {
            if (active >= 0) {
                Column(
                    Modifier.fillMaxWidth().background(ink.bg).navigationBarsPadding()
                ) {
                    HorizontalDivider(thickness = 0.5.dp, color = ink.stroke)
                    Row(
                        Modifier.fillMaxWidth().height(52.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val icons =
                            listOf(Icons.Rounded.Forum, Icons.Rounded.Style, Icons.Rounded.Tune)
                        val labels = listOf("对话", "角色", "工坊")
                        listOf(ChatsTab, CharactersTab, StudioTab).forEachIndexed { i, route ->
                            val selected = active == i
                            val tint = if (selected) ink.primary else ink.muted
                            Column(
                                Modifier.weight(1f)
                                    .fillMaxHeight()
                                    .clickable { if (active != i) switchTab(route) },
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                            ) {
                                Box {
                                    Icon(icons[i], labels[i], Modifier.size(21.dp), tint = tint)
                                    if (i == 2 && updateState.available && !updateState.ignored) {
                                        Box(
                                            Modifier.size(7.dp)
                                                .align(Alignment.TopEnd)
                                                .clip(CircleShape)
                                                .background(ink.primary)
                                        )
                                    }
                                }
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    labels[i],
                                    color = tint,
                                    fontSize = 11.sp,
                                    fontWeight =
                                        if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    lineHeight = 13.sp,
                                )
                                Spacer(Modifier.height(2.dp))
                                Box(
                                    Modifier.width(16.dp)
                                        .height(2.dp)
                                        .clip(CircleShape)
                                        .background(if (selected) ink.primary else Color.Transparent)
                                )
                            }
                        }
                    }
                }
            }
        },
    ) { padding ->
        NavHost(nav, startDestination = start, modifier = Modifier.padding(padding)) {
            composable<Onboarding> { Welcome() }
            composable<ChatsTab> { ChatList() }
            composable<CharactersTab> { Gallery() }
            composable<StudioTab> { Studio() }
            composable<CharacterDetail> { Detail(it.toRoute<CharacterDetail>().characterId) }
            composable<CharacterEditor> { EditCharacter(it.toRoute<CharacterEditor>().characterId) }
            composable<ChatRoom> {
                val r = it.toRoute<ChatRoom>()
                RoomScreen(r.chatId, r.showIntro)
            }
            composable<Connections> { ConnectionList() }
            composable<ImageProfiles> { ImageProfileList() }
            composable<LanScanner> { Scan() }
            composable<Presets> { PresetList() }
            composable<PresetEditor> { EditPreset(it.toRoute<PresetEditor>().presetId) }
            composable<Lorebooks> { BookList() }
            composable<LorebookEditor> { EditBook(it.toRoute<LorebookEditor>().lorebookId) }
            composable<RegexScripts> { Scripts() }
            composable<Extensions> { ExtensionsScreen() }
            composable<Personas> { People() }
            composable<QuickReplies> { Replies() }
            composable<Appearance> { AppearanceScreen() }
            composable<Route.LanSync> { SyncScreen() }
            composable<BackupAndTrash> { BackupScreen() }
            composable<CopilotHub> { CopilotScreen(it.toRoute<CopilotHub>()) }
        }
    }
}
