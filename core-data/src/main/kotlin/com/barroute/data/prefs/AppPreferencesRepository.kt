package com.barroute.data.prefs

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.barroute.engine.model.ImageCaptionConfig
import com.barroute.engine.model.ImageProviderProfile
import com.barroute.engine.model.InstalledExtension
import com.barroute.engine.model.SummarizeConfig
import com.barroute.engine.model.TranslateConfig
import com.barroute.engine.model.TtsConfig
import com.barroute.engine.model.VectorStorageConfig
import com.barroute.engine.model.decode
import com.barroute.engine.model.encode
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable

private val Context.settings by preferencesDataStore("appearance")

@Serializable
data class PreferencesState(
    val syncDeviceId: String = "",
    val syncDeviceName: String = "",
    val syncServerEnabled: Boolean = false,
    val syncPort: Int = 47292,
    val ready: Boolean = false,
    val expert: Boolean = false,
    val theme: Int = 0, // 0 = 魅夜炭黑 (Meimo 默认)
    val fontSize: Float = 13.5f,
    val lineHeightMultiplier: Float = 1.48f,
    val paragraphCompact: Boolean = true,
    val cardOpacity: Float = 0.72f, // 阅读框背景透明度 (0f..0.95f)
    val cardBorderVisible: Boolean = false, // 默认跟 Meimodu 一致无硬边框
    val cardRadiusDp: Int = 10,
    val bgDim: Float = 0.24f, // 聊天背景暗度遮罩 (0f..0.85f)
    val bgBlurDp: Int = 0, // 聊天背景虚化 (0..24dp)
    val useAvatarAsFallbackBg: Boolean = true,
    val globalBgPath: String? = null,
    val defaultBgPreset: Int = 1, // 0=纯色暗场, 1=夜航微雨, 2=绯月深殿, 3=微醺霓虹, 4=暖阳庭院
    val autoOptionsEnabled: Boolean = true,
    val autoOptionsCount: Int = 3,
    val autoOptionsStyle: String = "balanced",
    val autoOptionsCustomPrompt: String = "",
    val autoOptionsMaxChars: Int = 14,
    val autoOptionsDirectiveIds: List<String> = emptyList(),
    val allowFrontendExternalCdn: Boolean = false, // 重前端卡片外部 CDN 资源放行开关
    val fontPath: String? = null,
    val notificationAsked: Boolean = false,
    val openingCurtain: Boolean = true,
    val rightDockExpanded: Boolean = true,
    val enablePublicFlux: Boolean = true,
    val imageProfiles: List<ImageProviderProfile> = emptyList(),
    val installedExtensions: List<InstalledExtension> = emptyList(),
    val extensionSettingsJson: String = "{}", // 全局 SillyTavern extension_settings 无损共享容器
    val summarizeConfig: SummarizeConfig = SummarizeConfig(),
    val vectorConfig: VectorStorageConfig = VectorStorageConfig(),
    val translateConfig: TranslateConfig = TranslateConfig(),
    val captionConfig: ImageCaptionConfig = ImageCaptionConfig(),
    val ttsConfig: TtsConfig = TtsConfig(),
    val expressionsEnabled: Boolean = true,
    val checkExtensionUpdates: Boolean = false,
    // 默认 1 以确保旧版 JSON（缺省该字段）能准确命中一次 v1->v2 迁移；全新安装通过 freshDefault() 直接置为 2
    val uiSchemaVersion: Int = 1,
    // 应用更新偏好：仅保存在本机，不同步、不进备份
    val autoCheckAppUpdates: Boolean = false,
    val ignoredUpdateVersion: String = "",
    val lastUpdateCheckAt: Long = 0,
    val lastNotifiedUpdateVersion: String = "",
) {
    fun resetAppearance(): PreferencesState = copy(
        theme = 0,
        fontSize = 13.5f,
        lineHeightMultiplier = 1.48f,
        paragraphCompact = true,
        cardOpacity = 0.72f,
        cardBorderVisible = false,
        cardRadiusDp = 10,
        bgDim = 0.24f,
        bgBlurDp = 0,
        useAvatarAsFallbackBg = true,
        globalBgPath = null,
        defaultBgPreset = 1,
        autoOptionsEnabled = true,
        autoOptionsCount = 3,
        autoOptionsStyle = "balanced",
        autoOptionsCustomPrompt = "",
        autoOptionsMaxChars = 14,
        autoOptionsDirectiveIds = emptyList(),
        fontPath = null,
        openingCurtain = true,
        rightDockExpanded = true,
    )

    companion object {
        fun freshDefault(): PreferencesState = PreferencesState(uiSchemaVersion = 2)
    }
}

internal fun PreferencesState.migrateIfNeeded(): PreferencesState {
    if (uiSchemaVersion >= 2) return this
    // 从 v1.0/v1.1 升级时，平滑收敛过大的旧版字号(16.0/14.5)至 Meimodu 推荐排版
    val migratedFont = if (fontSize in 14.4f..16.5f) 13.5f else fontSize
    return copy(
        fontSize = migratedFont,
        lineHeightMultiplier = 1.48f,
        paragraphCompact = true,
        cardOpacity = 0.72f,
        cardBorderVisible = false,
        bgDim = 0.24f,
        defaultBgPreset = 1,
        autoOptionsEnabled = true,
        uiSchemaVersion = 2,
    )
}

@Singleton
class AppPreferencesRepository @Inject constructor(@ApplicationContext val context: Context) {
    private val key = stringPreferencesKey("state")
    val flow =
        context.settings.data
            .catch { err ->
                if (err is IOException) emit(emptyPreferences()) else throw err
            }
            .map { prefs ->
                prefs[key]?.let { v ->
                    runCatching { decode<PreferencesState>(v).migrateIfNeeded() }
                        .getOrElse { PreferencesState.freshDefault() }
                } ?: PreferencesState.freshDefault()
            }

    @Volatile internal var onChange:(suspend (PreferencesState)->Unit)?=null
    suspend fun change(f: (PreferencesState) -> PreferencesState) {
        val updated = remoteAndGet(f)
        onChange?.invoke(updated)
    }
    internal suspend fun remote(f: (PreferencesState) -> PreferencesState) {
        remoteAndGet(f)
    }
    private suspend fun remoteAndGet(f: (PreferencesState) -> PreferencesState): PreferencesState {
        lateinit var out: PreferencesState
        context.settings.edit { prefs ->
            val current =
                prefs[key]?.let { v ->
                    runCatching { decode<PreferencesState>(v).migrateIfNeeded() }
                        .getOrElse { PreferencesState.freshDefault() }
                } ?: PreferencesState.freshDefault()
            out = f(current).copy(uiSchemaVersion = 2)
            prefs[key] = encode(out)
        }
        return out
    }
}
