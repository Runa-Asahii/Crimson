package com.barroute.engine.model

import java.util.UUID
import kotlinx.serialization.Serializable

fun newId() = UUID.randomUUID().toString()

fun now() = System.currentTimeMillis()

private val unsafeFileNameRe = Regex("""[\\/:*?"<>|\u0000-\u001f]""")

fun CharacterCard.displayName(): String = name.ifBlank { "未命名角色" }

fun String.safeFileName(fallback: String = "export"): String =
    replace(unsafeFileNameRe, "_").trim().trim('.').take(80).ifBlank { fallback }

@Serializable
data class CharacterCard(
    val id: String, // UUID v4
    val specVersion: Int = 2, // 1, 2, or 3
    val name: String,
    val description: String = "",
    val personality: String = "",
    val scenario: String = "",
    val firstMessage: String = "",
    val alternateGreetings: List<String> = emptyList(),
    val greetingTitles: Map<Int, String> = emptyMap(), // Bar Route 路线标题扩展（0 = firstMessage）
    val mesExample: String = "",
    val systemPrompt: String = "",
    val postHistoryInstructions: String = "",
    val depthPrompt: String = "", // ST Character's Note (extensions.depth_prompt)
    val depthPromptDepth: Int = 4,
    val depthPromptRole: MessageRole = MessageRole.SYSTEM,
    val creatorNotes: String = "",
    val creator: String = "",
    val characterVersion: String = "1.0",
    val tags: List<String> = emptyList(),
    val groupOnlyGreetings: List<String> = emptyList(),
    val avatarPath: String? = null, // 本地私有路径 filesDir/characters/{id}/avatar.webp
    val chatBackgroundPath: String? = null, // 独立聊天背景（可选，与头像解耦）
    val coverStyle: Int = 0, // 无图角色卡的本地美学封面编号 0..4
    val assets: List<CharacterAsset> = emptyList(), // CCv3/.charx 差分立绘/背景资产
    val embeddedLorebookId: String? = null, // 指向导入的内嵌世界书
    val linkedLorebookIds: List<String> = emptyList(),
    val defaultReadingMode: ReadingMode = ReadingMode.IMMERSIVE,
    val defaultConnectionId: String? = null,
    val defaultPresetId: String? = null,
    val defaultPersonaId: String? = null,
    val isFavorite: Boolean = false,
    val collectionIds: List<String> = emptyList(),
    val rawExtensionsJson: String = "{}", // 无损往返：保留 ST 未知扩展字段
    val createdAt: Long,
    val updatedAt: Long,
    val deletedAt: Long? = null,
)

@Serializable
data class CharacterAsset(
    val type: String, // "icon", "background", "emotion", "user_icon", "x_custom"
    val name: String, // e.g. "happy", "angry", "main"
    val ext: String, // "png", "webp", "jpg"
    val localPath: String,
)

enum class ReadingMode {
    IMMERSIVE,
    THEATER,
    CLASSIC_IM,
}

enum class MessageRole {
    SYSTEM,
    USER,
    ASSISTANT,
}

@Serializable
data class MessageNode(
    val id: String,
    val chatId: String,
    val parentId: String?, // null 表示开场白根节点
    val siblingOrder: Int = 0, // 同 parentId 下的顺序（即 Swipe 索引）
    val role: MessageRole,
    val speakerName: String,
    val speakerCharacterId: String? = null, // 预留群聊多角色发言人
    val content: String,
    val reasoningContent: String? = null, // 思维链内容（与正文分离存储）
    val reasoningDurationMs: Long? = null,
    val isHidden: Boolean = false, // 隐藏：界面半透明标记，不进上下文
    val imagePaths: List<String> = emptyList(), // 预留多模态发图
    val inspectionJson: String? = null,
    val rawLine: String = "{}",
    val tokenCount: Int = 0,
    val modelName: String? = null,
    val generationTimeMs: Long? = null,
    val createdAt: Long,
    val updatedAt: Long,
    val deletedAt: Long? = null,
)

