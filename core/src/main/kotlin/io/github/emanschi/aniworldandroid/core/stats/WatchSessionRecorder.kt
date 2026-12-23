package io.github.emanschi.aniworldandroid.core.stats

import io.github.emanschi.aniworldandroid.core.EpisodeRef
import io.github.emanschi.aniworldandroid.core.SeriesSummary
import io.github.emanschi.aniworldandroid.core.StreamLanguage
import java.time.Duration
import java.time.Instant
import java.util.UUID

/**
 * Macht aus den Ticks des Players [WatchSession]s (Gegenstück zu `WatchSessionRecorder` unter iOS).
 *
 * - Gezählt werden echte Sekunden, in denen das Video lief; Springen und Spulen zählen nicht.
 * - Eine Sitzung beginnt beim ersten Tick echter Wiedergabe und endet beim Folgenwechsel, beim Schließen,
 *   wenn die App in den Hintergrund geht, beim Neuladen (Hoster/Sprache) oder nach über 10 Minuten Pause.
 * - Sitzungen unter 30 Sekunden werden verworfen.
 * - Eine Folge gilt erst als ganz geschaut, wenn der größte Teil wirklich lief ([EpisodeWatchProgress]).
 *
 * @param record speichert eine Sitzung (gleiche id ersetzt); `final` = false bei Zwischenständen.
 * @param sessions bisherige Sitzungen, damit auch gestern angefangene Folgen zählen.
 * @param streak aktueller Streak, um eine Verlängerung zu erkennen.
 */
