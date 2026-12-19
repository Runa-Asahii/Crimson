package com.barroute.data.db

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Delete
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Upsert
import androidx.sqlite.db.SupportSQLiteDatabase
import com.barroute.engine.model.BranchBookmark
import com.barroute.engine.model.CharacterCard
import com.barroute.engine.model.CharacterCollection
import com.barroute.engine.model.ChatSession
import com.barroute.engine.model.ChatVariable
import com.barroute.engine.model.ConfigSnapshot
import com.barroute.engine.model.ConnectionProfile
import com.barroute.engine.model.Lorebook
import com.barroute.engine.model.MemoryEntry
import com.barroute.engine.model.MessageNode
import com.barroute.engine.model.Persona
import com.barroute.engine.model.PromptBlock
import com.barroute.engine.model.PromptBlockMarker
import com.barroute.engine.model.PromptPreset
import com.barroute.engine.model.QuickReply
import com.barroute.engine.model.RegexScript
import com.barroute.engine.model.TreeTraversal
import com.barroute.engine.model.decode
import com.barroute.engine.model.encode
import kotlinx.serialization.Serializable

@Entity(
    tableName = "characters",
    indices = [Index(value = ["updatedAt"]), Index(value = ["deletedAt"])],
)
data class CharacterCardRow(
    @PrimaryKey val id: String,
    val updatedAt: Long,
    val deletedAt: Long?,
    val payload: String,
)

fun CharacterCard.row() = CharacterCardRow(id, updatedAt, deletedAt, encode(this))

@Entity(tableName = "character_collections")
data class CharacterCollectionRow(
    @PrimaryKey val id: String,
    val name: String,
    val sortOrder: Int,
    val payload: String,
)

fun CharacterCollection.row() = CharacterCollectionRow(id, name, sortOrder, encode(this))

@Entity(
    tableName = "chats",
    indices = [Index(value = ["characterId", "updatedAt"]), Index(value = ["deletedAt"])],
    foreignKeys =
        [
            ForeignKey(
                entity = CharacterCardRow::class,
                parentColumns = ["id"],
                childColumns = ["characterId"],
                onDelete = ForeignKey.CASCADE,
            )
        ],
)
data class ChatSessionRow(
    @PrimaryKey val id: String,
    val characterId: String,
    val updatedAt: Long,
    val deletedAt: Long?,
    val payload: String,
)

fun ChatSession.row() = ChatSessionRow(id, characterId, updatedAt, deletedAt, encode(this))

@Entity(
    tableName = "message_nodes",
    indices = [Index(value = ["chatId", "parentId", "siblingOrder"]), Index(value = ["deletedAt"])],
    foreignKeys =
        [
            ForeignKey(
                entity = ChatSessionRow::class,
                parentColumns = ["id"],
                childColumns = ["chatId"],
                onDelete = ForeignKey.CASCADE,
            )
        ],
)
data class MessageNodeRow(
    @PrimaryKey val id: String,
    val chatId: String,
    val parentId: String?,
    val siblingOrder: Int,
    val deletedAt: Long?,
    val payload: String,
)

fun MessageNode.row() = MessageNodeRow(id, chatId, parentId, siblingOrder, deletedAt, encode(this))

@Entity(
    tableName = "branch_bookmarks",
    indices = [Index(value = ["chatId"])],
    foreignKeys =
        [
            ForeignKey(
                entity = ChatSessionRow::class,
                parentColumns = ["id"],
                childColumns = ["chatId"],
                onDelete = ForeignKey.CASCADE,
            )
        ],
)
data class BranchBookmarkRow(@PrimaryKey val id: String, val chatId: String, val payload: String)

fun BranchBookmark.row() = BranchBookmarkRow(id, chatId, encode(this))

@Entity(tableName = "connection_profiles", indices = [Index(value = ["isDefault"])])
data class ConnectionProfileRow(
    @PrimaryKey val id: String,
    val isDefault: Boolean,
    val payload: String,
)

