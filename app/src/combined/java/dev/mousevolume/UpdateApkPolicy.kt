package dev.mousevolume

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.os.Build
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest

internal data class StableReleaseVersion(
    val major: Int,
    val minor: Int,
    val patch: Int
) : Comparable<StableReleaseVersion> {
    override fun compareTo(other: StableReleaseVersion): Int =
        compareValuesBy(this, other, { it.major }, { it.minor }, { it.patch })

    override fun toString(): String = "$major.$minor.$patch"

    companion object {
        private val pattern = Regex("""^v?(\d+)\.(\d+)\.(\d+)$""")

        fun parse(raw: String?): StableReleaseVersion? {
            if (raw.isNullOrBlank()) return null
            val match = pattern.matchEntire(raw.trim()) ?: return null
            val major = match.groupValues[1].toIntOrNull() ?: return null
            val minor = match.groupValues[2].toIntOrNull() ?: return null
            val patch = match.groupValues[3].toIntOrNull() ?: return null
            return StableReleaseVersion(major, minor, patch)
        }
    }
}

internal data class UpdateApkIdentity(
    val packageName: String,
    val versionName: String,
    val versionCode: Long,
    val currentSigners: Set<String>
)

internal class UpdateIntegrityException(message: String) : IOException(message)

internal object UpdateApkPolicy {
    private const val MAX_BYTES = 64L * 1024 * 1024
    private const val BUFFER_BYTES = 32 * 1024
    private val shaPattern = Regex("[a-f0-9]{64}")

    fun validSize(bytes: Long): Boolean = bytes in 1..MAX_BYTES

    fun sha256(value: String): String? =
        value.trim().lowercase().removePrefix("sha256:").takeIf(shaPattern::matches)

    fun matches(
        installed: UpdateApkIdentity,
        candidate: UpdateApkIdentity,
        expectedVersionName: String
    ): Boolean =
        candidate.packageName == installed.packageName &&
            candidate.versionName == expectedVersionName &&
            candidate.versionCode > installed.versionCode &&
            installed.currentSigners.isNotEmpty() &&
            candidate.currentSigners == installed.currentSigners

    fun matchesAddon(
        installedHub: UpdateApkIdentity,
        installedAddon: UpdateApkIdentity?,
        candidate: UpdateApkIdentity,
        expectedPackageName: String,
        expectedVersionName: String
    ): Boolean =
        candidate.packageName == expectedPackageName &&
            candidate.versionName == expectedVersionName &&
            installedHub.currentSigners.isNotEmpty() &&
            candidate.currentSigners == installedHub.currentSigners &&
            (installedAddon == null || candidate.versionCode >= installedAddon.versionCode)

    fun copyExact(
        input: InputStream,
        output: OutputStream,
        bytes: Long,
        expectedSha: String?,
        isCancelled: () -> Boolean = { false },
        onProgress: (Long) -> Unit = {}
    ) {
        if (!validSize(bytes)) throw UpdateIntegrityException("Invalid update length")
        val digest = expectedSha?.let { MessageDigest.getInstance("SHA-256") }
        var remaining = bytes
        var written = 0L
        val buffer = ByteArray(BUFFER_BYTES)
        while (remaining > 0) {
            if (isCancelled()) throw IOException("Download cancelled")
            val count = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
            if (count <= 0) throw UpdateIntegrityException("Incomplete update")
            output.write(buffer, 0, count)
            digest?.update(buffer, 0, count)
            remaining -= count
            written += count
            onProgress(written)
        }
        if (input.read() != -1) {
            throw UpdateIntegrityException("Update exceeds expected size")
        }
        if (digest != null && digest.digest().toHexLower() != expectedSha) {
            throw UpdateIntegrityException("Update SHA-256 mismatch")
        }
    }

    fun installedIdentity(context: Context): UpdateApkIdentity =
        installedPackageIdentity(context, context.packageName)
            ?: throw IOException("Installed package info unavailable")

    @Suppress("DEPRECATION")
    fun installedPackageIdentity(context: Context, packageName: String): UpdateApkIdentity? {
        val pm = context.packageManager
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            PackageManager.GET_SIGNATURES
        }
        return try {
            pm.getPackageInfo(packageName, flags).toIdentity()
        } catch (_: PackageManager.NameNotFoundException) {
            null
        }
    }

    @Suppress("DEPRECATION")
    fun archiveIdentity(context: Context, apk: File): UpdateApkIdentity? {
        val pm = context.packageManager
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            PackageManager.GET_SIGNATURES
        }
        val info = pm.getPackageArchiveInfo(apk.absolutePath, flags) ?: return null
        return info.toIdentity()
    }

    @Suppress("DEPRECATION")
    private fun PackageInfo.toIdentity(): UpdateApkIdentity {
        val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            longVersionCode
        } else {
            versionCode.toLong()
        }
        val rawSignatures: Array<Signature> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            signingInfo?.let { info ->
                if (info.hasMultipleSigners()) {
                    info.apkContentsSigners
                } else {
                    info.signingCertificateHistory
                }
            } ?: emptyArray()
        } else {
            signatures ?: emptyArray()
        }
        val signers = rawSignatures.map { sig ->
            MessageDigest.getInstance("SHA-256").digest(sig.toByteArray()).toHexLower()
        }.toSet()
        return UpdateApkIdentity(
            packageName = packageName.orEmpty(),
            versionName = versionName.orEmpty(),
            versionCode = code,
            currentSigners = signers
        )
    }

    private fun ByteArray.toHexLower(): String {
        val chars = CharArray(size * 2)
        val hex = "0123456789abcdef"
        for (i in indices) {
            val v = this[i].toInt() and 0xFF
            chars[i * 2] = hex[v ushr 4]
            chars[i * 2 + 1] = hex[v and 0x0F]
        }
        return String(chars)
    }
}
