package com.barroute.engine.cardio

import com.barroute.engine.model.CharacterAsset
import com.barroute.engine.model.CharacterCard
import com.barroute.engine.model.Lorebook
import com.barroute.engine.model.MessageRole
import com.barroute.engine.model.RegexScript
import com.barroute.engine.model.elem
import com.barroute.engine.model.listAt
import com.barroute.engine.model.mapAt
import com.barroute.engine.model.newId
import com.barroute.engine.model.now
import com.barroute.engine.model.num
import com.barroute.engine.model.obj
import com.barroute.engine.model.patch
import com.barroute.engine.model.safeObj
import com.barroute.engine.model.str
import com.barroute.engine.model.strings
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.InputStream
import java.util.Base64
import java.util.zip.CRC32
import java.util.zip.InflaterInputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

data class CardBundle(
    val card: CharacterCard,
    val book: Lorebook? = null,
    val scripts: List<RegexScript> = emptyList(),
    val files: Map<String, ByteArray> = emptyMap(),
)

object CardCodec {
    fun parse(root: JsonObject): CardBundle {
        val ver =
            when (root.str("spec")) {
                "chara_card_v3" -> 3
                "chara_card_v2" -> 2
                else -> 1
            }
        val d =
            if (ver == 1) root
            else (root["data"] as? JsonObject) ?: error("角色卡缺少有效的 data 字段")
        require("name" in d) { "未找到角色名称" }
        val ext = d.mapAt("extensions")
        val dp = ext.mapAt("depth_prompt")
        val dpRoleRaw = dp.str("role").lowercase()
        val dpRole =
            when (dpRoleRaw) {
                "user", "1" -> MessageRole.USER
                "assistant", "2" -> MessageRole.ASSISTANT
                else -> MessageRole.SYSTEM
            }
        val book = (d["character_book"] as? JsonObject)?.let(StCodec::lore)
        val id = newId()
        // 剥离已在独立表持久化且导出时会无损重建的 character_book 与 regex_scripts 重复副本，大幅减小单行体积避免 SQLite 膨胀
        val slimExt = JsonObject(ext.filterKeys { it != "regex_scripts" })
        val slimData =
            JsonObject(
                d.filterKeys { it != "character_book" } +
                    (if (slimExt.isNotEmpty() || "extensions" in d) mapOf("extensions" to slimExt)
                    else emptyMap())
            )
        val slimRoot = if (ver == 1) slimData else root.patch { put("data", slimData) }
        val titles =
            ext.mapAt("bar_route")
                .mapAt("greetingTitles")
                .mapNotNull { (k, v) ->
                    val idx = k.toIntOrNull() ?: return@mapNotNull null
                    val text = (v as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
                    idx to text
                }
                .toMap()
        val card =
            CharacterCard(
                id,
                ver,
                d.str("name"),
                d.str("description"),
                d.str("personality"),
                d.str("scenario"),
                d.str("first_mes"),
                d.strings("alternate_greetings"),
                titles,
                d.str("mes_example"),
                d.str("system_prompt"),
                d.str("post_history_instructions"),
                dp.str("prompt"),
                dp.num("depth", 4),
                dpRole,
                d.str("creator_notes"),
                d.str("creator"),
                d.str("character_version", "1.0"),
                d.strings("tags"),
                d.strings("group_only_greetings"),
                embeddedLorebookId = book?.id,
                rawExtensionsJson = slimRoot.toString(),
                createdAt = now(),
                updatedAt = now(),
            )
        val scripts =
            ext.listAt("regex_scripts").mapIndexedNotNull { i, r ->
                (r as? JsonObject)?.let { StCodec.regex(it, id, i) }
            }
        return CardBundle(card, book, scripts)
    }

    fun export(b: CardBundle, version: Int = 3): JsonObject {
        val c = b.card
        val root = c.rawExtensionsJson.safeObj() ?: JsonObject(emptyMap())
        val old = if (root.str("spec").startsWith("chara_card_v")) root.mapAt("data") else root
        val ext = old.mapAt("extensions")
        val data =
            old.patch {
                put("name", c.name)
                put("description", c.description)
                put("personality", c.personality)
                put("scenario", c.scenario)
                put("first_mes", c.firstMessage)
                put("alternate_greetings", elem(c.alternateGreetings))
                put("mes_example", c.mesExample)
                put("system_prompt", c.systemPrompt)
                put("post_history_instructions", c.postHistoryInstructions)
                put("creator_notes", c.creatorNotes)
                put("creator", c.creator)
                put("character_version", c.characterVersion)
                put("tags", elem(c.tags))
                put("group_only_greetings", elem(c.groupOnlyGreetings))
                b.book?.let { put("character_book", StCodec.export(it, true)) }
                put(
                    "extensions",
                    ext.patch {
                        if (c.greetingTitles.isNotEmpty() || "bar_route" in ext)
                            put(
                                "bar_route",
                                ext.mapAt("bar_route").patch {
                                    put("greetingTitles", elem(c.greetingTitles))
                                },
                            )
                        if (c.depthPrompt.isNotBlank() || "depth_prompt" in ext)
                            put(
                                "depth_prompt",
                                ext.mapAt("depth_prompt").patch {
                                    put("prompt", c.depthPrompt)
                                    put("depth", c.depthPromptDepth)
                                    put("role", c.depthPromptRole.name.lowercase())
                                },
                            )
                        if (b.scripts.isNotEmpty() || "regex_scripts" in ext)
                            put("regex_scripts", JsonArray(b.scripts.map { StCodec.export(it) }))
                    },
                )
            }
        if (version == 1) return data
        return (if (old === root) JsonObject(emptyMap()) else root).patch {
            put("spec", "chara_card_v$version")
            put("spec_version", "$version.0")
            put("data", data)
        }
    }
}

object PngCardCodec {
    val signature = byteArrayOf(-119, 80, 78, 71, 13, 10, 26, 10)
    private const val MAX_INFLATED_TEXT_BYTES = 32 * 1024 * 1024

