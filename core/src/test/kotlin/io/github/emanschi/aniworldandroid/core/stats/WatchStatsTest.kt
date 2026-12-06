package io.github.emanschi.aniworldandroid.core.stats

import io.github.emanschi.aniworldandroid.core.StreamLanguage
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset

class WatchStatsTest {
    private val zone = ZoneOffset.UTC

    private fun date(y: Int, m: Int, d: Int, h: Int = 12, min: Int = 0): Instant =
        LocalDateTime.of(y, m, d, h, min).toInstant(ZoneOffset.UTC)

    private fun session(
        id: String,
        slug: String = "naruto",
        ep: Int = 1,
        start: Instant,
        minutes: Double = 20.0,
        lang: StreamLanguage? = StreamLanguage.GermanDub,
        completed: Boolean = true,
        skipped: Double = 0.0,
        offline: Boolean = false,
        device: String = "A",
    ) = WatchSession(
        id = id, seriesSlug = slug, seriesTitle = slug.replaceFirstChar(Char::uppercase), season = 1, episode = ep,
        language = lang, hoster = "VOE", startedAt = start, endedAt = start.plusSeconds((minutes * 60).toLong()),
        watchedSeconds = minutes * 60, episodeDuration = 1400.0, completed = completed, skippedSeconds = skipped,
        wasOffline = offline, deviceId = device,
    )

    private fun calc(
        sessions: List<WatchSession>,
        period: StatsPeriod,
        meta: Map<String, SeriesMeta> = emptyMap(),
        withPrevious: Boolean = false,
        dataUsage: List<DataUsageEntry> = emptyList(),
    ) = WatchStatsCalculator(
        sessions, period.interval(zone), zone, meta,
        if (withPrevious) period.previousInterval(zone) else null, dataUsage,
    ).compute()

    // Serie

    @Test
    fun streakCountsOnlyCompletedEpisodes() {
        val sessions = listOf(
            session("a", start = date(2026, 11, 7)),
            session("b", start = date(2026, 11, 8)),
            session("c", start = date(2026, 11, 9)),
            session("partial", start = date(2026, 11, 10, 8), minutes = 5.0, completed = false),
        )
        val streak = WatchStreak.compute(sessions, date(2026, 11, 10, 9), zone)
        assertEquals(3, streak.current)
        assertFalse(streak.todayDone)
        assertTrue(streak.atRisk)
        assertEquals(listOf(false, false, false, true, true, true, false), streak.lastSevenDays.map { it.done })
    }

    @Test
    fun streakBreaksAfterMissedDayAndKeepsLongest() {
        val now = date(2026, 11, 10)
        val sessions = listOf(
            session("a", start = date(2026, 11, 1)),
            session("b", start = date(2026, 11, 2)),
            session("c", start = date(2026, 11, 3)),
            session("d", start = date(2026, 11, 3, 20)),
            session("e", start = date(2026, 11, 10, 8)),
        )
        val streak = WatchStreak.compute(sessions, now, zone)
        assertEquals(1, streak.current)
        assertTrue(streak.todayDone)
        assertFalse(streak.atRisk)
        assertEquals(3, streak.longest)
        assertEquals(0, WatchStreak.compute(emptyList(), now, zone).current)
    }

    // Zusammenführen

    @Test
    fun mergeUnionAndNewerEndWins() {
        val now = date(2026, 11, 5)
        val a = session("1", start = date(2026, 11, 1), minutes = 10.0)
        val a2 = a.copy(endedAt = a.endedAt.plusSeconds(600), watchedSeconds = a.watchedSeconds + 600)
        val b = session("2", slug = "bleach", start = date(2026, 11, 2), device = "B")
        val merged = StatsMerge.merge(listOf(StatsState(listOf(a, b)), StatsState(listOf(a2))), now)
        assertEquals(listOf("1", "2"), merged.sessions.map { it.id })
        assertEquals(a2.watchedSeconds, merged.sessions[0].watchedSeconds)
        // kommutativ und idempotent
        assertEquals(merged, StatsMerge.merge(listOf(StatsState(listOf(a2)), StatsState(listOf(b, a))), now))
        assertEquals(merged, StatsMerge.merge(listOf(merged, StatsState(listOf(a))), now))
    }

    @Test
    fun resetDropsOldSessionsEverywhere() {
        val old = session("1", start = date(2026, 11, 1))
        val fresh = session("2", slug = "bleach", start = date(2026, 11, 4), device = "B")
        val reset = date(2026, 11, 3)
        val merged = StatsMerge.merge(listOf(StatsState(resetAt = reset), StatsState(listOf(old, fresh))), date(2026, 11, 5))
        assertEquals(listOf("2"), merged.sessions.map { it.id })
        assertEquals(reset, merged.resetAt)
    }

