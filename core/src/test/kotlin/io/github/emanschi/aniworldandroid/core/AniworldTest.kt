package io.github.emanschi.aniworldandroid.core

import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class AniworldTest {
    @Test
    fun baseUrlUsesHttps() {
        assertTrue(Aniworld.BASE_URL.startsWith("https://"))
    }
}
