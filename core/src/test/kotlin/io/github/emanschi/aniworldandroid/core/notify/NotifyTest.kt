package io.github.emanschi.aniworldandroid.core.notify

import io.github.emanschi.aniworldandroid.core.EpisodeRef
import io.github.emanschi.aniworldandroid.core.stats.WatchStreak
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

class NotifyTest {
    private val now = Instant.parse("2026-12-06T12:00:00Z")
    private fun eps(season: Int, count: Int, upcoming: Int = 0) = (1..count + upcoming).map {
        EpisodeRef("s", season, it, url = "u$season/$it", isUpcoming = it > count)
    }

    @Test
    fun baselineOnlyRemembers() = runTest {
        val r = EpisodeCheck.check(null, listOf(1, 2), now) { eps(it, 12) }!!
        assertTrue(r.newEpisodes.isEmpty())
        assertEquals(mapOf(2 to 12, 1 to -1), r.snapshot.counts)
    }

    @Test
    fun reportsNewReleasedEpisodesAndNewSeasons() = runTest {
        // Höchste Staffel (2) mit zwei neuen und einer angekündigten Folge, Filme (0) komplett neu.
        val prev = EpisodeSnapshot(mapOf(1 to -1, 2 to 10), now)
        val r = EpisodeCheck.check(prev, listOf(0, 1, 2), now) { s ->
            if (s == 2) eps(2, 12, upcoming = 1) else eps(s, 2)
        }!!
        assertEquals(listOf("Film 1", "Film 2", "S02E11", "S02E12"), r.newEpisodes.map { it.code })
        assertEquals(mapOf(0 to 2, 1 to -1, 2 to 12), r.snapshot.counts)

        // Eine neue dritte Staffel wird als Ganzes gemeldet.
        val next = EpisodeCheck.check(r.snapshot, listOf(0, 1, 2, 3), now) { s -> eps(s, if (s == 3) 1 else 2) }!!
        assertEquals(listOf("S03E01"), next.newEpisodes.map { it.code })
    }

    @Test
    fun snapshotJsonRoundTrip() {
        val map = mapOf("a" to EpisodeSnapshot(mapOf(0 to 2, 1 to -1), Instant.parse("2026-12-01T10:00:00Z")))
        assertEquals(map, EpisodeCheck.decode(EpisodeCheck.encode(map)))
    }

    @Test
    fun unseenEpisodesCollectAndSurviveSaving() = runTest {
        val prev = EpisodeSnapshot(mapOf(1 to 1), now)
        val first = EpisodeCheck.check(prev, listOf(1), now) { eps(1, 2) }!!.snapshot
        val second = EpisodeCheck.check(first, listOf(1), now) { eps(1, 3) }!!.snapshot
        assertEquals(eps(1, 3).drop(1).map { it.id }, second.unseen)
        val map = mapOf("s" to second)
        assertEquals(map, EpisodeCheck.decode(EpisodeCheck.encode(map)))
    }

    private val zone = ZoneId.of("Europe/Berlin")
    private fun local(text: String) = LocalDateTime.parse(text).atZone(zone).toInstant()

    @Test
    fun streakAtRiskGetsMainAndLastChance() {
        val plan = StreakReminders.plan(WatchStreak(current = 3), local("2026-12-06T10:00"), 19 * 60, zone)
        assertEquals(listOf("0.main", "0.last", "1.main", "2.main"), plan.map { it.id })
        assertEquals(local("2026-12-06T19:00"), plan[0].at)
        assertTrue(plan[0].body.startsWith("3 Tage"))
        assertEquals("Zeit für eine Folge?", plan[2].title)
    }

    @Test
    fun todayDoneSkipsTodayAndWarnsTomorrow() {
        val plan = StreakReminders.plan(WatchStreak(current = 1, todayDone = true), local("2026-12-06T20:00"), 19 * 60, zone)
        assertEquals(listOf("1.main", "1.last", "2.main"), plan.map { it.id })
        assertTrue(plan[0].body.startsWith("1 Tag am"))
    }
}