    @Test
    fun retentionDropsVeryOldSessions() {
        val merged = StatsMerge.merge(listOf(StatsState(listOf(session("old", start = date(2023, 1, 1))))), date(2026, 11, 5))
        assertTrue(merged.sessions.isEmpty())
    }

    @Test
    fun resetDropsOlderSeriesMeta() {
        val now = Instant.now()
        val old = SeriesMeta(listOf("Action"), 12, now.minusSeconds(1000))
        val fresh = SeriesMeta(listOf("Drama"), 12, now.minusSeconds(10))
        val merged = StatsMerge.merge(
            listOf(
                StatsState(seriesMeta = mapOf("a" to old), resetAt = now.minusSeconds(100)),
                StatsState(seriesMeta = mapOf("a" to old, "b" to fresh)),
            ),
            now,
        )
        assertNull(merged.seriesMeta["a"])
        assertEquals(fresh, merged.seriesMeta["b"])
    }

    @Test
    fun restoredStateSurvivesNewerResetOfOtherDevice() {
        val now = Instant.ofEpochSecond(1_800_000_000)
        fun s(id: String, end: Instant, device: String) = WatchSession(
            id = id, seriesSlug = "naruto", seriesTitle = "Naruto", season = 1, episode = 1, hoster = "VOE",
            startedAt = end.minusSeconds(1200), endedAt = end, watchedSeconds = 1200.0, episodeDuration = 1400.0,
            completed = true, deviceId = device,
        )
        val reset = now.minusSeconds(100)
        val a = StatsState(listOf(s("mine", now.minusSeconds(5000), "A")), restoredAt = now)
        val b = StatsState(listOf(s("theirs", now.minusSeconds(6000), "B")), resetAt = reset)
        val merged = StatsMerge.merge(listOf(a, b), now)
        assertEquals(listOf("mine"), merged.sessions.map { it.id })
        assertEquals(reset, merged.resetAt)
        assertEquals(merged, StatsMerge.merge(listOf(b, a), now))
        assertEquals(merged, StatsMerge.merge(listOf(merged, a), now))
        // Ein neueres Zurücksetzen hebt die Ausnahme wieder auf.
        val later = StatsState(resetAt = now.plusSeconds(10))
        assertTrue(StatsMerge.merge(listOf(a, later), now).sessions.isEmpty())
    }

    // JSON (iOS-Format)

    @Test
    fun oldSnapshotWithoutFieldsDecodes() {
        val state = StatsJson.decodeState("""{"sessions":[{"id":"x","slug":"naruto","start":1000}],"seriesMeta":{}}""")
        val s = state!!.sessions.single()
        assertEquals("naruto", s.seriesTitle)
        assertEquals(0.0, s.watchedSeconds)
        assertNull(s.bytesWifi)
        assertEquals(0L, s.totalBytes)
        assertEquals(Instant.parse("2001-01-01T00:16:40Z"), s.startedAt) // Swift: Sekunden seit 2001
        assertEquals(s.startedAt, s.endedAt)
        assertNull(state.resetAt)
        assertTrue(state.dataUsage.isEmpty())
        assertTrue(StatsJson.decodeState("""{"sessions":[]}""")!!.seriesMeta.isEmpty())
        assertNull(StatsJson.decodeState("kein json"))
    }

    @Test
    fun legacyCoverAndUnknownLanguageAreDropped() {
        val json = """{"id":"x","slug":"a","start":1,"cover":"https://aniworld.to/public/img/cover/a.jpg","lang":"xx"}"""
        val s = StatsJson.decodeSession(kotlinx.serialization.json.Json.parseToJsonElement(json) as kotlinx.serialization.json.JsonObject)!!
        assertNull(s.coverUrl)
        assertNull(s.language)
    }

    @Test
    fun stateRoundTrip() {
        val withBytes = session("b", start = date(2026, 11, 1)).copy(bytesWifi = 5, bytesCellular = 7, coverUrl = "https://aniworld.to/media/x.jpg")
        val state = StatsState(
            sessions = listOf(session("1", start = date(2026, 11, 1), lang = null), withBytes),
            seriesMeta = mapOf("naruto" to SeriesMeta(listOf("Action"), null, date(2026, 10, 1))),
            resetAt = date(2026, 9, 1),
            dataUsage = listOf(DataUsageEntry("A-dl-1", date(2026, 11, 4, 0), 100, 50, "A", date(2026, 11, 4, 11))),
            restoredAt = date(2026, 9, 2),
        )
        assertEquals(state, StatsJson.decodeState(StatsJson.encodeState(state)))
    }

    // Berechnung

    @Test
    fun emptyData() {
        val stats = calc(emptyList(), StatsPeriod.Month(2026, 10))
        assertFalse(stats.hasData)
        assertEquals(0.0, stats.totalSeconds)
        assertNull(stats.funComparison)
    }

