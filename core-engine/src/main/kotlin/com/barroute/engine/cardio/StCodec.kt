package com.barroute.engine.cardio

import com.barroute.engine.model.GenerationSettings
import com.barroute.engine.model.InjectionPosition
import com.barroute.engine.model.LoreEntry
import com.barroute.engine.model.LorePosition
import com.barroute.engine.model.Lorebook
import com.barroute.engine.model.MessageRole
import com.barroute.engine.model.PromptBlock
import com.barroute.engine.model.PromptBlockMarker
import com.barroute.engine.model.PromptPostProcessing
import com.barroute.engine.model.PromptPreset
import com.barroute.engine.model.RegexPlacement
import com.barroute.engine.model.RegexScript
import com.barroute.engine.model.SelectiveLogic
import com.barroute.engine.model.bool
import com.barroute.engine.model.dbl
import com.barroute.engine.model.elem
import com.barroute.engine.model.listAt
import com.barroute.engine.model.lng
import com.barroute.engine.model.mapAt
import com.barroute.engine.model.newId
import com.barroute.engine.model.now
import com.barroute.engine.model.num
import com.barroute.engine.model.patch
import com.barroute.engine.model.safeObj
import com.barroute.engine.model.snake
import com.barroute.engine.model.str
import com.barroute.engine.model.strings
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

object StCodec {
    val markers =
        mapOf(
            "main" to PromptBlockMarker.MAIN,
            "worldInfoBefore" to PromptBlockMarker.WORLD_INFO_BEFORE,
            "personaDescription" to PromptBlockMarker.PERSONA,
            "charDescription" to PromptBlockMarker.CHAR_DESCRIPTION,
            "charPersonality" to PromptBlockMarker.CHAR_PERSONALITY,
            "scenario" to PromptBlockMarker.SCENARIO,
            "worldInfoAfter" to PromptBlockMarker.WORLD_INFO_AFTER,
            "dialogueExamples" to PromptBlockMarker.DIALOGUE_EXAMPLES,
            "chatHistory" to PromptBlockMarker.CHAT_HISTORY,
            "jailbreak" to PromptBlockMarker.NSFW_AUXILIARY,
            "nsfw" to PromptBlockMarker.NSFW_AUXILIARY,
            "postHistory" to PromptBlockMarker.POST_HISTORY,
            "post_history_instructions" to PromptBlockMarker.POST_HISTORY,
        )
    private val aliases =
        mapOf(
            "maxContextTokens" to "openai_max_context",
            "maxResponseTokens" to "openai_max_tokens",
            "postProcessing" to "prompt_post_processing",
            "stopStrings" to "stop_strings",
            "stream" to "stream_openai",
        )

    private fun key(k: String) = aliases[k] ?: k.snake()

    private fun orders(o: JsonObject): List<JsonObject> =
        o.listAt("prompt_order").mapNotNull { it as? JsonObject }

    private fun group(o: JsonObject): JsonObject? =
        orders(o).firstOrNull { it.num("character_id") == 100001 } ?: orders(o).lastOrNull()

    private fun parsePostProcessing(raw: String, fallback: PromptPostProcessing): PromptPostProcessing =
        when (raw.trim().lowercase().replace('-', '_')) {
            "", "none" -> PromptPostProcessing.NONE
            "merge", "merge_tools", "merge_consecutive" -> PromptPostProcessing.MERGE_CONSECUTIVE
            "semi", "semi_tools", "semi_strict" -> PromptPostProcessing.SEMI_STRICT
            "strict", "strict_tools" -> PromptPostProcessing.STRICT
            "single", "single_user" -> PromptPostProcessing.SINGLE_USER
            else -> fallback
        }

