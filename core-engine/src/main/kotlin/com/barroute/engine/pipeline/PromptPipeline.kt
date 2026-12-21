package com.barroute.engine.pipeline

import com.barroute.engine.extensions.VectorMemoryEngine
import com.barroute.engine.lorebook.LorebookEngine
import com.barroute.engine.macro.MacroEngine
import com.barroute.engine.model.CharacterCard
import com.barroute.engine.model.ChatSession
import com.barroute.engine.model.CompletionMode
import com.barroute.engine.model.ConnectionProfile
import com.barroute.engine.model.ExtensionPromptInjection
import com.barroute.engine.model.GenerationSettings
import com.barroute.engine.model.InjectionPosition
import com.barroute.engine.model.LorePosition
import com.barroute.engine.model.Lorebook
import com.barroute.engine.model.MessageNode
import com.barroute.engine.model.MessageRole
import com.barroute.engine.model.MessageRole.ASSISTANT
import com.barroute.engine.model.MessageRole.SYSTEM
import com.barroute.engine.model.MessageRole.USER
import com.barroute.engine.model.Persona
import com.barroute.engine.model.PromptBlockMarker.CHAT_HISTORY
import com.barroute.engine.model.PromptBlockMarker.CHAR_DESCRIPTION
import com.barroute.engine.model.PromptBlockMarker.CHAR_PERSONALITY
import com.barroute.engine.model.PromptBlockMarker.DIALOGUE_EXAMPLES
import com.barroute.engine.model.PromptBlockMarker.MAIN
import com.barroute.engine.model.PromptBlockMarker.PERSONA
import com.barroute.engine.model.PromptBlockMarker.POST_HISTORY
import com.barroute.engine.model.PromptBlockMarker.SCENARIO
import com.barroute.engine.model.PromptBlockMarker.WORLD_INFO_AFTER
import com.barroute.engine.model.PromptBlockMarker.WORLD_INFO_BEFORE
import com.barroute.engine.model.PromptPostProcessing
import com.barroute.engine.model.PromptPreset
import com.barroute.engine.model.ProviderType
import com.barroute.engine.model.RegexPlacement
import com.barroute.engine.model.RegexScript
import com.barroute.engine.model.SummarizeConfig
import com.barroute.engine.model.VectorStorageConfig
import com.barroute.engine.regex.RegexEngine
import com.barroute.engine.tokenizer.TokenEstimator
import kotlinx.serialization.Serializable

data class PromptAssemblyInput(
    val character: CharacterCard,
    val persona: Persona,
    val preset: PromptPreset,
    val chat: ChatSession,
    val activeMessageChain: List<MessageNode>,
    val lorebooks: List<Lorebook>,
    val regexScripts: List<RegexScript>,
    val variables: Map<String, String>,
    val connectionProfile: ConnectionProfile,
    val generationSettings: GenerationSettings = preset.generationSettings,
    val memories: List<String> = emptyList(),
    val autoOptionsEnabled: Boolean? = null,
    val autoOptionsCount: Int = 3,
    val autoOptionsStyle: String = "balanced",
    val autoOptionsCustomPrompt: String = "",
    val autoOptionsMaxChars: Int = 14,
    val autoOptionsDirectiveIds: List<String> = emptyList(),
    val quickReplies: List<com.barroute.engine.model.QuickReply> = emptyList(),
    val extraPresets: List<PromptPreset> = emptyList(),
    val summarizeConfig: SummarizeConfig = SummarizeConfig(enabled = false),
    val vectorConfig: VectorStorageConfig = VectorStorageConfig(enabled = false),
    val extensionInjections: List<ExtensionPromptInjection> = emptyList(),
)

@Serializable
data class LlmMessage(
    val role: MessageRole,
    val content: String,
    val name: String = "",
    val imagePaths: List<String> = emptyList(),
)

@Serializable
data class InspectionBlock(
    val source: String,
    val message: LlmMessage,
    val tokens: Int,
    val cropped: Boolean = false,
)

@Serializable
data class PromptInspectionSnapshot(
    val blocks: List<InspectionBlock>,
    val messages: List<LlmMessage>,
    val rawTextPrompt: String? = null,
    val payload: String? = null,
)