    @Test
    fun basicNumbers() {
        val sessions = listOf(
            session("1", ep = 1, start = date(2026, 10, 1, 20, 0), skipped = 90.0),
            session("2", ep = 2, start = date(2026, 10, 1, 20, 25), skipped = 90.0),
            session("3", slug = "bleach", start = date(2026, 10, 2, 9, 0), minutes = 10.0, lang = StreamLanguage.EnglishSub, completed = false, offline = true),
            session("4", slug = "bleach", start = date(2026, 9, 20, 9, 0), minutes = 30.0),
        )
        val meta = mapOf("naruto" to SeriesMeta(listOf("Action", "Abenteuer"), 12, date(2026, 10, 1)))
        val stats = calc(sessions, StatsPeriod.Month(2026, 10), meta, withPrevious = true)
        assertTrue(stats.hasData)
        assertEquals(50.0 * 60, stats.totalSeconds)
        assertEquals(3, stats.episodeCount)
        assertEquals(2, stats.completedEpisodeCount)
        assertEquals(2, stats.seriesCount)
        assertEquals("naruto", stats.topSeries.first().slug)
        assertEquals(0.8, stats.topSeries.first().share, 0.001)
        assertEquals(2, stats.topGenres.size)
        assertEquals(0.5, stats.topGenres.first().share, 0.001)
        assertEquals(listOf("GerDub", "EngSub"), stats.languages.map { it.name })
        assertEquals(2, stats.activeDays)
        assertEquals(180.0, stats.skippedSeconds)
        assertEquals(0.2, stats.offlineShare, 0.001)
        assertEquals(1, stats.newSeriesCount) // naruto; bleach begann im September
        assertEquals(2, stats.longestBinge?.episodes)
        assertEquals(2, stats.longestStreakDays)
        assertEquals(30.0 * 60, stats.previousTotalSeconds)
        assertEquals((50.0 - 30.0) / 30.0, stats.changeToPrevious!!, 0.001)
        assertEquals(TimeOfDay.Evening, stats.mostActiveTimeOfDay)
        assertEquals(3, stats.mostActiveWeekday) // 1. 10. 2026 ist ein Donnerstag
        assertEquals("Donnerstag", stats.mostActiveWeekdayName)
    }

    @Test
    fun streakAndGaps() {
        val s = listOf(
            session("1", ep = 1, start = date(2026, 10, 1)),
            session("2", ep = 2, start = date(2026, 10, 2)),
            session("3", ep = 3, start = date(2026, 10, 3)),
            session("4", ep = 4, start = date(2026, 10, 10)),
        )
        val stats = calc(s, StatsPeriod.Month(2026, 10))
        assertEquals(3, stats.longestStreakDays)
        assertEquals(1, stats.longestBinge?.episodes)
    }

    @Test
    fun periods() {
        val now = date(2026, 11, 5)
        assertEquals(StatsPeriod.Month(2026, 10), StatsPeriod.previousMonth(now, zone))
        assertEquals(StatsPeriod.Month(2025, 12), StatsPeriod.previousMonth(date(2026, 1, 3), zone))
        assertEquals(
            listOf(StatsPeriod.Month(2026, 11), StatsPeriod.Month(2026, 10), StatsPeriod.Month(2026, 9), StatsPeriod.Month(2026, 8)),
            StatsPeriod.availableMonths(date(2026, 8, 15), now, zone),
        )
        assertEquals(listOf(StatsPeriod.Month(2026, 11)), StatsPeriod.availableMonths(null, now, zone))
        assertEquals(3, StatsPeriod.availableMonths(date(2020, 1, 1), now, zone, limit = 3).size)
        assertEquals("Oktober 2026", StatsPeriod.Month(2026, 10).title)
        assertEquals("Gesamt", StatsPeriod.All.title)
        val year = StatsPeriod.Year(2026).interval(zone)
        assertEquals(date(2026, 1, 1, 0), year.start)
        assertEquals(date(2027, 1, 1, 0), year.end)
        assertEquals(date(2026, 9, 1, 0), StatsPeriod.Month(2026, 10).previousInterval(zone)!!.start)
        assertNull(StatsPeriod.All.previousInterval(zone))
    }

    @Test
    fun funComparison() {
        assertNull(WatchStatsCalculator.funComparison(600.0))
        assertEquals("Das entspricht einem Film à 2 Stunden.", WatchStatsCalculator.funComparison(3 * 3600.0))
        assertEquals("Das entspricht 3 Filmen à 2 Stunden.", WatchStatsCalculator.funComparison(6 * 3600.0))
        assertEquals("Das entspricht 2,6-mal der Herr-der-Ringe-Trilogie (Extended Edition).", WatchStatsCalculator.funComparison(30 * 3600.0))
        assertEquals("Das entspricht einer Anime-Folge à 24 Minuten.", WatchStatsCalculator.funComparison(30 * 60.0))
    }

