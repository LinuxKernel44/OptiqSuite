package io.github.linuxkernel44.optiq.editor

import io.github.linuxkernel44.optiq.editor.library.Kind
import io.github.linuxkernel44.optiq.editor.library.LibraryItem
import io.github.linuxkernel44.optiq.editor.library.filter
import io.github.linuxkernel44.optiq.editor.photo.RawFiles
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryTest {
    private fun item(key: String, kind: Kind) = LibraryItem(key, kind, key, 0)

    private val items = listOf(item("a", Kind.PHOTO), item("b", Kind.VIDEO), item("c", Kind.RAW))
    private val ratings = mapOf("a" to 2, "c" to 5)

    private fun keys(kind: Kind?, minRating: Int) = filter(items, ratings, kind, minRating).map { it.key }

    @Test
    fun filtersByKindAndRating() {
        assertEquals(listOf("a", "b", "c"), keys(null, 0))
        assertEquals(listOf("a"), keys(Kind.PHOTO, 0))
        assertEquals(listOf("a", "c"), keys(null, 1))
        assertEquals(listOf("c"), keys(null, 3))
        assertEquals(emptyList<String>(), keys(Kind.VIDEO, 1))
    }

    @Test
    fun recognizesRawFileNames() {
        for (name in listOf("a.dng", "B.CR3", "x.y.NEF", "_DSC1.arw")) assertTrue(name, RawFiles.hasRawName(name))
        for (name in listOf("a.jpg", "dng", "a.heic", "a.raw.png")) assertFalse(name, RawFiles.hasRawName(name))
    }
}
