package com.barroute.data.repository

import com.barroute.data.db.Library
import com.barroute.data.prefs.PreferencesState
import com.barroute.data.prefs.migrateIfNeeded
import com.barroute.engine.cardio.entry
import com.barroute.engine.cardio.safeEntry
import com.barroute.engine.extensions.ExtensionManifestParser
import com.barroute.engine.model.decode
import com.barroute.engine.model.encode
import com.barroute.engine.model.newId
import com.barroute.engine.model.now
import com.barroute.engine.model.num
import com.barroute.engine.model.obj
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

private const val MAX_RESTORE_JSON_BYTES = 32L * 1024 * 1024
private const val MAX_RESTORE_ALL_JSON_BYTES = 96L * 1024 * 1024
private const val MAX_RESTORE_TOTAL_BYTES = 512L * 1024 * 1024

private val KNOWN_BACKUP_JSON_TABLES =
    setOf(
        "manifest.json",
        "preferences.json",
        "keys.json",
        "characters.json",
        "character_collections.json",
        "chats.json",
        "message_nodes.json",
        "branch_bookmarks.json",
        "connection_profiles.json",
        "prompt_presets.json",
        "lorebooks.json",
        "regex_scripts.json",
        "personas.json",
        "quick_replies.json",
        "chat_variables.json",
        "memory_entries.json",
        "config_snapshots.json",
    )

private fun Library.remap(map: (String) -> String?) =
    copy(
        cards =
            cards.map {
                it.copy(
                    avatarPath = it.avatarPath?.let(map),
                    chatBackgroundPath = it.chatBackgroundPath?.let(map),
                    assets =
                        it.assets.mapNotNull { a ->
                            map(a.localPath)?.let { p -> a.copy(localPath = p) }
                        },
                )
            },
        personas = personas.map { it.copy(avatarPath = it.avatarPath?.let(map)) },
        nodes = nodes.map { it.copy(imagePaths = it.imagePaths.mapNotNull(map)) },
    )

