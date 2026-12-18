package com.barroute.network.filter

import com.barroute.engine.model.GenerationSettings
import com.barroute.engine.model.ProviderType
import com.barroute.engine.model.ProviderType.CLAUDE
import com.barroute.engine.model.ProviderType.GEMINI
import com.barroute.engine.model.ProviderType.KOBOLD_CPP
import com.barroute.engine.model.ProviderType.OLLAMA
import com.barroute.engine.model.ProviderType.OPENAI_COMPAT
import com.barroute.engine.model.ProviderType.TEXT_GEN_WEBUI
import com.barroute.engine.model.elem
import com.barroute.engine.model.listAt
import com.barroute.engine.model.mapAt
import com.barroute.engine.model.patch
import com.barroute.engine.model.safeObj
import com.barroute.engine.model.str
import com.barroute.engine.model.strings
import com.barroute.network.SamplerKey
import com.barroute.network.SamplerKey.DRY
import com.barroute.network.SamplerKey.FREQUENCY_PENALTY
import com.barroute.network.SamplerKey.MAX_TOKENS
import com.barroute.network.SamplerKey.MIN_P
import com.barroute.network.SamplerKey.MIROSTAT
import com.barroute.network.SamplerKey.PRESENCE_PENALTY
import com.barroute.network.SamplerKey.REPEAT_PENALTY
import com.barroute.network.SamplerKey.SEED
import com.barroute.network.SamplerKey.STOP
import com.barroute.network.SamplerKey.TEMPERATURE
import com.barroute.network.SamplerKey.TFS_Z
import com.barroute.network.SamplerKey.TOP_K
import com.barroute.network.SamplerKey.TOP_P
import com.barroute.network.SamplerKey.TYPICAL_P
import com.barroute.network.SamplerKey.XTC
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

object SamplerCapabilityFilter {
    private val unsupportedHintRe =
        Regex(
            """unknown (?:parameter|name)|extra_forbidden|unrecogni[sz]ed (?:request argument|field|parameter)|unsupported parameter""",
            RegexOption.IGNORE_CASE,
        )
    private val validParamRe = Regex("""^[a-zA-Z0-9_.-]+$""")
    private val extractParamRe =
        Regex(
            """(?i)(?:parameter|field|name|request argument supplied)\s*(?:[:=]\s*['"\x60\\]*|['"\x60\\]+)([a-zA-Z0-9_.-]+)"""
        )

    fun keys(type: ProviderType, advanced: Boolean = true): Set<SamplerKey> {
        val basic = setOf(TEMPERATURE, TOP_P, STOP, MAX_TOKENS)
        return when (type) {
            CLAUDE,
            GEMINI -> basic + TOP_K
            OPENAI_COMPAT ->
                if (!advanced) basic + setOf(FREQUENCY_PENALTY, PRESENCE_PENALTY, SEED)
                else SamplerKey.entries.toSet()
            OLLAMA ->
                SamplerKey.entries.toSet() - setOf(DRY, XTC, FREQUENCY_PENALTY, PRESENCE_PENALTY)
            KOBOLD_CPP -> SamplerKey.entries.toSet() - setOf(FREQUENCY_PENALTY, PRESENCE_PENALTY)
            TEXT_GEN_WEBUI -> SamplerKey.entries.toSet()
        }
    }

    fun body(t: ProviderType, s: GenerationSettings, advanced: Boolean): JsonObject =
        buildJsonObject {
            val supported = keys(t, advanced)
            val kob = t == KOBOLD_CPP
            val ol = t == OLLAMA
            val gm = t == GEMINI
            put("temperature", s.temperature)
            put(if (gm) "topP" else "top_p", s.topP)
            put(
                when (t) {
                    OLLAMA -> "num_predict"
                    KOBOLD_CPP -> "max_length"
                    GEMINI -> "maxOutputTokens"
                    else -> "max_tokens"
                },
                s.maxResponseTokens,
            )
            if (ol || kob) put(if (ol) "num_ctx" else "max_context_length", s.maxContextTokens)
            if (TOP_K in supported && s.topK > 0) put(if (gm) "topK" else "top_k", s.topK)
            if (SEED in supported && s.seed >= 0) put(if (kob) "sampler_seed" else "seed", s.seed)
            if (MIN_P in supported && s.minP > 0.0) put("min_p", s.minP)
            if (TYPICAL_P in supported && s.typicalP < 1.0)
                put(if (kob) "typical" else "typical_p", s.typicalP)
            if (TFS_Z in supported && s.tfsZ < 1.0) put(if (kob) "tfs" else "tfs_z", s.tfsZ)
            if (REPEAT_PENALTY in supported && s.repetitionPenalty != 1.0)
                put(
                    when (t) {
                        KOBOLD_CPP -> "rep_pen"
                        TEXT_GEN_WEBUI -> "repetition_penalty"
                        else -> "repeat_penalty"
                    },
                    s.repetitionPenalty,
                )
            if (FREQUENCY_PENALTY in supported && s.frequencyPenalty != 0.0)
                put("frequency_penalty", s.frequencyPenalty)
            if (PRESENCE_PENALTY in supported && s.presencePenalty != 0.0)
                put("presence_penalty", s.presencePenalty)
            if (s.stopStrings.isNotEmpty())
                put(
                    when (t) {
                        KOBOLD_CPP -> "stop_sequence"
                        CLAUDE -> "stop_sequences"
                        GEMINI -> "stopSequences"
                        else -> "stop"
                    },
                    elem(s.stopStrings),
                )
            if (DRY in supported && s.dryMultiplier > 0.0) {
                put("dry_multiplier", s.dryMultiplier)
                put("dry_base", s.dryBase)
                put("dry_allowed_length", s.dryAllowedLength)
            }
            if (XTC in supported && s.xtcProbability > 0.0) {
                put("xtc_probability", s.xtcProbability)
                put("xtc_threshold", s.xtcThreshold)
            }
            if (MIROSTAT in supported && s.mirostatMode > 0) {
                put("mirostat", s.mirostatMode)
                put("mirostat_tau", s.mirostatTau)
                put("mirostat_eta", s.mirostatEta)
            }
        }

    fun unsupported(body: String): String? {
        if (!unsupportedHintRe.containsMatchIn(body)) return null
        val o = body.safeObj()
        val field =
            o?.mapAt("error")?.str("param").orEmpty().ifBlank {
                (o?.listAt("detail")?.firstOrNull() as? JsonObject)
                    ?.strings("loc")
                    ?.lastOrNull()
                    .orEmpty()
            }
        if (validParamRe.matches(field)) return field
        return extractParamRe.find(body)?.groupValues?.get(1)
    }
}

fun merge(base: JsonObject, extra: JsonObject): JsonObject =
    base.patch {
        extra.forEach { (k, v) ->
            put(k, if (v is JsonObject && base[k] is JsonObject) merge(base.mapAt(k), v) else v)
        }
    }