fun ConnectionProfile.row() = ConnectionProfileRow(id, isDefault, encode(this))

@Entity(tableName = "prompt_presets", indices = [Index(value = ["isDefault"])])
data class PromptPresetRow(@PrimaryKey val id: String, val isDefault: Boolean, val payload: String)

fun PromptPreset.row() = PromptPresetRow(id, isDefault, encode(this))

@Entity(tableName = "lorebooks", indices = [Index(value = ["isGlobal"])])
data class LorebookRow(@PrimaryKey val id: String, val isGlobal: Boolean, val payload: String)

fun Lorebook.row() = LorebookRow(id, isGlobal, encode(this))

@Entity(tableName = "regex_scripts", indices = [Index(value = ["scopedCharacterId", "order"])])
data class RegexScriptRow(
    @PrimaryKey val id: String,
    val scopedCharacterId: String?,
    val order: Int,
    val payload: String,
)

fun RegexScript.row() = RegexScriptRow(id, scopedCharacterId, order, encode(this))

@Entity(tableName = "personas", indices = [Index(value = ["isDefault"])])
data class PersonaRow(@PrimaryKey val id: String, val isDefault: Boolean, val payload: String)

fun Persona.row() = PersonaRow(id, isDefault, encode(this))

@Entity(tableName = "quick_replies", indices = [Index(value = ["order"])])
data class QuickReplyRow(@PrimaryKey val id: String, val order: Int, val payload: String)

fun QuickReply.row() = QuickReplyRow(id, order, encode(this))

@Entity(
    tableName = "chat_variables",
    foreignKeys =
        [
            ForeignKey(
                entity = ChatSessionRow::class,
                parentColumns = ["id"],
                childColumns = ["chatId"],
                onDelete = ForeignKey.CASCADE,
            )
        ],
    primaryKeys = ["chatId", "key"],
)
data class ChatVariableRow(val chatId: String, val key: String, val payload: String)

fun ChatVariable.row() = ChatVariableRow(chatId, key, encode(this))

@Entity(
    tableName = "memory_entries",
    indices = [Index(value = ["chatId"])],
    foreignKeys =
        [
            ForeignKey(
                entity = ChatSessionRow::class,
                parentColumns = ["id"],
                childColumns = ["chatId"],
                onDelete = ForeignKey.CASCADE,
            )
        ],
)
data class MemoryEntryRow(@PrimaryKey val id: String, val chatId: String, val payload: String)

fun MemoryEntry.row() = MemoryEntryRow(id, chatId, encode(this))

@Entity(
    tableName = "config_snapshots",
    indices = [Index(value = ["targetType", "targetId", "createdAt"])],
)
data class ConfigSnapshotRow(
    @PrimaryKey val id: String,
    val targetType: String,
    val targetId: String,
    val createdAt: Long,
    val payload: String,
)

fun ConfigSnapshot.row() = ConfigSnapshotRow(id, targetType, targetId, createdAt, encode(this))

@Dao
interface BarDao {
    @Query("SELECT payload FROM characters") fun cards(): List<String>

    @Upsert fun saveCharacterCard(rows: List<CharacterCardRow>)

    @Delete fun removeCharacterCard(rows: List<CharacterCardRow>)

    @Query("SELECT payload FROM character_collections") fun collections(): List<String>

    @Upsert fun saveCharacterCollection(rows: List<CharacterCollectionRow>)

    @Delete fun removeCharacterCollection(rows: List<CharacterCollectionRow>)

    @Query("SELECT payload FROM chats") fun chats(): List<String>

    @Upsert fun saveChatSession(rows: List<ChatSessionRow>)

    @Delete fun removeChatSession(rows: List<ChatSessionRow>)

    @Query("SELECT payload FROM message_nodes") fun nodes(): List<String>

    @Upsert fun saveMessageNode(rows: List<MessageNodeRow>)

    @Delete fun removeMessageNode(rows: List<MessageNodeRow>)

    @Query("SELECT payload FROM branch_bookmarks") fun bookmarks(): List<String>

