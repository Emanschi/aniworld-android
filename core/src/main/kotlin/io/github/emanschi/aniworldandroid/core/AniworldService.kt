package io.github.emanschi.aniworldandroid.core

/**
 * Alles, was die App von aniworld.to braucht (Gegenstück zu `AniworldService.swift`).
 * Die echte Umsetzung folgt mit dem HTTP-Client; die App bekommt zusätzlich eine Attrappe für Vorschauen.
 */
interface AniworldService {
    /** `POST /ajax/search`: nur Serien, ohne Duplikate, Titeltreffer zuerst. */
    suspend fun search(query: String): List<SeriesSummary>

    /** Serienseite: Beschreibung, Cover, Genres, Jahre, Staffeln (0 = Filme). */
    suspend fun seriesDetail(slug: String): SeriesDetail

    /** Folgen einer Staffel (bzw. Filme bei Staffel 0), nach Nummer sortiert. */
    suspend fun episodes(slug: String, season: Int): List<EpisodeRef>

    /** Hoster-Einträge einer Folgenseite mit ihren Sprachen. */
    suspend fun hosters(episode: EpisodeRef): List<HosterLink>

    /** Sprachen, die `hosters` anbieten, sortiert nach `preferences.languagePriority`. */
    fun availableLanguages(hosters: List<HosterLink>, preferences: StreamPreferences): List<StreamLanguage>

    /**
     * Probiert Hoster (erst Sprach-, dann Hoster-Priorität; nur `language`, falls gesetzt), bis einer
     * extrahiert und, wenn `verify`, die Segment-Prüfung besteht. Sonst [AniworldException.NoPlayableStream].
     * `excluding` überspringt bereits probierte Hoster (Ausweichen im Player).
     */
    suspend fun resolveStream(
        hosters: List<HosterLink>,
        language: StreamLanguage? = null,
        preferences: StreamPreferences = StreamPreferences.Default,
        verify: Boolean = true,
        excluding: Set<String> = emptySet(),
    ): ResolvedStream

    /**
     * Löst die bereits geprüfte Ziel-Adresse eines Hosters (z. B. nach einer Browser-Prüfung auf
     * `/r?t=...`) direkt über dessen Extraktor auf.
     */
    suspend fun resolveVerifiedRedirect(
        url: String,
        hoster: String,
        language: StreamLanguage?,
        verify: Boolean,
    ): ResolvedStream = throw AniworldException.NoPlayableStream()

    /** Zeilen der Startseite. Kann leer sein. */
    suspend fun homeSections(): List<HomeSection>

    /** Intro-, Outro- und Rückblick-Zeiten einer Folge (leer, wenn keine vorliegen). */
    suspend fun skipTimes(seriesTitle: String, seriesSlug: String, season: Int, episode: Int): List<SkipTime> =
        emptyList()

    /** Genres der Seite (ohne Sprach-Pseudo-Genres). Kann leer sein. */
    suspend fun genres(): List<GenreRef> = emptyList()

    /** Alle Serien eines Genres (`GenreRef.slug`); folgt der Seitennummerierung. */
    suspend fun seriesInGenre(slug: String): List<SeriesSummary> = emptyList()

    /**
     * Wie [seriesInGenre], meldet aber die bisher geladene Liste (wachsend, in Seitenreihenfolge),
     * während Seiten ankommen, damit die UI sofort etwas zeigt. Gibt auch die fertige Liste zurück.
     */
    suspend fun seriesInGenre(slug: String, progress: suspend (List<SeriesSummary>) -> Unit): List<SeriesSummary> {
        val all = seriesInGenre(slug)
        progress(all)
        return all
    }

    /** Die komplette A–Z-Liste. */
    suspend fun allSeries(): List<SeriesSummary> = emptyList()

    /** Kommende Folgen nach Tagen (Anime-Kalender). */
    suspend fun releaseCalendar(): List<CalendarDay> = emptyList()
}