    private fun inflateBounded(raw: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        InflaterInputStream(raw.inputStream()).use { inf ->
            while (true) {
                val n = inf.read(buf)
                if (n < 0) break
                total += n
                require(total <= MAX_INFLATED_TEXT_BYTES) { "PNG 文本块解压体积超过上限" }
                out.write(buf, 0, n)
            }
        }
        return out.toByteArray()
    }

    data class Chunk(val type: String, val data: ByteArray) {
        fun crc() =
            CRC32()
                .apply {
                    update(type.toByteArray(Charsets.ISO_8859_1))
                    update(data)
                }
                .value
                .toInt()

        val key: String?
            get() =
                if (type == "tEXt" || type == "iTXt" || type == "zTXt")
                    data
                        .indexOf(0)
                        .takeIf { it in 1..79 }
                        ?.let { String(data, 0, it, Charsets.ISO_8859_1) }
                else null

        fun textPayload(): ByteArray? {
            val k = key ?: return null
            if (type == "tEXt") return data.copyOfRange(k.length + 1, data.size)
            if (type == "zTXt") {
                val idx = k.length + 1
                if (idx >= data.size || data[idx].toInt() != 0) return null
                return inflateBounded(data.copyOfRange(idx + 1, data.size))
            }
            if (type == "iTXt") {
                // keyword\0 compressionFlag compressionMethod languageTag\0 translatedKeyword\0 text
                var idx = k.length + 1
                if (idx + 2 > data.size) return null
                val compressed = data[idx].toInt() != 0
                val compressionMethod = data[idx + 1].toInt()
                if (compressed && compressionMethod != 0) return null
                idx += 2
                val langEnd =
                    (idx until data.size).firstOrNull { data[it] == 0.toByte() } ?: return null
                idx = langEnd + 1
                val transEnd =
                    (idx until data.size).firstOrNull { data[it] == 0.toByte() } ?: return null
                idx = transEnd + 1
                if (idx > data.size) return null
                val raw = data.copyOfRange(idx, data.size)
                return if (!compressed) raw else inflateBounded(raw)
            }
            return null
        }

        fun write(out: DataOutputStream) {
            out.writeInt(data.size)
            out.write(type.toByteArray(Charsets.ISO_8859_1))
            out.write(data)
            out.writeInt(crc())
        }
    }