    @Upsert fun saveBranchBookmark(rows: List<BranchBookmarkRow>)

    @Delete fun removeBranchBookmark(rows: List<BranchBookmarkRow>)

    @Query("SELECT payload FROM connection_profiles") fun profiles(): List<String>

    @Upsert fun saveConnectionProfile(rows: List<ConnectionProfileRow>)

    @Delete fun removeConnectionProfile(rows: List<ConnectionProfileRow>)

    @Query("SELECT payload FROM prompt_presets") fun presets(): List<String>

    @Upsert fun savePromptPreset(rows: List<PromptPresetRow>)

    @Delete fun removePromptPreset(rows: List<PromptPresetRow>)

    @Query("SELECT payload FROM lorebooks") fun books(): List<String>

    @Upsert fun saveLorebook(rows: List<LorebookRow>)

    @Delete fun removeLorebook(rows: List<LorebookRow>)

    @Query("SELECT payload FROM regex_scripts") fun scripts(): List<String>

    @Upsert fun saveRegexScript(rows: List<RegexScriptRow>)

    @Delete fun removeRegexScript(rows: List<RegexScriptRow>)

    @Query("SELECT payload FROM personas") fun personas(): List<String>

    @Upsert fun savePersona(rows: List<PersonaRow>)

    @Delete fun removePersona(rows: List<PersonaRow>)

    @Query("SELECT payload FROM quick_replies") fun replies(): List<String>

    @Upsert fun saveQuickReply(rows: List<QuickReplyRow>)

    @Delete fun removeQuickReply(rows: List<QuickReplyRow>)

    @Query("SELECT payload FROM chat_variables") fun variables(): List<String>

    @Upsert fun saveChatVariable(rows: List<ChatVariableRow>)

    @Delete fun removeChatVariable(rows: List<ChatVariableRow>)

    @Query("SELECT payload FROM memory_entries") fun memories(): List<String>

    @Upsert fun saveMemoryEntry(rows: List<MemoryEntryRow>)

    @Delete fun removeMemoryEntry(rows: List<MemoryEntryRow>)

    @Query("SELECT payload FROM config_snapshots") fun snapshots(): List<String>

    @Upsert fun saveConfigSnapshot(rows: List<ConfigSnapshotRow>)

    @Delete fun removeConfigSnapshot(rows: List<ConfigSnapshotRow>)
}

@Database(
    entities =
        [
            CharacterCardRow::class,
            CharacterCollectionRow::class,
            ChatSessionRow::class,
            MessageNodeRow::class,
            BranchBookmarkRow::class,
            ConnectionProfileRow::class,
            PromptPresetRow::class,
            LorebookRow::class,
            RegexScriptRow::class,
            PersonaRow::class,
            QuickReplyRow::class,
            ChatVariableRow::class,
            MemoryEntryRow::class,
            ConfigSnapshotRow::class,
            SyncMetaRow::class, SyncTombstoneRow::class, PairedDeviceRow::class,
        ],
    version = 2,
    exportSchema = true,
)
abstract class BarRouteDatabase : RoomDatabase() {
    abstract fun dao(): BarDao
    abstract fun syncDao(): SyncDao
}

