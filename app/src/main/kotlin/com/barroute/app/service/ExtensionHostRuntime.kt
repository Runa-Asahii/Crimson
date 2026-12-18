package com.barroute.app.service

import com.barroute.engine.model.ExtensionPromptInjection
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class ExtensionHostEvent(
    val name: String,
    val payloadJson: String = "{}",
)

/**
 * 第三方 SillyTavern 扩展运行时桥接状态中心：
 * - 保存扩展通过 `setExtensionPrompt(...)` 注入的提示词（直通 PromptPipeline）
 * - 记录每个已加载扩展的日志、报错与注册的斜杠命令
 * - 广播原生聊天事件给 StExtensionHost WebView
 */
@Singleton
class ExtensionHostRuntime @Inject constructor() {
    private val _injections = MutableStateFlow<Map<String, ExtensionPromptInjection>>(emptyMap())
    val injections = _injections.asStateFlow()

    private val _logs = MutableStateFlow<List<String>>(emptyList())
    val logs = _logs.asStateFlow()

    private val _loadedIds = MutableStateFlow<Set<String>>(emptySet())
    val loadedIds = _loadedIds.asStateFlow()

    private val _registeredCommands = MutableStateFlow<Set<String>>(emptySet())
    val registeredCommands = _registeredCommands.asStateFlow()

    private val _events = MutableSharedFlow<ExtensionHostEvent>(extraBufferCapacity = 64)
    val events = _events.asSharedFlow()

    fun setPromptInjection(inj: ExtensionPromptInjection) {
        _injections.update { current ->
            if (inj.value.isBlank()) current - inj.key else current + (inj.key to inj)
        }
    }

    fun clearInjections() {
        _injections.value = emptyMap()
    }

    fun markLoaded(extId: String) {
        if (extId.isNotBlank()) _loadedIds.update { it + extId }
    }

    fun unloadExtension(extId: String) {
        if (extId.isNotBlank()) _loadedIds.update { it - extId }
    }

    fun registerSlashCommand(name: String) {
        val clean = name.trim().removePrefix("/").lowercase()
        if (clean.isNotEmpty()) _registeredCommands.update { it + clean }
    }

    fun appendLog(line: String) {
        _logs.update { current -> (current + line.take(300)).takeLast(120) }
    }

    fun clearLogs() {
        _logs.value = emptyList()
    }

    fun emitEvent(name: String, payloadJson: String = "{}") {
        val normalized = name.trim().lowercase()
        if (normalized.isNotEmpty()) {
            _events.tryEmit(ExtensionHostEvent(normalized, payloadJson))
        }
    }
}
