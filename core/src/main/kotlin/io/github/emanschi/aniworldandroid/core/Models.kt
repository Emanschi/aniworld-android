package io.github.emanschi.aniworldandroid.core

import java.net.URI
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.Locale

// Gemeinsamer Vertrag zwischen Kern und App (Gegenstück zu `Models.swift` im iOS-Repo).
// Felder nur mit Standardwert ergänzen; bestehende nicht umbenennen oder entfernen.
// Adressen sind Strings (absolute URLs), damit sich die Modelle einfach speichern lassen.

/** Ton-/Untertitel-Variante auf aniworld.to. */
enum class StreamLanguage(val key: String, val displayName: String, val shortName: String) {
    GermanDub("ger-dub", "Deutsch", "GerDub"),
    GermanSub("ger-sub", "Deutsch (Untertitel)", "GerSub"),
    EnglishSub("eng-sub", "Englisch (Untertitel)", "EngSub");

    companion object {
        fun fromKey(key: String): StreamLanguage? = entries.firstOrNull { it.key == key }
    }
}

/** Eine Serie, wie sie in Suche, Listen und Bibliothek erscheint. */
data class SeriesSummary(
    val slug: String,
    val title: String,
    val url: String,
    val description: String = "",
    val coverUrl: String? = null,
) {
    val id: String get() = slug

    /** Gleiche Serie ohne Cover-Link aus dem alten Seitendesign (Ansichten holen dann das aktuelle Cover). */
    fun withoutLegacyCover(): SeriesSummary = if (isLegacyCover(coverUrl)) copy(coverUrl = null) else this

    companion object {
        /** Cover-Links des alten aniworld.to-Designs (`/public/img/cover/...`) liefern seit dem Redesign 404. */
        fun isLegacyCover(url: String?): Boolean {
            if (url == null) return false
            val path = runCatching { URI(url).path }.getOrNull() ?: return false
            return path.startsWith("/public/img/")
        }
    }
}

/** Ein Staffel-Eintrag. `number == 0` ist der Filme-Bereich. */
data class SeasonRef(val number: Int) {
    val id: Int get() = number
    val isFilms: Boolean get() = number == 0
    val title: String get() = if (isFilms) "Filme" else "Staffel $number"
}

/** Ein Genre der Seite (`/genre/<slug>`). */
data class GenreRef(val slug: String, val name: String) {
    val id: String get() = slug
}

/** Vollständige Daten einer Serienseite. */
data class SeriesDetail(
    val summary: SeriesSummary,
    val description: String,
    val coverUrl: String?,
    val backdropUrl: String? = null,
    val genres: List<String> = emptyList(),
    val startYear: Int? = null,
    val endYear: Int? = null,
    val seasons: List<SeasonRef>,
    /** FSK-Freigabe in Jahren (0, 6, 12, 16, 18), null wenn die Seite keine zeigt. */
    val ageRating: Int? = null,
    /** Genres mit ihren Slugs (Sprach-Pseudo-Genres ausgenommen). */
    val genreRefs: List<GenreRef> = emptyList(),
)

/** Eine Variante eines Kalender-Eintrags, z. B. „S01E05“ mit deutschen Untertiteln um 17:10. */
data class CalendarRelease(
    /** „S01E05“ (kann leer sein). */
    val code: String,
    /** null, wenn die Flagge nicht erkannt wurde. */
    val language: StreamLanguage?,
    /** „17:10“ (kann leer sein). */
    val time: String,
)

/** Ein Eintrag im Anime-Kalender (eine Serie an einem Tag, alle Sprachen). */
data class CalendarEntry(
    val id: String,
    val series: SeriesSummary,
    /** Kurze Info-Zeile, z. B. „S02E05 · 18:00“ (kann leer sein). */
    val info: String,
    /** Veröffentlichungen dieser Serie an dem Tag, eine pro Sprache (Dub zuerst, dann Subs). */
    val releases: List<CalendarRelease> = emptyList(),
)

/** Ein Tag im Anime-Kalender. */
data class CalendarDay(
    /** Rohe Überschrift der Seite, z. B. „Donnerstag, 05.11.2026 (heute)“. */
    val title: String,
    val entries: List<CalendarEntry>,
    /** Aus `title` gelesener Tag, null wenn nicht lesbar. */
    val date: LocalDate? = null,
) {
    val id: String get() = title

    /** „Heute“, „Morgen“, „Gestern“ oder „Freitag, 06.11.“; sonst die rohe Überschrift. */
    fun displayTitle(today: LocalDate = LocalDate.now()): String {
        val date = date ?: return title
        return when (ChronoUnit.DAYS.between(today, date)) {
            0L -> "Heute"
            1L -> "Morgen"
            -1L -> "Gestern"
            else -> WEEKDAYS[date.dayOfWeek.value - 1] +
                String.format(Locale.ROOT, ", %02d.%02d.", date.dayOfMonth, date.monthValue)
        }
    }

    private companion object {
        /** Montag zuerst, passend zu `DayOfWeek.value` (1 = Montag). */
        val WEEKDAYS = listOf("Montag", "Dienstag", "Mittwoch", "Donnerstag", "Freitag", "Samstag", "Sonntag")
    }
}