@Serializable
data class Library(
    val cards: List<CharacterCard> = emptyList(),
    val collections: List<CharacterCollection> = emptyList(),
    val chats: List<ChatSession> = emptyList(),
    val nodes: List<MessageNode> = emptyList(),
    val bookmarks: List<BranchBookmark> = emptyList(),
    val profiles: List<ConnectionProfile> = emptyList(),
    val presets: List<PromptPreset> = emptyList(),
    val books: List<Lorebook> = emptyList(),
    val scripts: List<RegexScript> = emptyList(),
    val personas: List<Persona> = emptyList(),
    val replies: List<QuickReply> = emptyList(),
    val variables: List<ChatVariable> = emptyList(),
    val memories: List<MemoryEntry> = emptyList(),
    val snapshots: List<ConfigSnapshot> = emptyList(),
) {
    fun liveCards() = cards.filter { it.deletedAt == null }.sortedByDescending { it.updatedAt }

    fun liveChats() =
        chats
            .filter {
                it.deletedAt == null &&
                    cards.any { c -> c.id == it.characterId && c.deletedAt == null }
            }
            .sortedWith(
                compareByDescending<ChatSession> { it.isPinned }.thenByDescending { it.updatedAt }
            )

    fun chain(chat: ChatSession) =
        TreeTraversal.chain(nodes.filter { it.chatId == chat.id }, chat.activeLeafNodeId)

    fun profile(chat: ChatSession? = null): ConnectionProfile? {
        val id =
            chat?.activeConnectionId
                ?: cards.find { it.id == chat?.characterId }?.defaultConnectionId
        return profiles.find { it.id == id }
            ?: profiles.find { it.isDefault }
            ?: profiles.firstOrNull()
    }

    fun persona(chat: ChatSession? = null): Persona {
        val id =
            chat?.activePersonaId ?: cards.find { it.id == chat?.characterId }?.defaultPersonaId
        return personas.find { it.id == id }
            ?: personas.find { it.isDefault }
            ?: personas.firstOrNull()
            ?: Persona("user", "我", updatedAt = 0)
    }

    fun preset(chat: ChatSession? = null): PromptPreset {
        val id = chat?.activePresetId ?: cards.find { it.id == chat?.characterId }?.defaultPresetId
        return presets.find { it.id == id }
            ?: presets.find { it.isDefault }
            ?: presets.firstOrNull()
            ?: PromptPreset(
                id = "fallback",
                name = "通用默认预设",
                blocks =
                    listOf(
                        PromptBlock("main", "主提示词", marker = PromptBlockMarker.MAIN),
                        PromptBlock("chatHistory", "聊天历史", marker = PromptBlockMarker.CHAT_HISTORY),
                    ),
                isDefault = true,
                updatedAt = 0L,
            )
    }

    fun put(v: Any): Library =
        when (v) {
            is CharacterCard -> copy(cards = cards.filterNot { it.id == v.id } + v)
            is CharacterCollection ->
                copy(collections = collections.filterNot { it.id == v.id } + v)
            is ChatSession -> copy(chats = chats.filterNot { it.id == v.id } + v)
            is MessageNode -> copy(nodes = nodes.filterNot { it.id == v.id } + v)
            is BranchBookmark -> copy(bookmarks = bookmarks.filterNot { it.id == v.id } + v)
            is ConnectionProfile -> copy(profiles = profiles.filterNot { it.id == v.id } + v)
            is PromptPreset -> copy(presets = presets.filterNot { it.id == v.id } + v)
            is Lorebook -> copy(books = books.filterNot { it.id == v.id } + v)
            is RegexScript -> copy(scripts = scripts.filterNot { it.id == v.id } + v)
            is Persona -> copy(personas = personas.filterNot { it.id == v.id } + v)
            is QuickReply -> copy(replies = replies.filterNot { it.id == v.id } + v)
            is ChatVariable ->
                copy(
                    variables = variables.filterNot { it.chatId == v.chatId && it.key == v.key } + v
                )
            is MemoryEntry -> copy(memories = memories.filterNot { it.id == v.id } + v)
            is ConfigSnapshot -> copy(snapshots = snapshots.filterNot { it.id == v.id } + v)
            else -> error("不支持的记录")
        }

    fun without(v: Any): Library =
        when (v) {
            is CharacterCard -> copy(cards = cards.filterNot { it.id == v.id })
            is CharacterCollection -> copy(collections = collections.filterNot { it.id == v.id })
            is ChatSession -> copy(chats = chats.filterNot { it.id == v.id })
            is MessageNode -> copy(nodes = nodes.filterNot { it.id == v.id })
            is BranchBookmark -> copy(bookmarks = bookmarks.filterNot { it.id == v.id })
            is ConnectionProfile -> copy(profiles = profiles.filterNot { it.id == v.id })
            is PromptPreset -> copy(presets = presets.filterNot { it.id == v.id })
            is Lorebook -> copy(books = books.filterNot { it.id == v.id })
            is RegexScript -> copy(scripts = scripts.filterNot { it.id == v.id })
            is Persona -> copy(personas = personas.filterNot { it.id == v.id })
            is QuickReply -> copy(replies = replies.filterNot { it.id == v.id })
            is ChatVariable ->
                copy(variables = variables.filterNot { it.chatId == v.chatId && it.key == v.key })
            is MemoryEntry -> copy(memories = memories.filterNot { it.id == v.id })
            is ConfigSnapshot -> copy(snapshots = snapshots.filterNot { it.id == v.id })
            else -> error("不支持的记录")
        }

    fun purge(s: ChatSession): Library =
        copy(
            chats = chats.filterNot { it.id == s.id },
            nodes = nodes.filterNot { it.chatId == s.id },
            memories = memories.filterNot { it.chatId == s.id },
            variables = variables.filterNot { it.chatId == s.id },
            bookmarks = bookmarks.filterNot { it.chatId == s.id },
        )

    fun normalized(): Library {
        val ids = cards.mapTo(HashSet(cards.size)) { it.id }
        val sessions =
            if (chats.all { it.characterId in ids }) chats
            else chats.filter { it.characterId in ids }
        val keys = sessions.mapTo(HashSet(sessions.size)) { it.id }
        val keepInspect =
            nodes
                .filter { it.chatId in keys && it.inspectionJson != null }
                .groupBy { it.chatId }
                .values
                .flatMap { list -> list.sortedByDescending { it.updatedAt }.take(5).map { it.id } }
                .toSet()
        val nextNodes =
            if (
                nodes.all {
                    it.chatId in keys && (it.inspectionJson == null || it.id in keepInspect)
                }
            )
                nodes
            else
                nodes
                    .filter { it.chatId in keys }
                    .map { n ->
                        if (n.inspectionJson != null && n.id !in keepInspect)
                            n.copy(inspectionJson = null)
                        else n
                    }
        val nextBookmarks =
            if (bookmarks.all { it.chatId in keys }) bookmarks
            else bookmarks.filter { it.chatId in keys }
        val nextVariables =
            if (variables.all { it.chatId in keys }) variables
            else variables.filter { it.chatId in keys }
        val nextMemories =
            if (memories.all { it.chatId in keys }) memories
            else memories.filter { it.chatId in keys }
        val nextScripts =
            if (scripts.all { it.scopedCharacterId == null || it.scopedCharacterId in ids }) scripts
            else scripts.filter { it.scopedCharacterId == null || it.scopedCharacterId in ids }
        val groupedSnapshots = snapshots.groupBy { it.targetType to it.targetId }
        val nextSnapshots =
            if (groupedSnapshots.values.all { it.size <= 20 }) snapshots
            else
                groupedSnapshots.values.flatMap {
                    it.sortedByDescending { v -> v.createdAt }.take(20)
                }
        val validNodesByChat =
            nextNodes.filter { it.deletedAt == null }.groupBy { it.chatId }
        val repairedSessions =
            sessions.map { chat ->
                val list = validNodesByChat[chat.id].orEmpty()
                if (list.isEmpty()) {
                    if (chat.activeLeafNodeId != null) chat.copy(activeLeafNodeId = null) else chat
                } else if (list.any { it.id == chat.activeLeafNodeId }) {
                    chat
                } else {
                    val parents = list.mapNotNullTo(HashSet()) { it.parentId }
                    val leaf =
                        list.filter { it.id !in parents }
                            .maxWithOrNull(compareBy({ it.updatedAt }, { it.id }))
                            ?.id
                    chat.copy(activeLeafNodeId = leaf)
                }
            }
        val sessionsChanged =
            repairedSessions.size != chats.size ||
                repairedSessions.indices.any { repairedSessions[it] !== chats[it] }
        return if (
            !sessionsChanged &&
                nextNodes === nodes &&
                nextBookmarks === bookmarks &&
                nextVariables === variables &&
                nextMemories === memories &&
                nextScripts === scripts &&
                nextSnapshots === snapshots
        )
            this
        else
            copy(
                chats = repairedSessions,
                nodes = nextNodes,
                bookmarks = nextBookmarks,
                variables = nextVariables,
                memories = nextMemories,
                scripts = nextScripts,
                snapshots = nextSnapshots,
            )
    }
}