@Serializable
data class ChatSession(
    val id: String,
    val characterId: String,
    val rawMetadata: String = "{}",
    val groupId: String? = null, // v1 为 null，为 v2 群聊预留零迁移扩展点
    val title: String,
    val activeLeafNodeId: String?, // 指向当前活跃分支的最末端节点
    val activePersonaId: String? = null,
    val activePresetId: String? = null,
    val activeConnectionId: String? = null,
    val linkedLorebookIds: List<String> = emptyList(),
    val authorNote: String = "",
    val authorNoteDepth: Int = 4,
    val authorNoteFrequency: Int = 1, // 每 N 轮注入一次（1 = 每轮）
    val authorNoteRole: MessageRole = MessageRole.SYSTEM,
    val loreState: Map<String, Int> = emptyMap(),
    val draftText: String = "",
    val autoOptionsOverride: Boolean? = null, // null = 跟随全局，true/false = 单对话覆盖
    val summaryText: String = "", // 剧情总结扩展：当前存档的长期剧情摘要
    val summaryUpToCount: Int = 0, // 上次自动总结时的消息楼层数
    val translations: Map<String, String> = emptyMap(), // 聊天翻译扩展：nodeId -> 译文
    val vectorExtraDocs: List<String> = emptyList(), // 向量存储扩展：附加语义检索记忆片段
    val isPinned: Boolean = false,
    val createdAt: Long,
    val updatedAt: Long,
    val deletedAt: Long? = null,
)

@Serializable
data class BranchBookmark(
    val id: String,
    val chatId: String,
    val leafNodeId: String,
    val title: String,
    val createdAt: Long,
)

enum class ProviderType {
    OPENAI_COMPAT, // OpenAI / DeepSeek / OpenRouter / SiliconFlow / llama.cpp / Strata / LM Studio
                   // / vLLM / TabbyAPI
    CLAUDE, // Anthropic Messages API
    GEMINI, // Google Gemini Native API
    OLLAMA, // Ollama Native (/api/chat)
    KOBOLD_CPP, // KoboldCpp Native (/api/v1/generate)
    TEXT_GEN_WEBUI, // Oobabooga / TabbyAPI Text Completion
}

enum class CompletionMode {
    CHAT,
    TEXT_INSTRUCT,
}

enum class PromptPostProcessing {
    NONE,
    MERGE_CONSECUTIVE,
    SEMI_STRICT, // 首条可 system，中间 system 转为 user，合并连续同角色
    STRICT, // 首条可 system，严格 user/assistant 交替（必以 user 开头）
    SINGLE_USER, // 所有内容拼成单条 user 消息
}

@Serializable
data class ConnectionProfile(
    val id: String,
    val name: String,
    val providerType: ProviderType,
    val baseUrl: String, // e.g. "http://192.168.1.5:8080/v1"
    val encryptedApiKey: String? = null, // AndroidKeyStore AES-GCM 密文 Base64
    val modelId: String = "",
    val completionMode: CompletionMode = CompletionMode.CHAT,
    val instructTemplateId: String = "chatml",
    val allowInsecurePublicHttp: Boolean = false,
    val extraHeaders: Map<String, String> = emptyMap(),
    val extraBodyJson: String = "{}", // 自定义合并至请求 JSON 根部
    val geminiSafetyOff: Boolean = true, // Gemini BLOCK_NONE 透传开关
    val connectTimeoutSec: Int = 8,
    val firstTokenTimeoutSec: Int = 120, // 本地模型加载可能较慢
    val streamIdleTimeoutSec: Int = 60,
    val lastLatencyMs: Int? = null,
    val isDefault: Boolean = false,
    val disabledParameters: Set<String> = emptySet(),
    val localExtensions: Boolean = false,
    val isCopilotDefault: Boolean = false,
    val createdAt: Long,
    val updatedAt: Long,
)

