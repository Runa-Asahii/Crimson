package com.barroute.network.extensions

import com.barroute.engine.cardio.safeEntry
import com.barroute.engine.extensions.ExtensionManifestParser
import com.barroute.engine.model.AppError
import com.barroute.engine.model.InstalledExtension
import com.barroute.engine.model.TtsConfig
import com.barroute.engine.model.newId
import com.barroute.engine.model.now
import com.barroute.network.provider.ProviderException
import com.barroute.network.security.PrivateNetworkSecurityInterceptor
import com.barroute.network.security.safeClient
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.util.concurrent.TimeUnit.SECONDS
import java.util.zip.ZipInputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.Request

private const val MAX_EXTENSION_ARCHIVE_BYTES = 64L * 1024 * 1024
private const val MAX_EXTENSION_FILES = 6000

/**
 * SillyTavern 第三方扩展在线/离线安装器：
 * 支持直接粘贴 GitHub / GitLab / Gitee / GitCode 仓库 URL（含可选分支/Tag）或导入本地 `.zip` 包，
 * 流式下载并解包校验 manifest.json 后，通过带回滚保护的原子替换安装到 `filesDir/extensions/<slug>`。
 */
object ExtensionInstaller {
    private val client by lazy {
        safeClient()
            .newBuilder()
            .followRedirects(false)
            .followSslRedirects(false)
            .connectTimeout(20, SECONDS)
            .readTimeout(90, SECONDS)
            .build()
    }

    private fun extractBranchFromUrl(candidateUrl: String, fallback: String): String {
        val ghHead = Regex("""/archive/refs/(?:heads|tags)/(.+)\.zip$""", RegexOption.IGNORE_CASE)
        val glArch = Regex("""/-/archive/([^/]+)/[^/]+\.zip$""", RegexOption.IGNORE_CASE)
        val gtArch = Regex("""/repository/archive/(.+)\.zip$""", RegexOption.IGNORE_CASE)
        return ghHead.find(candidateUrl)?.groupValues?.get(1)
            ?: glArch.find(candidateUrl)?.groupValues?.get(1)
            ?: gtArch.find(candidateUrl)?.groupValues?.get(1)
            ?: fallback
    }

    suspend fun installFromGitUrl(
        rawUrl: String,
        branch: String,
        appFilesRoot: File,
        installForAll: Boolean = true,
        existingSettingsJson: String = "{}",
    ): Result<InstalledExtension> =
        withContext(Dispatchers.IO) {
            runCatching {
                    val resolved = ExtensionManifestParser.resolveGitUrl(rawUrl, branch)
                    val extRoot = File(appFilesRoot, "extensions").apply { mkdirs() }
                    val tempZip = File.createTempFile("ext_dl_", ".zip", extRoot)
                    try {
                        var downloaded = false
                        var matchedBranch = resolved.branchLabel
                        var lastCode = 0
                        var lastError: Throwable? = null
                        for (candidateUrl in resolved.candidateArchiveUrls) {
                            currentCoroutineContext().ensureActive()
                            val req =
                                Request.Builder()
                                    .url(candidateUrl)
                                    .header("User-Agent", "Crimson/1.3 SillyTavern-Compatible")
                                    .header("Accept", "application/zip, application/octet-stream, */*")
                                    .build()
                            val directLan =
                                if (PrivateNetworkSecurityInterceptor.local(req.url.host)) {
                                    Triple(req.url.scheme.lowercase(), req.url.host.lowercase(), req.url.port)
                                } else null
                            val attempt =
                                runCatching {
                                        PrivateNetworkSecurityInterceptor.executePublicRedirects(
                                                client,
                                                req,
                                                allowSameLanOrigin = directLan,
                                            )
                                            .use { resp ->
                                            lastCode = resp.code
                                            if (!resp.isSuccessful) return@use false
                                            val body = resp.body ?: return@use false
                                            var total = 0L
                                            val header = ByteArray(4)
                                            var headerFilled = 0
                                            FileOutputStream(tempZip).use { fos ->
                                                val buf = ByteArray(16384)
                                                body.byteStream().use { ins ->
                                                    while (true) {
                                                        val n = ins.read(buf)
                                                        if (n < 0) break
                                                        if (headerFilled < 4) {
                                                            val take = minOf(4 - headerFilled, n)
                                                            System.arraycopy(
                                                                buf,
                                                                0,
                                                                header,
                                                                headerFilled,
                                                                take,
                                                            )
                                                            headerFilled += take
                                                        }
                                                        total += n
                                                        require(total <= MAX_EXTENSION_ARCHIVE_BYTES) {
                                                            "扩展包体积超过 64MB 安全上限"
                                                        }
                                                        fos.write(buf, 0, n)
                                                    }
                                                }
                                            }
                                            // 验证 ZIP 魔数 PK (0x50, 0x4B)
                                            headerFilled >= 4 &&
                                                header[0] == 0x50.toByte() &&
                                                header[1] == 0x4B.toByte()
                                        }
                                    }
                                    .onFailure { err ->
                                        if (err is CancellationException) throw err
                                        lastError = err
                                    }
                            if (attempt.getOrDefault(false)) {
                                downloaded = true
                                matchedBranch =
                                    extractBranchFromUrl(candidateUrl, resolved.branchLabel)
                                break
                            }
                        }
                        if (!downloaded) {
                            throw ProviderException(
                                AppError.Unknown(
                                    lastCode.takeIf { it > 0 },
                                    lastError?.message
                                        ?: "无法下载该扩展仓库（HTTP $lastCode），请检查地址、分支名或手机代理/网络状态。",
                                )
                            )
                        }
                        FileInputStream(tempZip).use { fis ->
                            installFromZipStreamInternal(
                                zipStream = fis,
                                rawSlug = resolved.slug,
                                sourceUrl = resolved.normalizedRepoUrl,
                                branch = matchedBranch,
                                appFilesRoot = appFilesRoot,
                                installForAll = installForAll,
                                existingSettingsJson = existingSettingsJson,
                            )
                        }
                    } finally {
                        tempZip.delete()
                    }
                }
                .onFailure { if (it is CancellationException) throw it }
        }

