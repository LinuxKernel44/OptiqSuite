package io.github.linuxkernel44.optiq.update

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import java.io.File
import java.security.MessageDigest

fun sha256(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            digest.update(buffer, 0, read)
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}

/** What matters about an app package before it is installed. */
data class PackageFacts(val name: String, val versionCode: Long, val signers: Set<String>)

/**
 * Why [download] must not be installed as [expected], or null if it may be. [own] is the running
 * app: both apps of the suite are signed with one key.
 */
fun refusal(expected: String, download: PackageFacts?, own: PackageFacts?, installed: PackageFacts?): String? = when {
    download == null -> "The download is not a readable app. Try again."
    download.name != expected -> "The download is a different app, so it was not installed."
    own == null || own.signers.isEmpty() || download.signers != own.signers ->
        "The download is not signed with the key of this app, so it was not installed."
    installed != null && installed.signers != own.signers ->
        "The installed copy was signed with another key. Uninstall it to install this release."
    installed != null && download.versionCode <= installed.versionCode -> "This version is not newer than the installed one."
    else -> null
}

@Suppress("DEPRECATION")
private const val SIGNATURES = PackageManager.GET_SIGNING_CERTIFICATES

private fun facts(info: PackageInfo?): PackageFacts? {
    if (info == null) return null
    val signers = info.signingInfo?.apkContentsSigners.orEmpty().map { it.toCharsString() }.toSet()
    return PackageFacts(info.packageName, info.longVersionCode, signers)
}

fun installedInfo(context: Context, packageName: String, flags: Int = 0): PackageInfo? = try {
    context.packageManager.getPackageInfo(packageName, flags)
} catch (_: PackageManager.NameNotFoundException) {
    null
}

@Suppress("DEPRECATION")
fun refusalFor(context: Context, apk: File, app: SuiteApp): String? = refusal(
    expected = app.packageName,
    download = facts(context.packageManager.getPackageArchiveInfo(apk.path, SIGNATURES)),
    own = facts(installedInfo(context, context.packageName, SIGNATURES)),
    installed = facts(installedInfo(context, app.packageName, SIGNATURES)),
)