    fun chunks(bytes: ByteArray): List<Chunk> {
        val input = DataInputStream(bytes.inputStream())
        require(ByteArray(8).also(input::readFully).contentEquals(signature))
        val result = mutableListOf<Chunk>()
        do {
            val len = input.readInt()
            require(len in 0..input.available() - 8)
            val c =
                Chunk(
                    String(ByteArray(4).also(input::readFully), Charsets.ISO_8859_1),
                    ByteArray(len).also(input::readFully),
                )
            require(c.crc() == input.readInt()) { "PNG CRC 错误" }
            result += c
        } while (c.type != "IEND")
        return result
    }

    fun read(bytes: ByteArray): CardBundle {
        val all = chunks(bytes)
        for (k in listOf("ccv3", "chara")) {
            for (c in all.filter { it.key.equals(k, ignoreCase = true) }) {
                runCatching {
                        val payload = c.textPayload() ?: return@runCatching null
                        val rawText = String(payload, Charsets.UTF_8).removePrefix("\uFEFF").trim()
                        val obj =
                            if (rawText.startsWith("{")) {
                                rawText.safeObj()
                            } else {
                                runCatching {
                                        String(Base64.getMimeDecoder().decode(payload), Charsets.UTF_8)
                                            .removePrefix("\uFEFF")
                                            .obj()
                                    }
                                    .getOrNull() ?: rawText.safeObj()
                            } ?: return@runCatching null
                        CardCodec.parse(obj)
                    }
                    .getOrNull()
                    ?.let {
                        return it
                    }
            }
        }
        error("PNG 中没有可读取的角色卡")
    }

    fun write(png: ByteArray, b: CardBundle): ByteArray {
        val result = ByteArrayOutputStream()
        DataOutputStream(result).use { out ->
            out.write(signature)
            chunks(png)
                .filterNot { it.key.equals("ccv3", true) || it.key.equals("chara", true) }
                .forEach { c ->
                    if (c.type == "IEND")
                        listOf("chara", "ccv3").forEachIndexed { i, k ->
                            Chunk(
                                    "tEXt",
                                    "$k\u0000".toByteArray(Charsets.ISO_8859_1) +
                                        Base64.getEncoder()
                                            .encode(
                                                CardCodec.export(b, i + 2)
                                                    .toString()
                                                    .toByteArray(Charsets.UTF_8)
                                            ),
                                )
                                .write(out)
                        }
                    c.write(out)
                }
        }
        return result.toByteArray()
    }
}

private val WIN_RESERVED_NAMES = setOf(
    "CON", "PRN", "AUX", "NUL",
    "COM1", "COM2", "COM3", "COM4", "COM5", "COM6", "COM7", "COM8", "COM9",
    "LPT1", "LPT2", "LPT3", "LPT4", "LPT5", "LPT6", "LPT7", "LPT8", "LPT9",
)

fun safeEntry(name: String): String {
    require(
        name.isNotEmpty() &&
            name.length < 1024 &&
            !name.startsWith("/") &&
            ':' !in name &&
            '\\' !in name &&
            name.none { it.code < 0x20 || it.code == 0x7f || it in "*?\"<>|" } &&
            name.split('/').none { seg ->
                seg.isEmpty() ||
                    seg == "." ||
                    seg == ".." ||
                    seg.endsWith('.') ||
                    seg.endsWith(' ') ||
                    seg.substringBefore('.').uppercase() in WIN_RESERVED_NAMES
            }
    ) { "非法归档路径: $name" }
    return name
}

fun unzip(input: InputStream, maxBytes: Long = 96L * 1024 * 1024): Map<String, ByteArray> {
    val files = linkedMapOf<String, ByteArray>()
    var total = 0L
    var entryCount = 0
    ZipInputStream(input).use { z ->
        while (true) {
            val item = z.nextEntry ?: break
            require(++entryCount <= 10_000) { "ZIP 条目数量超过上限" }
            val normalized = item.name.replace('\\', '/').removePrefix("./")
            if (item.isDirectory || normalized.isEmpty() || normalized.startsWith("__MACOSX/")) {
                continue
            }
            val path = safeEntry(normalized)
            require(path !in files) { "ZIP 存在重复条目: $path" }
            val out = ByteArrayOutputStream()
            val buf = ByteArray(8192)
            while (true) {
                val n = z.read(buf)
                if (n < 0) break
                total += n
                require(total <= maxBytes) { "ZIP 解压体积超过上限" }
                out.write(buf, 0, n)
            }
            files[path] = out.toByteArray()
        }
    }
    return files
}

fun ZipOutputStream.entry(name: String, data: ByteArray) {
    putNextEntry(ZipEntry(safeEntry(name)))
    write(data)
    closeEntry()
}

object CharxCodec {
    fun read(bytes: ByteArray): CardBundle {
        val files = unzip(bytes.inputStream())
        val root =
            files["card.json"]?.decodeToString()?.removePrefix("\uFEFF")?.safeObj()
                ?: error("CharX 压缩包缺少有效的 card.json")
        val b = CardCodec.parse(root)
        val refs =
            root
                .mapAt("data")
                .listAt("assets")
                .mapNotNull { it as? JsonObject }
                .associateBy { it.str("uri").substringAfter("://").trimStart('/') }
        val media = files.filterKeys { it.startsWith("assets/") }
        val assets =
            media.keys.map { path ->
                val a = refs[path] ?: JsonObject(emptyMap())
                CharacterAsset(
                    a.str("type", if ("/icon/" in path) "icon" else "x_custom"),
                    a.str("name", File(path).nameWithoutExtension),
                    a.str("ext", File(path).extension),
                    path,
                )
            }
        val mainAvatar =
            assets.firstOrNull { it.type == "icon" && it.name.equals("main", ignoreCase = true) }
                ?: assets.firstOrNull { it.type == "icon" }
        return b.copy(
            card = b.card.copy(assets = assets, avatarPath = mainAvatar?.localPath),
            files = media,
        )
    }