    suspend fun installFromZipBytes(
        bytes: ByteArray,
        displayHint: String,
        appFilesRoot: File,
        installForAll: Boolean = true,
    ): Result<InstalledExtension> =
        withContext(Dispatchers.IO) {
            runCatching {
                    require(bytes.size <= MAX_EXTENSION_ARCHIVE_BYTES) { "扩展包体积超过 64MB 安全上限" }
                    bytes.inputStream().use { ins ->
                        installFromZipStreamInternal(
                            zipStream = ins,
                            rawSlug = displayHint,
                            sourceUrl = "local://$displayHint",
                            branch = "",
                            appFilesRoot = appFilesRoot,
                            installForAll = installForAll,
                            existingSettingsJson = "{}",
                        )
                    }
                }
                .onFailure { if (it is CancellationException) throw it }
        }

    private fun installFromZipStreamInternal(
        zipStream: InputStream,
        rawSlug: String,
        sourceUrl: String,
        branch: String,
        appFilesRoot: File,
        installForAll: Boolean,
        existingSettingsJson: String,
    ): InstalledExtension {
        val slug = ExtensionManifestParser.sanitizeSlug(rawSlug)
        val extRoot = File(appFilesRoot, "extensions").apply { mkdirs() }
        val extRootCanon = extRoot.canonicalFile.toPath()
        val finalDir = File(extRoot, slug)
        require(finalDir.canonicalFile.toPath().parent == extRootCanon) { "非法扩展目录名：$slug" }

        val rawStaging = File(extRoot, ".raw_${slug}_${newId()}")
        val finalStaging = File(extRoot, ".staging_${slug}_${newId()}")
        try {
            rawStaging.mkdirs()
            val rawStagingCanon = rawStaging.canonicalFile.toPath()
            val extractedPaths = mutableListOf<String>()
            var totalUnpacked = 0L
            var entryCount = 0
            ZipInputStream(zipStream).use { z ->
                val buf = ByteArray(16384)
                while (true) {
                    val entry = z.nextEntry ?: break
                    require(++entryCount <= MAX_EXTENSION_FILES) { "扩展文件数超过上限" }
                    val normalized = entry.name.replace('\\', '/').removePrefix("./")
                    if (
                        entry.isDirectory ||
                            normalized.isEmpty() ||
                            normalized.startsWith("__MACOSX/")
                    ) {
                        continue
                    }
                    val cleanPath = safeEntry(normalized)
                    val target = File(rawStaging, cleanPath)
                    val parentTarget = target.parentFile ?: rawStaging
                    require(target.canonicalFile.toPath().startsWith(rawStagingCanon)) {
                        "非法路径：$cleanPath"
                    }
                    parentTarget.mkdirs()
                    FileOutputStream(target).use { fos ->
                        while (true) {
                            val n = z.read(buf)
                            if (n < 0) break
                            totalUnpacked += n
                            require(totalUnpacked <= MAX_EXTENSION_ARCHIVE_BYTES) {
                                "扩展解压体积超过 64MB 上限"
                            }
                            fos.write(buf, 0, n)
                        }
                    }
                    extractedPaths += cleanPath
                }
            }
            require(extractedPaths.isNotEmpty()) { "扩展压缩包为空" }

            // 自动剥离 GitHub / GitLab 归档的唯一顶层包装目录（如 JS-Slash-Runner-main/）
            val topSegments = extractedPaths.map { it.substringBefore('/') }.distinct()
            val hasSingleRootDir = topSegments.size == 1 && extractedPaths.all { '/' in it }
            val strippedRoot =
                if (hasSingleRootDir) File(rawStaging, topSegments.first()) else rawStaging
            val strippedPaths =
                if (hasSingleRootDir) {
                    val prefix = topSegments.first() + "/"
                    extractedPaths.map { it.removePrefix(prefix) }.filter { it.isNotEmpty() }
                } else extractedPaths

            val manifestKey =
                strippedPaths
                    .filter { it.equals("manifest.json", true) || it.endsWith("/manifest.json", true) }
                    .minByOrNull { it.count { ch -> ch == '/' } }
            val manifestDirRel =
                manifestKey?.substringBeforeLast('/', "")?.takeIf { it.isNotEmpty() }
            val sourceRoot =
                if (manifestDirRel != null) File(strippedRoot, manifestDirRel) else strippedRoot

            val parsed =
                if (manifestKey != null) {
                    val manifestFile = File(strippedRoot, manifestKey)
                    ExtensionManifestParser.parseManifest(
                        manifestFile.readText(Charsets.UTF_8),
                        fallbackName = slug,
                    )
                } else {
                    val fallbackJs =
                        listOf("index.js", "dist/index.js", "main.js").firstOrNull {
                            File(sourceRoot, it).isFile
                        }
                            ?: throw IllegalArgumentException(
                                "压缩包中未找到 SillyTavern 扩展所需的 manifest.json"
                            )
                    ExtensionManifestParser.parseManifest(
                        """{"display_name":"$slug","js":"$fallbackJs"}""",
                        fallbackName = slug,
                    )
                }

            // 将定位好的扩展根目录搬入 finalStaging，再与 finalDir 原子交换（失败自动回滚）
            if (!sourceRoot.renameTo(finalStaging)) {
                sourceRoot.copyRecursively(finalStaging, overwrite = true)
            }
            val backupDir = File(extRoot, ".backup_${slug}_${newId()}")
            val hadExisting = finalDir.exists()
            var backupReady = false
            var restored = !hadExisting
            try {
                if (hadExisting) {
                    if (!finalDir.renameTo(backupDir)) {
                        finalDir.copyRecursively(backupDir, overwrite = true)
                        backupReady = true
                        check(finalDir.deleteRecursively()) { "无法清理旧扩展目录：$slug" }
                    } else {
                        backupReady = true
                    }
                }
                if (!finalStaging.renameTo(finalDir)) {
                    finalStaging.copyRecursively(finalDir, overwrite = true)
                    finalStaging.deleteRecursively()
                }
                restored = true
            } catch (swapErr: Throwable) {
                if (backupReady && backupDir.exists()) {
                    runCatching { if (finalDir.exists()) finalDir.deleteRecursively() }
                    restored =
                        backupDir.renameTo(finalDir) ||
                            runCatching {
                                backupDir.copyRecursively(finalDir, overwrite = true)
                                true
                            }.getOrDefault(false)
                }
                throw swapErr
            } finally {
                if (restored && backupDir.exists()) backupDir.deleteRecursively()
            }

            val ts = now()
            return InstalledExtension(
                id = slug,
                displayName = parsed.displayName,
                sourceUrl = sourceUrl,
                branch = branch,
                version = parsed.version,
                author = parsed.author,
                homePage = parsed.homePage.ifBlank { sourceUrl },
                jsEntry = parsed.jsEntry,
                cssEntry = parsed.cssEntry,
                loadingOrder = parsed.loadingOrder,
                enabled = true,
                installForAll = installForAll,
                localDir = finalDir.path,
                settingsJson = existingSettingsJson,
                installedAt = ts,
                updatedAt = ts,
            )
        } finally {
            rawStaging.deleteRecursively()
            finalStaging.deleteRecursively()
        }
    }

    fun deleteExtensionFiles(ext: InstalledExtension, appFilesRoot: File) {
        if (ext.localDir.isBlank()) return
        runCatching {
            val base = File(appFilesRoot, "extensions").canonicalFile.toPath()
            val target = File(ext.localDir).canonicalFile
            val targetPath = target.toPath()
            if (targetPath != base && targetPath.startsWith(base) && target.exists()) {
                target.deleteRecursively()
            }
        }
    }

    /** 保持向后兼容的委托入口，实际实现位于 [OpenAiTtsClient]。 */
    suspend fun synthesizeOpenAiSpeech(
        config: TtsConfig,
        apiKey: String?,
        text: String,
    ): Result<ByteArray> = OpenAiTtsClient.synthesize(config, apiKey, text)
}
