package com.barroute.engine.extensions

import com.barroute.engine.cardio.safeEntry
import com.barroute.engine.model.CharacterAsset
import com.barroute.engine.model.InstalledExtension
import com.barroute.engine.model.now
import com.barroute.engine.model.num
import com.barroute.engine.model.obj
import com.barroute.engine.model.str
import kotlinx.serialization.json.JsonObject

data class ParsedExtensionManifest(
    val displayName: String,
    val jsEntry: String,
    val cssEntry: String,
    val author: String,
    val version: String,
    val homePage: String,
    val loadingOrder: Int,
)

data class ResolvedGitArchive(
    val slug: String,
    val normalizedRepoUrl: String,
    val candidateArchiveUrls: List<String>,
    val branchLabel: String,
)

/**
 * 酒馆第三方扩展 manifest.json 解析与 Git URL 归档地址解析器：
 * 支持 GitHub、GitLab、Gitee、GitCode 以及直接 `.zip` 扩展包链接，
 * 无需手机安装 git 命令行即可像 SillyTavern 一样输入 Git URL 在线安装扩展。
 */
object ExtensionManifestParser {
    private val githubRe =
        Regex(
            """^https?://(?:www\.)?github\.com/([^/\s]+)/([^/\s#?]+?)(?:\.git)?(?:/tree/([^\s#?]+?))?/?(?:[?#].*)?$""",
            RegexOption.IGNORE_CASE,
        )
    private val gitlabRe =
        Regex(
            """^https?://(?:www\.)?gitlab\.com/([^/\s]+)/([^/\s#?]+?)(?:\.git)?(?:/-/tree/([^\s#?]+?))?/?(?:[?#].*)?$""",
            RegexOption.IGNORE_CASE,
        )
    private val giteeRe =
        Regex(
            """^https?://(?:www\.)?gitee\.com/([^/\s]+)/([^/\s#?]+?)(?:\.git)?(?:/tree/([^\s#?]+?))?/?(?:[?#].*)?$""",
            RegexOption.IGNORE_CASE,
        )
    private val gitcodeRe =
        Regex(
            """^https?://(?:www\.)?gitcode\.(?:com|net)/([^/\s]+)/([^/\s#?]+?)(?:\.git)?(?:/tree/([^\s#?]+?))?/?(?:[?#].*)?$""",
            RegexOption.IGNORE_CASE,
        )
    private val slugCleanRe = Regex("""[^a-zA-Z0-9._-]+""")
    private val multiDotRe = Regex("""\.{2,}""")

    fun sanitizeSlug(raw: String): String =
        raw.trim()
            .removeSuffix(".git")
            .removeSuffix(".zip")
            .replace(slugCleanRe, "_")
            .replace(multiDotRe, "_")
            .trim('_', '.')
            .ifBlank { "ext_${now()}" }
            .take(64)

    private fun validateSegment(raw: String, label: String): String {
        val seg = raw.trim()
        require(seg.isNotEmpty() && seg != "." && seg != ".." && seg.none { it == '/' || it == '\\' || it == '?' || it == '#' || it.code < 0x20 || it.code == 0x7f }) {
            "$label 包含非法路径字符"
        }
        return seg
    }

    private fun validateAndEncodeBranch(raw: String): String {
        val trimmed = raw.trim().trim('/')
        if (trimmed.isEmpty()) return ""
        require(trimmed.none { it == '\\' || it == '?' || it == '#' || it.code < 0x20 || it.code == 0x7f }) {
            "分支名包含非法字符"
        }
        val parts = trimmed.split('/')
        require(parts.all { it.isNotEmpty() && it != "." && it != ".." }) {
            "分支名包含非法路径段"
        }
        return parts.joinToString("/") { seg ->
            java.net.URLEncoder.encode(seg, "UTF-8").replace("+", "%20")
        }
    }

