package com.barroute.app.service

import android.content.Context
import android.media.MediaPlayer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.barroute.data.crypto.KeyStoreCryptoManager
import com.barroute.engine.model.TtsConfig
import com.barroute.engine.model.TtsEngineType
import com.barroute.engine.regex.RegexEngine
import com.barroute.network.extensions.OpenAiTtsClient
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 酒馆 TTS 语音朗读引擎（支持 Android 离线 TTS 与 OpenAI 兼容 `/v1/audio/speech` 接口）。
 * 所有可变播放状态均串行运行于 Main 调度器，杜绝多线程竞态与播放句柄泄漏。
 */
@Singleton
class TtsManager
@Inject
constructor(
    @ApplicationContext private val context: Context,
    private val crypto: KeyStoreCryptoManager,
) {
    private data class PendingSpeak(
        val text: String,
        val config: TtsConfig,
        val seq: Long,
        val onError: (String) -> Unit,
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var ttsInitializing = false
    private var pendingSpeak: PendingSpeak? = null
    private var player: MediaPlayer? = null
    private var synthJob: Job? = null
    private var activeSeq: Long = 0L

    private val _speaking = MutableStateFlow(false)
    val speaking = _speaking.asStateFlow()

    companion object {
        private val styleBlockRe = Regex("""(?is)<style\b[^>]*>.*?</style>""")
        private val scriptBlockRe = Regex("""(?is)<script\b[^>]*>.*?</script>""")
        private val thinkBlockRe = Regex("""(?is)<think\b[^>]*>.*?</think\s*>""")
        private val dialogueRe = Regex("“([^”]+)”|「([^」]+)」|\"([^\"\\n]+)\"")
        private val htmlTagRe = Regex("""<[^>]+>""")
        private val markdownNoiseRe = Regex("""[*_`~#>\[\]]+""")
        private val multiSpaceRe = Regex("""\s+""")

        fun prepareText(raw: String, dialogueOnly: Boolean): String {
            val noTags =
                RegexEngine.splitDrawTags(RegexEngine.splitOptions(raw.replace(thinkBlockRe, " ")).first)
                    .first
                    .replace(styleBlockRe, " ")
                    .replace(scriptBlockRe, " ")
                    .replace(htmlTagRe, " ")
            val extracted =
                if (dialogueOnly) {
                    val quotes =
                        dialogueRe
                            .findAll(noTags)
                            .map { m ->
                                m.groupValues[1].ifEmpty {
                                    m.groupValues[2].ifEmpty { m.groupValues[3] }
                                }
                            }
                            .filter { it.isNotBlank() }
                            .joinToString("。")
                    quotes.ifBlank { noTags }
                } else noTags
            return extracted.replace(markdownNoiseRe, " ").replace(multiSpaceRe, " ").trim()
        }
    }

    fun speak(raw: String, config: TtsConfig, onError: (String) -> Unit = {}) {
        val text = prepareText(raw, config.dialogueOnly)
        if (text.isBlank()) return
        scope.launch {
            stopInternal()
            val seq = ++activeSeq
            if (config.engineType == TtsEngineType.OPENAI_COMPAT) {
                _speaking.value = true
                synthJob =
                    scope.launch {
                        val key = withContext(Dispatchers.IO) { crypto.decrypt(config.encryptedApiKey) }
                        val res = OpenAiTtsClient.synthesize(config, key, text)
                        if (seq != activeSeq) return@launch
                        res.onSuccess { audioBytes -> playAudioBytes(audioBytes, seq, onError) }
                            .onFailure { err ->
                                if (err is CancellationException) throw err
                                if (seq == activeSeq) {
                                    _speaking.value = false
                                    onError(err.message ?: "TTS 合成失败")
                                }
                            }
                    }
                return@launch
            }
            if (ttsReady && tts != null) {
                speakWithAndroidEngine(text, config, seq)
            } else {
                pendingSpeak = PendingSpeak(text, config, seq, onError)
                _speaking.value = true
                initAndroidTts()
            }
        }
    }

    private var currentAudioFile: File? = null

    private fun initAndroidTts() {
        if (ttsInitializing) return
        ttsInitializing = true
        var created: TextToSpeech? = null
        created =
            TextToSpeech(context) { status ->
                scope.launch(Dispatchers.Main) {
                    ttsInitializing = false
                    val ok = status == TextToSpeech.SUCCESS
                    if (!ok) {
                        runCatching { created?.shutdown() }
                        tts = null
                        ttsReady = false
                        val pending = pendingSpeak
                        pendingSpeak = null
                        if (pending != null && pending.seq == activeSeq) {
                            _speaking.value = false
                            pending.onError("系统离线 TTS 初始化失败，请在手机系统设置中检查文字转语音引擎")
                        }
                        return@launch
                    }
                    tts = created
                    ttsReady = true
                    val langRes = created?.setLanguage(Locale.SIMPLIFIED_CHINESE)
                    if (
                        langRes == TextToSpeech.LANG_MISSING_DATA ||
                            langRes == TextToSpeech.LANG_NOT_SUPPORTED
                    ) {
                        created?.setLanguage(Locale.getDefault())
                    }
                    created?.setOnUtteranceProgressListener(
                        object : UtteranceProgressListener() {
                            override fun onStart(utteranceId: String?) = Unit

                            override fun onDone(utteranceId: String?) {
                                scope.launch {
                                    if (utteranceId == "br_tts_$activeSeq") _speaking.value = false
                                }
                            }

                            @Deprecated("Deprecated in Java")
                            override fun onError(utteranceId: String?) {
                                scope.launch {
                                    if (utteranceId == "br_tts_$activeSeq") _speaking.value = false
                                }
                            }

                            override fun onError(utteranceId: String?, errorCode: Int) {
                                scope.launch {
                                    if (utteranceId == "br_tts_$activeSeq") _speaking.value = false
                                }
                            }

                            override fun onStop(utteranceId: String?, interrupted: Boolean) {
                                scope.launch {
                                    if (utteranceId == "br_tts_$activeSeq") _speaking.value = false
                                }
                            }
                        }
                    )
                    val pending = pendingSpeak
                    pendingSpeak = null
                    if (pending != null && pending.seq == activeSeq) {
                        speakWithAndroidEngine(pending.text, pending.config, pending.seq)
                    }
                }
            }
    }

    private fun speakWithAndroidEngine(text: String, config: TtsConfig, seq: Long) {
        val engine = tts
        if (engine == null) {
            if (seq == activeSeq) _speaking.value = false
            return
        }
        engine.setSpeechRate(config.speechRate.coerceIn(0.5f, 2.0f))
        engine.setPitch(config.pitch.coerceIn(0.5f, 2.0f))
        _speaking.value = true
        val res =
            engine.speak(
                text.take(3500),
                TextToSpeech.QUEUE_FLUSH,
                null,
                "br_tts_$seq",
            )
        if (res != TextToSpeech.SUCCESS && seq == activeSeq) {
            _speaking.value = false
        }
    }

    private suspend fun playAudioBytes(bytes: ByteArray, seq: Long, onError: (String) -> Unit) {
        val tmpFile =
            runCatching {
                    withContext(Dispatchers.IO) {
                        File(context.cacheDir, "tts_preview_$seq.mp3").apply { writeBytes(bytes) }
                    }
                }
                .getOrNull()
        if (seq != activeSeq) {
            tmpFile?.delete()
            return
        }
        if (tmpFile == null) {
            _speaking.value = false
            onError("音频缓存写入失败")
            return
        }
        var mp: MediaPlayer? = null
        try {
            releasePlayer()
            currentAudioFile = tmpFile
            mp =
                MediaPlayer().apply {
                    setDataSource(tmpFile.path)
                    setOnPreparedListener { readyPlayer ->
                        if (seq == activeSeq && player === readyPlayer) {
                            readyPlayer.start()
                        } else {
                            runCatching { readyPlayer.release() }
                            tmpFile.delete()
                        }
                    }
                    setOnCompletionListener { donePlayer ->
                        if (player === donePlayer) {
                            player = null
                            if (seq == activeSeq) _speaking.value = false
                        }
                        runCatching { donePlayer.release() }
                        tmpFile.delete()
                    }
                    setOnErrorListener { errPlayer, _, _ ->
                        if (player === errPlayer) {
                            player = null
                            if (seq == activeSeq) _speaking.value = false
                        }
                        runCatching { errPlayer.release() }
                        tmpFile.delete()
                        true
                    }
                    prepareAsync()
                }
            player = mp
        } catch (_: Throwable) {
            runCatching { mp?.release() }
            if (player === mp) player = null
            tmpFile.delete()
            if (seq == activeSeq) {
                _speaking.value = false
                onError("音频播放失败")
            }
        }
    }

    private fun releasePlayer() {
        val old = player
        player = null
        val oldFile = currentAudioFile
        currentAudioFile = null
        if (old != null) {
            runCatching {
                if (old.isPlaying) old.stop()
            }
            runCatching { old.release() }
        }
        oldFile?.delete()
    }

    private fun stopInternal() {
        activeSeq++
        synthJob?.cancel()
        synthJob = null
        pendingSpeak = null
        runCatching { tts?.stop() }
        releasePlayer()
        _speaking.value = false
    }

    fun stop() {
        scope.launch { stopInternal() }
    }
}