@Singleton
class BackupRepository @Inject constructor(private val repo: Repository) {
    suspend fun export(output: OutputStream, keys: Boolean) =
        withContext(Dispatchers.IO) {
            val media = linkedMapOf<String, File>()
            val extFiles = linkedMapOf<String, File>()
            val rootCanon = repo.root.canonicalFile
            val rootPath = rootCanon.toPath()
            fun register(path: String): String? {
                val f = File(path).canonicalFile
                if (!f.toPath().startsWith(rootPath) || !f.isFile) return null
                // 复用已登记的同一物理文件
                media.entries.firstOrNull { it.value == f }?.let { return it.key }
                val rel = f.relativeTo(rootCanon).invariantSeparatorsPath
                val stripped = rel.substringAfterLast("/media/").removePrefix("media/")
                var key = when {
                    rel.startsWith("characters/") -> "assets/"+rel.removePrefix("characters/")
                    rel.startsWith("assets/") -> rel
                    rel.startsWith("restored/") && rel.substringAfter('/').substringAfter('/').startsWith("assets/") -> rel.substringAfter('/').substringAfter('/')
                    else -> "media/$stripped"
                }
                var suffix = 1
                while (key in media) {
                    val parent = stripped.substringBeforeLast('/', "")
                    val fileName = stripped.substringAfterLast('/')
                    key =
                        if (parent.isEmpty()) "media/${suffix++}_$fileName"
                        else "media/$parent/${suffix++}_$fileName"
                }
                media[key] = f
                return key
            }
            val prefs = repo.prefs.flow.first()
            val local = repo.current.remap(::register)
            val clean =
                local.copy(
                    profiles =
                        local.profiles.map { p ->
                            p.copy(
                                encryptedApiKey = null,
                                extraHeaders = if (keys) p.extraHeaders else emptyMap(),
                            )
                        }
                )
            // 同步打包已安装的酒馆第三方扩展目录
            val extRoot = File(repo.root, "extensions").canonicalFile
            val bundledExtensions =
                prefs.installedExtensions.map { ext ->
                    val slug = ExtensionManifestParser.sanitizeSlug(ext.id)
                    val dir =
                        if (ext.localDir.isNotBlank()) File(ext.localDir).canonicalFile else null
                    if (
                        dir != null &&
                            dir.isDirectory &&
                            dir.toPath().startsWith(extRoot.toPath()) &&
                            dir.toPath() != extRoot.toPath()
                    ) {
                        dir.walkTopDown().filter { it.isFile }.forEach { file ->
                            val rel = file.relativeTo(dir).invariantSeparatorsPath
                            val zipKey = "extensions/$slug/$rel"
                            if (runCatching { safeEntry(zipKey) }.isSuccess) {
                                extFiles[zipKey] = file
                            }
                        }
                        ext.copy(localDir = "extensions/$slug")
                    } else {
                        ext
                    }
                }
            ZipOutputStream(output.buffered()).use { z ->
                z.entry(
                    "manifest.json",
                    buildJsonObject {
                            put("schema", 1)
                            put("timestamp", now())
                            put("plainKeys", keys)
                        }
                        .toString()
                        .toByteArray(Charsets.UTF_8),
                )
                // 生图配置与 TTS 密钥统一剥离，仅在勾选包含明文密钥时以可移植明文存入 keys.json
                val safePrefs =
                    prefs.copy(
                        syncDeviceId="",syncDeviceName="",syncServerEnabled=false,syncPort=47292,
                        autoCheckAppUpdates=false,ignoredUpdateVersion="",lastUpdateCheckAt=0,lastNotifiedUpdateVersion="",
                        fontPath = prefs.fontPath?.let(::register),
                        globalBgPath = prefs.globalBgPath?.let(::register),
                        imageProfiles =
                            prefs.imageProfiles.map { ip -> ip.copy(encryptedApiKey = null) },
                        ttsConfig = prefs.ttsConfig.copy(encryptedApiKey = null),
                        installedExtensions = bundledExtensions,
                    )
                z.entry("preferences.json", encode(safePrefs).toByteArray(Charsets.UTF_8))
                if (keys) {
                    val plainMap = buildMap<String, String?> {
                        local.profiles.forEach { put(it.id, repo.crypto.decrypt(it.encryptedApiKey)) }
                        prefs.imageProfiles.forEach { ip ->
                            put("img:${ip.id}", repo.crypto.decrypt(ip.encryptedApiKey))
                        }
                        put("tts:openai", repo.crypto.decrypt(prefs.ttsConfig.encryptedApiKey))
                    }
                    z.entry("keys.json", encode(plainMap).toByteArray(Charsets.UTF_8))
                }
                z.entry("characters.json", encode(clean.cards).toByteArray(Charsets.UTF_8))
                z.entry(
                    "character_collections.json",
                    encode(clean.collections).toByteArray(Charsets.UTF_8),
                )
                z.entry("chats.json", encode(clean.chats).toByteArray(Charsets.UTF_8))
                z.entry("message_nodes.json", encode(clean.nodes).toByteArray(Charsets.UTF_8))
                z.entry("branch_bookmarks.json", encode(clean.bookmarks).toByteArray(Charsets.UTF_8))
                z.entry(
                    "connection_profiles.json",
                    encode(clean.profiles).toByteArray(Charsets.UTF_8),
                )
                z.entry("prompt_presets.json", encode(clean.presets).toByteArray(Charsets.UTF_8))
                z.entry("lorebooks.json", encode(clean.books).toByteArray(Charsets.UTF_8))
                z.entry("regex_scripts.json", encode(clean.scripts).toByteArray(Charsets.UTF_8))
                z.entry("personas.json", encode(clean.personas).toByteArray(Charsets.UTF_8))
                z.entry("quick_replies.json", encode(clean.replies).toByteArray(Charsets.UTF_8))
                z.entry("chat_variables.json", encode(clean.variables).toByteArray(Charsets.UTF_8))
                z.entry("memory_entries.json", encode(clean.memories).toByteArray(Charsets.UTF_8))
                z.entry("config_snapshots.json", encode(clean.snapshots).toByteArray(Charsets.UTF_8))
                (media + extFiles).forEach { (name, file) ->
                    z.putNextEntry(ZipEntry(safeEntry(name)))
                    file.inputStream().use { it.copyTo(z) }
                    z.closeEntry()
                }
            }
        }