    fun resolveGitUrl(rawUrl: String, requestedBranch: String = ""): ResolvedGitArchive {
        val url = rawUrl.trim()
        require(url.startsWith("https://", true) || url.startsWith("http://", true)) {
            "请输入有效的 http(s) Git 仓库或 ZIP 地址"
        }
        val explicitBranch = requestedBranch.trim().trim('/')
        val safeExplicit = validateAndEncodeBranch(explicitBranch)
        githubRe.matchEntire(url)?.let { m ->
            val owner = validateSegment(m.groupValues[1], "仓库作者")
            val repo = validateSegment(m.groupValues[2], "仓库名")
            val urlBranch = m.groupValues[3].trim('/')
            val safeUrlBranch = validateAndEncodeBranch(urlBranch)
            val branches =
                listOf(safeExplicit, safeUrlBranch, "main", "master")
                    .filter { it.isNotBlank() }
                    .distinct()
            val archives =
                branches.flatMap { br ->
                    listOf(
                        "https://github.com/$owner/$repo/archive/refs/heads/$br.zip",
                        "https://github.com/$owner/$repo/archive/refs/tags/$br.zip",
                    )
                }
            return ResolvedGitArchive(
                slug = sanitizeSlug(repo),
                normalizedRepoUrl = "https://github.com/$owner/$repo",
                candidateArchiveUrls = archives,
                branchLabel = explicitBranch.ifBlank { urlBranch.ifBlank { "main" } },
            )
        }
        gitlabRe.matchEntire(url)?.let { m ->
            val owner = validateSegment(m.groupValues[1], "仓库作者")
            val repo = validateSegment(m.groupValues[2], "仓库名")
            val urlBranch = m.groupValues[3].trim('/')
            val safeUrlBranch = validateAndEncodeBranch(urlBranch)
            val branches =
                listOf(safeExplicit, safeUrlBranch, "main", "master")
                    .filter { it.isNotBlank() }
                    .distinct()
            val archives =
                branches.map { br ->
                    "https://gitlab.com/$owner/$repo/-/archive/$br/$repo-$br.zip"
                }
            return ResolvedGitArchive(
                slug = sanitizeSlug(repo),
                normalizedRepoUrl = "https://gitlab.com/$owner/$repo",
                candidateArchiveUrls = archives,
                branchLabel = explicitBranch.ifBlank { urlBranch.ifBlank { "main" } },
            )
        }
        giteeRe.matchEntire(url)?.let { m ->
            val owner = validateSegment(m.groupValues[1], "仓库作者")
            val repo = validateSegment(m.groupValues[2], "仓库名")
            val urlBranch = m.groupValues[3].trim('/')
            val safeUrlBranch = validateAndEncodeBranch(urlBranch)
            val branches =
                listOf(safeExplicit, safeUrlBranch, "main", "master")
                    .filter { it.isNotBlank() }
                    .distinct()
            val archives =
                branches.map { br ->
                    "https://gitee.com/$owner/$repo/repository/archive/$br.zip"
                }
            return ResolvedGitArchive(
                slug = sanitizeSlug(repo),
                normalizedRepoUrl = "https://gitee.com/$owner/$repo",
                candidateArchiveUrls = archives,
                branchLabel = explicitBranch.ifBlank { urlBranch.ifBlank { "main" } },
            )
        }
        gitcodeRe.matchEntire(url)?.let { m ->
            val owner = validateSegment(m.groupValues[1], "仓库作者")
            val repo = validateSegment(m.groupValues[2], "仓库名")
            val urlBranch = m.groupValues[3].trim('/')
            val safeUrlBranch = validateAndEncodeBranch(urlBranch)
            val branches =
                listOf(safeExplicit, safeUrlBranch, "main", "master")
                    .filter { it.isNotBlank() }
                    .distinct()
            val archives =
                branches.map { br ->
                    "https://gitcode.com/$owner/$repo/repository/archive/$br.zip"
                }
            return ResolvedGitArchive(
                slug = sanitizeSlug(repo),
                normalizedRepoUrl = "https://gitcode.com/$owner/$repo",
                candidateArchiveUrls = archives,
                branchLabel = explicitBranch.ifBlank { urlBranch.ifBlank { "main" } },
            )
        }
        val tailName =
            url.substringBefore('?')
                .substringBefore('#')
                .trimEnd('/')
                .substringAfterLast('/')
                .ifBlank { "extension" }
        return ResolvedGitArchive(
            slug = sanitizeSlug(tailName),
            normalizedRepoUrl = url,
            candidateArchiveUrls = listOf(url),
            branchLabel = explicitBranch,
        )
    }

    private fun cleanManifestEntryPath(raw: String): String {
        val cleaned = raw.trim().replace('\\', '/').removePrefix("./")
        if (cleaned.isEmpty()) return ""
        return safeEntry(cleaned)
    }

    fun parseManifest(rawJson: String, fallbackName: String): ParsedExtensionManifest {
        val o: JsonObject = rawJson.removePrefix("\uFEFF").obj()
        val display =
            o.str("display_name")
                .ifBlank { o.str("name") }
                .ifBlank { fallbackName }
        val home = o.str("homePage").ifBlank { o.str("homepage") }
        val rawJs = o.str("js").ifBlank { "index.js" }
        val rawCss = o.str("css")
        return ParsedExtensionManifest(
            displayName = display,
            jsEntry = cleanManifestEntryPath(rawJs),
            cssEntry = cleanManifestEntryPath(rawCss),
            author = o.str("author"),
            version = o.str("version"),
            homePage = home,
            loadingOrder = o.num("loading_order", 100),
        )
    }

