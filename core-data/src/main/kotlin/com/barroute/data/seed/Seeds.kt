package com.barroute.data.seed

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import com.barroute.engine.cardio.CardBundle
import com.barroute.engine.model.CharacterCard
import com.barroute.engine.model.CompletionMode
import com.barroute.engine.model.ConnectionProfile
import com.barroute.engine.model.LoreEntry
import com.barroute.engine.model.Lorebook
import com.barroute.engine.model.PromptBlock
import com.barroute.engine.model.PromptBlockMarker
import com.barroute.engine.model.PromptPreset
import com.barroute.engine.model.ProviderType
import com.barroute.engine.model.ProviderType.CLAUDE
import com.barroute.engine.model.ProviderType.GEMINI
import com.barroute.engine.model.ProviderType.KOBOLD_CPP
import com.barroute.engine.model.ProviderType.OLLAMA
import com.barroute.engine.model.ProviderType.OPENAI_COMPAT
import com.barroute.engine.model.RegexScript
import com.barroute.engine.model.newId
import com.barroute.engine.model.now
import java.io.File

object Seeds {
    private fun template(
        name: String,
        url: String,
        type: ProviderType = OPENAI_COMPAT,
        model: String = "",
    ) =
        ConnectionProfile(
            newId(),
            name,
            type,
            url,
            modelId = model,
            completionMode =
                if (type == KOBOLD_CPP) CompletionMode.TEXT_INSTRUCT else CompletionMode.CHAT,
            createdAt = now(),
            updatedAt = now(),
        )

    val templates
        get() =
            listOf(
                template("llama.cpp / Strata", "http://192.168.1.x:8080/v1"),
                template("Ollama", "http://192.168.1.x:11434", OLLAMA),
                template("LM Studio", "http://192.168.1.x:1234/v1"),
                template("KoboldCpp", "http://192.168.1.x:5001", KOBOLD_CPP),
                template("DeepSeek", "https://api.deepseek.com/v1", model = "deepseek-chat"),
                template("OpenRouter", "https://openrouter.ai/api/v1"),
                template("Claude", "https://api.anthropic.com", CLAUDE),
                template("Gemini", "https://generativelanguage.googleapis.com", GEMINI),
            )

    fun preset(novel: Boolean = false): PromptPreset {
        val intro =
            if (novel)
                "请以细腻的中文轻小说笔触写出{{char}}的言行。选一两处与当下情绪有关的气味、光影或触感展开，用短暂停顿和微表情呈现变化。对白自然，避免翻译腔、空泛比喻和重复总结。放缓节奏，为{{user}}留出回应的空间。"
            else
                "你将扮演{{char}}，根据人物性格、已知经历和当前情境自然回应。让动作和具体的环境细节推动剧情，保持时间与空间连续。只描写你所扮演的人物及周围世界，不替{{user}}做决定、说话或描述内心。"
        val spec =
            listOf(
                Triple("main", "主提示词", PromptBlockMarker.MAIN),
                Triple("worldInfoBefore", "世界书 · 角色前", PromptBlockMarker.WORLD_INFO_BEFORE),
                Triple("personaDescription", "我的人设", PromptBlockMarker.PERSONA),
                Triple("charDescription", "角色描述", PromptBlockMarker.CHAR_DESCRIPTION),
                Triple("charPersonality", "性格", PromptBlockMarker.CHAR_PERSONALITY),
                Triple("scenario", "情境", PromptBlockMarker.SCENARIO),
                Triple("worldInfoAfter", "世界书 · 角色后", PromptBlockMarker.WORLD_INFO_AFTER),
                Triple("dialogueExamples", "示例对话", PromptBlockMarker.DIALOGUE_EXAMPLES),
                Triple("chatHistory", "聊天历史", PromptBlockMarker.CHAT_HISTORY),
                Triple("jailbreak", "辅助提示词", PromptBlockMarker.NSFW_AUXILIARY),
                Triple("postHistory", "历史后指令", PromptBlockMarker.POST_HISTORY),
            )
        val blocks =
            spec.mapIndexed { i, (key, name, marker) ->
                PromptBlock(key, name, content = if (i == 0) intro else "", marker = marker)
            }
        return PromptPreset(
            newId(),
            if (novel) "细腻轻小说叙事" else "通用沉浸剧场",
            blocks,
            isDefault = !novel,
            updatedAt = now(),
        )
    }