    private fun parseGenerationSettings(o: JsonObject): GenerationSettings {
        val d = GenerationSettings()
        fun intOf(k: String, fb: Int) = o.num(key(k), o.num(k, fb))
        fun dblOf(k: String, fb: Double) = o.dbl(key(k), o.dbl(k, fb))
        fun lngOf(k: String, fb: Long) = o.lng(key(k), o.lng(k, fb))
        fun boolOf(k: String, fb: Boolean) = o.bool(key(k), o.bool(k, fb))
        fun strOf(k: String, fb: String) = o.str(key(k), o.str(k, fb))
        val rawPost = o[key("postProcessing")] ?: o["postProcessing"]
        val postProc =
            if (rawPost is JsonPrimitive) parsePostProcessing(rawPost.content, d.postProcessing)
            else d.postProcessing
        return GenerationSettings(
            maxContextTokens = intOf("maxContextTokens", d.maxContextTokens).coerceAtLeast(256),
            maxResponseTokens = intOf("maxResponseTokens", d.maxResponseTokens).coerceAtLeast(16),
            temperature = dblOf("temperature", d.temperature),
            topP = dblOf("topP", d.topP),
            topK = intOf("topK", d.topK),
            minP = dblOf("minP", d.minP),
            typicalP = dblOf("typicalP", d.typicalP),
            tfsZ = dblOf("tfsZ", d.tfsZ),
            repetitionPenalty = dblOf("repetitionPenalty", d.repetitionPenalty),
            frequencyPenalty = dblOf("frequencyPenalty", d.frequencyPenalty),
            presencePenalty = dblOf("presencePenalty", d.presencePenalty),
            dryMultiplier = dblOf("dryMultiplier", d.dryMultiplier),
            dryBase = dblOf("dryBase", d.dryBase),
            dryAllowedLength = intOf("dryAllowedLength", d.dryAllowedLength),
            xtcProbability = dblOf("xtcProbability", d.xtcProbability),
            xtcThreshold = dblOf("xtcThreshold", d.xtcThreshold),
            mirostatMode = intOf("mirostatMode", d.mirostatMode),
            mirostatTau = dblOf("mirostatTau", d.mirostatTau),
            mirostatEta = dblOf("mirostatEta", d.mirostatEta),
            seed = lngOf("seed", d.seed),
            stopStrings = o.strings(key("stopStrings")).ifEmpty { o.strings("stopStrings") },
            stream = boolOf("stream", d.stream),
            assistantPrefill = strOf("assistantPrefill", d.assistantPrefill),
            enableThinking = boolOf("enableThinking", d.enableThinking),
            thinkingBudgetTokens = intOf("thinkingBudgetTokens", d.thinkingBudgetTokens),
            postProcessing = postProc,
            enableOptionsHintInjection =
                boolOf("enableOptionsHintInjection", d.enableOptionsHintInjection),
        )
    }

    fun preset(o: JsonObject): PromptPreset {
        val order =
            group(o)
                ?.listAt("order")
                .orEmpty()
                .mapNotNull { it as? JsonObject }
                .associateBy { it.str("identifier") }
        val blocks =
            o.listAt("prompts")
                .mapNotNull { it as? JsonObject }
                .associateBy { it.str("identifier") }
        val hasOrder = order.isNotEmpty()
        val all =
            (order.keys + blocks.keys)
                .filter { it.isNotEmpty() }
                .map { id ->
                    val b = blocks[id] ?: JsonObject(emptyMap())
                    val enabled =
                        order[id]?.bool("enabled", true)
                            ?: if (hasOrder) false else b.bool("enabled", true)
                    PromptBlock(
                        identifier = id,
                        name = b.str("name", id),
                        role =
                            MessageRole.entries.find { it.name.equals(b.str("role"), true) }
                                ?: MessageRole.SYSTEM,
                        content = b.str("content"),
                        enabled = enabled,
                        marker = markers[id] ?: PromptBlockMarker.NONE,
                        injectionPosition =
                            InjectionPosition.entries.getOrElse(b.num("injection_position")) {
                                InjectionPosition.RELATIVE
                            },
                        injectionDepth = b.num("injection_depth", 4),
                        forbidOverrides = b.bool("forbid_overrides"),
                    )
                }
        return PromptPreset(
            newId(),
            o.str("name", "导入预设"),
            all,
            parseGenerationSettings(o),
            o.toString(),
            updatedAt = now(),
        )
    }