data class AssembledPrompt(
    val messages: List<LlmMessage>,
    val rawTextPrompt: String?,
    val inspection: PromptInspectionSnapshot,
    val updatedVariables: Map<String, String>,
    val loreState: Map<String, Int> = emptyMap(),
)

object PromptPipeline {
    val templates = listOf("chatml", "llama-3", "mistral", "alpaca", "gemma", "raw")

    fun render(ms: List<LlmMessage>, template: String, prefill: String = ""): String {
        val formatted =
            ms.joinToString("") { m ->
                val role = m.role.name.lowercase()
                val s = m.content
                when (template.lowercase()) {
                    "llama-3" -> "<|start_header_id|>$role<|end_header_id|>\n\n$s<|eot_id|>"
                    "mistral" -> if (m.role == ASSISTANT) " $s</s>" else "[INST] $s [/INST]"
                    "gemma" ->
                        "<start_of_turn>${if (m.role == ASSISTANT) "model" else "user"}\n$s<end_of_turn>\n"
                    "alpaca" ->
                        "### ${if (m.role == ASSISTANT) "Response" else "Instruction"}:\n$s\n\n"
                    "raw" -> "$s\n"
                    else -> "<|im_start|>$role\n$s<|im_end|>\n"
                }
            }
        return when (template.lowercase()) {
            "llama-3" ->
                "<|begin_of_text|>$formatted<|start_header_id|>assistant<|end_header_id|>\n\n"
            "mistral" -> "<s>$formatted "
            "gemma" -> "<bos>$formatted<start_of_turn>model\n"
            "alpaca" -> "${formatted}### Response:\n"
            "raw" -> formatted
            else -> "$formatted<|im_start|>assistant\n"
        } + prefill
    }

    fun post(ms: List<LlmMessage>, mode: PromptPostProcessing): List<LlmMessage> {
        if (ms.isEmpty() || mode == PromptPostProcessing.NONE) return ms
        if (mode == PromptPostProcessing.SINGLE_USER) {
            return listOf(
                LlmMessage(
                    role = USER,
                    content =
                        ms.joinToString("\n\n") {
                            "[${it.name.ifBlank { it.role.name }}]: ${it.content}"
                        },
                    imagePaths = ms.flatMap { it.imagePaths },
                )
            )
        }
        val out = mutableListOf<LlmMessage>()
        val normalize = mode != PromptPostProcessing.MERGE_CONSECUTIVE
        var started = false
        for (m in ms) {
            val role = if (normalize && started && m.role == SYSTEM) USER else m.role
            if (!started && role == ASSISTANT && mode == PromptPostProcessing.STRICT) {
                out += LlmMessage(USER, "[Start a new roleplay]")
            }
            if (role != SYSTEM) started = true
            val prev = out.lastOrNull()
            if (prev != null && prev.role == role) {
                out[out.lastIndex] =
                    prev.copy(
                        content = prev.content + "\n\n" + m.content,
                        imagePaths = prev.imagePaths + m.imagePaths,
                    )
            } else {
                out += m.copy(role = role)
            }
        }
        return out
    }

    private data class Piece(
        val source: String,
        val msg: LlmMessage,
        val placement: RegexPlacement? = null,
        val depth: Int = 0,
        val history: Boolean = false,
    )

    private val thinkBlockRe = Regex("""(?is)<think\b[^>]*>.*?</think\s*>""")
    private fun cleanContent(raw: String): String = RegexEngine.splitOptions(raw.replace(thinkBlockRe, "")).first

    fun macros(i: PromptAssemblyInput): MacroEngine {
        val c = i.character
        val h = i.activeMessageChain.filterNot { it.isHidden || it.deletedAt != null }
        return MacroEngine(
            mapOf(
                "char" to c.name,
                "user" to i.persona.name,
                "persona" to i.persona.description,
                "description" to c.description,
                "personality" to c.personality,
                "scenario" to c.scenario,
                "original" to "",
                "lastMessage" to h.lastOrNull()?.let { cleanContent(it.content) }.orEmpty(),
                "lastUserMessage" to
                    h.lastOrNull { it.role == USER }?.let { cleanContent(it.content) }.orEmpty(),
                "lastCharMessage" to
                    h.lastOrNull { it.role == ASSISTANT }?.let { cleanContent(it.content) }.orEmpty(),
            ),
            i.variables,
        )
    }

