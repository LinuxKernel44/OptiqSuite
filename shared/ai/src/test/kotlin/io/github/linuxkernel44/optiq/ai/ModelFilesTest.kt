package io.github.linuxkernel44.optiq.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.RandomAccessFile

class ModelFilesTest {

    @get:Rule val folder = TemporaryFolder()

    /** A file of the right size, without the gigabytes: the length is all that is looked at. */
    private fun ModelFiles.install(pack: ModelPack) = pack.files.forEach { model ->
        RandomAccessFile(file(model.name), "rw").use { it.setLength(model.bytes) }
    }

    @Test
    fun theChosenModelIsUsedAndOtherwiseTheBestOne() {
        val files = ModelFiles(folder.root)
        assertNull(files.activeTier())
        files.install(ModelCatalog.LIGHT)
        assertEquals("light", files.activeTier())
        files.install(ModelCatalog.MAX)
        assertEquals("max", files.activeTier())
        files.choose("light")
        assertEquals("light", files.activeTier())
        files.delete(ModelCatalog.LIGHT)
        assertEquals("max", files.activeTier())
    }

    @Test
    fun aPartialFileDoesNotCount() {
        val files = ModelFiles(folder.root)
        files.install(ModelCatalog.LIGHT)
        files.file(ModelCatalog.LIGHT.files[1].name).writeText("cut short")
        assertNull(files.activeTier())
    }

    @Test
    fun aCustomModelNeedsBothFiles() {
        val files = ModelFiles(folder.root)
        files.file(ModelCatalog.CUSTOM_MODEL).writeText("GGUF")
        assertNull(files.activeTier())
        files.file(ModelCatalog.CUSTOM_VISION).writeText("GGUF")
        assertEquals(ModelCatalog.CUSTOM, files.activeTier())
    }

    @Test
    fun replacingACustomModelChangesItsStamp() {
        val files = ModelFiles(folder.root)
        files.file(ModelCatalog.CUSTOM_MODEL).writeText("GGUF one")
        files.file(ModelCatalog.CUSTOM_VISION).writeText("GGUF")
        val before = files.stamp(ModelCatalog.CUSTOM)
        files.file(ModelCatalog.CUSTOM_MODEL).writeText("GGUF another")
        assertNotEquals(before, files.stamp(ModelCatalog.CUSTOM))
    }

    @Test
    fun copyingReturnsTheHashOfWhatPassed() {
        val copy = ByteArrayOutputStream()
        val hash = copyHashing("abc".byteInputStream(), copy)
        assertEquals("abc", copy.toString())
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", hash)
        assertTrue(ModelCatalog.ALL.flatMap { it.files }.all { it.sha256.length == 64 && it.url.startsWith("https://") })
    }
}