    fun write(b: CardBundle, avatar: ByteArray? = null): ByteArray {
        val root = CardCodec.export(b)
        val d = root.mapAt("data")
        val files = b.files.filterKeys { it != "card.json" }.toMutableMap()
        val assets =
            d.listAt("assets")
                .mapNotNull { it as? JsonObject }
                .filterNot {
                    val u = it.str("uri").lowercase()
                    u.startsWith("embeded://") || u.startsWith("embedded://")
                }
                .toMutableList()
        fun add(path: String, type: String, name: String, ext: String, bytes: ByteArray) {
            val safePath = safeEntry(path)
            files[safePath] = bytes
            if (assets.none { it.str("uri").substringAfter("://").trimStart('/') == safePath }) {
                assets += buildJsonObject {
                    put("type", type)
                    put("name", name)
                    put("ext", ext)
                    put("uri", "embeded://$safePath")
                }
            }
        }
        b.card.assets.forEachIndexed { idx, a ->
            val normLocal = a.localPath.replace('\\', '/')
            val relPart =
                when {
                    "/assets/" in normLocal -> normLocal.substringAfterLast("/assets/")
                    normLocal.startsWith("assets/") -> normLocal.removePrefix("assets/")
                    else -> {
                        val safeType = a.type.replace(Regex("""[^a-zA-Z0-9_-]"""), "_").ifBlank { "x_custom" }
                        val safeName = a.name.replace(Regex("""[^a-zA-Z0-9_-]"""), "_").ifBlank { "asset" }
                        val safeExt = a.ext.replace(Regex("""[^a-zA-Z0-9]"""), "").ifBlank { "png" }
                        "$safeType/${idx}_$safeName.$safeExt"
                    }
                }
            val path = "assets/${relPart.trimStart('/')}"
            val payload =
                b.files[path]
                    ?: File(a.localPath).takeIf { it.isFile }?.let { runCatching { it.readBytes() }.getOrNull() }
                    ?: return@forEachIndexed
            add(path, a.type, a.name, a.ext, payload)
        }
        if (
            avatar != null &&
                b.card.assets.none { it.type == "icon" && it.localPath == b.card.avatarPath }
        ) {
            val path = "assets/icon/main.png"
            assets.removeAll { it.str("uri").substringAfter("://").trimStart('/') == path }
            assets.add(
                0,
                buildJsonObject {
                    put("type", "icon")
                    put("name", "main")
                    put("ext", "png")
                    put("uri", "embeded://$path")
                },
            )
            files[path] = avatar
        }
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            z.entry(
                "card.json",
                root
                    .patch { put("data", d.patch { put("assets", JsonArray(assets)) }) }
                    .toString()
                    .toByteArray(Charsets.UTF_8),
            )
            files.forEach { (path, v) -> z.entry(path, v) }
        }
        return out.toByteArray()
    }
}