    fun demo(dir: File): CardBundle {
        val id = newId()
        val cover = File(dir, "characters/$id/avatar.png")
        cover.parentFile!!.mkdirs()
        val bitmap = Bitmap.createBitmap(900, 1200, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(bitmap)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            fun color(hex: String) {
                paint.shader = null
                paint.color = Color.parseColor("#$hex")
            }
            paint.shader =
                LinearGradient(
                    0f,
                    0f,
                    800f,
                    1200f,
                    intArrayOf(0xff100f27.toInt(), 0xff533777.toInt(), 0xffd57282.toInt()),
                    null,
                    Shader.TileMode.CLAMP,
                )
            canvas.drawPaint(paint)
            color("FFDEB8")
            canvas.drawCircle(580f, 420f, 262f, paint)
            color("352347")
            canvas.drawCircle(496f, 360f, 250f, paint)
            color("FFD7A9")
            repeat(34) {
                val x = (it * 83 % 840 + 30).toFloat()
                val y = (it * 197 % 735 + 30).toFloat()
                canvas.drawCircle(x, y, if (it % 3 == 0) 4f else 2f, paint)
            }
            color("19152E")
            repeat(16) {
                val x = it * 62f
                canvas.drawRect(x, 820f - it * 43 % 184, x + 58f, 1200f, paint)
            }
            color("110F22")
            canvas.drawPath(
                Path().apply {
                    moveTo(130f, 1200f)
                    quadTo(155f, 866f, 399f, 804f)
                    lineTo(407f, 687f)
                    cubicTo(198f, 426f, 471f, 228f, 616f, 443f)
                    lineTo(652f, 498f)
                    lineTo(602f, 481f)
                    lineTo(594f, 541f)
                    lineTo(628f, 603f)
                    lineTo(600f, 612f)
                    quadTo(587f, 711f, 523f, 698f)
                    lineTo(520f, 793f)
                    quadTo(738f, 882f, 795f, 1200f)
                    close()
                },
                paint,
            )
            color("F8DACC")
            canvas.drawPath(
                Path().apply {
                    moveTo(369f, 771f)
                    lineTo(503f, 860f)
                    lineTo(531f, 787f)
                    lineTo(579f, 1080f)
                    close()
                },
                paint,
            )
            color("9B78DA")
            canvas.drawPath(
                Path().apply {
                    moveTo(444f, 841f)
                    lineTo(554f, 901f)
                    lineTo(548f, 825f)
                    lineTo(458f, 910f)
                    close()
                },
                paint,
            )
            cover.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        } finally {
            bitmap.recycle()
        }
        val book =
            Lorebook(
                newId(),
                "夜航酒吧",
                entries =
                    listOf(
                        LoreEntry(
                            1,
                            listOf("雨", "伞"),
                            comment = "遗失的雨伞",
                            content = "吧台下放着一把深蓝旧伞，伞柄刻着一行坐标。",
                        ),
                        LoreEntry(
                            2,
                            listOf("唱片", "音乐"),
                            comment = "最后一首歌",
                            content = "每晚打烊前会播放一张没有署名的爵士唱片。",
                        ),
                    ),
                updatedAt = now(),
            )
        val card =
            CharacterCard(
                id,
                name = "凌夜",
                description = "Bar Route 吧台侍者。话不多，却记得每一位客人的故事。",
                personality = "温和、机敏，偶尔说些冷笑话。",
                scenario = "河畔的夜航酒吧，窗外有灯船经过。",
                firstMessage =
                    "[夜航吧台 | 23:47]\n*凌夜递来一条干毛巾。* “雨这么大，{{user}}，要听个关于伞的故事吗？”<options>接过毛巾|问他伞的来历|望向窗外</options>",
                alternateGreetings =
                    listOf(
                        "[唱片架旁 | 01:12]\n*唱针轻轻落下。* “今晚最后一首。你听过这张唱片吗？”<options>靠近听听|点一首歌|说出熟悉的旋律</options>"
                    ),
                greetingTitles = mapOf(0 to "骤雨来客", 1 to "打烊前的爵士"),
                tags = listOf("都市", "演示"),
                creator = "Bar Route",
                avatarPath = cover.path,
                embeddedLorebookId = book.id,
                createdAt = now(),
                updatedAt = now(),
            )
        val script =
            RegexScript(
                newId(),
                "地点与时间",
                """/^\[([^\]|]+)\| ([\d:]+)\]/""",
                """<div style="padding:10px;border:1px solid #8B7CF6;border-radius:12px">⌖ $1　◷ $2</div>""",
                scopedCharacterId = id,
            )
        return CardBundle(card, book, listOf(script))
    }
}
