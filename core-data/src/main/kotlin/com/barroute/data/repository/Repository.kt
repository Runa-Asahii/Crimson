package com.barroute.data.repository

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Typeface
import com.barroute.data.crypto.KeyStoreCryptoManager
import com.barroute.data.db.BarRouteDatabase
import com.barroute.data.db.Library
import com.barroute.data.db.persist
import com.barroute.data.db.readAllSafeDetailed
import com.barroute.data.prefs.AppPreferencesRepository
import com.barroute.data.seed.Seeds
import com.barroute.engine.cardio.CardBundle
import com.barroute.engine.cardio.CardCodec
import com.barroute.engine.cardio.CharxCodec
import com.barroute.engine.cardio.PngCardCodec
import com.barroute.engine.cardio.safeEntry
import com.barroute.engine.model.BranchBookmark
import com.barroute.engine.model.CharacterCard
import com.barroute.engine.model.ChatSession
import com.barroute.engine.model.ChatVariable
import com.barroute.engine.model.ConnectionProfile
import com.barroute.engine.model.ExtensionPromptInjection
import com.barroute.engine.model.MessageNode
import com.barroute.engine.model.MessageRole
import com.barroute.engine.model.Persona
import com.barroute.engine.model.ProviderType
import com.barroute.engine.model.SummarizeConfig
import com.barroute.engine.model.TreeTraversal
import com.barroute.engine.model.VectorStorageConfig
import com.barroute.engine.model.newId
import com.barroute.engine.model.now
import com.barroute.engine.model.obj
import com.barroute.engine.pipeline.PromptAssemblyInput
import com.barroute.engine.pipeline.PromptPipeline
import com.barroute.engine.tokenizer.TokenEstimator
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.ByteArrayOutputStream
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

fun Library.input(
    chat: ChatSession,
    chain: List<MessageNode> = chain(chat),
    autoOptionsGlobal: Boolean = false,
    autoOptionsCount: Int = 3,
    autoOptionsStyle: String = "balanced",
    autoOptionsCustomPrompt: String = "",
    autoOptionsMaxChars: Int = 14,
    autoOptionsDirectiveIds: List<String> = emptyList(),
    summarizeConfig: SummarizeConfig = SummarizeConfig(enabled = false),
    vectorConfig: VectorStorageConfig = VectorStorageConfig(enabled = false),
    extensionInjections: List<ExtensionPromptInjection> = emptyList(),
): PromptAssemblyInput {
    val card = cards.first { it.id == chat.characterId }
    val profile =
        profile(chat)
            ?: ConnectionProfile(
                "",
                "未配置",
                ProviderType.OPENAI_COMPAT,
                "",
                createdAt = 0,
                updatedAt = 0,
            )
    val preset = preset(chat)
    val effectiveAutoOptions =
        chat.autoOptionsOverride
            ?: (autoOptionsGlobal || preset.generationSettings.enableOptionsHintInjection)
    return PromptAssemblyInput(
        card,
        persona(chat),
        preset,
        chat,
        chain,
        books,
        scripts,
        variables.filter { it.chatId == chat.id }.associate { it.key to it.value },
        profile,
        memories = memories.filter { it.chatId == chat.id }.map { it.text },
        autoOptionsEnabled = effectiveAutoOptions,
        autoOptionsCount = autoOptionsCount,
        autoOptionsStyle = autoOptionsStyle,
        autoOptionsCustomPrompt = autoOptionsCustomPrompt,
        autoOptionsMaxChars = autoOptionsMaxChars,
        autoOptionsDirectiveIds = autoOptionsDirectiveIds,
        quickReplies = replies,
        extraPresets = presets,
        summarizeConfig = summarizeConfig,
        vectorConfig = vectorConfig,
        extensionInjections = extensionInjections,
    )
}

fun Library.addBundle(b: CardBundle) =
    copy(
        cards = cards + b.card,
        books = books + listOfNotNull(b.book),
        scripts = scripts + b.scripts,
    )

fun Library.bundle(c: CharacterCard) =
    CardBundle(
        c,
        books.find { it.id == c.embeddedLorebookId },
        scripts.filter { it.scopedCharacterId == c.id },
    )

