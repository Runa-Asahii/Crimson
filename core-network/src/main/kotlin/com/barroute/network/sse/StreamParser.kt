package com.barroute.network.sse

import com.barroute.engine.model.safeObj
import com.barroute.network.StreamEvent
import okio.BufferedSource

class ThinkTagStreamParser {
    private var thought = false
    private var pending = ""

    fun feed(chunk: String): List<StreamEvent> = buildList {
        pending += chunk
        while (pending.isNotEmpty()) {
            if (thought) {
                val closeTag = "</think>"
                val idx = pending.indexOf(closeTag, ignoreCase = true)
                val hold =
                    if (idx < 0)
                        (1 until closeTag.length).lastOrNull {
                            pending.endsWith(closeTag.take(it), ignoreCase = true)
                        } ?: 0
                    else 0
                val n = if (idx < 0) pending.length - hold else idx
                if (n > 0) add(StreamEvent.ThinkingDelta(pending.take(n)))
                pending = pending.drop(n)
                if (idx < 0) break
                pending = pending.drop(closeTag.length)
                thought = false
            } else {
                val openTag = "<think>"
                val closeTag = "</think>"
                val openIdx = pending.indexOf(openTag, ignoreCase = true)
                val closeIdx = pending.indexOf(closeTag, ignoreCase = true)
                val hitCloseFirst =
                    closeIdx >= 0 && (openIdx < 0 || closeIdx < openIdx)
                val hitIdx =
                    when {
                        hitCloseFirst -> closeIdx
                        openIdx >= 0 -> openIdx
                        else -> -1
                    }
                val hold =
                    if (hitIdx < 0) {
                        val openHold =
                            (1 until openTag.length).lastOrNull {
                                pending.endsWith(openTag.take(it), ignoreCase = true)
                            } ?: 0
                        val closeHold =
                            (1 until closeTag.length).lastOrNull {
                                pending.endsWith(closeTag.take(it), ignoreCase = true)
                            } ?: 0
                        maxOf(openHold, closeHold)
                    } else 0
                val n = if (hitIdx < 0) pending.length - hold else hitIdx
                if (n > 0) add(StreamEvent.ContentDelta(pending.take(n)))
                pending = pending.drop(n)
                if (hitIdx < 0) break
                if (hitCloseFirst) {
                    // 兼容服务端聊天模板已预填 `<think>` 导致流内只出现闭合 `</think>` 的情况
                    pending = pending.drop(closeTag.length)
                } else {
                    pending = pending.drop(openTag.length)
                    thought = true
                }
            }
        }
    }

    fun finish(): List<StreamEvent> {
        val tail = pending
        pending = ""
        return if (
            tail.isEmpty() || tail.startsWith("<thi", true) || tail.startsWith("</thi", true)
        )
            emptyList()
        else
            listOf(if (thought) StreamEvent.ThinkingDelta(tail) else StreamEvent.ContentDelta(tail))
    }
}

object SseParser {
    private const val MAX_FRAME_CHARS = 8 * 1024 * 1024

    fun frames(source: BufferedSource): Sequence<String> = sequence {
        val data = mutableListOf<String>()
        var dataChars = 0
        while (true) {
            val line = source.readUtf8Line()
            if (line == null || line.isBlank()) {
                if (data.isNotEmpty()) {
                    yield(data.joinToString("\n"))
                    data.clear()
                    dataChars = 0
                }
                if (line == null) break
            } else if (line.startsWith(":")) {
                // SSE 注释/心跳行
                continue
            } else if (line.startsWith("data:")) {
                val raw = line.removePrefix("data:")
                val payload = if (raw.startsWith(' ')) raw.substring(1) else raw
                val trimmed = payload.trim()
                if (
                    data.isNotEmpty() &&
                        (trimmed == "[DONE]" ||
                            trimmed.startsWith("{") ||
                            data.joinToString("\n").safeObj() != null)
                ) {
                    yield(data.joinToString("\n"))
                    data.clear()
                    dataChars = 0
                }
                if (dataChars + payload.length <= MAX_FRAME_CHARS) {
                    data += payload
                    dataChars += payload.length
                }
            } else if (line.trimStart().startsWith("{")) {
                yield(line)
            }
        }
    }
}
