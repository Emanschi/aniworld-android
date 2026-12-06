package io.github.emanschi.aniworldandroid.core.stats

import io.github.emanschi.aniworldandroid.core.SeriesSummary
import io.github.emanschi.aniworldandroid.core.StreamLanguage
import java.time.Duration
import java.time.Instant
import java.util.UUID

/** Ein zusammenhängendes Stück Schauen einer Folge, die Rohdaten der Statistik (Gegenstück zu `WatchSession.swift`). */
data class WatchSession(
    val id: String = UUID.randomUUID().toString(),
    val seriesSlug: String,
    val seriesTitle: String,
    val coverUrl: String? = null,
    /** 0 = Filme. */
    val season: Int,
    val episode: Int,
    val language: StreamLanguage? = null,
    val hoster: String = "",
    val startedAt: Instant,
    val endedAt: Instant,
    /** Echte Zeit, in der das Video lief (nicht die Medienstrecke bei höherer Geschwindigkeit). */
    val watchedSeconds: Double,
    /** Durchschnittliche Geschwindigkeit beim Abspielen (1.0 = normal). */
    val playbackRate: Double = 1.0,
    val episodeDuration: Double = 0.0,
    /** Die Folge hat mindestens 90 % erreicht (oder lief bis zum Ende). */
    val completed: Boolean = false,
    /** Mediensekunden, die per Intro-/Outro-/Rückblick-Sprung übersprungen wurden. */
    val skippedSeconds: Double = 0.0,
    /** Von einem Download abgespielt. */
    val wasOffline: Boolean = false,
    val deviceId: String = "",
    /** Über WLAN/Ethernet geladene Bytes beim Streamen (null = nicht gemessen, alte Daten). */
    val bytesWifi: Long? = null,
    /** Über mobile Daten (oder eine andere getaktete Verbindung) geladene Bytes. */
    val bytesCellular: Long? = null,
) {
    /** Kennzeichnet die Folge unabhängig von der Sitzung („slug-s1e3“). */
    val episodeKey: String get() = "$seriesSlug-s${season}e$episode"

    /** Gemessenes Datenvolumen dieser Sitzung (0, wenn nichts gemessen wurde). */
    val totalBytes: Long get() = (bytesWifi ?: 0) + (bytesCellular ?: 0)

    companion object {
        /** Wie das tolerante Decoding unter iOS: alte Cover-Links des früheren Seitendesigns fallen weg. */
        internal fun sanitizedCover(url: String?): String? = url?.takeUnless { SeriesSummary.isLegacyCover(it) }
    }
}

/**
 * Datenvolumen der Downloads eines Tages auf einem Gerät (Downloads sind keine Sitzungen).
 * Die Zähler wachsen nur, deshalb gewinnt beim Zusammenführen der Eintrag mit der größeren Summe.
 */
data class DataUsageEntry(
    /** „<deviceID>-dl-<Tag>“; ein Eintrag pro Gerät und Tag. */
    val id: String,
    /** Beginn des Tages, an dem die Bytes geladen wurden. */
    val day: Instant,
    val wifiBytes: Long = 0,
    val cellularBytes: Long = 0,
    val deviceId: String = "",
    /** Letzte Änderung; zählt für das Zurücksetzen und die Aufbewahrungsfrist. */
    val updatedAt: Instant,
) {
    val totalBytes: Long get() = wifiBytes + cellularBytes
}

/** Genres und FSK einer Serie, gemerkt für die Lieblings-Genres der Statistik. */
data class SeriesMeta(val genres: List<String>, val ageRating: Int?, val updatedAt: Instant)

/** Der synchronisierbare Teil der Statistik. */
data class StatsState(
    val sessions: List<WatchSession> = emptyList(),
    /** slug → Genres / FSK. */
    val seriesMeta: Map<String, SeriesMeta> = emptyMap(),
    /** Zeitpunkt des letzten „Statistik zurücksetzen“; Sitzungen, die bis dahin endeten, fallen weg. */
    val resetAt: Instant? = null,
    /** Download-Datenvolumen pro Gerät und Tag. */
    val dataUsage: List<DataUsageEntry> = emptyList(),
    /**
     * Gesetzt, wenn dieses Gerät seine Statistik gegen ein neueres Zurücksetzen behalten hat („Dieses Gerät
     * behalten“). Sitzungen eines Stands, dessen `restoredAt` neuer als das zusammengeführte `resetAt` ist,
     * überleben dieses Zurücksetzen.
     */
    val restoredAt: Instant? = null,
)

