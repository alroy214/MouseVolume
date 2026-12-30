package dev.mousevolume

import android.content.Context
import java.io.IOException
import java.io.Reader
import java.net.HttpURLConnection
import java.net.URL
import org.json.JSONArray
import org.json.JSONObject

internal data class ReleaseAsset(
    val name: String,
    val downloadUrl: String,
    val bytes: Long,
    val sha256: String?
)

internal data class AppRelease(
    val version: StableReleaseVersion,
    val title: String,
    val notes: String,
    val publishedAt: String,
    val bytes: Long,
    val sha256: String?,
    val assets: Map<String, ReleaseAsset> = emptyMap()
) {
    val tag: String get() = "v$version"
    val releaseUrl: String get() = "${AppUpdateChecker.RELEASES_URL}/tag/$tag"
    val combinedAssetName: String
        get() = assets["combined"]?.name ?: AppUpdateChecker.versionedAssetName("combined", tag)
    val downloadUrl: String
        get() = assets["combined"]?.downloadUrl
            ?: "${AppUpdateChecker.RELEASES_URL}/download/$tag/$combinedAssetName"

    fun assetForFlavor(flavorId: String): ReleaseAsset? = assets[flavorId]
}

internal class UpdateRateLimited : IOException("GitHub API rate limit reached")

internal object AppUpdateChecker {
    private const val LATEST_API_URL = "https://api.github.com/repos/alroy214/MouseVolume/releases/latest"
    const val RELEASES_URL = "https://github.com/alroy214/MouseVolume/releases"
    const val LEGACY_COMBINED_ASSET_NAME = "app-combined-release.apk"

    private val knownFlavors = setOf(
        "combined",
        "up",
        "down",
        "playpause",
        "mute",
        "next",
        "previous",
        "fastforward",
        "rewind",
        "stop",
        "play",
        "pause"
    )

    private const val TIMEOUT_MS = 8_000
    private const val MAX_REDIRECTS = 5
    private const val MAX_RESPONSE_CHARS = 1 * 1024 * 1024
    private const val BUFFER_CHARS = 4_096
    private const val TITLE_LIMIT = 200
    private const val NOTES_LIMIT = 6_000
    private const val DATE_LIMIT = 40
    private const val HTTP_RATE_LIMIT = 429

    fun versionedAssetName(flavorId: String, tag: String): String = "MouseVolume-$flavorId-$tag.apk"

    fun legacyAssetName(flavorId: String): String = "app-$flavorId-release.apk"

    fun fetchLatestRelease(store: AppUpdateStore): AppRelease? {
        return try {
            fetchViaRestApi(store)
        } catch (_: UpdateRateLimited) {
            fetchViaWebRedirect()
        }
    }

    /**
     * Resolves a standalone add-on APK from the latest official release.
     * Prefers versioned MouseVolume-<flavor>-v<version>.apk and falls back to legacy app-<flavor>-release.apk.
     */
    fun resolveAddonAsset(
        flavorId: String,
        knownRelease: AppRelease?,
        store: AppUpdateStore
    ): Pair<StableReleaseVersion, ReleaseAsset>? {
        val release = knownRelease ?: fetchLatestRelease(store)?.also(store::saveLatest) ?: return null
        release.assetForFlavor(flavorId)?.let { return release.version to it }

        val asset = probeAssetWithFallback(flavorId, release.tag) ?: return null
        return release.version to asset
    }

