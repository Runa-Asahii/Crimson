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
    private const val MAX_LINE_BYTES = 1024 * 1024L
    private const val MAX_STREAM_BYTES = 32 * 1024 * 1024L

    private fun readBoundedLine(source: BufferedSource, remaining: Long): Pair<String?, Long> {
        if (source.exhausted()) return null to 0L
        val cap = minOf(MAX_LINE_BYTES, remaining)
        val nl = source.indexOf('\n'.code.toByte(), 0L, cap + 1L)
        if (nl >= 0L) {
            val raw = source.readUtf8(nl)
            source.skip(1L) // skip '\n'
            val clean = if (raw.endsWith('\r')) raw.substring(0, raw.length - 1) else raw
            return clean to (nl + 1L)
        }
        if (source.buffer.size <= cap && source.request(cap + 1L).not()) {
            val size = source.buffer.size
            val raw = source.readUtf8(size)
            val clean = if (raw.endsWith('\r')) raw.substring(0, raw.length - 1) else raw
            return clean to size
        }
        throw IllegalArgumentException("SSE 单行或流体积超出安全上限")
    }

    fun frames(source: BufferedSource): Sequence<String> = sequence {
        val data = mutableListOf<String>()
        var dataChars = 0
        var totalBytes = 0L
        var braceDepth = 0
        var inString = false
        var escaped = false
        fun resetFrame() {
            data.clear()
            dataChars = 0
            braceDepth = 0
            inString = false
            escaped = false
        }
        fun advanceJsonDepth(s: String) {
            for (ch in s) {
                if (escaped) { escaped = false; continue }
                if (inString) {
                    if (ch == '\\') escaped = true
                    else if (ch == '"') inString = false
                } else {
                    when (ch) {
                        '"' -> inString = true
                        '{', '[' -> braceDepth++
                        '}', ']' -> if (braceDepth > 0) braceDepth--
                    }
                }
            }
        }
        while (true) {
            if (source.exhausted()) {
                if (data.isNotEmpty()) {
                    yield(data.joinToString("\n"))
                    resetFrame()
                }
                break
            }
            val remaining = MAX_STREAM_BYTES - totalBytes
            if (remaining <= 0L) throw IllegalArgumentException("SSE 流体积超出 32MB 安全上限")
            val (line, consumed) = readBoundedLine(source, remaining)
            totalBytes += consumed
            if (line == null || line.isBlank()) {
                if (data.isNotEmpty() && braceDepth == 0) {
                    yield(data.joinToString("\n"))
                    resetFrame()
                }
                if (line == null) {
                    if (data.isNotEmpty()) {
                        yield(data.joinToString("\n"))
                        resetFrame()
                    }
                    break
                }
            } else if (line.startsWith(":")) {
                // SSE 注释/心跳行
                continue
            } else if (line.startsWith("data:")) {
                val raw = line.removePrefix("data:")
                val payload = if (raw.startsWith(' ')) raw.substring(1) else raw
                val trimmed = payload.trim()
                if (
                    data.isNotEmpty() &&
                        (trimmed == "[DONE]" || (trimmed.startsWith("{") && braceDepth == 0))
                ) {
                    yield(data.joinToString("\n"))
                    resetFrame()
                }
                if (trimmed == "[DONE]") {
                    yield("[DONE]")
                    continue
                }
                if (dataChars + payload.length <= MAX_FRAME_CHARS) {
                    data += payload
                    dataChars += payload.length
                    advanceJsonDepth(payload)
                }
            } else if ((data.isNotEmpty() && braceDepth > 0) || line.trimStart().startsWith("{")) {
                // 兼容代理忽略 stream=true 直接返回多行美化 JSON 的情况
                if (data.isNotEmpty() && braceDepth == 0) {
                    yield(data.joinToString("\n"))
                    resetFrame()
                }
                if (dataChars + line.length <= MAX_FRAME_CHARS) {
                    data += line
                    dataChars += line.length
                    advanceJsonDepth(line)
                    if (braceDepth == 0) {
                        yield(data.joinToString("\n"))
                        resetFrame()
                    }
                }
            }
        }
    }
}
