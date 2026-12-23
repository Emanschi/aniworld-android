package io.github.emanschi.aniworldandroid.core.json

import io.github.emanschi.aniworldandroid.core.SeriesSummary
import io.github.emanschi.aniworldandroid.core.library.Library
import io.github.emanschi.aniworldandroid.core.library.LibraryJson
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.time.Instant

class SafeFileTest {
    @TempDir lateinit var dir: File
    private val now = Instant.ofEpochSecond(1_800_000_000)
    private val file get() = File(dir, "library.json")
    private val copies get() = dir.listFiles { f -> "-unlesbar-" in f.name }.orEmpty()
    private fun load() = SafeFile.load(file, now, LibraryJson::entryCounts) { LibraryJson.decode(it) }
    private fun sample() = LibraryJson.encode(
        Library().apply { listOf("a", "b").forEach { toggleFavorite(SeriesSummary(it, it, "https://example.org/$it")) } },
    )

    @Test
    fun missingAndIntactFilesLeaveNoCopy() {
        assertEquals(SafeFile.Loaded<Library>(null, false), load())
        SafeFile.write(file, sample())
        assertEquals(2, load().value!!.favorites.size)
        assertTrue(copies.isEmpty())
        assertEquals(listOf("library.json"), dir.list()!!.toList())
    }

    @Test
    fun damagedFileIsKept() {
        file.writeText("{\"favorites\": [")
        val loaded = load()
        assertTrue(loaded.damaged)
        assertNull(loaded.value)
        assertEquals("{\"favorites\": [", copies.single().readText())
        for (i in 1L..5L) SafeFile.preserve(file, now.plusSeconds(i))
        assertEquals(SafeFile.KEEP_COPIES, copies.size)
    }

    @Test
    fun oneBrokenEntryKeepsTheRestAndACopy() {
        file.writeText(sample().replaceFirst("\"slug\":\"a\"", "\"slug\":5"))
        val loaded = load()
        assertFalse(loaded.damaged)
        assertEquals(listOf("b"), loaded.value!!.favorites.map { it.id })
        assertEquals(1, copies.size)
    }
}
