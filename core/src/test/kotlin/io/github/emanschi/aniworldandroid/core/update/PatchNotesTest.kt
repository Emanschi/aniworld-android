package io.github.emanschi.aniworldandroid.core.update

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class PatchNotesTest {
    private val text = """[
        {"version":"0.2.0","date":"2026-12-10","notes":["Neu A","Neu B"]},
        {"version":"0.1.0","date":"","notes":["Alt"]}
    ]"""

    @Test
    fun parsesEntries() {
        val all = PatchNotes.parse(text)
        assertEquals(listOf("0.2.0", "0.1.0"), all.map { it.version })
        assertEquals(listOf("Neu A", "Neu B"), all[0].notes)
    }

    @Test
    fun freshInstallShowsNothingButMarksAllSeen() {
        val result = PatchNotes.pending(PatchNotes.parse(text), emptySet(), wasInstalled = false)
        assertNull(result.entries)
        assertEquals(3, result.seen.size)
    }

    @Test
    fun updateShowsOnlyNewNotes() {
        val seen = setOf("0.1.0|Alt", "0.2.0|Neu A")
        val result = PatchNotes.pending(PatchNotes.parse(text), seen, wasInstalled = true)
        assertEquals(listOf(PatchNoteEntry("0.2.0", "2026-12-10", listOf("Neu B"))), result.entries)
        assertNull(PatchNotes.pending(PatchNotes.parse(text), result.seen, wasInstalled = true).entries)
    }

    @Test
    fun highlightsOnlyWhenWholeEntryIsNew() {
        val all = PatchNotes.parse("""[{"version":"0.2.0","notes":["A","B"],"highlights":["Kurz"]}]""")
        assertEquals(listOf("Kurz"), PatchNotes.pending(all, emptySet(), wasInstalled = true).entries!!.single().highlights)
        assertEquals(emptyList<String>(), PatchNotes.pending(all, setOf("0.2.0|A"), wasInstalled = true).entries!!.single().highlights)
    }
}