    fun isJsSlashRunner(ext: InstalledExtension): Boolean {
        val haystack = "${ext.id} ${ext.displayName} ${ext.sourceUrl} ${ext.homePage}".lowercase()
        return "js-slash-runner" in haystack || "tavernhelper" in haystack || "酒馆助手" in haystack
    }
}

/**
 * 情绪差分立绘匹配器（复刻酒馆 Expressions 扩展）：
 * 根据角色最新一条回复的情绪线索，自动匹配 CCv3/.charx 内嵌差分立绘资源。
 */
object ExpressionMatcher {
    private val imageExts = setOf("png", "webp", "jpg", "jpeg", "gif")
    private val buckets: List<Pair<List<String>, List<String>>> =
        listOf(
            listOf("happy", "joy", "smile", "laugh", "grin", "开心", "高兴", "微笑", "笑") to
                listOf("微笑", "轻笑", "笑起来", "开心", "高兴", "眉眼弯弯", "嘴角上扬", "雀跃", "笑意", "smile", "laugh", "happy", "grin", "cheerful"),
            listOf("angry", "mad", "annoyed", "furious", "生气", "愤怒", "怒", "生闷气") to
                listOf("皱眉", "冷哼", "生气", "愤怒", "瞪", "咬牙", "发火", "怒", "烦躁", "angry", "furious", "glare", "snarl"),
            listOf("shy", "blush", "embarrassed", "bashful", "害羞", "脸红", "羞", "娇羞") to
                listOf("脸红", "耳根发烫", "害羞", "羞怯", "低下头", "支支吾吾", "泛红", "不好意思", "blush", "shy", "embarrassed"),
            listOf("sad", "cry", "tears", "sorrow", "depressed", "悲伤", "伤心", "哭", "难过") to
                listOf("眼眶", "泪", "哭", "悲伤", "难过", "失落", "低落", "叹气", "委屈", "sad", "cry", "tears", "sorrow"),
            listOf("surprised", "shock", "shocked", "amazed", "惊讶", "震惊", "惊") to
                listOf("一愣", "瞪大", "惊讶", "震惊", "错愕", "吃惊", "不可置信", "愕然", "surprised", "shocked", "gasp"),
            listOf("love", "affection", "flirt", "aroused", "心动", "爱", "温柔", "暧昧") to
                listOf("温柔", "凝视", "心动", "依偎", "轻吻", "迷离", "缠绵", "情动", "love", "tender", "affection"),
            listOf("fear", "scared", "nervous", "anxious", "害怕", "紧张", "恐惧") to
                listOf("发抖", "颤抖", "害怕", "紧张", "不安", "恐惧", "缩了缩", "fear", "scared", "tremble", "nervous"),
        )

    private fun cueMatches(lowerText: String, cue: String): Boolean {
        val isAscii = cue.all { it in 'a'..'z' }
        if (!isAscii) return lowerText.contains(cue)
        var from = 0
        while (true) {
            val idx = lowerText.indexOf(cue, from)
            if (idx < 0) return false
            val beforeOk = idx == 0 || lowerText[idx - 1] !in 'a'..'z'
            val afterIdx = idx + cue.length
            val afterOk = afterIdx >= lowerText.length || lowerText[afterIdx] !in 'a'..'z'
            if (beforeOk && afterOk) return true
            from = idx + 1
        }
    }

    fun matchAsset(text: String, assets: List<CharacterAsset>): CharacterAsset? {
        if (text.isBlank()) return null
        val imageAssets = assets.filter { it.ext.lowercase() in imageExts }
        val primary =
            imageAssets.filter {
                it.type.equals("emotion", true) || it.type.equals("x_custom", true)
            }
        val candidates =
            primary.ifEmpty { imageAssets.filter { it.type.equals("background", true) } }
        if (candidates.isEmpty()) return null
        val lower = text.lowercase()
        val rankedBuckets =
            buckets
                .map { (names, cues) -> names to cues.count { cue -> cueMatches(lower, cue) } }
                .filter { it.second > 0 }
                .sortedByDescending { it.second }
        for ((bucketNames, _) in rankedBuckets) {
            val hit =
                candidates.firstOrNull { asset ->
                    val n = asset.name.lowercase()
                    bucketNames.any { alias -> n == alias || n.contains(alias) }
                }
            if (hit != null) return hit
        }
        return candidates.firstOrNull {
            val n = it.name.lowercase()
            n == "neutral" || n == "default" || n == "normal" || n == "默认"
        }
    }
}
