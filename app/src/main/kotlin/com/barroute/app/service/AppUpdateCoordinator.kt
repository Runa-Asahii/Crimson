package com.barroute.app.service

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.content.FileProvider
import com.barroute.app.MainActivity
import com.barroute.app.R
import com.barroute.data.prefs.AppPreferencesRepository
import com.barroute.network.update.AppUpdateChecker
import com.barroute.network.update.ReleaseInfo
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext

enum class UpdatePhase { IDLE, CHECKING, AVAILABLE, UP_TO_DATE, DOWNLOADING, VERIFIED, LAUNCHED, NEEDS_INSTALL_PERMISSION, ERROR }

data class AppUpdateState(
    val phase: UpdatePhase = UpdatePhase.IDLE,
    val currentVersion: String = "",
    val latestVersion: String = "",
    val notes: String = "",
    val assetName: String = "",
    val assetSize: Long = 0,
    val available: Boolean = false,
    val ignored: Boolean = false,
    val received: Long = 0,
    val total: Long = -1,
    val message: String = "",
    val manual: Boolean = false,
) {
    val percent: Int get() = if (total > 0) ((received * 100) / total).toInt().coerceIn(0, 100) else 0
}

/** Android 侧应用更新协调器：缓存目录、并发锁、状态流、通知与系统安装器调起。 */
@Singleton
class AppUpdateCoordinator @Inject constructor(
    @ApplicationContext private val context: Context,
    private val prefs: AppPreferencesRepository,
) {
    private val _state = MutableStateFlow(AppUpdateState())
    val state: StateFlow<AppUpdateState> = _state
    private val downloading = AtomicBoolean(false)
    private val installing = AtomicBoolean(false)
    private val transferLock = Mutex()
    private val checking = Mutex()
    @Volatile private var latest: ReleaseInfo? = null
    @Volatile private var verifiedApk: File? = null
    @Volatile private var verifiedSha256: String? = null

    val currentVersion: String
        get() = runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
        }.getOrDefault("")

    private fun checker() = AppUpdateChecker(currentVersion.ifBlank { "0.0.0" })
    private fun updatesDir() = File(context.cacheDir, "updates")

    fun cleanCache() {
        if (downloading.get() || installing.get()) return
        updatesDir().listFiles()?.forEach { it.delete() }
        verifiedApk = null
        verifiedSha256 = null
    }

    /**
     * 检查更新。[manual] 为 false 时遵守「启动时自动检查更新」开关与 24 小时冷却；失败时静默。
     * 返回是否发现了应当提示的新版本。
     */
    suspend fun check(manual: Boolean): Boolean = withContext(Dispatchers.IO) {
        if (!checking.tryLock()) return@withContext false
        try {
            val p = prefs.flow.first()
            val now = System.currentTimeMillis()
            if (!manual && !AppUpdateChecker.autoCheckDue(p.autoCheckAppUpdates, p.lastUpdateCheckAt, now)) return@withContext false
            if (downloading.get() || installing.get()) return@withContext false
            cleanCache()
            val prevState = _state.value
            _state.update { it.copy(phase = UpdatePhase.CHECKING, manual = manual, message = "", currentVersion = currentVersion) }
            val result = try {
                checker().check()
            } catch (e: CancellationException) {
                _state.update { if (it.phase == UpdatePhase.CHECKING) prevState else it }
                throw e
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        phase = if (manual) UpdatePhase.ERROR else UpdatePhase.IDLE,
                        message = if (manual) "检查更新失败：" + (e.message ?: e.javaClass.simpleName) else "",
                    )
                }
                return@withContext false
            }
            prefs.change { it.copy(lastUpdateCheckAt = System.currentTimeMillis()) }
            latest = result.release
            val release = result.release
            val ignored = release != null && AppUpdateChecker.normalizeVersion(p.ignoredUpdateVersion) == release.version
            val prompt = release != null && AppUpdateChecker.shouldPrompt(result.available, release.version, p.ignoredUpdateVersion, manual)
            _state.value = AppUpdateState(
                phase = if (result.available) UpdatePhase.AVAILABLE else UpdatePhase.UP_TO_DATE,
                currentVersion = result.currentVersion,
                latestVersion = release?.version.orEmpty(),
                notes = release?.notes.orEmpty(),
                assetName = release?.apk?.name.orEmpty(),
                assetSize = release?.apk?.size ?: 0,
                available = result.available,
                ignored = ignored,
                manual = manual,
                message = if (result.available) "" else "当前已是最新版本 " + result.currentVersion,
            )
            if (prompt && !manual) release?.let { notifyOnce(it.version) }
            prompt
        } finally {
            checking.unlock()
        }
    }

    private suspend fun notifyOnce(version: String) {
        val p = prefs.flow.first()
        if (AppUpdateChecker.normalizeVersion(p.lastNotifiedUpdateVersion) == version) return
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val notified = runCatching {
            val manager = context.getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(NotificationChannel("app_updates", "应用更新", NotificationManager.IMPORTANCE_DEFAULT))
            val open = PendingIntent.getActivity(
                context, 0,
                Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val n = NotificationCompat.Builder(context, "app_updates")
                .setSmallIcon(R.drawable.bar_route)
                .setContentTitle("Crimson 有新版本 " + version)
                .setContentText("打开「工坊」查看更新日志并下载安装")
                .setAutoCancel(true)
                .setContentIntent(open)
                .build()
            manager.notify(4201, n)
        }.isSuccess
        if (notified) prefs.change { it.copy(lastNotifiedUpdateVersion = version) }
    }

    suspend fun ignore() {
        val v = _state.value.latestVersion
        if (v.isBlank()) return
        prefs.change { it.copy(ignoredUpdateVersion = v) }
        _state.update { it.copy(ignored = true) }
    }

    /** 内置下载并强制 SHA-256 校验。成功后状态为 VERIFIED。 */
    suspend fun download(): Boolean = withContext(Dispatchers.IO) {
        val release = latest ?: return@withContext false
        val apk = release.apk ?: return@withContext false
        if (!transferLock.tryLock()) return@withContext false
        downloading.set(true)
        try {
            verifiedApk = null
            verifiedSha256 = null
            val dir = updatesDir()
            dir.listFiles()?.forEach { it.delete() }
            dir.mkdirs()
            val safeName = apk.name.substringAfterLast('/').substringAfterLast('\\')
            if (safeName.isBlank() || safeName.contains("..")) throw IOException("更新资产名称无效")
            val dest = File(dir, safeName)
            _state.update { it.copy(phase = UpdatePhase.DOWNLOADING, received = 0, total = apk.size, message = "") }
            var lastEmit = 0L
            val verified = checker().downloadAndVerify(release, dest) { done, total ->
                val now = System.currentTimeMillis()
                if (now - lastEmit >= 150 || (total > 0 && done >= total)) {
                    lastEmit = now
                    _state.update { it.copy(received = done, total = if (total > 0) total else apk.size) }
                }
            }
            verifiedApk = verified.file
            verifiedSha256 = verified.sha256
            _state.update { it.copy(phase = UpdatePhase.VERIFIED, received = verified.size, message = "SHA-256 校验通过") }
            true
        } catch (e: CancellationException) {
            verifiedApk = null
            verifiedSha256 = null
            updatesDir().listFiles()?.forEach { it.delete() }
            _state.update { it.copy(phase = UpdatePhase.AVAILABLE, received = 0, message = "下载已取消") }
            throw e
        } catch (e: Exception) {
            verifiedApk = null
            verifiedSha256 = null
            updatesDir().listFiles()?.forEach { it.delete() }
            _state.update { it.copy(phase = UpdatePhase.ERROR, message = "下载或校验失败：" + (e.message ?: e.javaClass.simpleName)) }
            false
        } finally {
            downloading.set(false)
            transferLock.unlock()
        }
    }

    fun canInstall(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O || context.packageManager.canRequestPackageInstalls()

    fun installPermissionIntent(): Intent =
        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + context.packageName))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** 仅安装本协调器内存中已通过 SHA-256 校验的 APK（IO 线程复核哈希，避免主线程 ANR）。返回 false 表示需授权或校验失败。 */
    suspend fun install(): Boolean {
        if (!transferLock.tryLock()) return false
        installing.set(true)
        try {
            val apk = verifiedApk
            val expectedHash = verifiedSha256
            if (apk == null || expectedHash.isNullOrBlank()) {
                _state.update { it.copy(phase = UpdatePhase.ERROR, message = "没有已通过 SHA-256 校验的安装包，请重新下载") }
                return false
            }
            val valid = withContext(Dispatchers.IO) {
                runCatching {
                    if (!apk.isFile || apk.parentFile?.canonicalFile != updatesDir().canonicalFile) return@runCatching null
                    val md = java.security.MessageDigest.getInstance("SHA-256")
                    apk.inputStream().buffered(64 * 1024).use { input ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            md.update(buf, 0, n)
                        }
                    }
                    md.digest().joinToString("") { "%02x".format(it) }
                }.getOrNull()
            }
            if (valid != expectedHash.lowercase()) {
                verifiedApk = null
                verifiedSha256 = null
                withContext(Dispatchers.IO) { apk.delete() }
                _state.update { it.copy(phase = UpdatePhase.ERROR, message = "安装包完整性复核失败，已删除文件，请重新下载") }
                return false
            }
            if (!canInstall()) {
                _state.update { it.copy(phase = UpdatePhase.NEEDS_INSTALL_PERMISSION, message = "需要允许 Crimson 安装应用，授权后请返回继续安装") }
                return false
            }
            val launched = withContext(Dispatchers.Main.immediate) {
                runCatching {
                    val uri = FileProvider.getUriForFile(context, context.packageName + ".fileprovider", apk)
                    val intent = Intent(Intent.ACTION_VIEW)
                        .setDataAndType(uri, "application/vnd.android.package-archive")
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(intent)
                }.isSuccess
            }
            if (!launched) {
                _state.update { it.copy(phase = UpdatePhase.ERROR, message = "无法打开系统安装器") }
                return false
            }
            _state.update { it.copy(phase = UpdatePhase.LAUNCHED, message = "已打开系统安装器，请确认安装") }
            return true
        } finally {
            installing.set(false)
            transferLock.unlock()
        }
    }

    fun markPermissionPending() {
        _state.update { it.copy(phase = UpdatePhase.NEEDS_INSTALL_PERMISSION) }
    }
}