    private fun probeAssetWithFallback(flavorId: String, tag: String): ReleaseAsset? {
        val candidates = listOf(versionedAssetName(flavorId, tag), legacyAssetName(flavorId))
        for (assetName in candidates) {
            val downloadUrl = "$RELEASES_URL/download/$tag/$assetName"
            val size = resolveHttpsContentLength(downloadUrl) ?: continue
            if (UpdateApkPolicy.validSize(size)) {
                return ReleaseAsset(
                    name = assetName,
                    downloadUrl = downloadUrl,
                    bytes = size,
                    sha256 = null
                )
            }
        }
        return null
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

        val combinedAsset = probeAssetWithFallback("combined", tag) ?: return null
        return AppRelease(
            version = version,
            title = "MouseVolume $version",
            notes = "",
            publishedAt = "",
            bytes = combinedAsset.bytes,
            sha256 = null,
            assets = mapOf("combined" to combinedAsset)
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
        val rawAssets = release.optJSONArray("assets") ?: return null
        val parsedAssets = parseAssets(rawAssets, tag)
        val combined = parsedAssets["combined"] ?: return null
        return AppRelease(
            version = version,
            title = release.optString("name").take(TITLE_LIMIT),
            notes = release.optString("body").take(NOTES_LIMIT),
            publishedAt = release.optString("published_at").take(DATE_LIMIT),
            bytes = combined.bytes,
            sha256 = combined.sha256,
            assets = parsedAssets
        )
    }

    private fun parseAssets(assets: JSONArray, tag: String): Map<String, ReleaseAsset> {
        val versioned = linkedMapOf<String, ReleaseAsset>()
        val legacy = linkedMapOf<String, ReleaseAsset>()
        val versionedSuffix = "-$tag.apk"
        for (index in 0 until assets.length()) {
            val entry = assets.optJSONObject(index) ?: continue
            val name = entry.optString("name")
            val (flavor, isVersioned) = when {
                name.startsWith("MouseVolume-") && name.endsWith(versionedSuffix) ->
                    name.removePrefix("MouseVolume-").removeSuffix(versionedSuffix) to true
                name.startsWith("app-") && name.endsWith("-release.apk") ->
                    name.removePrefix("app-").removeSuffix("-release.apk") to false
                else -> continue
            }
            if (flavor !in knownFlavors) continue

            val expectedUrl = "$RELEASES_URL/download/$tag/$name"
            val size = entry.optLong("size")
            if (entry.optString("browser_download_url") != expectedUrl ||
                entry.optString("state") != "uploaded" ||
                !UpdateApkPolicy.validSize(size)
            ) {
                continue
            }
            val rawDigest = entry.optString("digest").takeUnless { it.isBlank() || it == "null" }
            val sha = rawDigest?.let(UpdateApkPolicy::sha256)
            if (rawDigest != null && sha == null) continue
            val parsed = ReleaseAsset(name, expectedUrl, size, sha)
            if (isVersioned) {
                versioned[flavor] = parsed
            } else {
                legacy[flavor] = parsed
            }
        }
        val merged = linkedMapOf<String, ReleaseAsset>()
        merged.putAll(legacy)
        merged.putAll(versioned)
        return merged
    }
}

internal class AppUpdateStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun saveLatest(release: AppRelease?) {
        val editor = prefs.edit().putLong(KEY_CHECKED_AT, System.currentTimeMillis())
        if (release == null) {
            editor.remove(KEY_VERSION).remove(KEY_TITLE).remove(KEY_NOTES)
                .remove(KEY_PUBLISHED).remove(KEY_BYTES).remove(KEY_SHA).remove(KEY_ASSETS)
        } else {
            val assetsJson = JSONObject()
            for ((flavor, asset) in release.assets) {
                val obj = JSONObject()
                    .put("name", asset.name)
                    .put("url", asset.downloadUrl)
                    .put("bytes", asset.bytes)
                if (asset.sha256 != null) obj.put("sha256", asset.sha256)
                assetsJson.put(flavor, obj)
            }
            editor.putString(KEY_VERSION, release.version.toString())
                .putString(KEY_TITLE, release.title)
                .putString(KEY_NOTES, release.notes)
                .putString(KEY_PUBLISHED, release.publishedAt)
                .putLong(KEY_BYTES, release.bytes)
                .putString(KEY_SHA, release.sha256)
                .putString(KEY_ASSETS, assetsJson.toString())
        }
        editor.apply()
    }

    fun loadLatest(): AppRelease? {
        val version = StableReleaseVersion.parse(prefs.getString(KEY_VERSION, null)) ?: return null
        val bytes = prefs.getLong(KEY_BYTES, 0L)
        if (!UpdateApkPolicy.validSize(bytes)) return null
        val sha = prefs.getString(KEY_SHA, null)?.takeIf { it.isNotBlank() }
        val assets = parseStoredAssets(prefs.getString(KEY_ASSETS, null))
        return AppRelease(
            version = version,
            title = prefs.getString(KEY_TITLE, "").orEmpty(),
            notes = prefs.getString(KEY_NOTES, "").orEmpty(),
            publishedAt = prefs.getString(KEY_PUBLISHED, "").orEmpty(),
            bytes = bytes,
            sha256 = sha,
            assets = assets
        )
    }

    private fun parseStoredAssets(raw: String?): Map<String, ReleaseAsset> {
        if (raw.isNullOrBlank()) return emptyMap()
        return try {
            val obj = JSONObject(raw)
            val map = linkedMapOf<String, ReleaseAsset>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val flavor = keys.next()
                val item = obj.optJSONObject(flavor) ?: continue
                val name = item.optString("name")
                val url = item.optString("url")
                val size = item.optLong("bytes")
                val digest = item.optString("sha256").takeIf { it.isNotBlank() }
                if (name.isNotBlank() && url.isNotBlank() && UpdateApkPolicy.validSize(size)) {
                    map[flavor] = ReleaseAsset(name, url, size, digest)
                }
            }
            map
        } catch (_: Exception) {
            emptyMap()
        }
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
        private const val KEY_ASSETS = "assets_json"
        private const val KEY_ETAG = "etag"
    }
}