@Serializable
data class GenerationSettings(
    val maxContextTokens: Int = 32768,
    val maxResponseTokens: Int = 4096,
    val temperature: Double = 0.85,
    val topP: Double = 0.92,
    val topK: Int = 0, // 0 = disabled
    val minP: Double = 0.05,
    val typicalP: Double = 1.0,
    val tfsZ: Double = 1.0,
    val repetitionPenalty: Double = 1.08,
    val frequencyPenalty: Double = 0.0,
    val presencePenalty: Double = 0.0,
    val dryMultiplier: Double = 0.0,
    val dryBase: Double = 1.75,
    val dryAllowedLength: Int = 2,
    val xtcProbability: Double = 0.0,
    val xtcThreshold: Double = 0.1,
    val mirostatMode: Int = 0,
    val mirostatTau: Double = 5.0,
    val mirostatEta: Double = 0.1,
    val seed: Long = -1L, // -1 = random
    val stopStrings: List<String> = emptyList(),
    val stream: Boolean = true,
    val assistantPrefill: String = "",
    val enableThinking: Boolean = false,
    val thinkingBudgetTokens: Int = 2048,
    val postProcessing: PromptPostProcessing = PromptPostProcessing.SEMI_STRICT,
    val enableOptionsHintInjection: Boolean = false, // 零额外请求 <options> 开关
)

enum class PromptBlockMarker {
    NONE, // 自定义文本块
    MAIN,
    WORLD_INFO_BEFORE,
    PERSONA,
    CHAR_DESCRIPTION,
    CHAR_PERSONALITY,
    SCENARIO,
    WORLD_INFO_AFTER,
    DIALOGUE_EXAMPLES,
    CHAT_HISTORY,
    NSFW_AUXILIARY, // 兼容 ST 预设中的 jailbreak/nsfw 标识符，默认空、完全由用户控制
    POST_HISTORY,
}

enum class InjectionPosition {
    RELATIVE,
    IN_CHAT_DEPTH,
}

@Serializable
data class PromptBlock(
    val identifier: String,
    val name: String,
    val role: MessageRole = MessageRole.SYSTEM,
    val content: String = "",
    val enabled: Boolean = true,
    val marker: PromptBlockMarker = PromptBlockMarker.NONE,
    val injectionPosition: InjectionPosition = InjectionPosition.RELATIVE,
    val injectionDepth: Int = 4,
    val forbidOverrides: Boolean = false,
)

@Serializable
data class PromptPreset(
    val id: String,
    val name: String,
    val blocks: List<PromptBlock>,
    val generationSettings: GenerationSettings = GenerationSettings(),
    val rawExtensionsJson: String = "{}",
    val isDefault: Boolean = false,
    val updatedAt: Long,
)

enum class SelectiveLogic {
    AND_ANY,
    NOT_ALL,
    NOT_ANY,
    AND_ALL,
}

enum class LorePosition {
    BEFORE_CHAR,
    AFTER_CHAR,
    BEFORE_AN,
    AFTER_AN,
    AT_DEPTH,
    BEFORE_EM,
    AFTER_EM,
}

@Serializable
data class LoreEntry(
    val uid: Int,
    val keys: List<String> = emptyList(),
    val secondaryKeys: List<String> = emptyList(),
    val selective: Boolean = false,
    val selectiveLogic: SelectiveLogic = SelectiveLogic.AND_ANY,
    val comment: String = "",
    val content: String = "",
    val enabled: Boolean = true,
    val constant: Boolean = false,
    val useRegex: Boolean = false,
    val caseSensitive: Boolean = false,
    val matchWholeWords: Boolean = false,
    val order: Int = 100,
    val position: LorePosition = LorePosition.BEFORE_CHAR,
    val depth: Int = 4,
    val role: MessageRole = MessageRole.SYSTEM,
    val probability: Int = 100, // 0..100
    val scanDepth: Int? = null, // null = 继承世界书全局 scanDepth
    val excludeRecursion: Boolean = false,
    val preventRecursion: Boolean = false,
    val sticky: Int = 0, // 激活后持续 N 轮
    val cooldown: Int = 0, // 失活后冷却 N 轮
    val delay: Int = 0, // 对话至少达到 N 轮后才可触发
)

@Serializable
data class Lorebook(
    val id: String,
    val name: String,
    val description: String = "",
    val scanDepth: Int = 4,
    val tokenBudget: Int = 2048,
    val recursiveScanning: Boolean = true,
    val maxRecursionSteps: Int = 3,
    val isGlobal: Boolean = false,
    val entries: List<LoreEntry> = emptyList(),
    val rawExtensionsJson: String = "{}",
    val updatedAt: Long,
)

