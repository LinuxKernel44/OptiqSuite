package io.github.linuxkernel44.optiq.update

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ApkCheckTest {
    private val app = "app"
    private val own = PackageFacts("running", 5, setOf("key"))
    private val installed = PackageFacts(app, 8, setOf("key"))

    private fun check(download: PackageFacts?, installed: PackageFacts? = this.installed) = refusal(app, download, own, installed)

    @Test
    fun allowsANewerCopyWithTheSameKey() {
        assertNull(check(PackageFacts(app, 9, setOf("key"))))
        assertNull(check(PackageFacts(app, 1, setOf("key")), installed = null))
    }

    @Test
    fun refusesEverythingElse() {
        assertNotNull(check(null))
        assertNotNull(check(PackageFacts("other", 9, setOf("key"))))
        assertNotNull(check(PackageFacts(app, 9, setOf("forged"))))
        assertNotNull(check(PackageFacts(app, 9, emptySet())))
        assertNotNull(check(PackageFacts(app, 8, setOf("key"))))
        assertNotNull(check(PackageFacts(app, 9, setOf("key")), installed = PackageFacts(app, 8, setOf("debug"))))
    }
}