fun Library.activate(p: ConnectionProfile) =
    copy(
            profiles =
                profiles.map {
                    it.copy(
                        isDefault = it.isDefault && !p.isDefault,
                        isCopilotDefault = it.isCopilotDefault && !p.isCopilotDefault,
                    )
                }
        )
        .put(p)

fun Library.purge(c: CharacterCard): Library {
    val book = c.embeddedLorebookId
    return without(c)
        .copy(
            books =
                books.filterNot {
                    it.id == book &&
                        !it.isGlobal &&
                        cards.none { other ->
                            other.id != c.id &&
                                (other.embeddedLorebookId == book ||
                                    book in other.linkedLorebookIds)
                        } &&
                        chats.none { ch -> ch.characterId != c.id && book in ch.linkedLorebookIds }
                }
        )
}

fun Library.branch(chat: ChatSession, leaf: String?): Library {
    val saved =
        chat.activeLeafNodeId?.let {
            BranchBookmark(
                newId(),
                chat.id,
                it,
                "分支 " + (bookmarks.count { v -> v.chatId == chat.id } + 1),
                now(),
            )
        }
    return (if (saved == null) this else put(saved)).put(
        chat.copy(activeLeafNodeId = leaf, updatedAt = now())
    )
}

fun Library.append(
    chat: ChatSession,
    text: String,
    role: MessageRole,
    parent: String? = chat.activeLeafNodeId,
    metadata: (MessageNode) -> MessageNode = { it },
): Library {
    val c = cards.first { it.id == chat.characterId }
    val order =
        (nodes
            .filter { it.chatId == chat.id && it.parentId == parent }
            .maxOfOrNull { it.siblingOrder } ?: -1) + 1
    val n =
        metadata(
            MessageNode(
                newId(),
                chat.id,
                parent,
                order,
                role,
                when (role) {
                    MessageRole.ASSISTANT -> c.name
                    MessageRole.USER -> persona(chat).name
                    else -> "旁白"
                },
                speakerCharacterId = c.id.takeIf { role == MessageRole.ASSISTANT },
                content = text,
                tokenCount = TokenEstimator.estimate(text),
                createdAt = now(),
                updatedAt = now(),
            )
        )
    return put(n)
        .put(
            chat.copy(
                activeLeafNodeId = n.id,
                draftText = if (role == MessageRole.ASSISTANT) chat.draftText else "",
                updatedAt = now(),
            )
        )
}

fun Library.removeNode(node: MessageNode, after: Boolean): Library {
    val chat = chats.firstOrNull { it.id == node.chatId } ?: return this
    val marked = mutableSetOf(node.id)
    val children = nodes.filter { it.chatId == chat.id }.groupBy { it.parentId }
    if (after) {
        val queue = java.util.ArrayDeque<String>()
        queue.add(node.id)
        while (queue.isNotEmpty()) children[queue.remove()].orEmpty().forEach {
            if (marked.add(it.id)) queue.add(it.id)
        }
        marked.remove(node.id)
    }
    var order =
        nodes
            .filter { it.chatId == node.chatId && it.parentId == node.parentId }
            .maxOfOrNull { it.siblingOrder } ?: -1
    val ts = now()
    return copy(
            nodes =
                nodes.map {
                    when {
                        it.id in marked -> it.copy(deletedAt = ts)
                        !after && it.parentId == node.id ->
                            it.copy(parentId = node.parentId, siblingOrder = ++order)
                        else -> it
                    }
                },
            bookmarks = bookmarks.filterNot { it.leafNodeId in marked },
        )
        .put(
            chat.copy(
                activeLeafNodeId =
                    if (after) node.id
                    else if (chat.activeLeafNodeId == node.id) node.parentId
                    else chat.activeLeafNodeId,
                updatedAt = ts,
            )
        )
}

