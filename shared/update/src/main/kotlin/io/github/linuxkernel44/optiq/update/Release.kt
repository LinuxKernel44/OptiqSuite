package io.github.linuxkernel44.optiq.update

import io.github.linuxkernel44.optiq.common.SuiteLink
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

enum class SuiteApp(val packageName: String, val title: String) {
    CAMERA(SuiteLink.CAMERA_PACKAGE, "OptiqCamera"),
    EDITOR(SuiteLink.EDITOR_PACKAGE, "OptiqEditor"),
    ;

    companion object {
        fun of(packageName: String?) = entries.find { it.packageName == packageName }
    }
}

/** A version name such as 0.3.10, compared number by number. */
class Version private constructor(private val numbers: List<Int>) : Comparable<Version> {
    override fun compareTo(other: Version): Int {
        for (i in 0 until maxOf(numbers.size, other.numbers.size)) {
            val difference = numbers.getOrElse(i) { 0 }.compareTo(other.numbers.getOrElse(i) { 0 })
            if (difference != 0) return difference
        }
        return 0
    }

    override fun equals(other: Any?) = other is Version && compareTo(other) == 0
    override fun hashCode() = numbers.dropLastWhile { it == 0 }.hashCode()
    override fun toString() = numbers.joinToString(".")

    companion object {
        /** Reads "0.3.4" or "v0.3.4"; anything else is not a version. */
        fun parse(text: String?): Version? {
            val numbers = text?.removePrefix("v")?.split('.')?.map { it.toIntOrNull() ?: return null } ?: return null
            return Version(numbers)
        }
    }
}

/** One APK of a release. [sha256] is null when GitHub does not state it. */
data class Asset(val url: String, val size: Long, val sha256: String?)

data class Release(val version: Version, val notes: String, val apps: Map<SuiteApp, Asset>, val sumsUrl: String?)

/** Only files from this project's own releases are ever downloaded. */
const val DOWNLOAD_PREFIX = "https://github.com/LinuxKernel44/OptiqSuite/releases/download/"

const val SUMS_FILE = "SHA256SUMS.txt"

/** Reads GitHub's list of releases, newest version first, leaving out drafts and previews. */
fun parseReleases(json: String): List<Release> = try {
    val list = JSONArray(json)
    (0 until list.length()).mapNotNull { release(list.getJSONObject(it)) }.sortedByDescending { it.version }
} catch (_: JSONException) {
    emptyList()
}

private fun release(json: JSONObject): Release? {
    if (json.optBoolean("draft") || json.optBoolean("prerelease")) return null
    val version = Version.parse(json.optString("tag_name")) ?: return null
    val assets = json.optJSONArray("assets") ?: return null
    val apps = mutableMapOf<SuiteApp, Asset>()
    var sums: String? = null
    for (i in 0 until assets.length()) {
        val asset = assets.getJSONObject(i)
        val name = asset.optString("name")
        val url = asset.optString("browser_download_url")
        if (!url.startsWith(DOWNLOAD_PREFIX)) continue
        if (name == SUMS_FILE) sums = url
        val app = SuiteApp.entries.find { name == "${it.title}-$version.apk" } ?: continue
        val digest = asset.optString("digest").takeIf { it.startsWith("sha256:") }?.removePrefix("sha256:")
        apps[app] = Asset(url, asset.optLong("size"), digest)
    }
    if (apps.isEmpty()) return null
    val notes = if (json.isNull("body")) "" else json.optString("body")
    return Release(version, notes, apps, sums)
}

/** True for a downloaded [version] that is installed already, or that a newer release has overtaken. */
fun isSpent(version: Version, installed: Version?, latest: Version?): Boolean =
    (installed != null && version <= installed) || (latest != null && version < latest)

/** The checksum of [fileName] in a file written by sha256sum. */
fun checksumIn(sums: String, fileName: String): String? = sums.lineSequence()
    .map { it.trim().split(Regex("\\s+"), limit = 2) }
    .firstOrNull { it.size == 2 && it[1].removePrefix("*") == fileName }
    ?.get(0)
    ?.takeIf { it.length == 64 }

data class NoteLine(val text: String, val heading: Boolean = false, val bullet: Boolean = false)

private val link = Regex("""\[([^\]]*)]\([^)]*\)""")

/** The release notes as plain lines: Markdown marks removed, and the footer for the web left out. */
fun readableNotes(markdown: String): List<NoteLine> = markdown.lineSequence()
    .map { it.trim() }
    .takeWhile { !it.startsWith("🤖") }
    .filter { it.isNotEmpty() && !it.startsWith("http") }
    .map { line ->
        val bullet = line.startsWith("- ") || line.startsWith("* ")
        val heading = !bullet && (line.startsWith("#") || (line.startsWith("**") && line.endsWith("**")))
        val text = (if (bullet) line.drop(2) else line.trimStart('#').trim())
            .replace(link, "$1")
            .replace("**", "")
            .replace("`", "")
        NoteLine(text, heading, bullet)
    }
    .toList()
