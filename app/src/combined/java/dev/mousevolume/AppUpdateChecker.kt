package dev.mousevolume

import android.content.Context
import java.io.IOException
import java.io.Reader
import java.net.HttpURLConnection
import java.net.URL
import org.json.JSONArray
import org.json.JSONObject

internal data class AppRelease(
    val version: StableReleaseVersion,
    val title: String,
    val notes: String,
    val publishedAt: String,
    val bytes: Long,
    val sha256: String?
) {
    val tag: String get() = "v$version"
    val releaseUrl: String get() = "${AppUpdateChecker.RELEASES_URL}/tag/$tag"
    val downloadUrl: String get() = "${AppUpdateChecker.RELEASES_URL}/download/$tag/${AppUpdateChecker.APK_ASSET_NAME}"
}

internal class UpdateRateLimited : IOException("GitHub API rate limit reached")

internal object AppUpdateChecker {
    private const val LATEST_API_URL = "https://api.github.com/repos/alroy214/MouseVolume/releases/latest"
    const val RELEASES_URL = "https://github.com/alroy214/MouseVolume/releases"
    const val APK_ASSET_NAME = "app-combined-release.apk"

    private const val TIMEOUT_MS = 8_000
    private const val MAX_REDIRECTS = 5
    private const val MAX_RESPONSE_CHARS = 1 * 1024 * 1024
    private const val BUFFER_CHARS = 4_096
    private const val TITLE_LIMIT = 200
    private const val NOTES_LIMIT = 6_000
    private const val DATE_LIMIT = 40
    private const val HTTP_RATE_LIMIT = 429

    fun fetchLatestRelease(store: AppUpdateStore): AppRelease? {
        return try {
            fetchViaRestApi(store)
        } catch (_: UpdateRateLimited) {
            fetchViaWebRedirect()
        }
    }

    private fun fetchViaRestApi(store: AppUpdateStore): AppRelease? {
        val connection = URL(LATEST_API_URL).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            connection.instanceFollowRedirects = false
            connection.setRequestProperty("Accept", "application/vnd.github+json")
            connection.setRequestProperty("User-Agent", "MouseVolume-Update-Check")
            val cachedEtag = store.loadEtag()
            val cachedRelease = store.loadLatest()
            if (!cachedEtag.isNullOrBlank() && cachedRelease != null) {
                connection.setRequestProperty("If-None-Match", cachedEtag)
            }
            val status = connection.responseCode
            if (status == HttpURLConnection.HTTP_NOT_MODIFIED && cachedRelease != null) {
                return cachedRelease
            }
            if (status == HttpURLConnection.HTTP_NOT_FOUND) {
                store.saveEtag(null)
                return null
            }
            if (status == HTTP_RATE_LIMIT ||
                (status == HttpURLConnection.HTTP_FORBIDDEN &&
                    connection.getHeaderField("X-RateLimit-Remaining") == "0")
            ) {
                throw UpdateRateLimited()
            }
            if (status != HttpURLConnection.HTTP_OK) {
                throw IOException("Release metadata unavailable (HTTP $status)")
            }
            val etag = connection.getHeaderField("ETag")
            val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use(::readMetadata)
            val parsed = parseRelease(JSONObject(body))
            store.saveEtag(etag)
            return parsed
        } finally {
            connection.disconnect()
        }
    }

    /**
     * Fallback when unauthenticated api.github.com hits the 60 req/hr shared-IP limit:
     * resolves the latest stable tag via github.com's redirect and verifies APK size via HEAD.
     * Downloaded APK integrity is still strictly enforced by HTTPS + signing certificate match.
     */
    private fun fetchViaWebRedirect(): AppRelease? {
        val connection = URL("$RELEASES_URL/latest").openConnection() as HttpURLConnection
        val location = try {
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            connection.instanceFollowRedirects = false
            connection.setRequestProperty("User-Agent", "MouseVolume-Update-Check")
            val status = connection.responseCode
            if (status == HTTP_RATE_LIMIT) throw UpdateRateLimited()
            if (status == HttpURLConnection.HTTP_NOT_FOUND) return null
            if (status !in listOf(
                    HttpURLConnection.HTTP_MOVED_PERM,
                    HttpURLConnection.HTTP_MOVED_TEMP,
                    HttpURLConnection.HTTP_SEE_OTHER,
                    307,
                    308
                )
            ) {
                throw IOException("Latest release redirect unavailable (HTTP $status)")
            }
            connection.getHeaderField("Location").orEmpty()
        } finally {
            connection.disconnect()
        }

        val prefix = "$RELEASES_URL/tag/"
        if (!location.startsWith(prefix)) return null
        val tag = location.removePrefix(prefix).substringBefore('?').substringBefore('#')
        if (!tag.startsWith("v")) return null
        val version = StableReleaseVersion.parse(tag) ?: return null

        val downloadUrl = "$RELEASES_URL/download/$tag/$APK_ASSET_NAME"
        val size = resolveHttpsContentLength(downloadUrl) ?: return null
        if (!UpdateApkPolicy.validSize(size)) return null

        return AppRelease(
            version = version,
            title = "MouseVolume $version",
            notes = "",
            publishedAt = "",
            bytes = size,
            sha256 = null
        )
    }

    private fun resolveHttpsContentLength(initialUrl: String): Long? {
        var current = URL(initialUrl)
        repeat(MAX_REDIRECTS + 1) {
            if (current.protocol != "https") {
                throw UpdateIntegrityException("Non-HTTPS release URL rejected")
            }
            val connection = current.openConnection() as HttpURLConnection
            try {
                connection.requestMethod = "HEAD"
                connection.connectTimeout = TIMEOUT_MS
                connection.readTimeout = TIMEOUT_MS
                connection.instanceFollowRedirects = false
                connection.setRequestProperty("User-Agent", "MouseVolume-Update-Check")
                val status = connection.responseCode
                if (status in listOf(
                        HttpURLConnection.HTTP_MOVED_PERM,
                        HttpURLConnection.HTTP_MOVED_TEMP,
                        HttpURLConnection.HTTP_SEE_OTHER,
                        307,
                        308
                    )
                ) {
                    val next = connection.getHeaderField("Location")
                    if (next.isNullOrBlank()) return null
                    current = URL(current, next)
                } else if (status == HttpURLConnection.HTTP_OK) {
                    val length = connection.contentLengthLong
                    return length.takeIf { it > 0L }
                } else if (status == HttpURLConnection.HTTP_NOT_FOUND) {
                    return null
                } else {
                    throw IOException("Release asset probe failed (HTTP $status)")
                }
            } finally {
                connection.disconnect()
            }
        }
        return null
    }

    private fun readMetadata(reader: Reader): String {
        val text = StringBuilder()
        val buffer = CharArray(BUFFER_CHARS)
        while (true) {
            val count = reader.read(buffer)
            if (count < 0) break
            if (text.length + count > MAX_RESPONSE_CHARS) {
                throw IOException("Release metadata exceeds limit")
            }
            text.append(buffer, 0, count)
        }
        return text.toString()
    }

    internal fun parseRelease(release: JSONObject): AppRelease? {
        if (release.optBoolean("draft", true) || release.optBoolean("prerelease", true)) {
            return null
        }
        val tag = release.optString("tag_name")
        if (!tag.startsWith("v")) return null
        val version = StableReleaseVersion.parse(tag) ?: return null
        val candidate = AppRelease(
            version = version,
            title = release.optString("name").take(TITLE_LIMIT),
            notes = release.optString("body").take(NOTES_LIMIT),
            publishedAt = release.optString("published_at").take(DATE_LIMIT),
            bytes = 0L,
            sha256 = null
        )
        return release.optJSONArray("assets")?.let { matchingAsset(it, candidate) }
    }

    private fun matchingAsset(assets: JSONArray, candidate: AppRelease): AppRelease? {
        val expectedUrl = candidate.downloadUrl
        val asset = (0 until assets.length()).asSequence()
            .mapNotNull(assets::optJSONObject)
            .firstOrNull { entry ->
                entry.optString("name") == APK_ASSET_NAME &&
                    entry.optString("browser_download_url") == expectedUrl &&
                    entry.optString("state") == "uploaded" &&
                    UpdateApkPolicy.validSize(entry.optLong("size"))
            } ?: return null

        val rawDigest = asset.optString("digest").takeUnless { it.isBlank() || it == "null" }
        val sha = rawDigest?.let(UpdateApkPolicy::sha256)
        if (rawDigest != null && sha == null) return null
        return candidate.copy(bytes = asset.optLong("size"), sha256 = sha)
    }
}

