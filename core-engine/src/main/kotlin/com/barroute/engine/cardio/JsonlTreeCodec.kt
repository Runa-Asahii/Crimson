package com.barroute.engine.cardio

import com.barroute.engine.model.ChatSession
import com.barroute.engine.model.MessageNode
import com.barroute.engine.model.MessageRole
import com.barroute.engine.model.TreeTraversal
import com.barroute.engine.model.bool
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
import com.barroute.engine.tokenizer.TokenEstimator
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.put

object JsonlTreeCodec {
    fun read(text: String, characterId: String): Pair<ChatSession, List<MessageNode>> {
        val rows =
            text
                .removePrefix("\uFEFF")
                .lineSequence()
                .filter { it.isNotBlank() }
                .map { it.obj() }
                .iterator()
        require(rows.hasNext()) { "JSONL 文件为空" }
        val first = rows.next()
        val headless = "mes" in first
        val meta = if (headless) JsonObject(emptyMap()) else first
        val messageRows = sequence {
            if (headless) yield(first)
            while (rows.hasNext()) yield(rows.next())
        }
        val id = newId()
        val nodes = mutableListOf<MessageNode>()
        var leaf: String? = null
        for (row in messageRows) {
            val swipes = row.strings("swipes").ifEmpty { listOf(row.str("mes")) }
            val active = row.num("swipe_id").coerceIn(swipes.indices)
            val swipeInfo = row.listAt("swipe_info")
            val topReasoning = row.mapAt("extra").str("reasoning").ifEmpty { null }
            val role =
                when {
                    row.bool("is_system") -> MessageRole.SYSTEM
                    row.bool("is_user") -> MessageRole.USER
                    else -> MessageRole.ASSISTANT
                }
            val stamp = now()
            val siblings =
                swipes.mapIndexed { i, msg ->
                    val perSwipeReasoning =
                        (swipeInfo.getOrNull(i) as? JsonObject)
                            ?.mapAt("extra")
                            ?.str("reasoning")
                            ?.ifEmpty { null }
                            ?: if (i == active) topReasoning else null
                    MessageNode(
                        newId(),
                        id,
                        leaf,
                        i,
                        role,
                        row.str("name"),
                        content = msg,
                        reasoningContent = perSwipeReasoning,
                        rawLine = if (i == active) row.toString() else "{}",
                        tokenCount = TokenEstimator.estimate(msg),
                        createdAt = row.str("send_date").toLongOrNull() ?: now(),
                        updatedAt = stamp + if (i == active) 1 else 0,
                    )
                }
            nodes += siblings
            leaf = siblings[active].id
        }
        return ChatSession(
            id,
            characterId,
            rawMetadata = meta.toString(),
            title = meta.str("character_name", "导入存档"),
            activeLeafNodeId = leaf,
            createdAt = now(),
            updatedAt = now(),
        ) to nodes
    }

    fun write(
        chat: ChatSession,
        nodes: List<MessageNode>,
        user: String,
        character: String,
    ): String = buildString {
        val meta = chat.rawMetadata.safeObj() ?: JsonObject(emptyMap())
        appendLine(
            meta.patch {
                put("user_name", user)
                put("character_name", character)
                if ("create_date" !in meta) put("create_date", chat.createdAt)
                put("chat_metadata", meta.mapAt("chat_metadata"))
            }
        )
        val chatNodes = nodes.filter { it.chatId == chat.id && it.deletedAt == null }
        val groups = chatNodes.groupBy { it.parentId }
        TreeTraversal.chain(chatNodes, chat.activeLeafNodeId).forEach { n ->
            val siblings = groups[n.parentId].orEmpty().sortedBy { it.siblingOrder }
            val old =
                (if (n.rawLine == "{}") siblings.firstOrNull { it.rawLine != "{}" }?.rawLine ?: "{}"
                    else n.rawLine)
                    .safeObj() ?: JsonObject(emptyMap())
            val oldExtra = old.mapAt("extra")
            val newExtra =
                if (n.reasoningContent != null) {
                    oldExtra.patch { put("reasoning", n.reasoningContent) }
                } else if ("reasoning" in oldExtra) {
                    JsonObject(oldExtra.filterKeys { it != "reasoning" })
                } else {
                    oldExtra
                }
            val oldSwipeInfo = old.listAt("swipe_info")
            val hasSwipeReasoning = siblings.any { !it.reasoningContent.isNullOrEmpty() }
            appendLine(
                old.patch {
                    put("name", n.speakerName)
                    put("is_user", n.role == MessageRole.USER)
                    put("is_system", n.role == MessageRole.SYSTEM)
                    put("mes", n.content)
                    put("swipes", elem(siblings.map { it.content }))
                    put("swipe_id", siblings.indexOf(n).coerceAtLeast(0))
                    if ("send_date" !in old) put("send_date", n.createdAt)
                    if (newExtra.isNotEmpty() || "extra" in old) put("extra", newExtra)
                    if (hasSwipeReasoning) {
                        put(
                            "swipe_info",
                            JsonArray(
                                siblings.mapIndexed { idx, s ->
                                    val base =
                                        (oldSwipeInfo.getOrNull(idx) as? JsonObject)
                                            ?: JsonObject(emptyMap())
                                    val baseExtra = base.mapAt("extra")
                                    val nextExtra =
                                        if (s.reasoningContent != null) {
                                            baseExtra.patch { put("reasoning", s.reasoningContent) }
                                        } else {
                                            JsonObject(baseExtra.filterKeys { it != "reasoning" })
                                        }
                                    base.patch { put("extra", nextExtra) }
                                }
                            ),
                        )
                    }
                }
            )
        }
    }
}
