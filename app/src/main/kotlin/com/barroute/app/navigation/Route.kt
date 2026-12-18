package com.barroute.app.navigation

import kotlinx.serialization.Serializable

sealed interface Route {
    @Serializable data object QuickReplies : Route

    @Serializable data object Onboarding : Route

    @Serializable data object ChatsTab : Route

    @Serializable data object CharactersTab : Route

    @Serializable data object StudioTab : Route

    @Serializable data class CharacterDetail(val characterId: String) : Route

    @Serializable data class CharacterEditor(val characterId: String? = null) : Route

    @Serializable data class ChatRoom(val chatId: String, val showIntro: Boolean = false) : Route

    @Serializable data object Connections : Route

    @Serializable data object ImageProfiles : Route

    @Serializable data object LanScanner : Route

    @Serializable data object Presets : Route

    @Serializable data class PresetEditor(val presetId: String) : Route

    @Serializable data object Lorebooks : Route

    @Serializable data class LorebookEditor(val lorebookId: String) : Route

    @Serializable data object RegexScripts : Route

    @Serializable data object Extensions : Route

    @Serializable data object Personas : Route

    @Serializable data object Appearance : Route

    @Serializable data object LanSync : Route

    @Serializable data object BackupAndTrash : Route

    @Serializable
    data class CopilotHub(val initialTool: String? = null, val contextId: String? = null) : Route
}