enum class RegexPlacement {
    USER_INPUT,
    AI_OUTPUT,
    WORLD_INFO,
    REASONING,
}

@Serializable
data class RegexScript(
    val id: String,
    val scriptName: String,
    val findRegex: String, // 支持 "/pattern/flags" 或裸正则
    val replaceString: String,
    val placement: Set<RegexPlacement> = setOf(RegexPlacement.AI_OUTPUT),
    val disabled: Boolean = false,
    val markdownOnly: Boolean = true, // 仅影响界面显示
    val promptOnly: Boolean = false, // 仅影响发给模型的文本
    val minDepth: Int? = null, // 距最新消息的最小深度（0 = 最新一条）
    val maxDepth: Int? = null,
    val scopedCharacterId: String? = null, // null = 全局，非空 = 绑定角色
    val order: Int = 0,
    val trimStrings: List<String> = emptyList(),
    val substituteRegex: Int = 0, // 0=NONE, 1=RAW, 2=ESCAPED
    val rawExtensionsJson: String = "{}",
)

@Serializable
data class Persona(
    val id: String,
    val name: String,
    val description: String = "",
    val avatarPath: String? = null,
    val isDefault: Boolean = false,
    val updatedAt: Long,
)

@Serializable
data class QuickReply(
    val id: String,
    val label: String,
    val promptText: String, // 支持宏
    val autoSend: Boolean = true,
    val order: Int = 0,
)

@Serializable
data class ConfigSnapshot(
    val id: String,
    val targetType: String, // "PRESET", "CHARACTER", "LOREBOOK", "REGEX"
    val targetId: String,
    val summary: String, // e.g. "AI 文风调优前备份"
    val payloadJson: String,
    val createdAt: Long,
)

enum class ImageProviderType {
    AUTO_REUSE_CHAT, // 复用已配好的兼容对话 API Key（Gemini / 硅基流动 / OpenAI 兼容）
    PUBLIC_FLUX,     // 免 Key 公共 Flux 试玩通道（走公网，界面显式提示）
    OPENAI_IMAGES,   // 独立 OpenAI 兼容 /v1/images/generations
    SD_WEBUI,        // 局域网 Automatic1111 / Forge (:7860 /sdapi/v1/txt2img)
    COMFY_UI,        // 局域网 ComfyUI (:8188 /prompt)
}

@Serializable
data class ImageProviderProfile(
    val id: String,
    val name: String,
    val type: ImageProviderType,
    val baseUrl: String = "",
    val encryptedApiKey: String? = null,
    val modelId: String = "",
    val negativePrompt: String = "lowres, bad anatomy, bad hands, blurry, text, watermark, signature",
    val steps: Int = 24,
    val cfgScale: Double = 6.5,
    val comfyWorkflowJson: String = "",
    val allowInsecurePublicHttp: Boolean = false,
    val isDefault: Boolean = false,
)

@Serializable
data class InstalledExtension(
    val id: String,
    val displayName: String,
    val sourceUrl: String = "",
    val branch: String = "",
    val version: String = "",
    val author: String = "",
    val homePage: String = "",
    val jsEntry: String = "",
    val cssEntry: String = "",
    val loadingOrder: Int = 100,
    val enabled: Boolean = true,
    val installForAll: Boolean = true,
    val localDir: String = "",
    val settingsJson: String = "{}",
    val installedAt: Long = 0L,
    val updatedAt: Long = 0L,
)

@Serializable
data class ExtensionPromptInjection(
    val key: String,
    val value: String,
    val position: Int = 1, // 0=AFTER_CHAR, 1=AT_DEPTH, 2=BEFORE_PROMPT
    val depth: Int = 4,
    val role: MessageRole = MessageRole.SYSTEM,
)