    fun assemble(i: PromptAssemblyInput): AssembledPrompt {
        val c = i.character
        val chat = i.chat
        val g = i.generationSettings
        val h = i.activeMessageChain.filterNot { it.isHidden || it.deletedAt != null }
        val turn = h.count { it.role == USER }
        fun static(s: String) =
            s.replace("{{char}}", c.name, ignoreCase = true)
                .replace("{{user}}", i.persona.name, ignoreCase = true)
        val ids =
            (c.linkedLorebookIds + chat.linkedLorebookIds + listOfNotNull(c.embeddedLorebookId))
                .toSet()
        val lore =
            LorebookEngine.scan(
                i.lorebooks.filter { it.isGlobal || it.id in ids },
                h.map { static(cleanContent(it.content)) },
                turn,
                chat.loreState,
                static(listOf(c.description, c.personality, c.scenario).joinToString("\n")),
            )
        val pieces = mutableListOf<Piece>()
        val inserts = mutableMapOf<Int, MutableList<Piece>>()
        fun at(d: Int, p: Piece) {
            inserts.getOrPut(d.coerceIn(0, h.size)) { mutableListOf() } += p
        }
        fun lorePieces(pos: LorePosition) =
            lore.hits
                .filter { it.position == pos }
                .map { e ->
                    Piece(
                        "世界书 · " + e.comment.ifBlank { e.uid.toString() },
                        LlmMessage(e.role, e.content),
                        RegexPlacement.WORLD_INFO,
                        if (pos == LorePosition.AT_DEPTH) e.depth else 0,
                    )
                }
        val postCharExtensions = mutableListOf<Piece>()
        // 第三方扩展 setExtensionPrompt 注入
        i.extensionInjections.filter { it.value.isNotBlank() }.forEach { inj ->
            val p = Piece("扩展注入 · ${inj.key}", LlmMessage(inj.role, inj.value))
            when (inj.position) {
                2 -> pieces += p
                0 -> postCharExtensions += p
                else -> at(inj.depth, p)
            }
        }
        // 内置扩展：剧情总结 (Summarize)
        if (i.summarizeConfig.enabled && chat.summaryText.isNotBlank()) {
            val formatted =
                i.summarizeConfig.injectionTemplate
                    .replace("{{summary}}", chat.summaryText, ignoreCase = true)
            val p = Piece("剧情总结", LlmMessage(i.summarizeConfig.role, formatted))
            when (i.summarizeConfig.position) {
                2 -> pieces += p
                0 -> postCharExtensions += p
                else -> at(i.summarizeConfig.depth, p)
            }
        }
        // 内置扩展：向量存储 RAG 长期记忆召回 (Vector Storage)
        if (i.vectorConfig.enabled) {
            val query =
                h.takeLast(i.vectorConfig.queryMessages.coerceIn(1, 6))
                    .joinToString("\n") { cleanContent(it.content) }
            val hits = VectorMemoryEngine.search(query, h, chat.vectorExtraDocs, i.vectorConfig)
            if (hits.isNotEmpty()) {
                val joined = hits.joinToString("\n---\n") { "[${it.source}] ${it.text}" }
                val formatted =
                    i.vectorConfig.injectionTemplate
                        .replace("{{text}}", joined, ignoreCase = true)
                at(
                    i.vectorConfig.depth,
                    Piece("向量记忆召回 (${hits.size})", LlmMessage(i.vectorConfig.role, formatted)),
                )
            }
        }
        i.memories.forEach { pieces += Piece("钉选记忆", LlmMessage(SYSTEM, it)) }
        // 内置写作约束快捷开关（按对话变量存储，自动隐藏，深度 @0 注入）
        i.variables[com.barroute.engine.model.BuiltinDirectives.VAR_KEY]
            ?.split(',')
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?.toSet()
            ?.let { activeIds ->
                com.barroute.engine.model.BuiltinDirectives.all
                    .filter { it.id in activeIds }
                    .forEach { d ->
                        at(0, Piece("内置约束 · ${d.label}", LlmMessage(SYSTEM, d.content)))
                    }
            }
        lorePieces(LorePosition.AT_DEPTH).forEach { at(it.depth, it) }
        if (c.depthPrompt.isNotBlank())
            at(
                c.depthPromptDepth,
                Piece("角色深度注释", LlmMessage(c.depthPromptRole, c.depthPrompt)),
            )
        lorePieces(LorePosition.BEFORE_AN).forEach { at(chat.authorNoteDepth, it) }
        if (
            chat.authorNote.isNotBlank() &&
                chat.authorNoteFrequency > 0 &&
                turn % chat.authorNoteFrequency == 0
        ) {
            at(
                chat.authorNoteDepth,
                Piece("作者注释", LlmMessage(chat.authorNoteRole, chat.authorNote)),
            )
        }
        lorePieces(LorePosition.AFTER_AN).forEach { at(chat.authorNoteDepth, it) }
        var postCharFlushed = false
        var historyIndex: Int? = null
        val emittedContents = mutableSetOf<String>()
        for (b in i.preset.blocks.filter { it.enabled }) {
            fun override(s: String) =
                if (s.isBlank() || b.forbidOverrides) b.content
                else s.replace("{{original}}", b.content, ignoreCase = true)
            val content =
                when (b.marker) {
                    MAIN -> override(c.systemPrompt)
                    POST_HISTORY -> override(c.postHistoryInstructions)
                    PERSONA -> i.persona.description
                    CHAR_DESCRIPTION -> c.description
                    CHAR_PERSONALITY -> c.personality
                    SCENARIO -> c.scenario
                    DIALOGUE_EXAMPLES -> {
                        pieces += lorePieces(LorePosition.BEFORE_EM)
                        if (c.mesExample.isNotBlank())
                            pieces += Piece(b.name, LlmMessage(b.role, c.mesExample))
                        pieces += lorePieces(LorePosition.AFTER_EM)
                        continue
                    }
                    WORLD_INFO_BEFORE -> {
                        pieces += lorePieces(LorePosition.BEFORE_CHAR)
                        continue
                    }
                    WORLD_INFO_AFTER -> {
                        pieces += lorePieces(LorePosition.AFTER_CHAR)
                        if (!postCharFlushed) {
                            pieces += postCharExtensions
                            postCharFlushed = true
                        }
                        continue
                    }
                    CHAT_HISTORY -> {
                        if (!postCharFlushed) {
                            pieces += postCharExtensions
                            postCharFlushed = true
                        }
                        historyIndex = pieces.size
                        continue
                    }
                    else -> b.content
                }
            val trimmed = content.trim()
            if (trimmed.isNotEmpty()) emittedContents += trimmed
            val p = Piece(b.name, LlmMessage(b.role, content))
            if (b.injectionPosition == InjectionPosition.IN_CHAT_DEPTH) at(b.injectionDepth, p)
            else pieces += p
        }
        val extraPresetId = i.variables[com.barroute.engine.model.BuiltinDirectives.EXTRA_PRESET_KEY]?.trim().orEmpty()
        if (extraPresetId.isNotEmpty() && extraPresetId != i.preset.id) {
            val extra = i.extraPresets.firstOrNull { it.id == extraPresetId }
            val slotMarkers = setOf(
                CHAT_HISTORY,
                WORLD_INFO_BEFORE,
                WORLD_INFO_AFTER,
                CHAR_DESCRIPTION,
                CHAR_PERSONALITY,
                SCENARIO,
                PERSONA,
                DIALOGUE_EXAMPLES,
            )
            extra?.blocks
                ?.filter { it.enabled && it.marker !in slotMarkers && it.content.isNotBlank() }
                ?.forEach { b ->
                    val trimmed = b.content.trim()
                    if (emittedContents.add(trimmed)) {
                        val p = Piece("叠加预设 · ${extra.name} · ${b.name}", LlmMessage(b.role, b.content))
                        if (b.injectionPosition == InjectionPosition.IN_CHAT_DEPTH) at(b.injectionDepth, p)
                        else pieces += p
                    }
                }
        }
        if (!postCharFlushed) pieces += postCharExtensions
        if (historyIndex != null) {
            val body = buildList {
                for (d in h.size downTo 0) {
                    addAll(inserts[d].orEmpty())
                    if (d > 0) {
                        val n = h[h.size - d]
                        add(
                            Piece(
                                "历史 · " + n.speakerName,
                                LlmMessage(
                                    n.role,
                                    cleanContent(n.content),
                                    n.speakerName,
                                    n.imagePaths,
                                ),
                                when (n.role) {
                                    USER -> RegexPlacement.USER_INPUT
                                    ASSISTANT -> RegexPlacement.AI_OUTPUT
                                    else -> null
                                },
                                d - 1,
                                true,
                            )
                        )
                    }
                }
            }
            pieces.addAll(historyIndex, body)
        } else if (inserts.isNotEmpty()) {
            // 若预设关闭了聊天历史占位块，依然保留深度注入块避免作者注释/向量记忆/世界书静默丢失
            for (d in inserts.keys.sortedDescending()) {
                pieces += inserts[d].orEmpty()
            }
        }
        val wantOptions = i.autoOptionsEnabled ?: g.enableOptionsHintInjection
        if (wantOptions) {
            pieces +=
                Piece(
                    "灵感选项",
                    LlmMessage(
                        SYSTEM,
                        com.barroute.engine.model.OptionsPromptPresets.buildInstruction(
                            count = i.autoOptionsCount,
                            styleId = i.autoOptionsStyle,
                            customPrompt = i.autoOptionsCustomPrompt,
                            maxChars = i.autoOptionsMaxChars,
                            directiveIds = i.autoOptionsDirectiveIds,
                            quickReplies = i.quickReplies,
                        ),
                    ),
                )
        }
        val engine = macros(i)
        val regexMacros =
            mapOf(
                "char" to c.name,
                "user" to i.persona.name,
                "persona" to i.persona.description,
            )
        val scripts =
            i.regexScripts.filter { it.scopedCharacterId == null || it.scopedCharacterId == c.id }
        val endpoint = i.connectionProfile.baseUrl
        val expanded =
            pieces.map { p ->
                p.copy(
                    msg = p.msg.copy(content = engine.expand(p.msg.content, allowMutation = !p.history))
                )
            }
        val expandedPrefill =
            if (g.assistantPrefill.isNotEmpty()) engine.expand(g.assistantPrefill) else ""
        val blocks =
            expanded.mapNotNull { p ->
                val text =
                    p.placement?.let {
                        RegexEngine.apply(p.msg.content, scripts, it, p.depth, true, regexMacros, engine)
                    } ?: p.msg.content
                if (text.isBlank() && p.msg.imagePaths.isEmpty()) null
                else
                    p.history to
                        InspectionBlock(
                            p.source,
                            p.msg.copy(content = text),
                            TokenEstimator.estimate(text, endpoint) + 4,
                        )
            }
        var budget =
            g.maxContextTokens -
                g.maxResponseTokens -
                blocks.filterNot { it.first }.sumOf { it.second.tokens } -
                TokenEstimator.estimate(expandedPrefill, endpoint)
        val kept =
            blocks
                .asReversed()
                .map { (hist, b) ->
                    if (hist) budget -= b.tokens
                    b.copy(cropped = hist && budget < 0)
                }
                .asReversed()
        val messages = post(kept.filterNot { it.cropped }.map { it.message }, g.postProcessing)
        val textMode =
            i.connectionProfile.run {
                completionMode == CompletionMode.TEXT_INSTRUCT ||
                    providerType == ProviderType.KOBOLD_CPP
            }
        val raw =
            if (textMode)
                render(messages, i.connectionProfile.instructTemplateId, expandedPrefill)
            else null
        val final =
            if (!textMode && expandedPrefill.isNotEmpty()) {
                if (g.postProcessing != PromptPostProcessing.NONE && messages.lastOrNull()?.role == ASSISTANT) {
                    val last = messages.last()
                    val merged = if (last.content.isEmpty()) expandedPrefill else "${last.content}\n\n$expandedPrefill"
                    messages.dropLast(1) + last.copy(content = merged)
                } else {
                    messages + LlmMessage(ASSISTANT, expandedPrefill)
                }
            } else messages
        return AssembledPrompt(
            final,
            raw,
            PromptInspectionSnapshot(kept, final, raw),
            engine.variables.toMap(),
            lore.state,
        )
    }
}