    fun export(p: PromptPreset): JsonObject {
        val o = p.rawExtensionsJson.safeObj() ?: JsonObject(emptyMap())
        val old =
            o.listAt("prompts")
                .mapNotNull { it as? JsonObject }
                .associateBy { it.str("identifier") }
        val g = group(o) ?: buildJsonObject { put("character_id", 100001) }
        val order =
            g.listAt("order")
                .mapNotNull { it as? JsonObject }
                .associateBy { it.str("identifier") }
        val updated =
            g.patch {
                put(
                    "order",
                    JsonArray(
                        p.blocks.map { b ->
                            (order[b.identifier] ?: JsonObject(emptyMap())).patch {
                                put("identifier", b.identifier)
                                put("enabled", b.enabled)
                            }
                        }
                    ),
                )
            }
        return o.patch {
            put("name", p.name)
            elem(p.generationSettings).jsonObject.forEach { (k, v) ->
                put(
                    key(k),
                    if (k == "postProcessing")
                        JsonPrimitive(
                            when (p.generationSettings.postProcessing) {
                                PromptPostProcessing.MERGE_CONSECUTIVE -> "merge"
                                PromptPostProcessing.SINGLE_USER -> "single"
                                PromptPostProcessing.SEMI_STRICT -> "semi"
                                PromptPostProcessing.STRICT -> "strict"
                                PromptPostProcessing.NONE -> "none"
                            }
                        )
                    else v,
                )
            }
            put(
                "prompts",
                JsonArray(
                    p.blocks.map { b ->
                        (old[b.identifier] ?: JsonObject(emptyMap())).patch {
                            put("identifier", b.identifier)
                            put("name", b.name)
                            put("role", b.role.name.lowercase())
                            put("content", b.content)
                            put("enabled", b.enabled)
                            put("injection_position", b.injectionPosition.ordinal)
                            put("injection_depth", b.injectionDepth)
                            put("forbid_overrides", b.forbidOverrides)
                        }
                    }
                ),
            )
            put(
                "prompt_order",
                JsonArray(orders(o).ifEmpty { listOf(g) }.map { if (it == g) updated else it }),
            )
        }
    }

    private fun entries(o: JsonObject): List<JsonObject> =
        when (val e = o["entries"]) {
            is JsonObject ->
                e.mapNotNull { (id, v) ->
                    (v as? JsonObject)?.let { obj ->
                        if ("uid" in obj) obj else obj.patch { put("uid", id.toIntOrNull()) }
                    }
                }
            else -> o.listAt("entries").mapNotNull { it as? JsonObject }
        }

    private fun parseLoreRole(raw: String): MessageRole =
        raw.trim().toIntOrNull()?.let { MessageRole.entries.getOrNull(it) }
            ?: MessageRole.entries.find { it.name.equals(raw.trim(), ignoreCase = true) }
            ?: MessageRole.SYSTEM

    private fun parseSelectiveLogic(x: JsonObject): SelectiveLogic {
        val raw = x.str("selectiveLogic").ifBlank { x.str("selective_logic") }.trim()
        return raw.toIntOrNull()?.let { SelectiveLogic.entries.getOrNull(it) }
            ?: SelectiveLogic.entries.find { it.name.equals(raw, ignoreCase = true) }
            ?: SelectiveLogic.AND_ANY
    }

