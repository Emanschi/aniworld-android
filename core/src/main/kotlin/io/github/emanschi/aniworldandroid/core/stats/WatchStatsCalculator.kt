package io.github.emanschi.aniworldandroid.core.stats

import io.github.emanschi.aniworldandroid.core.StreamLanguage
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

// Ergebnis-Typen (Gegenstück zu `WatchStatsCalculator.swift`)

data class SeriesStat(
    val slug: String,
    val title: String,
    val coverUrl: String?,
    val seconds: Double,
    /** Anteil 0…1 an der gesamten Schauzeit. */
    val share: Double,
    val episodes: Int,
) {
    val id: String get() = slug
}

data class ShareStat(val name: String, val seconds: Double, /** 0…1 */ val share: Double) {
    val id: String get() = name
}

data class BingeStat(val episodes: Int, val seconds: Double, val start: Instant)

enum class TimeOfDay(val title: String) {
    Morning("Morgens"),
    Noon("Mittags"),
    Evening("Abends"),
    Night("Nachts"),
    ;

    companion object {
        fun of(hour: Int): TimeOfDay = when (hour) {
            in 5 until 11 -> Morning
            in 11 until 17 -> Noon
            in 17 until 23 -> Evening
            else -> Night
        }
    }
}

/** Gemessenes Datenvolumen eines Zeitraums (Streaming aus den Sitzungen, Downloads aus den Tageseinträgen). */
data class DataUsageStats(
    val wifiBytes: Long = 0,
    val cellularBytes: Long = 0,
    val streamingBytes: Long = 0,
    val downloadBytes: Long = 0,
    /** Gestreamte Folgen mit gemessenem Datenvolumen. */
    val measuredEpisodes: Int = 0,
    /** Schaustunden der Sitzungen mit gemessenem Datenvolumen. */
    val measuredHours: Double = 0.0,
    val funFact: String? = null,
) {
    val totalBytes: Long get() = wifiBytes + cellularBytes
    val hasData: Boolean get() = totalBytes > 0
    val wifiShare: Double get() = if (totalBytes > 0) wifiBytes.toDouble() / totalBytes else 0.0
    val cellularShare: Double get() = if (totalBytes > 0) cellularBytes.toDouble() / totalBytes else 0.0

    /** Streaming-Bytes pro gestreamter Folge (null ohne gemessene Folgen). */
    val bytesPerEpisode: Long?
        get() = if (measuredEpisodes > 0 && streamingBytes > 0) streamingBytes / measuredEpisodes else null

    /** Streaming-Bytes pro geschauter Stunde (null ohne gemessene Schauzeit). */
    val bytesPerHour: Long?
        get() = if (measuredHours > 0.01 && streamingBytes > 0) (streamingBytes / measuredHours).toLong() else null
}

data class WatchStats(
    val hasData: Boolean = false,
    val dataUsage: DataUsageStats = DataUsageStats(),
    val totalSeconds: Double = 0.0,
    val sessionCount: Int = 0,
    /** Verschiedene (mindestens teilweise) geschaute Folgen. */
    val episodeCount: Int = 0,
    /** Verschiedene bis zum Ende geschaute Folgen. */
    val completedEpisodeCount: Int = 0,
    val seriesCount: Int = 0,
    val topSeries: List<SeriesStat> = emptyList(),
    val topGenres: List<ShareStat> = emptyList(),
    val languages: List<ShareStat> = emptyList(),
    val averageSessionSeconds: Double = 0.0,
    val activeDays: Int = 0,
    val averageEpisodesPerActiveDay: Double = 0.0,
    val longestBinge: BingeStat? = null,
    /** Schausekunden pro Wochentag, Montag zuerst. */
    val weekdaySeconds: List<Double> = List(7) { 0.0 },
    /** Index in [weekdaySeconds] (0 = Montag). */
    val mostActiveWeekday: Int? = null,
    /** Schausekunden pro [TimeOfDay] (in Reihenfolge von `entries`). */
    val timeOfDaySeconds: List<Double> = List(4) { 0.0 },
    val mostActiveTimeOfDay: TimeOfDay? = null,
    val longestStreakDays: Int = 0,
    /** 0…1 */
    val completionRate: Double = 0.0,
    val skippedSeconds: Double = 0.0,
    /** 0…1 */
    val offlineShare: Double = 0.0,
    val newSeriesCount: Int = 0,
    val previousTotalSeconds: Double? = null,
    /** Relative Änderung zum vorherigen Zeitraum (0.25 = +25 %); null ohne Vergleichsdaten. */
    val changeToPrevious: Double? = null,
    val funComparison: String? = null,
) {
    val mostActiveWeekdayName: String? get() = mostActiveWeekday?.let { WEEKDAY_NAMES[it] }

    companion object {
        val WEEKDAY_NAMES = listOf("Montag", "Dienstag", "Mittwoch", "Donnerstag", "Freitag", "Samstag", "Sonntag")
        val WEEKDAY_SHORT_NAMES = listOf("Mo", "Di", "Mi", "Do", "Fr", "Sa", "So")
    }
}