@Serializable
data class SummarizeConfig(
    val enabled: Boolean = true,
    val autoEveryTurns: Int = 0, // 0=仅手动提醒（默认每 8 轮提示），>0=每 N 轮自动触发总结
    val position: Int = 1, // 0=角色设定后, 1=聊天深度 @D, 2=系统最前
    val depth: Int = 4,
    val role: MessageRole = MessageRole.SYSTEM,
    val maxSummaryChars: Int = 1000,
    val promptTemplate: String =
        "请用简洁客观的中文总结以上剧情的关键进展、人物关系变化、重要承诺与当前所处场景（控制在 {{max}} 字以内），保留核心事实，不要虚构。",
    val injectionTemplate: String = "[前情剧情总结]\n{{summary}}",
    val profileId: String = "", // 空 = 跟随当前对话模型
    val promptPresetId: String = "plot_priority",
)

@Serializable
data class VectorStorageConfig(
    val enabled: Boolean = false,
    val topK: Int = 3,
    val minScore: Double = 0.12,
    val protectRecentMessages: Int = 6, // 最近 N 条消息已在上下文中，避免重复召回
    val queryMessages: Int = 2,
    val depth: Int = 3,
    val role: MessageRole = MessageRole.SYSTEM,
    val injectionTemplate: String = "[相关历史记忆召回]\n{{text}}",
)

@Serializable
data class TranslateConfig(
    val enabled: Boolean = false,
    val autoTranslateIncoming: Boolean = false,
    val autoTranslateOutgoing: Boolean = false,
    val targetLanguage: String = "简体中文",
    val outgoingLanguage: String = "English",
    val showBilingual: Boolean = true, // true=原文+译文对照，false=仅译文
    val promptTemplate: String =
        "请将以下内容自然准确地翻译为{{lang}}，保留人物语气、动作描写格式与标点，只输出译文不要解释：\n{{text}}",
)

@Serializable
data class ImageCaptionConfig(
    val enabled: Boolean = true,
    val preferNativeVision: Boolean = true, // true=直传多模态模型，false=先转文字描述再发给纯文本模型
    val captionPrompt: String =
        "请用简洁的中文描述这张图片的画面内容、人物外观、表情、动作和环境氛围（120字以内）。",
)

enum class TtsEngineType {
    ANDROID_OFFLINE,
    OPENAI_COMPAT,
}

@Serializable
data class TtsConfig(
    val enabled: Boolean = false,
    val engineType: TtsEngineType = TtsEngineType.ANDROID_OFFLINE,
    val autoSpeakAi: Boolean = false,
    val dialogueOnly: Boolean = false,
    val speechRate: Float = 1.0f,
    val pitch: Float = 1.0f,
    val openAiBaseUrl: String = "https://api.openai.com/v1",
    val encryptedApiKey: String? = null,
    val openAiModel: String = "tts-1",
    val openAiVoice: String = "alloy",
)

sealed class AppError(val userMessage: String, val rawDetail: String? = null) {
    class NetworkUnreachable(val host: String, val port: Int, detail: String?) :
        AppError("无法连接到 $host:$port", detail)

    class ClearTextBlocked(val url: String) :
        AppError("公网明文 HTTP 连接已被安全策略拦截，请在模型配置中确认放行或改用 HTTPS", url)

    class AuthFailed(val httpCode: Int, detail: String?) :
        AppError("鉴权失败（HTTP $httpCode），请检查 API Key 或余额", detail)

    class EndpointNotFound(val url: String, detail: String?) :
        AppError("接口路径不存在（HTTP 404），请检查 Base URL 是否缺少 /v1", detail)

    class UnsupportedParameter(val badParam: String?, detail: String?) :
        AppError("服务端拒绝了高级采样参数${badParam?.let { " ($it)" } ?: ""}", detail)

    class ContextOverflow(val usedTokens: Int?, val limitTokens: Int?, detail: String?) :
        AppError("上下文超出模型上限，请调低最大上下文或清理历史", detail)

    class RateLimited(detail: String?) : AppError("请求过于频繁（HTTP 429），请稍后重试", detail)

    class StreamInterrupted(detail: String?) : AppError("流式传输意外中断", detail)

    class InvalidFormat(msg: String, detail: String? = null) : AppError(msg, detail)

    class Unknown(val httpCode: Int?, detail: String?) :
        AppError("请求失败${httpCode?.let { " (HTTP $it)" } ?: ""}", detail)
}