    fun lore(o: JsonObject): Lorebook {
        val items =
            entries(o).mapIndexed { i, raw ->
                val cleanExt = raw.mapAt("extensions").filterValues { it !is JsonNull }
                val x = JsonObject(raw + cleanExt)
                val rawPos = x.str("position").trim().lowercase()
                val posOrdinal =
                    rawPos.toIntOrNull()
                        ?: when (rawPos) {
                            "before_char" -> 0
                            "after_char" -> 1
                            "before_an" -> 2
                            "after_an" -> 3
                            "at_depth" -> 4
                            "before_em" -> 5
                            "after_em" -> 6
                            else -> 0
                        }
                val scanDepthElem = x["scanDepth"] ?: x["scan_depth"]
                val parsedScanDepth =
                    if (scanDepthElem != null && scanDepthElem !is JsonNull)
                        (scanDepthElem as? JsonPrimitive)?.content?.trim()?.let { s ->
                            s.toIntOrNull() ?: s.toDoubleOrNull()?.toInt()
                        }
                    else null
                LoreEntry(
                    uid = x.num("uid", x.num("id", i)),
                    keys = x.strings("key").ifEmpty { x.strings("keys") },
                    secondaryKeys =
                        x.strings("keysecondary").ifEmpty {
                            x.strings("secondary_keys").ifEmpty { x.strings("secondaryKeys") }
                        },
                    selective = x.bool("selective"),
                    selectiveLogic = parseSelectiveLogic(x),
                    comment = x.str("comment").ifBlank { x.str("name") },
                    content = x.str("content"),
                    enabled = !x.bool("disable", !x.bool("enabled", true)),
                    constant = x.bool("constant"),
                    useRegex = x.bool("useRegex", x.bool("use_regex")),
                    caseSensitive = x.bool("caseSensitive", x.bool("case_sensitive")),
                    matchWholeWords = x.bool("matchWholeWords", x.bool("match_whole_words")),
                    order = x.num("order", x.num("insertion_order", 100)),
                    position = LorePosition.entries.getOrElse(posOrdinal) { LorePosition.BEFORE_CHAR },
                    depth = x.num("depth", 4),
                    role = parseLoreRole(x.str("role")),
                    probability =
                        if (x.bool("useProbability", x.bool("use_probability", true)))
                            x.num("probability", 100).coerceIn(0, 100)
                        else 100,
                    scanDepth = parsedScanDepth,
                    excludeRecursion = x.bool("excludeRecursion", x.bool("exclude_recursion")),
                    preventRecursion = x.bool("preventRecursion", x.bool("prevent_recursion")),
                    sticky = x.num("sticky", 0).coerceAtLeast(0),
                    cooldown = x.num("cooldown", 0).coerceAtLeast(0),
                    delay = x.num("delay", 0).coerceAtLeast(0),
                )
            }
        return Lorebook(
            newId(),
            o.str("name", "导入世界书"),
            o.str("description"),
            o.num("scan_depth", o.num("scanDepth", 4)),
            o.num("token_budget", o.num("tokenBudget", 2048)),
            o.bool("recursive_scanning", o.bool("recursiveScanning", true)),
            o.num("max_recursion_steps", o.num("maxRecursionSteps", 3)),
            entries = items,
            rawExtensionsJson = o.toString(),
            updatedAt = now(),
        )
    }

    fun export(l: Lorebook, embedded: Boolean = false): JsonObject {
        val o = l.rawExtensionsJson.safeObj() ?: JsonObject(emptyMap())
        val old = entries(o).mapIndexed { i, v -> v.num("uid", v.num("id", i)) to v }.toMap()
        val usedUids = mutableSetOf<Int>()
        val existingUids = l.entries.mapTo(mutableSetOf()) { it.uid }
        val maxUid = l.entries.maxOfOrNull { it.uid }
        var nextUid = if (maxUid == null || maxUid == Int.MAX_VALUE) 0 else maxUid + 1
        fun allocUid(): Int {
            while (nextUid in usedUids || nextUid in existingUids) {
                nextUid = if (nextUid == Int.MAX_VALUE) 0 else nextUid + 1
            }
            usedUids.add(nextUid)
            val allocated = nextUid
            nextUid = if (nextUid == Int.MAX_VALUE) 0 else nextUid + 1
            return allocated
        }
        val items = linkedMapOf<String, JsonObject>()
        l.entries.forEach { e ->
            val exportUid = if (usedUids.add(e.uid)) e.uid else allocUid()
            val raw = (old[e.uid] ?: JsonObject(emptyMap())).let { if (e.scanDepth == null) JsonObject(it - "scan_depth") else it }
            val values =
                elem(e.copy(uid = exportUid)).jsonObject.patch {
                    put("position", e.position.ordinal)
                    put("role", e.role.ordinal)
                    put("selectiveLogic", e.selectiveLogic.ordinal)
                }
            items[exportUid.toString()] =
                JsonObject(raw + values).patch {
                    put("uid", exportUid)
                    put("key", elem(e.keys))
                    put("keysecondary", elem(e.secondaryKeys))
                    put("secondary_keys", elem(e.secondaryKeys))
                    put("disable", !e.enabled)
                    put("case_sensitive", e.caseSensitive)
                    put("use_regex", e.useRegex)
                    put("match_whole_words", e.matchWholeWords)
                    put("exclude_recursion", e.excludeRecursion)
                    put("prevent_recursion", e.preventRecursion)
                    put("selective_logic", e.selectiveLogic.ordinal)
                    put("insertion_order", e.order)
                    if (e.probability < 100) {
                        put("useProbability", true)
                        put("use_probability", true)
                    }
                    if (e.scanDepth != null) put("scan_depth", e.scanDepth)
                    if (embedded) {
                        put("id", exportUid)
                        when (e.position) {
                            LorePosition.AFTER_CHAR -> put("position", "after_char")
                            LorePosition.BEFORE_CHAR -> put("position", "before_char")
                            else -> put("position", e.position.ordinal)
                        }
                    }
                    if (embedded || "extensions" in raw)
                        put(
                            "extensions",
                            raw.mapAt("extensions").let { if (e.scanDepth == null) JsonObject(it - "scan_depth") else it }.patch {
                                val existingExt = raw.mapAt("extensions")
                                if (e.scanDepth != null && "scan_depth" in existingExt) put("scan_depth", e.scanDepth)
                                if (e.probability < 100) {
                                    if ("useProbability" in existingExt) put("useProbability", true)
                                    if ("use_probability" in existingExt) put("use_probability", true)
                                }
                                values.forEach { (k, v) ->
                                    if (
                                        k in existingExt ||
                                            k in
                                                setOf(
                                                    "position",
                                                    "depth",
                                                    "role",
                                                    "selectiveLogic",
                                                    "sticky",
                                                    "cooldown",
                                                    "delay",
                                                )
                                    )
                                        put(k, v)
                                }
                            },
                        )
                }
        }
        return o.patch {
            put("name", l.name)
            put("description", l.description)
            put("scan_depth", l.scanDepth)
            put("scanDepth", l.scanDepth)
            put("token_budget", l.tokenBudget)
            put("tokenBudget", l.tokenBudget)
            put("recursive_scanning", l.recursiveScanning)
            put("recursiveScanning", l.recursiveScanning)
            put("max_recursion_steps", l.maxRecursionSteps)
            put("maxRecursionSteps", l.maxRecursionSteps)
            put(
                "entries",
                if (embedded || o["entries"] is JsonArray) JsonArray(items.values.toList())
                else JsonObject(items),
            )
        }
    }

