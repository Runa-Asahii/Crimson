package com.barroute.app.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.barroute.app.MainActivity
import com.barroute.app.R
import com.barroute.data.repository.Repository
import com.barroute.data.repository.append
import com.barroute.data.repository.input
import com.barroute.engine.model.AppError
import com.barroute.engine.model.ChatVariable
import com.barroute.engine.model.CompletionMode
import com.barroute.engine.model.ConnectionProfile
import com.barroute.engine.model.GenerationSettings
import com.barroute.engine.model.MessageRole
import com.barroute.engine.model.PromptBlock
import com.barroute.engine.model.ProviderType
import com.barroute.engine.model.SummarizeConfig
import com.barroute.engine.model.TreeTraversal
import com.barroute.engine.model.encode
import com.barroute.engine.model.now
import com.barroute.engine.pipeline.AssembledPrompt
import com.barroute.engine.pipeline.LlmMessage
import com.barroute.engine.pipeline.PromptInspectionSnapshot
import com.barroute.engine.pipeline.PromptPipeline
import com.barroute.engine.regex.RegexEngine
import com.barroute.network.StreamEvent
import com.barroute.network.provider.ProviderException
import com.barroute.network.provider.providers
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

private val hintListPrefixRe = Regex("""^(?:[-*•·]|\d+[.、)）])\s*""")

enum class Task {
    SEND,
    RETRY,
    CONTINUE,
    POLISH,
    HINTS,
    IMPERSONATE,
    SUMMARIZE,
}

@Serializable
data class Request(
    val chatId: String,
    val task: Task = Task.SEND,
    val text: String = "",
    val target: String? = null,
    val imagePaths: List<String> = emptyList(),
)

data class Live(
    val request: Request? = null,
    val running: Boolean = false,
    val userMessagePersisted: Boolean = false,
    val content: String = "",
    val reasoning: String = "",
    val error: AppError? = null,
    val hints: List<String> = emptyList(),
    val suggestion: String? = null,
    val prompt: PromptInspectionSnapshot? = null,
    val croppedHistoryCount: Int = 0,
)

suspend fun Repository.generate(
    p: ConnectionProfile,
    prompt: AssembledPrompt,
    g: GenerationSettings,
    delta: ((String, String) -> Unit)? = null,
): Pair<String, String> {
    val body = StringBuilder()
    val thoughts = StringBuilder()
    var lastEmit = 0L
    var dirty = false
    providers
        .getValue(p.providerType)
        .streamGenerate(p, crypto.decrypt(p.encryptedApiKey), prompt, g)
        .collect { e ->
            when (e) {
                is StreamEvent.ThinkingDelta -> thoughts.append(e.text)
                is StreamEvent.ContentDelta -> body.append(e.text)
                is StreamEvent.Error -> throw ProviderException(e.error)
                else -> return@collect
            }
            dirty = true
            val t = now()
            if (delta != null && t - lastEmit >= 60L) {
                lastEmit = t
                dirty = false
                delta.invoke(body.toString(), thoughts.toString())
            }
        }
    if (dirty && delta != null) delta.invoke(body.toString(), thoughts.toString())
    if (body.isBlank()) {
        throw ProviderException(
            AppError.InvalidFormat(
                if (thoughts.isNotBlank()) "模型只返回了思考过程，请增加回复长度。"
                else "模型返回了空正文，请重试或检查模型配置。"
            )
        )
    }
    return body.toString() to thoughts.toString()
}

suspend fun Repository.ask(
    p: ConnectionProfile,
    text: String,
    imagePaths: List<String> = emptyList(),
): String {
    val msgs = listOf(LlmMessage(MessageRole.USER, text, imagePaths = imagePaths))
    val raw =
        if (
            p.completionMode == CompletionMode.TEXT_INSTRUCT ||
                p.providerType == ProviderType.KOBOLD_CPP
        )
            PromptPipeline.render(msgs, p.instructTemplateId)
        else null
    return generate(
            p,
            AssembledPrompt(
                msgs,
                raw,
                PromptInspectionSnapshot(emptyList(), msgs, raw),
                emptyMap(),
            ),
            GenerationSettings(temperature = 0.5),
        )
        .first
}

