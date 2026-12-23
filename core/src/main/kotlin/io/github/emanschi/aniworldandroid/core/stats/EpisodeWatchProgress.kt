package io.github.emanschi.aniworldandroid.core.stats

import java.time.Duration
import java.time.Instant

/**
 * Wie viel einer Folge wirklich gelaufen ist, damit ein Sprung ans Ende nicht als geschaut zählt (Streak,
 * Statistik; Gegenstück zu `EpisodeWatchProgress` unter iOS). Jede Stelle zählt nur einmal.
 *
 * @param earlierSeconds Sekunden aus früheren Sitzungen (z. B. die erste Hälfte gestern).
 */
class EpisodeWatchProgress(earlierSeconds: Double = 0.0) {
    private val earlierSeconds = maxOf(earlierSeconds, 0.0)
    private var maxFraction = 0.0
    private var duration = 0.0
    private var skippedSeconds = 0.0
    private var reachedEnd = false
    private var parts: List<ClosedFloatingPointRange<Double>> = emptyList()
    private var lastPosition: Double? = null

    /** Seit dem Öffnen gelaufene Sekunden der Folge, jede Stelle einmal. */
    val playedSeconds: Double get() = parts.sumOf { it.endInclusive - it.start }

    val isCompleted: Boolean
        get() {
            if (duration <= 0 || !(reachedEnd || maxFraction >= COMPLETED_FRACTION)) return false
            val needed = (duration - minOf(skippedSeconds, MAX_SKIPPED_CREDIT)) * REQUIRED_SHARE
            return playedSeconds + earlierSeconds >= needed
        }

    /**
     * @param elapsed echte Sekunden seit dem letzten Tick, 0 wenn unbekannt.
     * @param tolerance so weit darf die Position der Uhr voraus sein, bevor sie als Sprung gilt.
     */
    fun tick(position: Double, duration: Double, elapsed: Double, rate: Double, isPlaying: Boolean, tolerance: Double = 1.0) {
        if (!position.isFinite() || position < 0) return
        val last = lastPosition
        lastPosition = position
        if (duration.isFinite() && duration > 0) {
            this.duration = duration
            maxFraction = maxOf(maxFraction, minOf(position / duration, 1.0))
        }
        if (!isPlaying || elapsed <= 0 || last == null || position <= last) return
        if (position - last > elapsed * maxOf(rate, 1.0) + tolerance) return
        add(last..position)
    }

    fun noteSkipped(seconds: Double) {
        if (seconds > 0) skippedSeconds += seconds
    }

    /** Das Video lief bis zum Ende. */
    fun markEnded() {
        reachedEnd = true
    }

    private fun add(part: ClosedFloatingPointRange<Double>) {
        var merged = part
        val rest = mutableListOf<ClosedFloatingPointRange<Double>>()
        for (p in parts) {
            if (p.start <= merged.endInclusive && merged.start <= p.endInclusive) {
                merged = minOf(p.start, merged.start)..maxOf(p.endInclusive, merged.endInclusive)
            } else {
                rest += p
            }
        }
        rest += merged
        parts = rest.sortedBy { it.start }
    }

    companion object {
        /** So weit muss die Position kommen … */
        const val COMPLETED_FRACTION = 0.9

        /** … und so viel der Folge (ohne übersprungenes Intro) muss gelaufen sein. */
        const val REQUIRED_SHARE = 0.7

        /** Übersprungene Intros senken die nötige Zeit höchstens um so viel. */
        const val MAX_SKIPPED_CREDIT = 5 * 60.0
        private val EARLIER_LIFETIME: Duration = Duration.ofDays(30)

        /**
         * Schon früher gelaufene Sekunden der Folge, die noch zu keinem fertigen Durchgang gehören. Sitzungen
         * älter als 30 Tage zählen nicht mehr.
         */
        fun earlierSeconds(sessions: List<WatchSession>, slug: String, season: Int, episode: Int, now: Instant = Instant.now()): Double {
            val own = sessions.filter {
                it.seriesSlug == slug && it.season == season && it.episode == episode &&
                    Duration.between(it.endedAt, now) < EARLIER_LIFETIME
            }
            val lastCompleted = own.filter { it.completed }.maxOfOrNull { it.endedAt }
            return own.filter { !it.completed && (lastCompleted == null || it.endedAt > lastCompleted) }
                .sumOf { it.watchedSeconds * maxOf(it.playbackRate, 0.0) }
        }
    }
}
