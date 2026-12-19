package com.barroute.network.update

import com.barroute.network.security.PrivateNetworkSecurityInterceptor
import com.barroute.network.security.safeClient
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

/** GitHub Release 中的一个资产。 */
data class UpdateAsset(val name: String, val url: String, val size: Long)

/** 解析后的最新正式版信息。 */
data class ReleaseInfo(
    val version: String,
    val tag: String,
    val notes: String,
    val publishedAt: String,
    val apk: UpdateAsset?,
    val sums: UpdateAsset?,
)

data class UpdateCheckResult(
    val currentVersion: String,
    val release: ReleaseInfo?,
    val available: Boolean,
)

data class VerifiedDownload(val file: File, val size: Long, val sha256: String)

/**
 * 应用更新检查与下载（纯 JVM，不依赖 Android SDK）。
 * 所有网络请求都经 [PrivateNetworkSecurityInterceptor.executePublicRedirects] 手工逐跳校验：
 * 仅 HTTPS、DNS 锁定公网 IP、关闭自动重定向，并附加 GitHub 官方地址逐跳白名单。
 */
class AppUpdateChecker(
    private val currentVersion: String,
    private val client: OkHttpClient = safeClient(),
    private val latestUrl: String = LATEST_URL,
    private val executor: (OkHttpClient, Request, (HttpUrl) -> Boolean) -> okhttp3.Response =
        { c, r, hop ->
            PrivateNetworkSecurityInterceptor.executePublicRedirects(c, r, hopAllowed = hop)
        },
) {
    companion object {
        const val REPO = "Runa-Asahii/Crimson"
        const val LATEST_URL = "https://api.github.com/repos/$REPO/releases/latest"
        const val RELEASES_PAGE = "https://github.com/$REPO/releases"
        const val MAX_RELEASE_JSON = 1024 * 1024
        const val MAX_SUMS = 64 * 1024
        const val MAX_DOWNLOAD = 256L * 1024 * 1024
        const val DAY_MS = 24L * 60 * 60 * 1000

        /** 解析稳定版 SemVer（允许 v/V 前缀）；预发布（含 -）、构建元数据（含 +）或非三段纯数字返回 null。 */
        fun parseSemVer(raw: String): List<Long>? {
            var t = raw.trim()
            if (t.startsWith("v") || t.startsWith("V")) t = t.substring(1)
            if (t.isEmpty() || t.contains('-') || t.contains('+')) return null
            val parts = t.split('.')
            if (parts.size != 3) return null
            return parts.map { p ->
                if (p.isEmpty() || p.length > 18 || !p.all { it in '0'..'9' }) return null
                if (p.length > 1 && p.startsWith("0")) return null
                p.toLong()
            }
        }

        fun isNewer(latest: String, current: String): Boolean {
            val a = parseSemVer(latest) ?: return false
            val b = parseSemVer(current) ?: return false
            for (i in 0..2) if (a[i] != b[i]) return a[i] > b[i]
            return false
        }

        /** 启动自动检查节流：开关关闭、或距上次检查不足 24 小时则不检查；时钟回拨视为到期。 */
        fun autoCheckDue(enabled: Boolean, lastCheckAt: Long, now: Long): Boolean =
            enabled && (lastCheckAt <= 0L || now < lastCheckAt || now - lastCheckAt >= DAY_MS)

        fun normalizeVersion(v: String): String = v.trim().removePrefix("v").removePrefix("V")

        /** 是否提示用户：有新版本，且（手动检查 或 该版本未被忽略）。 */
        fun shouldPrompt(available: Boolean, latest: String, ignored: String, manual: Boolean): Boolean =
            available && (manual || normalizeVersion(ignored) != normalizeVersion(latest))

        private fun portOk(url: HttpUrl) = url.port == 443

        fun apiHopAllowed(url: HttpUrl): Boolean =
            url.isHttps && portOk(url) && url.username.isEmpty() && url.password.isEmpty() &&
                url.host.equals("api.github.com", ignoreCase = true)

        fun downloadHopAllowed(hop: Int, url: HttpUrl): Boolean {
            if (!url.isHttps || !portOk(url) || url.username.isNotEmpty() || url.password.isNotEmpty()) return false
            val host = url.host.lowercase()
            val officialPath = url.encodedPath.startsWith("/$REPO/releases/download/")
            return if (hop == 0) host == "github.com" && officialPath
            else host == "objects.githubusercontent.com" ||
                host == "release-assets.githubusercontent.com" ||
                (host == "github.com" && officialPath)
        }

        private fun str(o: JsonObject, k: String): String = (o[k] as? JsonPrimitive)?.contentOrNull.orEmpty()
        private fun bool(o: JsonObject, k: String): Boolean = (o[k] as? JsonPrimitive)?.booleanOrNull ?: false

        /** 解析 latest Release JSON；draft / prerelease / 含 - 的 tag 返回 null（无可用稳定更新）。 */
        fun parseRelease(text: String): ReleaseInfo? {
            val root = Json.parseToJsonElement(text) as? JsonObject ?: throw IOException("Release 信息格式错误")
            if (bool(root, "draft") || bool(root, "prerelease")) return null
            val tag = str(root, "tag_name").trim()
            if (tag.contains('-')) return null
            val v = parseSemVer(tag) ?: return null
            val assets = (root["assets"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.map {
                UpdateAsset(str(it, "name"), str(it, "browser_download_url"), (it["size"] as? JsonPrimitive)?.longOrNull ?: 0L)
            }
            return ReleaseInfo(
                version = v.joinToString("."),
                tag = tag,
                notes = str(root, "body").take(20000),
                publishedAt = str(root, "published_at"),
                apk = assets.firstOrNull { it.name.lowercase().endsWith("-android-universal.apk") },
                sums = assets.firstOrNull { it.name == "SHA256SUMS.txt" },
            )
        }

        /** 解析 SHA256SUMS.txt：兼容 "<hex>  <name>"、"<hex> *<name>"、大小写 hex 与 ./ 前缀；遇到同名重复条目一律 fail-closed 返回 null。 */
        fun parseSha256Sums(text: String, target: String): String? {
            var found: String? = null
            for (raw in text.removePrefix("\uFEFF").lines()) {
                val line = raw.trim()
                if (line.length < 66) continue
                val hash = line.substring(0, 64)
                if (!hash.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) continue
                val sep = line[64]
                if (sep != ' ' && sep != '\t') continue
                var name = line.substring(64).trimStart()
                if (name.startsWith("*")) name = name.substring(1)
                while (name.startsWith("./")) name = name.substring(2)
                if (name == target) {
                    if (found != null) return null
                    found = hash.lowercase()
                }
            }
            return found
        }

        fun sha256(bytes: ByteArray): String =
            MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    }

    private fun request(url: String, accept: String, apiVersion: Boolean = false): Request =
        Request.Builder()
            .url(url)
            .header("User-Agent", "crimson/$currentVersion (+https://github.com/$REPO)")
            .header("Accept", accept)
            .apply { if (apiVersion) header("X-GitHub-Api-Version", "2022-11-28") }
            .get()
            .build()

    private fun fetchBytes(
        url: String,
        max: Int,
        accept: String,
        apiVersion: Boolean = false,
        hop: (Int, HttpUrl) -> Boolean,
    ): ByteArray {
        var index = 0
        executor(client, request(url, accept, apiVersion)) { u -> hop(index++, u) }.use { resp ->
            if (!resp.isSuccessful) throw IOException("HTTP " + resp.code)
            val body = resp.body ?: throw IOException("响应为空")
            val source = body.source()
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(16 * 1024)
            while (true) {
                val n = source.read(buf)
                if (n < 0) break
                if (out.size() + n > max) throw IOException("响应超过大小上限")
                out.write(buf, 0, n)
            }
            return out.toByteArray()
        }
    }

    /** 查询最新正式版。网络或解析失败直接抛出 IOException。 */
    fun check(): UpdateCheckResult {
        val text = String(fetchBytes(latestUrl, MAX_RELEASE_JSON, "application/vnd.github+json", apiVersion = true) { _, u -> apiHopAllowed(u) }, Charsets.UTF_8)
        val release = parseRelease(text)
        val available = release?.apk != null && isNewer(release.version, currentVersion)
        return UpdateCheckResult(currentVersion, release, available)
    }

    /**
     * 下载并强制校验 APK 到 [destFile]。缺少 SHA256SUMS.txt、缺少对应条目或哈希不一致时删除 [destFile] 并抛错。
     * [onProgress] 回调 (已下载字节, 总字节或 -1)。
     */
    fun downloadAndVerify(release: ReleaseInfo, destFile: File, onProgress: (Long, Long) -> Unit = { _, _ -> }): VerifiedDownload {
        try {
            val apk = release.apk ?: throw IOException("Release 中没有 Android 安装包")
            val sums = release.sums ?: throw IOException("Release 缺少 SHA256SUMS.txt，已拒绝下载安装")
            val sumsText = String(fetchBytes(sums.url, MAX_SUMS, "application/octet-stream", hop = ::downloadHopAllowed), Charsets.UTF_8)
            val expected = parseSha256Sums(sumsText, apk.name)
                ?: throw IOException("SHA256SUMS.txt 中没有 " + apk.name + " 的校验值，已拒绝安装")
            destFile.parentFile?.mkdirs()
            val digest = MessageDigest.getInstance("SHA-256")
            var done = 0L
            var index = 0
            executor(client, request(apk.url, "application/octet-stream")) { u -> downloadHopAllowed(index++, u) }.use { resp ->
                if (!resp.isSuccessful) throw IOException("HTTP " + resp.code)
                val body = resp.body ?: throw IOException("响应为空")
                val total = body.contentLength()
                if (total > MAX_DOWNLOAD) throw IOException("更新包超过大小上限")
                onProgress(0, total)
                body.byteStream().use { input ->
                    destFile.outputStream().use { out ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            if (Thread.currentThread().isInterrupted) throw java.io.InterruptedIOException("下载已取消")
                            val n = input.read(buf)
                            if (n < 0) break
                            done += n
                            if (done > MAX_DOWNLOAD) throw IOException("更新包超过大小上限")
                            digest.update(buf, 0, n)
                            out.write(buf, 0, n)
                            onProgress(done, total)
                        }
                    }
                }
            }
            val actual = digest.digest().joinToString("") { "%02x".format(it) }
            if (actual != expected) throw IOException("SHA-256 校验失败，文件可能已被篡改，已删除下载内容")
            return VerifiedDownload(destFile, done, actual)
        } catch (e: Throwable) {
            destFile.delete()
            throw e
        }
    }
}