@Singleton
class Repository
@Inject
constructor(
    @ApplicationContext val context: Context,
    val db: BarRouteDatabase,
    val crypto: KeyStoreCryptoManager,
    val prefs: AppPreferencesRepository,
) {
    val root
        get() = context.filesDir

    private val mutable = MutableStateFlow<Library?>(null)
    val state = mutable.asStateFlow()
    val current
        get() = requireNotNull(state.value)

    private val mutex = Mutex()
    private var origin=""
    private val events=kotlinx.coroutines.flow.MutableSharedFlow<LocalMutationEvent>(extraBufferCapacity=64,onBufferOverflow=kotlinx.coroutines.channels.BufferOverflow.DROP_OLDEST)
    val mutations:kotlinx.coroutines.flow.SharedFlow<LocalMutationEvent> = events
    internal suspend fun <T> locked(block:suspend ()->T):T=withContext(Dispatchers.IO){mutex.withLock{block()}}
    internal fun applyRemote(next:Library,meta:com.barroute.network.sync.Meta){
        val normalized=next.normalized()
        db.runInTransaction(Runnable{
            db.dao().persist(current,normalized)
            db.syncDao().importMeta(meta)
            db.syncDao().reconcileMeta(normalized)
        })
        mutable.value=normalized
    }

    suspend fun start() =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                if (mutable.value != null) return@withLock
                val local=prefs.flow.first()
                if(local.syncDeviceId.isBlank()){
                    val model=(android.os.Build.MODEL ?: "Android").ifBlank { "Android" }.take(48)
                    prefs.remote{it.copy(syncDeviceId=newId(),syncDeviceName=model)}
                }
                val config=prefs.flow.first()
                origin=config.syncDeviceId
                prefs.onChange={v->locked{
                    if(db.syncDao().preference(v)){
                        events.tryEmit(LocalMutationEvent(setOf("preferences"),now()))
                    }
                }}
                val readResult = db.readAllSafeDetailed()
                val old = readResult.library
                var base = old
                if (!readResult.hadReadErrors) {
                    val threshold = now() - 7L * 86_400_000L
                    base =
                        old.copy(
                            chats = old.chats.filter { (it.deletedAt ?: Long.MAX_VALUE) >= threshold },
                            nodes = old.nodes.filter { (it.deletedAt ?: Long.MAX_VALUE) >= threshold },
                        )
                    old.cards
                        .filter { (it.deletedAt ?: Long.MAX_VALUE) < threshold }
                        .forEach { base = base.purge(it) }
                }
                if (base.presets.isEmpty())
                    base = base.copy(presets = listOf(Seeds.preset(), Seeds.preset(true)))
                if (base.personas.isEmpty())
                    base = base.put(Persona(newId(), "我", isDefault = true, updatedAt = now()))
                if (readResult.hadReadErrors) {
                    // 读库存在受损行时避免执行级联 orphan 删除与媒体清理，先保存新增默认预设/人设并安全发布状态
                    db.runInTransaction(Runnable {
                        db.dao().persist(old, base)
                        val dao=db.syncDao()
                        dao.track(null,base,origin)
                        if(dao.meta().none{it.tableName=="preferences"})dao.preference(config)
                    })
                    mutable.value = base
                } else {
                    val normalized = base.normalized()
                    db.runInTransaction(Runnable {
                        db.dao().persist(old, normalized)
                        val dao=db.syncDao()
                        dao.track(null,normalized,origin)
                        dao.track(old,normalized,origin)
                        if(dao.meta().none{it.tableName=="preferences"})dao.preference(config)
                    })
                    runCatching { cleanMedia(normalized) }
                    mutable.value = normalized
                }
            }
        }

    private fun commit(before: Library, next: Library) {
        val normalized = next.normalized()
        var tables=emptySet<String>()
        db.runInTransaction(Runnable { db.dao().persist(before, normalized);tables=db.syncDao().track(before,normalized,origin) })
        mutable.value = normalized
        if(tables.isNotEmpty()) events.tryEmit(LocalMutationEvent(tables,now()))
    }

    suspend fun update(block: Library.() -> Library) =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val old = current
                commit(old, old.block())
            }
        }

    suspend fun save(value: Any) = update { put(value) }

    suspend fun begin(
        card: CharacterCard,
        index: Int,
        personaId: String? = null,
        connectionId: String? = null,
        presetId: String? = null,
        autoOptionsOverride: Boolean? = null,
    ): String {
        val greetings = listOf(card.firstMessage) + card.alternateGreetings
        val safeIndex = index.coerceIn(0, greetings.lastIndex.coerceAtLeast(0))
        val greeting = greetings.getOrElse(safeIndex) { "" }
        val ts = now()
        val chat =
            ChatSession(
                newId(),
                card.id,
                title = card.greetingTitles[safeIndex] ?: "开场路线 ${safeIndex + 1}",
                activeLeafNodeId = null,
                activePersonaId = personaId ?: card.defaultPersonaId,
                activeConnectionId = connectionId ?: card.defaultConnectionId,
                activePresetId = presetId ?: card.defaultPresetId,
                autoOptionsOverride = autoOptionsOverride,
                createdAt = ts,
                updatedAt = ts,
            )
        update {
            if (greeting.isBlank()) put(chat)
            else {
                val macros = PromptPipeline.macros(input(chat))
                val text = macros.expand(greeting)
                val withMsg =
                    append(chat, text, MessageRole.ASSISTANT) { it.copy(siblingOrder = safeIndex) }
                macros.variables.entries.fold(withMsg) { acc, (k, v) ->
                    acc.put(ChatVariable(chat.id, k, v))
                }
            }
        }
        return chat.id
    }

    /** 切换首条开场白（支持酒馆多 alternate_greetings 在开场序幕或聊天首楼直接切换） */
    suspend fun switchOpeningGreeting(chatId: String, greetingIndex: Int) {
        update {
            val chat = chats.firstOrNull { it.id == chatId } ?: return@update this
            val card = cards.firstOrNull { it.id == chat.characterId } ?: return@update this
            val greetings = listOf(card.firstMessage) + card.alternateGreetings
            if (greetingIndex !in greetings.indices) return@update this
            val roots =
                nodes.filter { it.chatId == chatId && it.parentId == null && it.deletedAt == null }
            val existing = roots.find { it.siblingOrder == greetingIndex }
            val title = card.greetingTitles[greetingIndex] ?: "开场路线 ${greetingIndex + 1}"
            if (existing != null) {
                // 切回已有开场路线时绝不重新展开宏或覆盖对话变量
                val leaf = TreeTraversal.latest(nodes, existing)
                put(chat.copy(activeLeafNodeId = leaf.id, title = title, updatedAt = now()))
            } else {
                val greeting = greetings[greetingIndex]
                val macros = PromptPipeline.macros(input(chat))
                val expanded = macros.expand(greeting)
                val ts = now()
                val node =
                    MessageNode(
                        newId(),
                        chatId,
                        parentId = null,
                        siblingOrder = greetingIndex,
                        role = MessageRole.ASSISTANT,
                        speakerName = card.name,
                        speakerCharacterId = card.id,
                        content = expanded,
                        tokenCount = TokenEstimator.estimate(expanded),
                        createdAt = ts,
                        updatedAt = ts,
                    )
                val updated =
                    put(node).put(chat.copy(activeLeafNodeId = node.id, title = title, updatedAt = ts))
                macros.variables.entries.fold(updated) { acc, (k, v) ->
                    acc.put(ChatVariable(chatId, k, v))
                }
            }
        }
    }

    private suspend fun cleanMedia(l: Library) {
        val p = prefs.flow.first()
        val paths =
            (l.cards.flatMap { c ->
                    c.assets.map { it.localPath } + c.avatarPath + c.chatBackgroundPath
                } +
                    l.personas.map { it.avatarPath } +
                    l.nodes.flatMap { it.imagePaths } +
                    p.fontPath +
                    p.globalBgPath)
                .filterNotNull()
                .mapNotNull { runCatching { File(it).canonicalPath }.getOrNull() }
                .toSet()
        for (name in listOf("characters", "media", "restored", "assets")) {
            val baseDir = File(root, name)
            if (!baseDir.exists()) continue
            baseDir.walkBottomUp().forEach { f ->
                val canon = runCatching { f.canonicalPath }.getOrDefault(f.path)
                if (
                    (f.isFile && canon !in paths) ||
                        (f.isDirectory && f != baseDir && f.list()?.isEmpty() == true)
                ) {
                    f.delete()
                }
            }
        }
    }

    fun media(bytes: ByteArray, font: Boolean = false): String {
        val dir = File(root, "media").apply { mkdirs() }
        if (font) {
            val file = File(dir, "${newId()}.ttf")
            return try {
                file.writeBytes(bytes)
                Typeface.createFromFile(file)
                file.path
            } catch (e: Throwable) {
                file.delete()
                throw e
            }
        }
        val encoded = encodeImage(bytes, allowJpegFallback = true)
        val ext = if (encoded.second) "jpg" else "png"
        val file = File(dir, "${newId()}.$ext")
        file.writeBytes(encoded.first)
        return file.path
    }

    private fun decodeBitmapBounded(bytes: ByteArray, maxEdge: Int): Bitmap {
        val opts =
            BitmapFactory.Options().apply {
                inJustDecodeBounds = true
                inSampleSize = 1
            }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        var sample = 1
        if (opts.outWidth > 0 && opts.outHeight > 0) {
            while (maxOf(opts.outWidth, opts.outHeight) / sample > maxEdge) sample *= 2
        }
        opts.inJustDecodeBounds = false
        opts.inSampleSize = sample
        return requireNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)) {
            "无法解码图片数据"
        }
    }

    /** 返回 (bytes, isJpeg)：若 PNG 超出 3.2MB 则自动改用高质量 JPEG（确保兼容 Claude 5MB Base64 视觉上限）。 */
    private fun encodeImage(bytes: ByteArray, allowJpegFallback: Boolean): Pair<ByteArray, Boolean> {
        val bitmap = decodeBitmapBounded(bytes, maxEdge = if (allowJpegFallback) 2048 else 3072)
        try {
            val pngOut = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, pngOut)
            val pngBytes = pngOut.toByteArray()
            if (!allowJpegFallback || pngBytes.size <= 3_200_000) return pngBytes to false
            val jpgOut = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.JPEG, 88, jpgOut)
            return jpgOut.toByteArray() to true
        } finally {
            bitmap.recycle()
        }
    }

    private fun png(bytes: ByteArray?): ByteArray {
        val bitmap =
            if (bytes == null)
                Bitmap.createBitmap(480, 640, Bitmap.Config.ARGB_8888).apply {
                    eraseColor(0xff382e58.toInt())
                }
            else decodeBitmapBounded(bytes, maxEdge = 3072)
        try {
            val out = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            return out.toByteArray()
        } finally {
            bitmap.recycle()
        }
    }

    suspend fun importCard(bytes: ByteArray) = withContext(Dispatchers.IO) {
        val image =
            bytes.size >= 8 && bytes.copyOfRange(0, 8).contentEquals(PngCardCodec.signature)
        val isZip = bytes.size >= 2 && bytes[0] == 80.toByte() && bytes[1] == 75.toByte()
        val b =
            when {
                image -> PngCardCodec.read(bytes)
                isZip -> CharxCodec.read(bytes)
                else -> CardCodec.parse(bytes.decodeToString().removePrefix("\uFEFF").obj())
            }
        val dir = File(root, "characters/${b.card.id}")
        fun path(s: String) = File(dir, safeEntry(s))
        try {
            b.files.forEach { (name, v) ->
                val f = path(name)
                f.parentFile?.mkdirs()
                f.writeBytes(v)
            }
            val avatar =
                if (image)
                    path("avatar.png")
                        .apply {
                            parentFile?.mkdirs()
                            writeBytes(png(bytes))
                        }
                        .path
                else b.card.avatarPath?.let { path(it).path }
            val c =
                b.card.copy(
                    avatarPath = avatar,
                    assets = b.card.assets.map { it.copy(localPath = path(it.localPath).path) },
                )
            update { addBundle(b.copy(card = c)) }
        } catch (e: Throwable) {
            dir.deleteRecursively()
            throw e
        }
    }

    fun exportCard(c: CharacterCard, ext: String): ByteArray {
        val b = current.bundle(c)
        if (ext == "json")
            return CardCodec.export(b, if (c.specVersion == 1) 1 else c.specVersion)
                .toString()
                .toByteArray(Charsets.UTF_8)
        val avatarBytes =
            c.avatarPath?.let { p ->
                File(p).takeIf { it.isFile }?.let { runCatching { it.readBytes() }.getOrNull() }
            }
        val image = png(avatarBytes)
        return if (ext == "png") PngCardCodec.write(image, b) else CharxCodec.write(b, image)
    }
}