@Singleton
class GenerationCoordinator
@Inject
constructor(
    val repo: Repository,
    val extensionHost: ExtensionHostRuntime,
    val ttsManager: TtsManager,
) {
    private val lock = Any()
    private val live = MutableStateFlow(Live())
    val state = live.asStateFlow()
    private var job: Job? = null
    private var cancelledBeforeStart = false

    fun clear() {
        synchronized(lock) {
            if (!live.value.running) live.value = Live()
        }
    }

    fun start(request: Request) {
        synchronized(lock) {
            if (live.value.running) return
            cancelledBeforeStart = false
            live.value = Live(request, running = true)
        }
        try {
            ContextCompat.startForegroundService(
                repo.context,
                Intent(repo.context, GenerationForegroundService::class.java),
            )
        } catch (e: Exception) {
            synchronized(lock) {
                live.value = Live(request, error = AppError.Unknown(null, e.javaClass.simpleName))
            }
        }
    }

    fun stop() {
        val activeJob =
            synchronized(lock) {
                val cur = job
                if (cur?.isActive == true) {
                    cur
                } else {
                    if (live.value.running) {
                        cancelledBeforeStart = true
                        live.value = live.value.copy(running = false)
                    }
                    null
                }
            }
        activeJob?.cancel()
    }

    fun execute(scope: CoroutineScope, notice: (Int) -> Unit, finish: () -> Unit) {
        val launched =
            synchronized(lock) {
                if (job?.isActive == true) return
                if (cancelledBeforeStart || !live.value.running) {
                    cancelledBeforeStart = false
                    live.value = live.value.copy(running = false)
                    null
                } else {
                    val r = live.value.request ?: return finish()
                    val candidate =
                        scope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
                            try {
                                runRequest(r, notice)
                            } catch (_: CancellationException) {
                                live.value = live.value.copy(running = false)
                            } catch (e: Throwable) {
                                live.value =
                                    live.value.copy(
                                        running = false,
                                        error =
                                            (e as? ProviderException)?.error
                                                ?: AppError.InvalidFormat(
                                                    "生成失败，请检查模型配置档和参数",
                                                    e.javaClass.simpleName,
                                                ),
                                    )
                            } finally {
                                synchronized(lock) { job = null }
                                finish()
                            }
                        }
                    job = candidate
                    candidate
                }
            } ?: return finish()
        launched.start()
    }

    private suspend fun runRequest(r: Request, notice: (Int) -> Unit) {
        val start = now()
        val prefsSnapshot = repo.prefs.flow.first()
        if (r.task == Task.SUMMARIZE) {
            runManualSummarize(r.chatId, prefsSnapshot.summarizeConfig)
            live.value = live.value.copy(running = false)
            return
        }
        if (r.task == Task.SEND && (r.text.isNotBlank() || r.imagePaths.isNotEmpty())) {
            val preLib = repo.current
            val preChat = preLib.chats.firstOrNull { it.id == r.chatId }
            val preProfile = preChat?.let { preLib.profile(it) }
            var outgoingText = r.text
            var attachedImages = r.imagePaths
            // 图像描述扩展：若关闭原生多模态直传，先生成中文图像描述写入消息文本
            if (
                r.imagePaths.isNotEmpty() &&
                    prefsSnapshot.captionConfig.enabled &&
                    !prefsSnapshot.captionConfig.preferNativeVision &&
                    preProfile != null
            ) {
                val cap =
                    runCatching {
                            repo.ask(preProfile, prefsSnapshot.captionConfig.captionPrompt, r.imagePaths)
                        }
                        .onFailure { if (it is CancellationException) throw it }
                        .getOrNull()
                        ?.trim()
                if (!cap.isNullOrBlank()) {
                    outgoingText =
                        listOf(outgoingText, "[图片描述：$cap]")
                            .filter { it.isNotBlank() }
                            .joinToString("\n")
                    attachedImages = emptyList()
                }
            }
            // 聊天翻译扩展：可选发送前自动翻译用户输入
            if (
                outgoingText.isNotBlank() &&
                    prefsSnapshot.translateConfig.enabled &&
                    prefsSnapshot.translateConfig.autoTranslateOutgoing &&
                    preProfile != null
            ) {
                val trPrompt =
                    prefsSnapshot.translateConfig.promptTemplate
                        .replace("{{lang}}", prefsSnapshot.translateConfig.outgoingLanguage, true)
                        .replace("{{text}}", outgoingText, true)
                val translated =
                    runCatching { repo.ask(preProfile, trPrompt) }
                        .onFailure { if (it is CancellationException) throw it }
                        .getOrNull()
                        ?.trim()
                if (!translated.isNullOrBlank()) outgoingText = translated
            }
            repo.update {
                val c = chats.firstOrNull { it.id == r.chatId } ?: return@update this
                append(c, outgoingText.ifBlank { "[图片]" }, MessageRole.USER) { n ->
                    n.copy(imagePaths = attachedImages)
                }
            }
            live.value = live.value.copy(userMessagePersisted = true)
            extensionHost.emitEvent("message_sent")
        }
        val l = repo.current
        val chat =
            l.chats.firstOrNull { it.id == r.chatId }
                ?: throw ProviderException(AppError.InvalidFormat("当前对话不存在或已被删除"))
        val profile =
            l.profile(chat) ?: throw ProviderException(AppError.InvalidFormat("请先添加模型配置档"))
        val target = l.nodes.find { it.id == r.target && it.chatId == chat.id }
        val leaf =
            when {
                r.task == Task.RETRY && target?.role == MessageRole.ASSISTANT -> target.parentId
                target != null -> target.id
                else -> chat.activeLeafNodeId
            }
        val chain = TreeTraversal.chain(l.nodes, leaf)
        val input =
            l.input(
                chat,
                chain,
                autoOptionsGlobal = prefsSnapshot.autoOptionsEnabled,
                autoOptionsCount = prefsSnapshot.autoOptionsCount,
                autoOptionsStyle = prefsSnapshot.autoOptionsStyle,
                autoOptionsCustomPrompt = prefsSnapshot.autoOptionsCustomPrompt,
                autoOptionsMaxChars = prefsSnapshot.autoOptionsMaxChars,
                autoOptionsDirectiveIds = prefsSnapshot.autoOptionsDirectiveIds,
                summarizeConfig = prefsSnapshot.summarizeConfig,
                vectorConfig = prefsSnapshot.vectorConfig,
                extensionInjections = extensionHost.injections.value.values.toList(),
            )
        val instruction =
            when (r.task) {
                Task.POLISH -> "润色扩写下面这段输入，保持原意和人称，只返回可直接发送的正文。\n" + r.text
                Task.IMPERSONATE -> "以${input.persona.name}的身份回复上文，只输出该角色可以直接发送的下一句。"
                Task.HINTS ->
                    com.barroute.engine.model.OptionsPromptPresets.buildHintsInstruction(
                        personaName = input.persona.name,
                        count = prefsSnapshot.autoOptionsCount,
                        styleId = prefsSnapshot.autoOptionsStyle,
                        customPrompt = prefsSnapshot.autoOptionsCustomPrompt,
                        maxChars = prefsSnapshot.autoOptionsMaxChars,
                        directiveIds = prefsSnapshot.autoOptionsDirectiveIds,
                        quickReplies = l.replies,
                    )
                Task.CONTINUE -> "紧接最后一句续写，只写新增内容。"
                else -> ""
            }
        val preset = input.preset
        val adjusted =
            if (instruction.isBlank()) input
            else
                input.copy(
                    preset =
                        preset.copy(
                            blocks =
                                preset.blocks +
                                    PromptBlock(
                                        "operation",
                                        r.task.name,
                                        MessageRole.USER,
                                        instruction,
                                    )
                        ),
                    generationSettings =
                        input.generationSettings.copy(
                            enableOptionsHintInjection = false,
                            assistantPrefill = "",
                        ),
                    autoOptionsEnabled = false,
                )
        val assembled = PromptPipeline.assemble(adjusted)
        val payload =
            providers
                .getValue(profile.providerType)
                .payload(profile, assembled, adjusted.generationSettings)
        val payloadStr = payload.toString()
        val inspection =
            assembled.inspection.copy(
                payload =
                    if (payloadStr.length > 65_536)
                        payloadStr.take(65_536) + "\n…[已截断以节省本地存储]"
                    else payloadStr
            )
        val croppedCount = assembled.inspection.blocks.count { it.cropped }
        live.value = live.value.copy(prompt = inspection, croppedHistoryCount = croppedCount)
        var last = 0L
        var thoughtMs: Long? = null
        var cancelled = false
        val output: Pair<String, String> =
            try {
                try {
                    repo.generate(profile, assembled, adjusted.generationSettings) { body, thought ->
                        val t = now()
                        if (thought.isNotBlank() && (body.isEmpty() || thoughtMs == null)) {
                            thoughtMs = t - start
                        }
                        live.update { it.copy(content = body, reasoning = thought) }
                        if (t - last > 700) {
                            notice(body.length)
                            last = t
                        }
                    }
                } catch (e: ProviderException) {
                    // 仅在尚未收到任何正文或思考 token 且属于瞬时断流时自动重试 1 次
                    if (
                        e.error is AppError.StreamInterrupted &&
                            live.value.content.isEmpty() &&
                            live.value.reasoning.isEmpty()
                    ) {
                        kotlinx.coroutines.delay(800)
                        repo.generate(profile, assembled, adjusted.generationSettings) { body, thought ->
                            val t = now()
                            if (thought.isNotBlank() && (body.isEmpty() || thoughtMs == null)) {
                                thoughtMs = t - start
                            }
                            live.update { it.copy(content = body, reasoning = thought) }
                            if (t - last > 700) {
                                notice(body.length)
                                last = t
                            }
                        }
                    } else throw e
                }
            } catch (e: CancellationException) {
                val isChatReply = r.task == Task.SEND || r.task == Task.RETRY || r.task == Task.CONTINUE
                if (!isChatReply || live.value.content.isBlank()) throw e
                cancelled = true
                live.value.content to live.value.reasoning
            }
        val (body, thought) = output
        when (r.task) {
            Task.HINTS ->
                live.value =
                    live.value.copy(
                        hints =
                            RegexEngine.splitOptions(body)
                                .second
                                .ifEmpty {
                                    body
                                        .lines()
                                        .map { it.trim().replace(hintListPrefixRe, "").trim() }
                                        .filter { it.isNotBlank() }
                                        .distinct()
                                        .take(prefsSnapshot.autoOptionsCount.coerceIn(2, 5))
                                }
                    )
            Task.POLISH,
            Task.IMPERSONATE -> live.value = live.value.copy(suggestion = body)
            else -> {
                val continuation =
                    r.task == Task.CONTINUE && target?.role == MessageRole.ASSISTANT
                val baseContent =
                    if (continuation) RegexEngine.splitOptions(target!!.content).first else ""
                val answer = if (continuation) baseContent + body else body
                val parent = if (continuation) target!!.parentId else leaf
                // 仅将写库与状态更新置于 NonCancellable 中，避免取消后仍执行耗时的后置网络请求
                withContext(NonCancellable) {
                    repo.update {
                        val current = chats.firstOrNull { it.id == chat.id } ?: return@update this
                        val updated = current.copy(loreState = assembled.loreState)
                        val next =
                            append(updated, answer, MessageRole.ASSISTANT, parent) { n ->
                                n.copy(
                                    reasoningContent = thought.ifBlank { null },
                                    reasoningDurationMs = thoughtMs,
                                    modelName = profile.modelId,
                                    generationTimeMs = now() - start,
                                    inspectionJson = encode(inspection),
                                )
                            }
                        assembled.updatedVariables.entries
                            .filter { it.value != input.variables[it.key] }
                            .fold(next) { acc, (k, v) -> acc.put(ChatVariable(chat.id, k, v)) }
                    }
                    extensionHost.emitEvent("message_received")
                    extensionHost.emitEvent("character_message_rendered")
                }
                if (!cancelled) {
                    val savedLeafId =
                        repo.current.chats.firstOrNull { it.id == chat.id }?.activeLeafNodeId
                    // 自动朗读 AI 回复（TTS 扩展）
                    if (prefsSnapshot.ttsConfig.enabled && prefsSnapshot.ttsConfig.autoSpeakAi) {
                        ttsManager.speak(answer, prefsSnapshot.ttsConfig)
                    }
                    // 自动翻译 AI 回复（聊天翻译扩展）
                    if (
                        savedLeafId != null &&
                            prefsSnapshot.translateConfig.enabled &&
                            prefsSnapshot.translateConfig.autoTranslateIncoming
                    ) {
                        val trPrompt =
                            prefsSnapshot.translateConfig.promptTemplate
                                .replace("{{lang}}", prefsSnapshot.translateConfig.targetLanguage, true)
                                .replace(
                                    "{{text}}",
                                    RegexEngine.splitOptions(answer).first,
                                    true,
                                )
                        val translated =
                            runCatching { repo.ask(profile, trPrompt) }
                                .onFailure { if (it is CancellationException) throw it }
                                .getOrNull()
                                ?.trim()
                        if (!translated.isNullOrBlank()) {
                            repo.update {
                                val ch = chats.firstOrNull { it.id == chat.id } ?: return@update this
                                put(ch.copy(translations = ch.translations + (savedLeafId to translated)))
                            }
                        }
                    }
                    // 自动每 N 轮更新剧情总结（Summarize 扩展）—— 仅统计可见未删除楼层，与 summaryUpToCount 口径一致
                    val sumCfg = prefsSnapshot.summarizeConfig
                    if (sumCfg.enabled && sumCfg.autoEveryTurns > 0) {
                        val latestChat = repo.current.chats.firstOrNull { it.id == chat.id }
                        val visibleCount =
                            latestChat?.let { ch ->
                                repo.current
                                    .chain(ch)
                                    .count { n -> !n.isHidden && n.deletedAt == null }
                            } ?: 0
                        if (
                            latestChat != null &&
                                visibleCount - latestChat.summaryUpToCount >= sumCfg.autoEveryTurns * 2
                        ) {
                            runCatching { runManualSummarize(chat.id, sumCfg) }
                                .onFailure { if (it is CancellationException) throw it }
                        }
                    }
                }
            }
        }
        live.value = live.value.copy(running = false)
    }

    private suspend fun runManualSummarize(chatId: String, cfg: SummarizeConfig) {
        val lib = repo.current
        val chat = lib.chats.firstOrNull { it.id == chatId } ?: return
        val profile =
            cfg.profileId
                .takeIf { it.isNotBlank() }
                ?.let { pid -> lib.profiles.firstOrNull { it.id == pid } }
                ?: lib.profile(chat)
                ?: throw ProviderException(AppError.InvalidFormat("请先配置模型以生成剧情总结"))
        val chain = lib.chain(chat).filterNot { it.isHidden || it.deletedAt != null }
        if (chain.isEmpty()) return
        val transcript =
            chain.takeLast(40).joinToString("\n") { m ->
                "${m.speakerName}: ${RegexEngine.stripOrphanStatusTags(RegexEngine.splitOptions(m.content).first).take(400)}"
            }
        val prevPart =
            if (chat.summaryText.isNotBlank()) "已有前情总结：\n${chat.summaryText}\n\n最新剧情记录：\n"
            else "剧情记录：\n"
        val effectiveTemplate =
            com.barroute.engine.model.SummaryPromptPresets.resolve(
                cfg.promptPresetId,
                cfg.promptTemplate,
            )
        val prompt =
            prevPart +
                transcript +
                "\n\n" +
                effectiveTemplate.replace("{{max}}", cfg.maxSummaryChars.toString(), true)
        val summary = repo.ask(profile, prompt).trim()
        if (summary.isNotBlank()) {
            repo.update {
                val ch = chats.firstOrNull { it.id == chatId && it.deletedAt == null } ?: return@update this
                var next =
                    if (ch.summaryText.isNotBlank())
                        put(
                            ChatVariable(
                                chatId,
                                com.barroute.engine.model.BuiltinDirectives.PREV_SUMMARY_KEY,
                                ch.summaryText,
                            )
                        )
                    else this
                next =
                    next.copy(
                        variables =
                            next.variables.filterNot {
                                it.chatId == chatId &&
                                    it.key == com.barroute.engine.model.BuiltinDirectives.SUM_DISMISSED_KEY
                            }
                    )
                next.put(ch.copy(summaryText = summary, summaryUpToCount = chain.size, updatedAt = now()))
            }
        }
    }
}