internal class AppUpdateStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun saveLatest(release: AppRelease?) {
        val editor = prefs.edit().putLong(KEY_CHECKED_AT, System.currentTimeMillis())
        if (release == null) {
            editor.remove(KEY_VERSION).remove(KEY_TITLE).remove(KEY_NOTES)
                .remove(KEY_PUBLISHED).remove(KEY_BYTES).remove(KEY_SHA)
        } else {
            editor.putString(KEY_VERSION, release.version.toString())
                .putString(KEY_TITLE, release.title)
                .putString(KEY_NOTES, release.notes)
                .putString(KEY_PUBLISHED, release.publishedAt)
                .putLong(KEY_BYTES, release.bytes)
                .putString(KEY_SHA, release.sha256)
        }
        editor.apply()
    }

    fun loadLatest(): AppRelease? {
        val version = StableReleaseVersion.parse(prefs.getString(KEY_VERSION, null)) ?: return null
        val bytes = prefs.getLong(KEY_BYTES, 0L)
        if (!UpdateApkPolicy.validSize(bytes)) return null
        val sha = prefs.getString(KEY_SHA, null)?.takeIf { it.isNotBlank() }
        return AppRelease(
            version = version,
            title = prefs.getString(KEY_TITLE, "").orEmpty(),
            notes = prefs.getString(KEY_NOTES, "").orEmpty(),
            publishedAt = prefs.getString(KEY_PUBLISHED, "").orEmpty(),
            bytes = bytes,
            sha256 = sha
        )
    }

    fun saveEtag(etag: String?) {
        val editor = prefs.edit()
        if (etag.isNullOrBlank()) editor.remove(KEY_ETAG) else editor.putString(KEY_ETAG, etag)
        editor.apply()
    }

    fun loadEtag(): String? = prefs.getString(KEY_ETAG, null)?.takeIf { it.isNotBlank() }

    fun hasChecked(): Boolean = prefs.getLong(KEY_CHECKED_AT, 0L) > 0L

    companion object {
        private const val PREFS_NAME = "mousevolume_updates"
        private const val KEY_CHECKED_AT = "checked_at"
        private const val KEY_VERSION = "version"
        private const val KEY_TITLE = "title"
        private const val KEY_NOTES = "notes"
        private const val KEY_PUBLISHED = "published"
        private const val KEY_BYTES = "bytes"
        private const val KEY_SHA = "sha256"
        private const val KEY_ETAG = "etag"
    }
}