class WatchSessionRecorder(
    private val deviceId: String,
    private val record: (session: WatchSession, final: Boolean) -> Unit,
    private val streak: () -> WatchStreak,
    private val sessions: () -> List<WatchSession> = { emptyList() },
) {
    data class Context(
        val series: SeriesSummary,
        val episode: EpisodeRef,
        val language: StreamLanguage?,
        val hoster: String,
        val offline: Boolean,
    )

    private data class Open(
        val id: String = UUID.randomUUID().toString(),
        val startedAt: Instant,
        var lastPlayingAt: Instant,
        var watchedSeconds: Double = 0.0,
        var rateSeconds: Double = 0.0,
        var skippedSeconds: Double = 0.0,
        var checkpointedSeconds: Double = 0.0,
        var bytesWifi: Long = 0,
        var bytesCellular: Long = 0,
    )

    private var context: Context? = null
    private var open: Open? = null
    private var lastTickAt: Instant? = null
    private var duration = 0.0
    private var progress = EpisodeWatchProgress()
    private var completionStored = false

    /** Geladen, solange noch keine Sitzung offen war (Anfangspuffer); gehört zur nächsten. */
    private var pendingWifi = 0L
    private var pendingCellular = 0L

    /** Wird aufgerufen, wenn diese Folge heute zum Streak-Tag gemacht hat; mit der neuen Streak-Länge. */
    var onStreakExtended: ((Int) -> Unit)? = null

    /** Ein neues Video wurde geladen. Beendet eine laufende Sitzung. */
    fun prepare(context: Context) {
        val sameEpisode = this.context?.episode?.id == context.episode.id
        finish()
        if (!sameEpisode) {
            val e = context.episode
            progress = EpisodeWatchProgress(
                EpisodeWatchProgress.earlierSeconds(sessions(), context.series.slug, e.season, e.number),
            )
            completionStored = false
        }
        this.context = context
        lastTickAt = null
        duration = 0.0
    }

    /** Die Folge wird verlassen: Sitzung beenden und Folge vergessen. */
    fun clear() {
        finish()
        context = null
        progress = EpisodeWatchProgress()
        completionStored = false
        pendingWifi = 0
        pendingCellular = 0
    }

    /**
     * @param remote der Fernseher spielt; sein Stand kommt seltener, längere Lücken sind also in Ordnung, wenn die
     * Position mit der Uhr weitergelaufen ist.
     */
    fun tick(now: Instant, position: Double, duration: Double, isPlaying: Boolean, rate: Double, remote: Boolean = false) {
        if (context == null) return
        if (duration > 0) this.duration = duration
        val delta = lastTickAt?.let { Duration.between(it, now).toMillis() / 1000.0 } ?: 0.0
        progress.tick(
            position, duration,
            elapsed = if (remote || delta <= MAX_TICK_GAP) delta else 0.0,
            rate = rate, isPlaying = isPlaying, tolerance = if (remote) 3.0 else 1.0,
        )
        lastTickAt = now
        if (!isPlaying) return
        open?.let { o ->
            if (Duration.between(o.lastPlayingAt, now).seconds > MAX_PAUSE_SECONDS) finish(o.lastPlayingAt)
        }
        val o = open ?: Open(startedAt = now, lastPlayingAt = now, bytesWifi = pendingWifi, bytesCellular = pendingCellular).also {
            open = it
            pendingWifi = 0
            pendingCellular = 0
        }
        if (delta > 0 && delta <= MAX_TICK_GAP) {
            o.watchedSeconds += delta
            o.rateSeconds += delta * maxOf(rate, 0.0)
        }
        o.lastPlayingAt = now
        storeCompletionIfNeeded()
        checkpointIfNeeded()
    }

    /** Beim Streamen geladene Bytes seit dem letzten Aufruf. */
    fun addBytes(bytes: Long, cellular: Boolean) {
        if (bytes <= 0 || context == null) return
        val o = open
        when {
            o != null -> if (cellular) o.bytesCellular += bytes else o.bytesWifi += bytes
            cellular -> pendingCellular += bytes
            else -> pendingWifi += bytes
        }
    }

    /** Durch einen Sprung (Intro/Outro) übersprungene Sekunden. */
    fun noteSkipped(seconds: Double) {
        if (seconds <= 0 || seconds >= 3600) return
        progress.noteSkipped(seconds)
        open?.let { it.skippedSeconds += seconds }
    }

    /** Das Video lief bis zum Ende. */
    fun markEnded() {
        progress.markEnded()
        storeCompletionIfNeeded()
    }

    /** Beendet die laufende Sitzung und speichert sie. */
    fun finish(endedAt: Instant? = null) {
        val o = open
        open = null
        lastTickAt = null
        if (o != null) makeSession(o, endedAt ?: o.lastPlayingAt)?.let { record(it, true) }
    }

    private fun checkpointIfNeeded() {
        val o = open ?: return
        if (o.watchedSeconds - o.checkpointedSeconds < CHECKPOINT_SECONDS) return
        val session = makeSession(o, o.lastPlayingAt) ?: return
        o.checkpointedSeconds = o.watchedSeconds
        record(session, false)
    }

    /** Sobald die Folge als ganz geschaut gilt, wird gespeichert, damit der Streak sofort zählt. */
    private fun storeCompletionIfNeeded() {
        if (completionStored || !progress.isCompleted) return
        val o = open ?: return
        if (o.watchedSeconds < MIN_SECONDS) return
        completionStored = true
        val wasDone = streak().todayDone
        finish()
        val after = streak()
        if (!wasDone && after.todayDone) onStreakExtended?.invoke(after.current)
    }

    private fun makeSession(o: Open, end: Instant): WatchSession? {
        val c = context ?: return null
        if (o.watchedSeconds < MIN_SECONDS) return null
        return WatchSession(
            id = o.id,
            seriesSlug = c.series.slug,
            seriesTitle = c.series.title,
            coverUrl = c.series.coverUrl,
            season = c.episode.season,
            episode = c.episode.number,
            language = c.language,
            hoster = c.hoster,
            startedAt = o.startedAt,
            endedAt = if (end < o.startedAt) o.startedAt else end,
            watchedSeconds = o.watchedSeconds,
            playbackRate = if (o.watchedSeconds > 0) o.rateSeconds / o.watchedSeconds else 1.0,
            episodeDuration = duration,
            completed = progress.isCompleted,
            skippedSeconds = o.skippedSeconds,
            wasOffline = c.offline,
            deviceId = deviceId,
            bytesWifi = if (c.offline) null else o.bytesWifi,
            bytesCellular = if (c.offline) null else o.bytesCellular,
        )
    }

    companion object {
        const val MAX_PAUSE_SECONDS = 10 * 60L
        const val MIN_SECONDS = 30.0
        private const val MAX_TICK_GAP = 2.0
        private const val CHECKPOINT_SECONDS = 60.0
    }
}