data class SafeReadResult(val library: Library, val hadReadErrors: Boolean)

private fun SupportSQLiteDatabase.readTablePayloadsSafe(table: String): Pair<List<String>, Boolean> {
    val fast =
        runCatching {
                query("SELECT payload FROM $table").use { c ->
                    buildList(c.count.coerceAtLeast(0)) {
                        while (c.moveToNext()) add(c.getString(0))
                    }
                }
            }
            .getOrNull()
    if (fast != null) return fast to false

    var hadErrors = false
    val meta = mutableListOf<Pair<Long, Int>>()
    query("SELECT rowid, LENGTH(payload) FROM $table").use { c ->
        while (c.moveToNext()) meta += (c.getLong(0) to c.getInt(1))
    }
    // 250,000 个 Unicode 码点即使全为 4 字节 UTF-8 Emoji 也仅约 1MB，稳妥低于 Android 2MB CursorWindow 硬限制
    val chunkChars = 250_000
    val payloads =
        meta.mapNotNull { (rowId, codePointLen) ->
            val read =
                runCatching {
                    if (codePointLen <= chunkChars) {
                        query("SELECT payload FROM $table WHERE rowid = ?", arrayOf(rowId)).use { c ->
                            if (c.moveToFirst()) c.getString(0) else null
                        }
                    } else {
                        val sb = StringBuilder(codePointLen)
                        var offset = 1 // SQLite SUBSTR 按 1-based Unicode 码点索引
                        while (offset <= codePointLen) {
                            val part =
                                query(
                                        "SELECT SUBSTR(payload, ?, ?) FROM $table WHERE rowid = ?",
                                        arrayOf(offset, chunkChars, rowId),
                                    )
                                    .use { c -> if (c.moveToFirst()) c.getString(0).orEmpty() else "" }
                            if (part.isEmpty()) break
                            sb.append(part)
                            // 必须按 Unicode codePointCount 推进，防止代理对 Emoji（UTF-16 占 2 码元）导致跨块跳字或 JSON 截断
                            val cpAdvance = part.codePointCount(0, part.length).coerceAtLeast(1)
                            offset += cpAdvance
                        }
                        sb.toString()
                    }
                }
            if (read.isFailure) hadErrors = true
            read.getOrNull()
        }
    return payloads to hadErrors
}