    // Datenvolumen

    @Test
    fun dataUsageMergeKeepsLargerCounterAndHonoursReset() {
        val now = date(2026, 11, 5)
        val day = date(2026, 11, 4, 0)
        val small = DataUsageEntry("A-dl-1", day, wifiBytes = 100, deviceId = "A", updatedAt = date(2026, 11, 4, 10))
        val big = DataUsageEntry("A-dl-1", day, 100, 50, "A", date(2026, 11, 4, 11))
        val other = DataUsageEntry("B-dl-1", day, wifiBytes = 10, deviceId = "B", updatedAt = date(2026, 11, 4, 9))
        val merged = StatsMerge.merge(listOf(StatsState(dataUsage = listOf(small, other)), StatsState(dataUsage = listOf(big))), now)
        assertEquals(listOf("A-dl-1", "B-dl-1"), merged.dataUsage.map { it.id })
        assertEquals(150L, merged.dataUsage.first().totalBytes)
        assertEquals(merged, StatsMerge.merge(listOf(StatsState(dataUsage = listOf(big)), StatsState(dataUsage = listOf(other, small))), now))
        val reset = StatsMerge.merge(listOf(merged, StatsState(resetAt = date(2026, 11, 4, 10, 30))), now)
        assertEquals(listOf("A-dl-1"), reset.dataUsage.map { it.id })
    }

    @Test
    fun dataUsageTotals() {
        val a = session("a", start = date(2026, 11, 2), minutes = 30.0).copy(bytesWifi = 900_000_000, bytesCellular = 100_000_000)
        val b = session("b", slug = "bleach", start = date(2026, 11, 3), minutes = 30.0).copy(bytesCellular = 1_000_000_000)
        val legacy = session("c", slug = "old", start = date(2026, 11, 4)) // nicht gemessen
        val offline = session("d", start = date(2026, 11, 5), offline = true).copy(bytesWifi = 999)
        val outside = DataUsageEntry("A-dl-0", date(2026, 10, 30, 0), wifiBytes = 777, deviceId = "A", updatedAt = date(2026, 10, 30))
        val dl = DataUsageEntry("A-dl-1", date(2026, 11, 6, 0), 3_000_000_000, 1_000_000_000, "A", date(2026, 11, 6))
        val u = calc(listOf(a, b, legacy, offline), StatsPeriod.Month(2026, 11), dataUsage = listOf(outside, dl)).dataUsage
        assertEquals(2_000_000_000L, u.streamingBytes)
        assertEquals(4_000_000_000L, u.downloadBytes)
        assertEquals(3_900_000_000L, u.wifiBytes)
        assertEquals(2_100_000_000L, u.cellularBytes)
        assertEquals(6_000_000_000L, u.totalBytes)
        assertEquals(0.65, u.wifiShare, 0.0001)
        assertEquals(0.35, u.cellularShare, 0.0001)
        assertEquals(2, u.measuredEpisodes)
        assertEquals(1_000_000_000L, u.bytesPerEpisode)
        assertEquals(2_000_000_000L, u.bytesPerHour)
        assertEquals("Das ist etwa eine volle DVD.", u.funFact)
    }

    @Test
    fun dataUsageWithoutSessionsStillCountsDownloads() {
        val dl = DataUsageEntry("A-dl-1", date(2026, 11, 6, 0), wifiBytes = 1000, deviceId = "A", updatedAt = date(2026, 11, 6))
        val stats = calc(emptyList(), StatsPeriod.Month(2026, 11), dataUsage = listOf(dl))
        assertFalse(stats.hasData)
        assertEquals(1000L, stats.dataUsage.totalBytes)
        assertNull(stats.dataUsage.bytesPerHour)
        assertNull(stats.dataUsage.funFact)
    }

    @Test
    fun dataFunFacts() {
        assertEquals("Das sind etwa 2 volle DVDs.", WatchStatsCalculator.dataFunFact(10_000_000_000))
        assertEquals("Das ist so viel wie 5 Stunden Musik-Streaming.", WatchStatsCalculator.dataFunFact(300_000_000))
        assertNull(WatchStatsCalculator.dataFunFact(1_000))
    }

    @Test
    fun bingeGapIsFifteenMinutes() {
        val first = session("1", ep = 1, start = date(2026, 10, 1, 20, 0))
        val near = session("2", ep = 2, start = first.endedAt.plus(Duration.ofMinutes(14)))
        val far = session("3", ep = 3, start = near.endedAt.plus(Duration.ofMinutes(15)))
        val binge = calc(listOf(first, near, far), StatsPeriod.Month(2026, 10)).longestBinge
        assertNotNull(binge)
        assertEquals(2, binge!!.episodes)
        assertEquals(first.startedAt, binge.start)
    }
}
