package io.github.emanschi.aniworldandroid.core.download

import io.github.emanschi.aniworldandroid.core.SeriesSummary
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.time.Instant

class RefillStateTest {
    @Test
    fun `Stand uebersteht Speichern und Laden`() {
        val series = SeriesSummary(slug = "naruto", title = "Naruto", url = "https://aniworld.to/anime/stream/naruto")
        val state = RefillState(mapOf("naruto" to RefillEntry(series, 2, 5, Instant.ofEpochSecond(1_800_000_000))), setOf("naruto-s1e3"))
        assertEquals(state, RefillState.decode(state.encode()))
    }

    @Test
    fun `Unlesbares ergibt null`() {
        assertEquals(null, RefillState.decode("kaputt"))
        assertEquals(null, RefillState.decode("[]"))
    }
}