private inline fun <reified T> SupportSQLiteDatabase.readTableDecoded(
    table: String
): Pair<List<T>, Boolean> {
    val (payloads, readErr) = readTablePayloadsSafe(table)
    var hadErrors = readErr
    val items =
        payloads.mapNotNull { raw ->
            val decoded = runCatching { decode<T>(raw) }
            if (decoded.isFailure) hadErrors = true
            decoded.getOrNull()
        }
    return items to hadErrors
}

/**
 * 突破 Android SQLite CursorWindow 单行 2MB 硬件上限的安全读库器：
 * 1. 普通表走高速整表 SELECT payload；
 * 2. 一旦命中 SQLiteBlobTooBigException（例如导入了超大重前端酒馆卡、超长正则脚本或大型世界书），
 *    自动切换按 rowid + SUBSTR(..., 250_000) 按 Unicode 码点分块拼接读取，100% 无损恢复（含 Emoji 代理对）；
 * 3. 单条 JSON 反序列化异常记录 hadReadErrors 并容错跳过，且上层不会触发破坏性级联清理，保护用户其余数据安全。
 */
fun BarRouteDatabase.readAllSafeDetailed(): SafeReadResult {
    val db = openHelper.readableDatabase
    var anyError = false
    fun <T> take(pair: Pair<List<T>, Boolean>): List<T> {
        if (pair.second) anyError = true
        return pair.first
    }
    val lib =
        Library(
            cards = take(db.readTableDecoded("characters")),
            collections = take(db.readTableDecoded("character_collections")),
            chats = take(db.readTableDecoded("chats")),
            nodes = take(db.readTableDecoded("message_nodes")),
            bookmarks = take(db.readTableDecoded("branch_bookmarks")),
            profiles = take(db.readTableDecoded("connection_profiles")),
            presets = take(db.readTableDecoded("prompt_presets")),
            books = take(db.readTableDecoded("lorebooks")),
            scripts = take(db.readTableDecoded("regex_scripts")),
            personas = take(db.readTableDecoded("personas")),
            replies = take(db.readTableDecoded("quick_replies")),
            variables = take(db.readTableDecoded("chat_variables")),
            memories = take(db.readTableDecoded("memory_entries")),
            snapshots = take(db.readTableDecoded("config_snapshots")),
        )
    return SafeReadResult(lib, anyError)
}

