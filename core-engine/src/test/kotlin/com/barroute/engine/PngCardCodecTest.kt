package com.barroute.engine

import com.barroute.engine.cardio.*
import com.barroute.engine.model.*
import java.awt.image.BufferedImage
import java.io.*
import java.util.Base64
import javax.imageio.ImageIO
import kotlinx.serialization.*
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class PngCardCodecTest {
    val data =
        """{"name":"夜","description":"月","first_mes":"欢迎","alternate_greetings":["早"],"extensions":{"unknown":{"k":[1,2]},"regex_scripts":[{"scriptName":"A","findRegex":"x","replaceString":"y","x":8}]},"character_book":{"entries":[{"id":8,"keys":["吧台"],"content":"酒","x":4}]},"custom":9}"""
            .obj()

    fun png(ver: Int): ByteArray {
        val image = ByteArrayOutputStream()
        ImageIO.write(BufferedImage(3, 3, BufferedImage.TYPE_INT_ARGB), "png", image)
        val out = ByteArrayOutputStream()
        val root =
            if (ver == 1) data
            else
                buildJsonObject {
                    put("spec", "chara_card_v$ver")
                    put("data", data)
                    put("rootExtra", 1)
                }
        DataOutputStream(out).use { stream ->
            stream.write(PngCardCodec.signature)
            for (c in PngCardCodec.chunks(image.toByteArray())) {
                if (c.type == "IEND")
                    PngCardCodec.Chunk(
                            "tEXt",
                            "chara\u0000".toByteArray() +
                                Base64.getEncoder().encode(root.toString().toByteArray()),
                        )
                        .write(stream)
                c.write(stream)
            }
        }
        return out.toByteArray()
    }

    @Test
    fun versionsAndCrc() {
        for (v in 1..3) {
            val input = png(v)
            val b = PngCardCodec.read(input)
            assertEquals(v, b.card.specVersion)
            assertEquals(b.card.embeddedLorebookId, b.book!!.id)
            assertEquals(b.card.id, b.scripts.single().scopedCharacterId)
            val out = PngCardCodec.write(input, b)
            assertEquals(3, ImageIO.read(out.inputStream()).width)
            val chunks = PngCardCodec.chunks(out)
            assertEquals(listOf("chara", "ccv3"), chunks.mapNotNull { it.key })
            for (c in chunks) {
                val crc = java.util.zip.CRC32()
                crc.update(c.type.toByteArray() + c.data)
                assertEquals(crc.value.toInt(), c.crc())
            }
            val read = PngCardCodec.read(out)
            assertEquals(3, read.card.specVersion)
            val again = CardCodec.export(read)
            assertEquals(CardCodec.export(b), again)
            assertEquals(
                data.mapAt("extensions")["unknown"],
                again.mapAt("data").mapAt("extensions")["unknown"],
            )
            assertEquals(8, StCodec.export(read.scripts.single()).num("x"))
            assertEquals(
                4,
                StCodec.export(read.book!!).listAt("entries").single().jsonObject.num("x"),
            )
            if (v > 1) assertEquals(1, again.num("rootExtra"))
            out[out.lastIndex] = 0
            assertTrue(runCatching { PngCardCodec.read(out) }.isFailure)
        }
    }

    @Test
    fun archive() {
        val cover = png(3)
        val first = CharxCodec.read(CharxCodec.write(CardCodec.parse(data), cover))
        val second = CharxCodec.read(CharxCodec.write(first))
        assertEquals("assets/icon/main.png", second.card.avatarPath)
        assertArrayEquals(cover, second.files.getValue("assets/icon/main.png"))
        assertEquals(CardCodec.export(first), CardCodec.export(second))
        assertTrue(runCatching { safeEntry("assets/../x") }.isFailure)
        for (bad in listOf("CON.txt", "extensions/a/nul", "media/foo.", "media/foo ", "media/a*b", "media/x\u0001y")) {
            assertTrue("$bad 应被 safeEntry 拒绝", runCatching { safeEntry(bad) }.isFailure)
        }
        assertEquals("extensions/ok/main.js", safeEntry("extensions/ok/main.js"))
    }

    @Test
    fun stFormats() {
        val p =
            StCodec.preset(
                """{"prompts":[{"identifier":"main","x":9},{"identifier":"scenario"}],"prompt_order":[{"character_id":100001,"order":[{"identifier":"scenario","enabled":false}]}],"temperature":1.3,"z":1}"""
                    .obj()
            )
        assertFalse(p.blocks.first().enabled)
        assertEquals(PromptBlockMarker.SCENARIO, p.blocks.first().marker)
        assertEquals(1.3, p.generationSettings.temperature, 0.001)
        assertEquals(1, StCodec.export(p).num("z"))
        assertEquals(p.blocks, StCodec.preset(StCodec.export(p)).blocks)
        val l =
            StCodec.lore(
                """{"max_recursion_steps":5,"entries":{"7":{"disable":true,"key":["a"],"position":4,"custom":"z"}}}"""
                    .obj()
            )
        assertFalse(l.entries.single().enabled)
        assertEquals(5, l.maxRecursionSteps)
        assertEquals(5, StCodec.export(l).num("max_recursion_steps"))
        assertEquals("z", StCodec.export(l).mapAt("entries").mapAt("7").str("custom"))

        // Float ints, nulls, JsonNull in extensions, and ST prompt_post_processing aliases
        val resilientLore =
            StCodec.lore(
                """{"scan_depth":4.0,"token_budget":null,"entries":{"1":{"uid":7.0,"key":["a"],"content":"c","depth":4.0,"extensions":{"x":null,"k":"v"}}}}"""
                    .obj()
            )
        assertEquals(4, resilientLore.scanDepth)
        assertEquals(7, resilientLore.entries.single().uid)
        assertEquals(4, resilientLore.entries.single().depth)

        val resilientPreset =
            StCodec.preset(
                """{"prompts":[{"identifier":"main","enabled":true},{"identifier":"extra","enabled":true}],"prompt_order":[{"character_id":100001,"order":[{"identifier":"main","enabled":true}]}],"openai_max_tokens":512.0,"prompt_post_processing":"semi-tools"}"""
                    .obj()
            )
        assertEquals(512, resilientPreset.generationSettings.maxResponseTokens)
        assertEquals(PromptPostProcessing.SEMI_STRICT, resilientPreset.generationSettings.postProcessing)
        assertFalse(resilientPreset.blocks.first { it.identifier == "extra" }.enabled)
    }
}
