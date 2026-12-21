package com.antigravity.remote.ui.screens

import org.json.JSONArray
import org.json.JSONObject

internal const val MD3_REPO = "dsavdai/GravityRemote"
private const val BRANCH = "feat/md3-expressive"
private const val RELEASES = "https://github.com/$MD3_REPO/releases"
private val versionPattern = Regex("""\d+\.\d+\.\d+""")

internal data class UpdateCheckResult(val title: String, val message: String, val downloadUrl: String? = null)

internal fun parseBranchReleaseUpdate(json: String, current: String): UpdateCheckResult {
    val releases = JSONArray(json)
    var selected: JSONObject? = null
    var latest = ""
    for (index in 0 until releases.length()) {
        val release = releases.optJSONObject(index) ?: continue
        if (release.optBoolean("draft")) continue
        val tag = release.optString("tag_name")
        if (release.optString("target_commitish") != BRANCH && !tag.startsWith("md3-", ignoreCase = true)) continue

        val version = versionPattern.find(tag)?.value
            ?: versionPattern.find(release.optString("name"))?.value
            ?: continue
        // Keep the first release when multiple builds share a version.
        if (selected == null || compareSemver(version, latest) > 0) {
            selected = release
            latest = version
        }
    }

    val info = "当前版本 v$current（$MD3_REPO · $BRANCH）"
    if (selected == null) return UpdateCheckResult("版本检查", "$info\n暂未找到带版本号的分支发布。")
    if (compareSemver(latest, current) <= 0) return UpdateCheckResult("已是最新版本", info)

    val notes = selected.textOrEmpty("body").take(300).ifBlank { "前往 GitHub 下载最新版。" }
    val url = selected.apkUrl() ?: selected.textOrEmpty("html_url").ifBlank { RELEASES }
    return UpdateCheckResult("发现新版本 v$latest", notes, url)
}

private fun JSONObject.textOrEmpty(key: String) = if (isNull(key)) "" else optString(key).trim()

private fun JSONObject.apkUrl(): String? {
    val assets = optJSONArray("assets") ?: return null
    var fallback: String? = null
    for (index in 0 until assets.length()) {
        val asset = assets.optJSONObject(index) ?: continue
        val url = asset.textOrEmpty("browser_download_url")
        if (url.isBlank()) continue
        val filename = url.substringBefore('?').substringAfterLast('/')
        val name = asset.textOrEmpty("name")
        if (!name.endsWith(".apk", true) && !filename.endsWith(".apk", true)) continue
        if (name.contains("MD3", true) || filename.contains("MD3", true)) return url
        if (fallback == null) fallback = url
    }
    return fallback
}

private fun compareSemver(a: String, b: String): Int {
    val left = a.split('.')
    val right = b.split('.')
    for (index in 0..2) {
        val diff = left[index].toBigInteger().compareTo(right[index].toBigInteger())
        if (diff != 0) return diff
    }
    return 0
}
