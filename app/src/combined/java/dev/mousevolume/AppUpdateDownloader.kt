package dev.mousevolume

import android.content.ClipData
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import java.io.File
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

internal object UpdateApkFiles {
    private const val DIR_NAME = "verified-updates"
    const val APK_FILE_NAME = "update.apk"
    private const val STAGING_FILE_NAME = "update.apk.tmp"
    private const val META_PREFS = "mousevolume_update_file"
    private const val KEY_VERSION = "verified_version"
    private const val KEY_INSTALLED_CODE = "installed_version_code"
    private const val KEY_VERIFIED_AT = "verified_at"
    private const val CACHE_TTL_MS = 6L * 60L * 60L * 1000L

    fun directory(context: Context): File =
        File(context.applicationContext.cacheDir, DIR_NAME).apply { mkdirs() }

    fun verifiedApk(context: Context): File = File(directory(context), APK_FILE_NAME)

    fun stagingApk(context: Context): File = File(directory(context), STAGING_FILE_NAME)

    fun hasReadyUpdate(context: Context, version: StableReleaseVersion): Boolean {
        val prefs = context.applicationContext.getSharedPreferences(META_PREFS, Context.MODE_PRIVATE)
        val storedVersion = prefs.getString(KEY_VERSION, null)
        val verifiedAt = prefs.getLong(KEY_VERIFIED_AT, 0L)
        val installedAtDownload = prefs.getLong(KEY_INSTALLED_CODE, -1L)
        val currentInstalled = UpdateApkPolicy.installedIdentity(context).versionCode
        val apk = verifiedApk(context)
        val fresh = System.currentTimeMillis() - verifiedAt <= CACHE_TTL_MS
        return storedVersion == version.toString() &&
            installedAtDownload == currentInstalled &&
            fresh &&
            apk.isFile &&
            apk.length() > 0L
    }

    fun markVerified(context: Context, version: StableReleaseVersion) {
        val currentCode = UpdateApkPolicy.installedIdentity(context).versionCode
        context.applicationContext.getSharedPreferences(META_PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_VERSION, version.toString())
            .putLong(KEY_INSTALLED_CODE, currentCode)
            .putLong(KEY_VERIFIED_AT, System.currentTimeMillis())
            .apply()
    }

    fun discardStale(context: Context) {
        val prefs = context.applicationContext.getSharedPreferences(META_PREFS, Context.MODE_PRIVATE)
        val verifiedAt = prefs.getLong(KEY_VERIFIED_AT, 0L)
        val installedAtDownload = prefs.getLong(KEY_INSTALLED_CODE, -1L)
        val currentInstalled = UpdateApkPolicy.installedIdentity(context).versionCode
        val expired = verifiedAt == 0L || System.currentTimeMillis() - verifiedAt > CACHE_TTL_MS
        if (expired || installedAtDownload != currentInstalled) {
            clearAll(context)
        } else {
            stagingApk(context).delete()
        }
    }

    fun clearAll(context: Context) {
        verifiedApk(context).delete()
        stagingApk(context).delete()
        context.applicationContext.getSharedPreferences(META_PREFS, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .apply()
    }
}

internal object AppUpdateDownloader {
    private const val TIMEOUT_MS = 15_000
    private const val MAX_REDIRECTS = 5

    fun downloadAndVerify(
        context: Context,
        release: AppRelease,
        isCancelled: () -> Boolean,
        onProgress: (Long) -> Unit,
        onVerifying: () -> Unit
    ) {
        val staging = UpdateApkFiles.stagingApk(context)
        val verified = UpdateApkFiles.verifiedApk(context)
        staging.delete()
        try {
            val connection = openHttpsWithRedirects(release.downloadUrl)
            try {
                FileOutputStream(staging).use { out ->
                    connection.inputStream.use { input ->
                        UpdateApkPolicy.copyExact(
                            input = input,
                            output = out,
                            bytes = release.bytes,
                            expectedSha = release.sha256,
                            isCancelled = isCancelled,
                            onProgress = onProgress
                        )
                    }
                }
            } finally {
                connection.disconnect()
            }

            if (isCancelled()) throw IOException("Download cancelled")
            onVerifying()

            val installed = UpdateApkPolicy.installedIdentity(context)
            val candidate = UpdateApkPolicy.archiveIdentity(context, staging)
                ?: throw UpdateIntegrityException("Invalid APK archive")
            if (!UpdateApkPolicy.matches(installed, candidate, release.version.toString())) {
                throw UpdateIntegrityException("APK identity or signing certificate mismatch")
            }

            if (verified.exists() && !verified.delete()) {
                throw IOException("Could not replace previous cached update")
            }
            if (!staging.renameTo(verified)) {
                throw IOException("Could not promote verified update")
            }
            UpdateApkFiles.markVerified(context, release.version)
        } catch (t: Throwable) {
            staging.delete()
            throw t
        }
    }