/**
 * Reines Zusammenführen der Statistik mehrerer Geräte (Gegenstück zu `StatsMerge` unter iOS).
 *
 * - Sitzungen: Vereinigung nach `id`; bei gleicher id gewinnt das spätere `endedAt` (dann mehr geschaute
 *   Zeit, dann ein fester Gleichstand-Brecher), sodass das Ergebnis nicht von der Reihenfolge abhängt;
 * - `resetAt`: das neueste Zurücksetzen gewinnt, alle Sitzungen, die bis dahin endeten, fallen weg,
 *   außer die eines Stands, dessen `restoredAt` neuer ist;
 * - Sitzungen älter als [RETENTION] fallen weg;
 * - Serien-Infos: pro slug gewinnt das neuere `updatedAt`;
 * - Datenvolumen: Vereinigung nach `id`, der Eintrag mit der größeren Summe gewinnt.
 */
object StatsMerge {
    val RETENTION: Duration = Duration.ofDays(730)

    fun merge(states: List<StatsState>, now: Instant = Instant.now()): StatsState {
        val reset = states.mapNotNull { it.resetAt }.maxOrNull()
        val retentionFloor = now.minus(RETENTION)
        val resetFloor = if (reset != null && reset > retentionFloor) reset else retentionFloor
        fun survivesReset(state: StatsState): Boolean {
            val restored = state.restoredAt ?: return false
            return reset != null && restored > reset
        }

        val best = mutableMapOf<String, WatchSession>()
        for (state in states) {
            val floor = if (survivesReset(state)) retentionFloor else resetFloor
            for (session in state.sessions) {
                if (session.endedAt <= floor) continue
                val current = best[session.id]
                if (current == null || isBetter(session, current)) best[session.id] = session
            }
        }
        val sessions = best.values.sortedWith(compareBy<WatchSession> { it.startedAt }.thenBy { it.id })

        val meta = mutableMapOf<String, SeriesMeta>()
        for (state in states) {
            // Ein Zurücksetzen vergisst auch Genre-Infos von davor.
            val keepsAll = survivesReset(state)
            for ((slug, value) in state.seriesMeta) {
                if (!keepsAll && reset != null && value.updatedAt <= reset) continue
                val current = meta[slug]
                if (current == null) {
                    meta[slug] = value
                } else {
                    val newer = value.updatedAt > current.updatedAt
                    val tie = value.updatedAt == current.updatedAt &&
                        value.genres.joinToString(",") > current.genres.joinToString(",")
                    if (newer || tie) meta[slug] = value
                }
            }
        }

        val usage = mutableMapOf<String, DataUsageEntry>()
        for (state in states) {
            val floor = if (survivesReset(state)) retentionFloor else resetFloor
            for (entry in state.dataUsage) {
                if (entry.updatedAt <= floor) continue
                val current = usage[entry.id]
                if (current == null || isBetter(entry, current)) usage[entry.id] = entry
            }
        }
        val dataUsage = usage.values.sortedWith(compareBy<DataUsageEntry> { it.day }.thenBy { it.id })
        val restored = states.filter(::survivesReset).mapNotNull { it.restoredAt }.maxOrNull()
        return StatsState(sessions, meta, reset, dataUsage, restored)
    }

    private fun isBetter(a: DataUsageEntry, b: DataUsageEntry): Boolean = when {
        a.totalBytes != b.totalBytes -> a.totalBytes > b.totalBytes
        a.updatedAt != b.updatedAt -> a.updatedAt > b.updatedAt
        a.wifiBytes != b.wifiBytes -> a.wifiBytes > b.wifiBytes
        else -> a.deviceId > b.deviceId
    }

    private fun isBetter(a: WatchSession, b: WatchSession): Boolean = when {
        a.endedAt != b.endedAt -> a.endedAt > b.endedAt
        a.watchedSeconds != b.watchedSeconds -> a.watchedSeconds > b.watchedSeconds
        a.skippedSeconds != b.skippedSeconds -> a.skippedSeconds > b.skippedSeconds
        a.completed != b.completed -> a.completed
        a.totalBytes != b.totalBytes -> a.totalBytes > b.totalBytes
        else -> a.deviceId > b.deviceId
    }
}