    val placements =
        mapOf(
            1 to RegexPlacement.USER_INPUT,
            2 to RegexPlacement.AI_OUTPUT,
            5 to RegexPlacement.WORLD_INFO,
            6 to RegexPlacement.REASONING,
        )

    fun regex(o: JsonObject, scope: String? = null, index: Int = 0): RegexScript {
        val rawPlacements = o.listAt("placement")
        val mappedPlacements =
            rawPlacements.mapNotNull { placements[(it as? JsonPrimitive)?.intOrNull] }.toSet()
        val effectivePlacements =
            if (rawPlacements.isEmpty()) setOf(RegexPlacement.AI_OUTPUT) else mappedPlacements
        fun optInt(k: String): Int? {
            val raw = o.str(k).trim()
            if (raw.isEmpty()) return null
            return raw.toIntOrNull() ?: raw.toDoubleOrNull()?.takeIf { it.isFinite() }?.toInt()
        }
        return RegexScript(
            id = newId(),
            scriptName = o.str("scriptName", "导入脚本"),
            findRegex = o.str("findRegex"),
            replaceString = o.str("replaceString"),
            placement = effectivePlacements,
            disabled = o.bool("disabled"),
            markdownOnly = o.bool("markdownOnly"),
            promptOnly = o.bool("promptOnly"),
            minDepth = optInt("minDepth"),
            maxDepth = optInt("maxDepth"),
            scopedCharacterId = scope,
            order = o.num("order", index),
            trimStrings = o.strings("trimStrings"),
            substituteRegex = o.num("substituteRegex", 0),
            rawExtensionsJson = o.toString(),
        )
    }

    fun export(r: RegexScript): JsonObject {
        val raw = r.rawExtensionsJson.safeObj() ?: JsonObject(emptyMap())
        return JsonObject(
                raw + (elem(r).jsonObject - setOf("scopedCharacterId", "rawExtensionsJson"))
            )
            .patch {
                put("id", raw.str("id", r.id))
                put(
                    "placement",
                    JsonArray(
                        raw.listAt("placement").filter {
                            (it as? JsonPrimitive)?.intOrNull !in placements
                        } +
                            placements
                                .filterValues { it in r.placement }
                                .keys
                                .map { JsonPrimitive(it) }
                    ),
                )
            }
    }
}