    suspend fun restore(input: InputStream) =
        withContext(Dispatchers.IO) {
            val folder = File(repo.root, "restored/" + newId()).apply { mkdirs() }
            val folderCanon = folder.canonicalFile.toPath()
            var committed = false
            try {
                val tables = mutableMapOf<String, String>()
                var totalBytes = 0L
                var totalJsonBytes = 0L
                fun copyBounded(src: InputStream, dst: OutputStream, maxSingle: Long): Long {
                    val buf = ByteArray(8192)
                    var written = 0L
                    while (true) {
                        val n = src.read(buf)
                        if (n < 0) break
                        written += n
                        totalBytes += n
                        require(written <= maxSingle && totalBytes <= MAX_RESTORE_TOTAL_BYTES) {
                            "备份文件超出安全体积上限"
                        }
                        dst.write(buf, 0, n)
                    }
                    return written
                }
                fun media(name: String): String {
                    require(name.startsWith("media/") || name.startsWith("assets/"))
                    val f = File(folder, safeEntry(name))
                    require(f.isFile)
                    return f.path
                }
                ZipInputStream(input.buffered()).use { z ->
                    var entries = 0
                    while (true) {
                        val item = z.nextEntry ?: break
                        require(++entries <= 20_000) { "备份条目数过多" }
                        val normalized = item.name.replace('\\', '/').removePrefix("./")
                        if (
                            item.isDirectory ||
                                normalized.isEmpty() ||
                                normalized.startsWith("__MACOSX/")
                        ) {
                            continue
                        }
                        val path = safeEntry(normalized)
                        if (path.startsWith("media/") || path.startsWith("assets/") || path.startsWith("extensions/")) {
                            val f = File(folder, path)
                            require(
                                f.canonicalFile.toPath().startsWith(folderCanon) && !f.exists()
                            ) { "非法备份路径：$path" }
                            f.parentFile?.mkdirs()
                            f.outputStream().use { copyBounded(z, it, MAX_RESTORE_TOTAL_BYTES) }
                        } else if (path in KNOWN_BACKUP_JSON_TABLES) {
                            require(path !in tables) { "备份包含重复数据表：$path" }
                            val out = ByteArrayOutputStream()
                            totalJsonBytes += copyBounded(z, out, MAX_RESTORE_JSON_BYTES)
                            require(totalJsonBytes <= MAX_RESTORE_ALL_JSON_BYTES) {
                                "备份 JSON 元数据体积超过上限"
                            }
                            tables[path] = out.toString(Charsets.UTF_8.name())
                        }
                    }
                }
                require(tables.getValue("manifest.json").obj().num("schema") == 1)
                val keys = decode<Map<String, String?>>(tables["keys.json"] ?: "{}")
                val prefs = decode<PreferencesState>(tables.getValue("preferences.json")).migrateIfNeeded()
                val font = prefs.fontPath?.let(::media)
                val globalBg = prefs.globalBgPath?.let(::media)
                val restoredImageProfiles =
                    prefs.imageProfiles.map { ip ->
                        ip.copy(encryptedApiKey = repo.crypto.encrypt(keys["img:${ip.id}"]))
                    }
                val restoredTts =
                    prefs.ttsConfig.copy(encryptedApiKey = repo.crypto.encrypt(keys["tts:openai"]))
                // 先校验并反序列化全部业务表与预设完整性，绝不在校验通过前删除现有第三方扩展目录
                val restored =
                    Library(
                            cards = decode(tables.getValue("characters.json")),
                            collections = decode(tables.getValue("character_collections.json")),
                            chats = decode(tables.getValue("chats.json")),
                            nodes = decode(tables.getValue("message_nodes.json")),
                            bookmarks = decode(tables.getValue("branch_bookmarks.json")),
                            profiles = decode(tables.getValue("connection_profiles.json")),
                            presets = decode(tables.getValue("prompt_presets.json")),
                            books = decode(tables.getValue("lorebooks.json")),
                            scripts = decode(tables.getValue("regex_scripts.json")),
                            personas = decode(tables.getValue("personas.json")),
                            replies = decode(tables.getValue("quick_replies.json")),
                            variables = decode(tables.getValue("chat_variables.json")),
                            memories = decode(tables.getValue("memory_entries.json")),
                            snapshots = decode(tables.getValue("config_snapshots.json")),
                        )
                        .remap(::media)
                require(
                    restored.presets.isNotEmpty() &&
                        restored.normalized().nodes.size == restored.nodes.size
                )
                // 校验全部通过后，再对第三方扩展目录执行带回滚保护的原子替换
                val extRoot = File(repo.root, "extensions").apply { mkdirs() }
                val extRootCanon = extRoot.canonicalFile.toPath()
                val rollbackBackups = linkedMapOf<File, File>()
                val movedNewDirs = mutableListOf<File>()
                try {
                    val restoredExtensions =
                        prefs.installedExtensions.map { ext ->
                            if (ext.localDir.startsWith("extensions/")) {
                                val slug = ExtensionManifestParser.sanitizeSlug(ext.id)
                                val srcDir = File(folder, safeEntry(ext.localDir))
                                val dstDir = File(extRoot, slug)
                                if (
                                    srcDir.isDirectory &&
                                        dstDir.canonicalFile.toPath().parent == extRootCanon
                                ) {
                                    if (dstDir.exists() && dstDir !in rollbackBackups) {
                                        val bak = File(extRoot, ".bak_${slug}_${newId()}")
                                        check(dstDir.renameTo(bak)) { "无法暂存旧扩展目录：$slug" }
                                        rollbackBackups[dstDir] = bak
                                    }
                                    movedNewDirs += dstDir
                                    if (!srcDir.renameTo(dstDir)) {
                                        srcDir.copyRecursively(dstDir, overwrite = true)
                                    }
                                    ext.copy(localDir = dstDir.path)
                                } else if (dstDir.canonicalFile.toPath().parent == extRootCanon) {
                                    // 空扩展目录（ZIP 内无文件条目）也需落地目录并转为绝对路径
                                    dstDir.mkdirs()
                                    ext.copy(localDir = dstDir.path)
                                } else ext
                            } else ext
                        }
                    val hasKeysFile = "keys.json" in tables
                    repo.update {
                        restored.copy(
                            profiles =
                                restored.profiles.map {
                                    it.copy(
                                        encryptedApiKey = repo.crypto.encrypt(keys[it.id]),
                                        extraHeaders = if (hasKeysFile) it.extraHeaders else emptyMap(),
                                    )
                                }
                        )
                    }
                    repo.prefs.change {
                        prefs.copy(
                            syncDeviceId = it.syncDeviceId,
                            syncDeviceName = it.syncDeviceName,
                            syncServerEnabled = it.syncServerEnabled,
                            syncPort = it.syncPort,
                            ready = it.ready,
                            notificationAsked = it.notificationAsked,
                            autoCheckAppUpdates = it.autoCheckAppUpdates,
                            ignoredUpdateVersion = it.ignoredUpdateVersion,
                            lastUpdateCheckAt = it.lastUpdateCheckAt,
                            lastNotifiedUpdateVersion = it.lastNotifiedUpdateVersion,
                            fontPath = font,
                            globalBgPath = globalBg,
                            imageProfiles = restoredImageProfiles,
                            ttsConfig = restoredTts,
                            installedExtensions = restoredExtensions,
                        )
                    }
                    committed = true
                    rollbackBackups.values.forEach { it.deleteRecursively() }
                } catch (e: Throwable) {
                    if (!committed) {
                        movedNewDirs.forEach { it.deleteRecursively() }
                        rollbackBackups.forEach { (orig, bak) ->
                            if (bak.exists()) bak.renameTo(orig)
                        }
                    }
                    throw e
                }
            } catch (e: Throwable) {
                if (!committed) folder.deleteRecursively()
                throw e
            }
        }
}