/**
 * Eine abspielbare Folge oder ein Film.
 *
 * Gleichheit und Hash ignorieren den Erscheinungsstatus (`isUpcoming`, `releaseNote`), damit eine
 * gespeicherte Folge nach ihrer Veröffentlichung weiterhin zur selben Folge passt.
 */
data class EpisodeRef(
    val seriesSlug: String,
    val season: Int,
    val number: Int,
    val title: String = "",
    val url: String,
    /** Angekündigt, aber noch nicht erschienen (`upcoming` auf der Seite): „Demnächst“, nicht abspielbar. */
    val isUpcoming: Boolean = false,
    /** Erscheinungstext einer kommenden Folge wie auf der Seite, z. B. „Freitag, 11.12.2026 ~13:10 Uhr“. */
    val releaseNote: String? = null,
) {
    val id: String get() = "$seriesSlug-s${season}e$number"

    /** „S01E03“ oder „Film 2“. */
    val code: String
        get() = if (season == 0) "Film $number" else String.format(Locale.ROOT, "S%02dE%02d", season, number)

    override fun equals(other: Any?): Boolean =
        other is EpisodeRef && seriesSlug == other.seriesSlug && season == other.season &&
            number == other.number && title == other.title && url == other.url

    override fun hashCode(): Int {
        var h = seriesSlug.hashCode()
        h = 31 * h + season
        h = 31 * h + number
        h = 31 * h + title.hashCode()
        h = 31 * h + url.hashCode()
        return h
    }
}

/** Ein Hoster-Eintrag auf einer Folgenseite. */
data class HosterLink(
    val name: String,
    /** null, wenn der Sprach-Schlüssel der Seite nicht zugeordnet werden konnte. */
    val language: StreamLanguage?,
    val languageKey: Int,
    val redirectUrl: String,
)

/**
 * Der fertige Stream für den Player. `headers` müssen bei jeder Anfrage mitgeschickt werden
 * (Master-Playlist, Varianten und Segmente), die CDNs prüfen Referer/User-Agent.
 */
data class ResolvedStream(
    val url: String,
    val headers: Map<String, String>,
    val hoster: String,
    val language: StreamLanguage?,
)

/** Nutzer-Einstellungen, die die Stream-Auswahl beeinflussen. */
data class StreamPreferences(
    val languagePriority: List<StreamLanguage>,
    val hosterPriority: List<String>,
) {
    companion object {
        val Default = StreamPreferences(
            languagePriority = listOf(StreamLanguage.GermanDub, StreamLanguage.GermanSub, StreamLanguage.EnglishSub),
            hosterPriority = listOf("VOE", "Vidmoly"),
        )
    }
}

/** Eine Zeile mit Serien für die Startseite (z. B. „Neue Episoden“, „Beliebt“). */
data class HomeSection(val title: String, val items: List<SeriesSummary>) {
    val id: String get() = title
}

/** Fehler des Kerns (Gegenstück zu `AniworldError`). */
sealed class AniworldException(message: String) : Exception(message) {
    class CloudflareChallenge(val url: String) : AniworldException("Cloudflare-Prüfung: $url")
    class Http(val status: Int, val url: String) : AniworldException("HTTP $status: $url")
    class Parsing(val detail: String) : AniworldException("Parser: $detail")
    class NoPlayableStream : AniworldException("Kein abspielbarer Stream gefunden")
    class Cancelled : AniworldException("Abgebrochen")
}

/** Art eines Abschnitts zum Überspringen. */
enum class SkipType(val key: String, val displayName: String, val buttonTitle: String) {
    Op("op", "Intro", "Intro überspringen"),
    Ed("ed", "Outro", "Outro überspringen"),
    MixedOp("mixed-op", "Intro", "Intro überspringen"),
    MixedEd("mixed-ed", "Outro", "Outro überspringen"),
    Recap("recap", "Rückblick", "Rückblick überspringen");

    val isOpening: Boolean get() = this == Op || this == MixedOp
    val isEnding: Boolean get() = this == Ed || this == MixedEd
    val isRecap: Boolean get() = this == Recap

    companion object {
        fun fromKey(key: String): SkipType? = entries.firstOrNull { it.key == key }
    }
}

/** Zeitabschnitt in Sekunden für Intro, Outro oder Rückblick. */
data class SkipInterval(val startTime: Double, val endTime: Double) {
    val duration: Double get() = maxOf(0.0, endTime - startTime)
}

/** Ein Abschnitt zum Überspringen in einer Folge. */
data class SkipTime(
    val skipId: String,
    val skipType: SkipType,
    val interval: SkipInterval,
    val episodeLength: Double = 0.0,
) {
    val id: String get() = skipId
}
