package io.github.linuxkernel44.optiq.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReleaseTest {
    private fun version(text: String) = Version.parse(text)!!

    private fun release(tag: String, extra: String = "", host: String = DOWNLOAD_PREFIX) = """
        {"tag_name": "$tag", $extra "body": "Notes of $tag", "assets": [
          {"name": "OptiqCamera-${tag.drop(1)}.apk", "size": 10, "digest": "sha256:${"a".repeat(64)}",
           "browser_download_url": "$host$tag/OptiqCamera-${tag.drop(1)}.apk"},
          {"name": "OptiqEditor-${tag.drop(1)}.apk", "size": 20,
           "browser_download_url": "$host$tag/OptiqEditor-${tag.drop(1)}.apk"},
          {"name": "SHA256SUMS.txt", "size": 1, "browser_download_url": "$host$tag/SHA256SUMS.txt"}
        ]}
    """

    @Test
    fun versionsCompareByNumber() {
        assertTrue(version("0.3.10") > version("0.3.9"))
        assertTrue(version("v1.0") > version("0.9.9"))
        assertEquals(version("0.4"), version("0.4.0"))
        assertNull(Version.parse("0.4-beta"))
        assertNull(Version.parse(""))
        assertNull(Version.parse(null))
    }

    @Test
    fun readsReleasesNewestFirstAndLeavesOutPreviews() {
        val json = "[${release("v0.3.9")}, ${release("v0.3.10")}, ${release("v0.5.0", "\"prerelease\": true,")}, ${release("v0.6.0", "\"draft\": true,")}]"
        val releases = parseReleases(json)
        assertEquals(listOf("0.3.10", "0.3.9"), releases.map { it.version.toString() })
        val camera = releases[0].apps.getValue(SuiteApp.CAMERA)
        assertEquals("a".repeat(64), camera.sha256)
        assertNull(releases[0].apps.getValue(SuiteApp.EDITOR).sha256)
        assertTrue(releases[0].sumsUrl!!.endsWith("SHA256SUMS.txt"))
    }

    @Test
    fun ignoresFilesFromElsewhereAndDamagedAnswers() {
        assertTrue(parseReleases("[${release("v0.3.4", host = "https://example.com/")}]").isEmpty())
        assertTrue(parseReleases("not json").isEmpty())
        assertTrue(parseReleases("""{"message": "rate limited"}""").isEmpty())
    }

    @Test
    fun findsAChecksum() {
        val sums = "${"b".repeat(64)}  OptiqCamera-0.3.4.apk\n${"c".repeat(64)} *OptiqEditor-0.3.4.apk\n"
        assertEquals("b".repeat(64), checksumIn(sums, "OptiqCamera-0.3.4.apk"))
        assertEquals("c".repeat(64), checksumIn(sums, "OptiqEditor-0.3.4.apk"))
        assertNull(checksumIn(sums, "Other.apk"))
    }

    @Test
    fun notesLoseTheirMarkup() {
        val notes = "Intro with a [link](https://x).\n\n**OptiqCamera**\n- A `fix`\n\n🤖 Generated with something\n\nhttps://claude.ai/x"
        assertEquals(
            listOf(NoteLine("Intro with a link."), NoteLine("OptiqCamera", heading = true), NoteLine("A fix", bullet = true)),
            readableNotes(notes),
        )
    }

    @Test
    fun offersOnlyNewerAndNotSkippedVersions() {
        val releases = parseReleases("[${release("v0.3.5")}, ${release("v0.3.4")}, ${release("v0.3.3")}]")
        val state = UpdateState(releases, installed = mapOf(SuiteApp.CAMERA to version("0.3.3")))
        assertEquals(version("0.3.5"), state.available)
        assertEquals(listOf("0.3.5", "0.3.4"), state.news.map { it.version.toString() })
        assertNull(state.copy(skipped = version("0.3.5")).available)
        // An app that is not installed is offered, but is no reason to speak of an update.
        assertTrue(!state.outdated(SuiteApp.EDITOR))
        val current = state.copy(installed = mapOf(SuiteApp.CAMERA to version("0.3.5")))
        assertNull(current.available)
        assertEquals(listOf("0.3.5"), current.news.map { it.version.toString() })
    }

    @Test
    fun forgetsDownloadsThatAreInstalledOrOvertaken() {
        assertTrue(isSpent(version("0.3.4"), installed = version("0.3.4"), latest = version("0.3.5")))
        assertTrue(isSpent(version("0.3.4"), installed = null, latest = version("0.3.5")))
        assertTrue(!isSpent(version("0.3.5"), installed = version("0.3.4"), latest = version("0.3.5")))
        assertTrue(!isSpent(version("0.3.5"), installed = null, latest = null))
    }
}
