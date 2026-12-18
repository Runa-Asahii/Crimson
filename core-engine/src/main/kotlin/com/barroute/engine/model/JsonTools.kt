package com.barroute.engine.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject

private val upperRe = Regex("[A-Z]")

val json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    coerceInputValues = true
}

fun String.obj(): JsonObject = json.parseToJsonElement(this).jsonObject

fun String.safeObj(): JsonObject? = runCatching { json.parseToJsonElement(this).jsonObject }.getOrNull()

fun JsonObject.str(k: String, fallback: String = ""): String =
    (get(k) as? JsonPrimitive)?.contentOrNull ?: fallback

fun JsonObject.num(k: String, fallback: Int = 0): Int {
    val raw = str(k).trim()
    return raw.toIntOrNull()
        ?: raw.toDoubleOrNull()?.takeIf { it.isFinite() }?.toInt()
        ?: fallback
}

fun JsonObject.lng(k: String, fallback: Long = 0L): Long {
    val raw = str(k).trim()
    return raw.toLongOrNull()
        ?: raw.toDoubleOrNull()?.takeIf { it.isFinite() }?.toLong()
        ?: fallback
}

fun JsonObject.dbl(k: String, fallback: Double = 0.0): Double =
    str(k).trim().toDoubleOrNull()?.takeIf { it.isFinite() } ?: fallback

fun JsonObject.bool(k: String, fallback: Boolean = false): Boolean =
    when (str(k).trim().lowercase()) {
        "true", "1" -> true
        "false", "0" -> false
        else -> fallback
    }

fun JsonObject.mapAt(k: String): JsonObject = get(k) as? JsonObject ?: JsonObject(emptyMap())

fun JsonObject.listAt(k: String) = (get(k) as? JsonArray)?.toList().orEmpty()

fun JsonObject.strings(k: String): List<String> =
    listAt(k).mapNotNull { (it as? JsonPrimitive)?.contentOrNull }

fun JsonObject.patch(block: JsonObjectBuilder.() -> Unit): JsonObject =
    JsonObject(this + buildJsonObject(block))

inline fun <reified T> encode(v: T): String = json.encodeToString(v)

inline fun <reified T> decode(s: String): T = json.decodeFromString(s)

inline fun <reified T> elem(v: T) = json.encodeToJsonElement(v)

fun String.snake(): String = replace(upperRe) { "_" + it.value.lowercase() }

@Serializable data class MemoryEntry(val id: String, val chatId: String, val text: String)

@Serializable data class CharacterCollection(val id: String, val name: String, val sortOrder: Int)

@Serializable data class ChatVariable(val chatId: String, val key: String, val value: String)

object TreeTraversal {
    fun chain(nodes: List<MessageNode>, leaf: String?): List<MessageNode> {
        val byId = nodes.associateBy { it.id }.toMutableMap()
        val result = mutableListOf<MessageNode>()
        var id = leaf
        while (id != null) {
            val node = byId.remove(id) ?: break
            if (node.deletedAt == null) result += node
            id = node.parentId
        }
        return result.asReversed()
    }

    fun siblings(nodes: List<MessageNode>, node: MessageNode) =
        nodes
            .filter {
                it.chatId == node.chatId && it.parentId == node.parentId && it.deletedAt == null
            }
            .sortedBy { it.siblingOrder }

    fun latest(nodes: List<MessageNode>, root: MessageNode): MessageNode {
        val children =
            nodes
                .filter { it.deletedAt == null && it.chatId == root.chatId }
                .groupBy { it.parentId }
        val stack = mutableListOf(root)
        val seen = mutableSetOf<String>()
        var best: MessageNode? = null
        while (stack.isNotEmpty()) {
            val n = stack.removeAt(stack.lastIndex)
            if (!seen.add(n.id)) continue
            val next = children[n.id].orEmpty()
            if (next.isEmpty() && (best == null || n.updatedAt > best.updatedAt)) best = n
            stack.addAll(next)
        }
        return best ?: root
    }
}
