package io.github.emanschi.aniworldandroid.core.browse

import io.github.emanschi.aniworldandroid.core.SeriesSummary
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Assertions.assertEquals

class BrowseTest {
    private fun s(title: String, slug: String = title.lowercase().replace(' ', '-')) =
        SeriesSummary(slug = slug, title = title, url = "https://aniworld.to/anime/stream/$slug", coverUrl = null)

    @Test fun letterFoldsAccentsAndDigits() {
        assertEquals("A", Browse.letter("Ändere dich"))
        assertEquals("E", Browse.letter(" élan"))
        assertEquals("#", Browse.letter("86 Eighty-Six"))
        assertEquals("#", Browse.letter(""))
        assertEquals("#", Browse.letter("【OSHI】"))
    }

    @Test fun alphaSectionsSortedWithHashFirst() {
        val sections = Browse.alphaSections(listOf(s("Naruto"), s("86"), s("attack"), s("Bleach"), s("Ao Haru")))
        assertEquals(listOf("#", "A", "B", "N"), sections.map { it.letter })
        assertEquals(listOf("Ao Haru", "attack"), sections[1].items.map { it.title })
    }

    @Test fun alphaSectionsFilter() {
        val sections = Browse.alphaSections(listOf(s("Naruto"), s("Naruto Shippuden"), s("Bleach")), "shipp")
        assertEquals(listOf("N"), sections.map { it.letter })
        assertEquals(1, sections[0].items.size)
    }

    @Test fun intersectKeepsOrderOfFirstAndFilters() {
        val a = listOf(s("One"), s("Two"), s("Three"))
        val b = listOf(s("Three"), s("One"))
        assertEquals(listOf("One", "Three"), Browse.intersect(listOf(a, b)).map { it.title })
        assertEquals(listOf("Three"), Browse.intersect(listOf(a, b), "thr").map { it.title })
        assertEquals(emptyList<SeriesSummary>(), Browse.intersect(emptyList()))
    }

    @Test fun rememberSearchDedupesAndCaps() {
        val list = (1..10).map { "Serie $it" }
        val updated = Browse.rememberSearch(list, "serie 5")
        assertEquals("serie 5", updated.first())
        assertEquals(10, updated.size)
        assertEquals(1, updated.count { it.equals("serie 5", true) })
        assertEquals(list, Browse.rememberSearch(list, "x"))
    }
}