    private fun openHttpsWithRedirects(initialUrl: String): HttpURLConnection {
        var current = URL(initialUrl)
        repeat(MAX_REDIRECTS + 1) {
            if (current.protocol != "https") {
                throw UpdateIntegrityException("Non-HTTPS update URL rejected")
            }
            val connection = current.openConnection() as HttpURLConnection
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            connection.instanceFollowRedirects = false
            connection.setRequestProperty("User-Agent", "MouseVolume-Update-Download")
            val status = connection.responseCode
            if (status in listOf(
                    HttpURLConnection.HTTP_MOVED_PERM,
                    HttpURLConnection.HTTP_MOVED_TEMP,
                    HttpURLConnection.HTTP_SEE_OTHER,
                    307,
                    308
                )
            ) {
                val location = connection.getHeaderField("Location")
                connection.disconnect()
                if (location.isNullOrBlank()) throw IOException("Redirect without Location header")
                current = URL(current, location)
            } else if (status == HttpURLConnection.HTTP_OK) {
                return connection
            } else {
                connection.disconnect()
                throw IOException("Update download failed (HTTP $status)")
            }
        }
        throw IOException("Too many redirects while downloading update")
    }
}

/** Private read-only provider exposing strictly the single verified update APK file. */
class UpdateApkProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun getType(uri: Uri): String? =
        if (uri.path == "/${UpdateApkFiles.APK_FILE_NAME}") APK_MIME else null

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?
    ): Cursor {
        val file = resolveVerifiedFile(uri)
        val cols = projection ?: arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        val cursor = MatrixCursor(cols, 1)
        val row = Array<Any?>(cols.size) { index ->
            when (cols[index]) {
                OpenableColumns.DISPLAY_NAME -> AppUpdateChecker.APK_ASSET_NAME
                OpenableColumns.SIZE -> file.length()
                else -> null
            }
        }
        cursor.addRow(row)
        return cursor
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r") throw SecurityException("Read-only update provider")
        val file = resolveVerifiedFile(uri)
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    private fun resolveVerifiedFile(uri: Uri): File {
        val ctx = context ?: throw FileNotFoundException("Provider context unavailable")
        if (uri.path != "/${UpdateApkFiles.APK_FILE_NAME}") {
            throw SecurityException("Unauthorized update URI")
        }
        val dir = UpdateApkFiles.directory(ctx).canonicalFile
        val file = UpdateApkFiles.verifiedApk(ctx).canonicalFile
        if (file.parentFile != dir || !file.isFile) {
            throw FileNotFoundException("Verified update APK not found")
        }
        return file
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? =
        throw UnsupportedOperationException("Read-only provider")

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int =
        throw UnsupportedOperationException("Read-only provider")

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?
    ): Int = throw UnsupportedOperationException("Read-only provider")

    companion object {
        const val APK_MIME = "application/vnd.android.package-archive"

        fun uriFor(context: Context): Uri = Uri.Builder()
            .scheme("content")
            .authority("${context.packageName}.update-installer")
            .appendPath(UpdateApkFiles.APK_FILE_NAME)
            .build()
    }
}

internal object UpdateInstaller {
    @Suppress("DEPRECATION")
    fun buildIntent(context: Context): Intent {
        val uri = UpdateApkProvider.uriFor(context)
        val installIntent = Intent(Intent.ACTION_INSTALL_PACKAGE, uri).apply {
            clipData = ClipData.newRawUri("MouseVolume update", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            putExtra(Intent.EXTRA_RETURN_RESULT, true)
        }
        val systemInstaller = context.packageManager.resolveActivity(
            installIntent,
            PackageManager.MATCH_DEFAULT_ONLY or PackageManager.MATCH_SYSTEM_ONLY
        )?.activityInfo
        if (systemInstaller != null) {
            return installIntent.setClassName(systemInstaller.packageName, systemInstaller.name)
        }
        val viewIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, UpdateApkProvider.APK_MIME)
            clipData = ClipData.newRawUri("MouseVolume update", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val fallback = context.packageManager.resolveActivity(
            viewIntent,
            PackageManager.MATCH_DEFAULT_ONLY or PackageManager.MATCH_SYSTEM_ONLY
        )?.activityInfo ?: throw IOException("Android installer unavailable")
        return viewIntent.setClassName(fallback.packageName, fallback.name)
    }
}
