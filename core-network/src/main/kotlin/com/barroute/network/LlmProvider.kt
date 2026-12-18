package com.barroute.network

import com.barroute.engine.model.AppError
import com.barroute.engine.model.ConnectionProfile
import com.barroute.engine.model.GenerationSettings
import com.barroute.engine.model.ProviderType
import com.barroute.engine.pipeline.AssembledPrompt
import kotlinx.coroutines.flow.Flow

enum class SamplerKey {
    TEMPERATURE,
    TOP_P,
    TOP_K,
    MIN_P,
    REPEAT_PENALTY,
    TYPICAL_P,
    TFS_Z,
    FREQUENCY_PENALTY,
    PRESENCE_PENALTY,
    DRY,
    XTC,
    MIROSTAT,
    SEED,
    STOP,
    MAX_TOKENS,
}

sealed interface StreamEvent {
    data class ThinkingDelta(val text: String) : StreamEvent

    data class ContentDelta(val text: String) : StreamEvent

    data class Usage(val promptTokens: Int?, val completionTokens: Int?) : StreamEvent

    data class Done(val finishReason: String?) : StreamEvent

    data class Error(val error: AppError) : StreamEvent
}

interface LlmProvider {
    val type: ProviderType

    fun supportedSamplers(): Set<SamplerKey>

    suspend fun listModels(profile: ConnectionProfile, apiKey: String?): Result<List<String>>

    fun streamGenerate(
        profile: ConnectionProfile,
        apiKey: String?,
        prompt: AssembledPrompt,
        settings: GenerationSettings,
    ): Flow<StreamEvent>
}
