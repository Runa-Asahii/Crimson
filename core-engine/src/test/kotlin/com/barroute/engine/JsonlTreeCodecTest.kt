package com.barroute.engine

import com.barroute.engine.cardio.JsonlTreeCodec
import com.barroute.engine.model.*
import kotlinx.serialization.*
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class JsonlTreeCodecTest {
    @Test
    fun branchRoundTrip() {
        val raw =
            """{"user_name":"U","character_name":"C","chat_metadata":{"x":3}}
{"name":"C","mes":"b","swipes":["a","b","c"],"swipe_id":1}
{"name":"U","is_user":true,"mes":"hello"}
{"name":"C","mes":"d","swipes":["d","e"],"swipe_id":0}"""
        val (c, n) = JsonlTreeCodec.read(raw, "c")
        assertEquals(n[1].id, n[3].parentId)
        assertEquals(6, n.size)
        assertEquals("d", TreeTraversal.latest(n, n[1]).content)
        val out = JsonlTreeCodec.write(c, n, "U", "C")
        val (c2, n2) = JsonlTreeCodec.read(out, "c")
        assertEquals(3, c2.rawMetadata.obj().mapAt("chat_metadata").num("x"))
        assertEquals(n.map { it.content }, n2.map { it.content })
        assertEquals(
            listOf("b", "hello", "d"),
            TreeTraversal.chain(n2, c2.activeLeafNodeId).map { it.content },
        )
        assertEquals(listOf(1, 0, 0), out.trim().lines().drop(1).map { it.obj().num("swipe_id") })
    }

    @Test
    fun headlessJsonlPreservesFirstMessage() {
        val raw = """{"name":"A","mes":"first greeting","is_user":false}
{"name":"U","mes":"hi","is_user":true}"""
        val (chat, nodes) = JsonlTreeCodec.read(raw, "card-1")
        assertEquals(2, nodes.size)
        assertEquals(listOf("first greeting", "hi"), TreeTraversal.chain(nodes, chat.activeLeafNodeId).map { it.content })
    }
}
