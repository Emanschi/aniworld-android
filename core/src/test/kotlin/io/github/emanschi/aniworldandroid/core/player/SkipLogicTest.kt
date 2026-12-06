package io.github.emanschi.aniworldandroid.core.player

import io.github.emanschi.aniworldandroid.core.SkipInterval
import io.github.emanschi.aniworldandroid.core.SkipTime
import io.github.emanschi.aniworldandroid.core.SkipType
import io.github.emanschi.aniworldandroid.core.library.CustomSkip
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.time.Instant

class SkipLogicTest {
    private val db = listOf(
        SkipTime("db-ed", SkipType.Ed, SkipInterval(1300.0, 1390.0)),
        SkipTime("db-op", SkipType.Op, SkipInterval(60.0, 150.0)),
    )

    private fun custom(intro: Pair<Double, Double>? = null, outro: Pair<Double, Double>? = null) = CustomSkip(
        "slug", 1, null, intro?.first, intro?.second, outro?.first, outro?.second, Instant.EPOCH,
    )

    @Test fun withoutCustomSortsDatabase() {
        assertEquals(listOf("db-op", "db-ed"), SkipLogic.merge(db, null, 1400.0).map { it.skipId })
    }

    @Test fun customIntroReplacesDatabaseIntroOnly() {
        val merged = SkipLogic.merge(db, custom(intro = 30.0 to 120.0), 1400.0)
        assertEquals(listOf(SkipLogic.CUSTOM_INTRO_ID, "db-ed"), merged.map { it.skipId })
        assertEquals(30.0, merged.first().interval.startTime)
    }

    @Test fun invalidCustomIsIgnored() {
        assertEquals(listOf("db-op", "db-ed"), SkipLogic.merge(db, custom(intro = 120.0 to 30.0), 1400.0).map { it.skipId })
    }

    @Test fun activeSegment() {
        assertEquals("db-op", SkipLogic.active(db, 60.0)?.skipId)
        assertNull(SkipLogic.active(db, 150.0))
    }

    @Test fun validation() {
        assertEquals("Lege Intro oder Outro (Anfang und Ende) fest.", SkipLogic.validate(null, null, null, null, 0.0))
        assertEquals("Intro: Anfang und Ende werden benötigt.", SkipLogic.validate(10.0, null, null, null, 0.0))
        assertEquals("Intro: Das Ende muss nach dem Anfang liegen.", SkipLogic.validate(10.0, 10.0, null, null, 0.0))
        assertEquals("Outro: Das Ende liegt hinter der Folgenlänge.", SkipLogic.validate(null, null, 1300.0, 1500.0, 1400.0))
        assertNull(SkipLogic.validate(10.0, 90.0, 1300.0, 1390.0, 1400.0))
    }
}