fun BarRouteDatabase.readAllSafe(): Library = readAllSafeDetailed().library

private fun <T, K, R> sync(
    before: List<T>,
    after: List<T>,
    key: (T) -> K,
    row: (T) -> R,
    remove: (List<R>) -> Unit,
    save: (List<R>) -> Unit,
) {
    if (before === after) return
    val old = before.associateBy(key)
    val current = after.associateBy(key)
    val deleted = old.filterKeys { it !in current }.values
    if (deleted.isNotEmpty()) remove(deleted.map(row))
    val changes = current.filter { (k, v) -> old[k] != v }.values
    if (changes.isNotEmpty()) save(changes.map(row))
}

fun BarDao.persist(before: Library, after: Library) {
    sync(
        before.cards,
        after.cards,
        { it.id },
        { it.row() },
        ::removeCharacterCard,
        ::saveCharacterCard,
    )
    sync(
        before.collections,
        after.collections,
        { it.id },
        { it.row() },
        ::removeCharacterCollection,
        ::saveCharacterCollection,
    )
    sync(before.chats, after.chats, { it.id }, { it.row() }, ::removeChatSession, ::saveChatSession)
    sync(before.nodes, after.nodes, { it.id }, { it.row() }, ::removeMessageNode, ::saveMessageNode)
    sync(
        before.bookmarks,
        after.bookmarks,
        { it.id },
        { it.row() },
        ::removeBranchBookmark,
        ::saveBranchBookmark,
    )
    sync(
        before.profiles,
        after.profiles,
        { it.id },
        { it.row() },
        ::removeConnectionProfile,
        ::saveConnectionProfile,
    )
    sync(
        before.presets,
        after.presets,
        { it.id },
        { it.row() },
        ::removePromptPreset,
        ::savePromptPreset,
    )
    sync(before.books, after.books, { it.id }, { it.row() }, ::removeLorebook, ::saveLorebook)
    sync(
        before.scripts,
        after.scripts,
        { it.id },
        { it.row() },
        ::removeRegexScript,
        ::saveRegexScript,
    )
    sync(before.personas, after.personas, { it.id }, { it.row() }, ::removePersona, ::savePersona)
    sync(
        before.replies,
        after.replies,
        { it.id },
        { it.row() },
        ::removeQuickReply,
        ::saveQuickReply,
    )
    sync(
        before.variables,
        after.variables,
        { it.chatId to it.key },
        { it.row() },
        ::removeChatVariable,
        ::saveChatVariable,
    )
    sync(
        before.memories,
        after.memories,
        { it.id },
        { it.row() },
        ::removeMemoryEntry,
        ::saveMemoryEntry,
    )
    sync(
        before.snapshots,
        after.snapshots,
        { it.id },
        { it.row() },
        ::removeConfigSnapshot,
        ::saveConfigSnapshot,
    )
}