@AndroidEntryPoint
class GenerationForegroundService : Service() {
    @Inject lateinit var coordinator: GenerationCoordinator
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val manager by lazy { getSystemService(NotificationManager::class.java) }

    private fun notification(count: Int): Notification {
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val stop =
            PendingIntent.getService(this, 1, Intent(this, javaClass).setAction("stop"), flags)
        val open =
            PendingIntent.getActivity(
                this,
                0,
                Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                flags,
            )
        return NotificationCompat.Builder(this, "generation")
            .setSmallIcon(R.drawable.bar_route)
            .setContentTitle("Crimson · 正在生成")
            .setContentText("已生成 $count 字")
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setContentIntent(open)
            .addAction(0, "停止", stop)
            .build()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "stop") {
            coordinator.stop()
            stopSelf()
            return START_NOT_STICKY
        }
        manager.createNotificationChannel(
            NotificationChannel("generation", "对话生成", NotificationManager.IMPORTANCE_LOW)
        )
        if (Build.VERSION.SDK_INT >= 29)
            startForeground(31, notification(0), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        else startForeground(31, notification(0))
        coordinator.execute(
            scope,
            { count ->
                if (
                    Build.VERSION.SDK_INT < 33 ||
                        checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) ==
                            PackageManager.PERMISSION_GRANTED
                )
                    manager.notify(31, notification(count))
            },
            { stopSelf(startId) },
        )
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        coordinator.stop()
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?) = null
}