/** Halboffener Zeitraum `[start, end)`. */
data class StatsInterval(val start: Instant, val end: Instant) {
    operator fun contains(instant: Instant): Boolean = instant >= start && instant < end

    companion object {
        val ALL = StatsInterval(Instant.MIN, Instant.MAX)
    }
}

/** Berechnet die Statistik eines Zeitraums aus den Roh-Sitzungen. Rein und deterministisch. */
class WatchStatsCalculator(
    val sessions: List<WatchSession>,
    val interval: StatsInterval,
    val zone: ZoneId = ZoneId.systemDefault(),
    val seriesMeta: Map<String, SeriesMeta> = emptyMap(),
    val previousInterval: StatsInterval? = null,
    val dataUsage: List<DataUsageEntry> = emptyList(),
) {
    private class SeriesAcc(var title: String, var cover: String?, var seconds: Double, val episodes: MutableSet<String>, var latest: Instant)

    fun compute(): WatchStats {
        val inPeriod = sessions
            .filter { it.startedAt in interval && it.watchedSeconds > 0 }
            .sortedWith(compareBy<WatchSession> { it.startedAt }.thenBy { it.id })

        val previousTotal = previousInterval?.let { prev ->
            sessions.filter { it.startedAt in prev }.sumOf { it.watchedSeconds }
        }
        val usage = computeDataUsage()
        if (inPeriod.isEmpty()) return WatchStats(dataUsage = usage, previousTotalSeconds = previousTotal)

        val total = inPeriod.sumOf { it.watchedSeconds }

        // Folgen
        val episodeKeys = inPeriod.map { it.episodeKey }.toSet()
        val completedKeys = inPeriod.filter { it.completed }.map { it.episodeKey }.toSet()

        // Serien
        val bySeries = mutableMapOf<String, SeriesAcc>()
        for (s in inPeriod) {
            val acc = bySeries.getOrPut(s.seriesSlug) { SeriesAcc(s.seriesTitle, s.coverUrl, 0.0, mutableSetOf(), s.startedAt) }
            acc.seconds += s.watchedSeconds
            acc.episodes += s.episodeKey
            if (s.startedAt >= acc.latest) {
                acc.latest = s.startedAt
                acc.title = s.seriesTitle
            }
            if (s.coverUrl != null) acc.cover = s.coverUrl
        }
        val ranked = bySeries
            .map { (slug, acc) ->
                SeriesStat(slug, acc.title, acc.cover, acc.seconds, if (total > 0) acc.seconds / total else 0.0, acc.episodes.size)
            }
            .sortedWith(compareByDescending<SeriesStat> { it.seconds }.thenBy { it.slug })

        // Genres: Die Zeit einer Sitzung wird gleichmäßig auf die Genres ihrer Serie verteilt.
        val genreSeconds = mutableMapOf<String, Double>()
        for (s in inPeriod) {
            val genres = seriesMeta[s.seriesSlug]?.genres.orEmpty()
            if (genres.isEmpty()) continue
            val part = s.watchedSeconds / genres.size
            for (g in genres) genreSeconds[g] = (genreSeconds[g] ?: 0.0) + part
        }
        val genreTotal = genreSeconds.values.sum()
        val topGenres = genreSeconds
            .map { (name, sec) -> ShareStat(name, sec, if (genreTotal > 0) sec / genreTotal else 0.0) }
            .sortedWith(compareByDescending<ShareStat> { it.seconds }.thenBy { it.name })
            .take(5)

        // Sprachen
        val langSeconds = mutableMapOf<StreamLanguage, Double>()
        for (s in inPeriod) s.language?.let { langSeconds[it] = (langSeconds[it] ?: 0.0) + s.watchedSeconds }
        val langTotal = langSeconds.values.sum()
        val languages = StreamLanguage.entries.mapNotNull { l ->
            val sec = langSeconds[l]?.takeIf { it > 0 } ?: return@mapNotNull null
            ShareStat(l.shortName, sec, if (langTotal > 0) sec / langTotal else 0.0)
        }

        // Tage, Wochentage, Tageszeit
        val days = mutableSetOf<LocalDate>()
        val dayEpisodes = mutableSetOf<Pair<LocalDate, String>>()
        val weekday = DoubleArray(7)
        val tod = DoubleArray(4)
        for (s in inPeriod) {
            val local = s.startedAt.atZone(zone)
            val day = local.toLocalDate()
            days += day
            dayEpisodes += day to s.episodeKey
            weekday[local.dayOfWeek.value - 1] += s.watchedSeconds
            tod[TimeOfDay.of(local.hour).ordinal] += s.watchedSeconds
        }

        // Neue Serien: Die allererste Sitzung der Serie liegt in diesem Zeitraum.
        val firstStart = mutableMapOf<String, Instant>()
        for (s in sessions) {
            val current = firstStart[s.seriesSlug]
            if (current == null || s.startedAt < current) firstStart[s.seriesSlug] = s.startedAt
        }

        val offline = inPeriod.filter { it.wasOffline }.sumOf { it.watchedSeconds }
        return WatchStats(
            hasData = true,
            dataUsage = usage,
            totalSeconds = total,
            sessionCount = inPeriod.size,
            episodeCount = episodeKeys.size,
            completedEpisodeCount = completedKeys.size,
            seriesCount = bySeries.size,
            topSeries = ranked.take(5),
            topGenres = topGenres,
            languages = languages,
            averageSessionSeconds = total / inPeriod.size,
            activeDays = days.size,
            averageEpisodesPerActiveDay = dayEpisodes.size.toDouble() / days.size,
            longestBinge = longestBinge(inPeriod),
            weekdaySeconds = weekday.toList(),
            mostActiveWeekday = maxIndex(weekday),
            timeOfDaySeconds = tod.toList(),
            mostActiveTimeOfDay = maxIndex(tod)?.let { TimeOfDay.entries[it] },
            longestStreakDays = longestStreak(days),
            completionRate = completedKeys.size.toDouble() / episodeKeys.size,
            skippedSeconds = inPeriod.sumOf { it.skippedSeconds },
            offlineShare = if (total > 0) offline / total else 0.0,
            newSeriesCount = firstStart.values.count { it in interval },
            previousTotalSeconds = previousTotal,
            changeToPrevious = previousTotal?.takeIf { it > 0 }?.let { (total - it) / it },
            funComparison = funComparison(total),
        )
    }

    /** Streaming-Volumen aus den Sitzungen plus Download-Volumen aus den Tageseinträgen. */
    private fun computeDataUsage(): DataUsageStats {
        var wifi = 0L
        var cellular = 0L
        var streaming = 0L
        var downloads = 0L
        var hours = 0.0
        val episodes = mutableSetOf<String>()
        for (s in sessions) {
            if (s.startedAt !in interval || s.wasOffline) continue
            if (s.bytesWifi == null && s.bytesCellular == null) continue
            wifi += s.bytesWifi ?: 0
            cellular += s.bytesCellular ?: 0
            streaming += s.totalBytes
            hours += s.watchedSeconds / 3600
            episodes += s.episodeKey
        }
        for (e in dataUsage) {
            if (e.day !in interval) continue
            wifi += e.wifiBytes
            cellular += e.cellularBytes
            downloads += e.totalBytes
        }
        return DataUsageStats(wifi, cellular, streaming, downloads, episodes.size, hours, dataFunFact(wifi + cellular))
    }

    private fun longestStreak(days: Set<LocalDate>): Int {
        val sorted = days.sorted()
        if (sorted.isEmpty()) return 0
        var best = 1
        var current = 1
        for (i in 1 until sorted.size) {
            current = if (sorted[i - 1].plusDays(1) == sorted[i]) current + 1 else 1
            best = maxOf(best, current)
        }
        return best
    }

    /** Längste Kette von Sitzungen, in der jede weniger als [BINGE_GAP] nach dem Ende der vorigen beginnt. */
    private fun longestBinge(sorted: List<WatchSession>): BingeStat? {
        var best: BingeStat? = null
        val keys = mutableSetOf<String>()
        var seconds = 0.0
        var start: Instant? = null
        var chainEnd = Instant.MIN

        fun close() {
            val begin = start ?: return
            if (keys.isEmpty()) return
            val candidate = BingeStat(keys.size, seconds, begin)
            val current = best
            if (current == null || candidate.episodes > current.episodes ||
                (candidate.episodes == current.episodes && candidate.seconds > current.seconds)
            ) {
                best = candidate
            }
        }

        for (s in sorted) {
            val sameChain = start != null && Duration.between(chainEnd, s.startedAt) < BINGE_GAP
            if (!sameChain) {
                close()
                keys.clear()
                seconds = 0.0
                start = s.startedAt
                chainEnd = Instant.MIN
            }
            keys += s.episodeKey
            seconds += s.watchedSeconds
            if (s.endedAt > chainEnd) chainEnd = s.endedAt
        }
        close()
        return best
    }

    companion object {
        /** Eine Pause kürzer als diese hält eine Binge-Kette zusammen. */
        val BINGE_GAP: Duration = Duration.ofMinutes(15)

        /** Beginn der frühesten Sitzung (für die Monatsauswahl). */
        fun firstDate(sessions: List<WatchSession>): Instant? = sessions.minOfOrNull { it.startedAt }

        /** Erster Index des größten Werts, null wenn alle 0 sind. */
        private fun maxIndex(values: DoubleArray): Int? {
            val max = values.maxOrNull() ?: return null
            return if (max > 0) values.indexOfFirst { it == max } else null
        }

        /** Ein spielerischer Vergleich für das Datenvolumen (null, wenn es kaum etwas zu vergleichen gibt). */
        fun dataFunFact(totalBytes: Long): String? {
            val bytes = totalBytes.toDouble()
            val dvds = bytes / 4.7e9 // einlagige DVD
            if (dvds >= 1) {
                val n = dvds.toInt()
                return if (n == 1) "Das ist etwa eine volle DVD." else "Das sind etwa $n volle DVDs."
            }
            val musicHours = bytes / 57.6e6 // 128 kbit/s
            if (musicHours >= 1) {
                val n = musicHours.toInt()
                return if (n == 1) {
                    "Das ist so viel wie eine Stunde Musik-Streaming."
                } else {
                    "Das ist so viel wie $n Stunden Musik-Streaming."
                }
            }
            return null
        }

        /** Ein spielerischer Vergleich für die gesamte Schauzeit (null, wenn es kaum etwas zu vergleichen gibt). */
        fun funComparison(totalSeconds: Double): String? {
            val hours = totalSeconds / 3600
            val lotr = hours / 11.4 // Extended-Trilogie
            if (lotr >= 1) {
                val n = (lotr * 10).toInt() / 10.0
                val text = if (n == Math.rint(n)) n.toInt().toString() else String.format(Locale.ROOT, "%.1f", n).replace('.', ',')
                return "Das entspricht $text-mal der Herr-der-Ringe-Trilogie (Extended Edition)."
            }
            val movies = hours / 2
            if (movies >= 1) {
                val n = movies.toInt()
                return if (n == 1) "Das entspricht einem Film à 2 Stunden." else "Das entspricht $n Filmen à 2 Stunden."
            }
            val episodes = totalSeconds / (24 * 60)
            if (episodes >= 1) {
                val n = episodes.toInt()
                return if (n == 1) {
                    "Das entspricht einer Anime-Folge à 24 Minuten."
                } else {
                    "Das entspricht $n Anime-Folgen à 24 Minuten."
                }
            }
            return null
        }
    }
}
