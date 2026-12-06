package io.github.emanschi.aniworldandroid.core.parse

import io.github.emanschi.aniworldandroid.core.Aniworld
import io.github.emanschi.aniworldandroid.core.AniworldException
import io.github.emanschi.aniworldandroid.core.EpisodeRef
import io.github.emanschi.aniworldandroid.core.GenreRef
import io.github.emanschi.aniworldandroid.core.SeasonRef
import io.github.emanschi.aniworldandroid.core.SeriesDetail
import io.github.emanschi.aniworldandroid.core.SeriesSummary
import org.jsoup.Jsoup
import org.jsoup.nodes.Document

/**
 * Serienseite und Staffelseiten (Gegenstück zu `SeriesParser.swift`).
 *
 * Staffeln liegen unter `/anime/<slug>/staffel-<n>` (`staffel-0` sind die Filme, als Staffel 0 geführt).
 * Die Folgen der aktiven Staffel stehen in `#episode-nav` und `tr.episode-row`.
 */
object SeriesParser {
    private val languageTags = setOf("ger", "gersub", "gerdub", "eng", "engsub", "engdub")
    private val ONCLICK = Regex("""window\.location\s*=\s*['"]([^'"]+)['"]""")

    fun seasonPath(slug: String, season: Int): String = "/anime/$slug/staffel-$season"

    /** Staffelnummern aus der Navigation (0 = Filme), Filme zuletzt. */
    fun parseSeasons(html: String, slug: String): List<SeasonRef> = parseSeasons(Jsoup.parse(html), slug)

    private fun parseSeasons(doc: Document, slug: String): List<SeasonRef> {
        val esc = Regex.escape(slug)
        val seasonRe = Regex("""^/anime/(?:stream/)?$esc/staffel-(\d+)/?$""")
        val filmsRe = Regex("""^/anime/(?:stream/)?$esc/filme/?$""")
        val found = mutableSetOf<Int>()
        for (a in doc.select("#season-nav a[data-season-pill]")) {
            a.attr("data-season-pill").toIntOrNull()?.let { found += it }
        }
        for (href in navHrefs(doc)) {
            val m = seasonRe.find(href)
            if (m != null) {
                m.groupValues[1].toIntOrNull()?.let { found += it }
            } else if (filmsRe.containsMatchIn(href)) {
                found += 0
            }
        }
        val numbered = found.filter { it > 0 }.sorted()
        return (numbered + if (0 in found) listOf(0) else emptyList()).map(::SeasonRef)
    }

    /** Folgen von `season` aus Navigation und Folgentabelle der Staffelseite, ohne Duplikate, sortiert. */
    fun parseEpisodes(html: String, slug: String, season: Int, baseUrl: String = Aniworld.BASE_URL): List<EpisodeRef> {
        val doc = Jsoup.parse(html)
        val esc = Regex.escape(slug)
        val pattern = if (season == 0) {
            Regex("""^/anime/(?:stream/)?$esc/(?:staffel-0/episode-|filme/film-)(\d+)/?$""")
        } else {
            Regex("""^/anime/(?:stream/)?$esc/staffel-$season/episode-(\d+)/?$""")
        }
        val titles = episodeTitles(doc)
        val upcoming = upcomingEpisodes(doc)
        val seen = mutableSetOf<Int>()
        val out = mutableListOf<EpisodeRef>()
        for (href in navHrefs(doc)) {
            val number = pattern.find(href)?.groupValues?.get(1)?.toIntOrNull() ?: continue
            if (!seen.add(number)) continue
            val url = Support.absoluteUrl(href, baseUrl) ?: continue
            val note = upcoming[href]
            out += EpisodeRef(
                seriesSlug = slug,
                season = season,
                number = number,
                title = titles[href].orEmpty(),
                url = url,
                isUpcoming = note != null,
                releaseNote = note?.ifEmpty { null },
            )
        }
        return out.sortedBy { it.number }
    }

    /** Ganze Serienseite: Titel, Beschreibung, Cover, Hintergrund, Genres, Jahre, Staffeln, FSK. */
    fun parseDetail(html: String, slug: String, baseUrl: String = Aniworld.BASE_URL): SeriesDetail {
        val doc = Jsoup.parse(html)
        val title = doc.selectFirst("h1.series-hero__title, div.series-title h1 span, h1[itemprop=name]")?.text()
        if (title.isNullOrEmpty()) throw AniworldException.Parsing("Serienseite ohne Titel")

        var description = ""
        val descBody = doc.selectFirst(".series-details [data-desc-body]")
        if (descBody != null) {
            description = descBody.text()
        } else {
            doc.selectFirst("p.seri_des")?.let { p -> description = p.attr("data-full-description").ifEmpty { p.text() } }
        }
        description = Support.cleanHtmlText(description)

        val cover = Support.imageSource(doc.selectFirst(".series-hero__poster img, .seriesCoverBox img"))
            ?.let { Support.jpgMediaUrl(it, baseUrl) }

        val backdropImg = doc.selectFirst(".backdrop-picture img")?.let(Support::imageSource)
        val backdrop = if (backdropImg != null) {
            Support.jpgMediaUrl(backdropImg, baseUrl)
        } else {
            doc.selectFirst(".backdrop")?.attr("style")
                ?.let { Support.match("""url\(['"]?([^'")]+)['"]?\)""", it) }
                ?.let { Support.absoluteUrl(it[1], baseUrl) }
        }

        val genres = mutableListOf<String>()
        val genreRefs = mutableListOf<GenreRef>()
        val genreAnchors = doc.select(
            """.series-hero__genres a[href^="/genre/"], .series-hero__meta-genres a[href^="/genre/"], """ +
                ".genres a.genreButton, .genres a[itemprop=genre]",
        )
        for (a in genreAnchors) {
            val g = a.text().trim()
            if (g.isEmpty() || g.lowercase() in languageTags) continue
            if (g !in genres) genres += g
            val ref = GenreParser.genreRef(a.attr("href"), g)
            if (ref != null && genreRefs.none { it.slug == ref.slug }) genreRefs += ref
        }

        val ageRating = ageRating(doc)
        val (startYear, endYear) = years(doc)

        val url = checkNotNull(Support.absoluteUrl("/anime/$slug", baseUrl))
        val summary = SeriesSummary(slug, title, url, description = description, coverUrl = cover)
        return SeriesDetail(
            summary = summary,
            description = description,
            coverUrl = cover,
            backdropUrl = backdrop,
            genres = genres,
            startYear = startYear,
            endYear = endYear,
            seasons = parseSeasons(doc, slug),
            ageRating = ageRating,
            genreRefs = genreRefs,
        )
    }

    private fun ageRating(doc: Document): Int? {
        doc.selectFirst(".series-hero__meta")?.let { meta ->
            Support.match("""\bFSK\s*(\d+)\b""", meta.text(), ignoreCase = true)?.let { return it[1].toIntOrNull() }
        }
        doc.selectFirst("[data-fsk]")?.attr("data-fsk")?.trim()?.toIntOrNull()?.let { return it }
        return doc.selectFirst(".fsk span")?.text()?.let { Support.match("""(\d+)""", it) }?.get(1)?.toIntOrNull()
    }

    private fun years(doc: Document): Pair<Int?, Int?> {
        val yearLinks = doc.select(""".series-hero__meta a[href^="/jahr/"]""")
        if (yearLinks.isNotEmpty()) {
            val years = yearLinks.mapNotNull { a -> Support.match("""(\d{4})""", a.text())?.get(1)?.toIntOrNull() }
            return years.firstOrNull() to years.getOrNull(1)
        }
        fun year(prop: String): Int? =
            doc.selectFirst("[itemprop=$prop]")?.text()?.let { Support.match("""(\d{4})""", it) }?.get(1)?.toIntOrNull()
        return year("startDate") to year("endDate")
    }

    private fun navHrefs(doc: Document): List<String> {
        val paths = mutableListOf<String>()
        for (a in doc.select("#season-nav a[href], #episode-nav a[href], div#stream a[href]")) {
            paths += Support.path(a.attr("href"))
        }
        for (row in doc.select("tr.episode-row[onclick]")) {
            onclickPath(row.attr("onclick"))?.let { paths += it }
        }
        return paths
    }

    private fun onclickPath(onclick: String): String? =
        ONCLICK.find(onclick)?.groupValues?.get(1)?.let(Support::path)

    /**
     * Pfad → Erscheinungstext ("" wenn unbekannt) der Folgen, die die Seite als `upcoming` führt
     * (angekündigt, noch keine Hoster): `#episode-nav a.upcoming` und `tr.episode-row.upcoming`.
     */
    private fun upcomingEpisodes(doc: Document): Map<String, String> {
        val out = mutableMapOf<String, String>()
        for (a in doc.select("#episode-nav a.upcoming[href]")) out[Support.path(a.attr("href"))] = ""
        for (row in doc.select("tr.episode-row.upcoming[onclick]")) {
            val path = onclickPath(row.attr("onclick")) ?: continue
            out[path] = row.selectFirst(".badge-release")?.text().orEmpty().replace(' ', ' ').trim()
        }
        return out
    }

    /**
     * Pfad → Anzeigetitel aus `tr.episode-row` (oder alt `td.seasonEpisodeTitle`);
     * bevorzugt den deutschen Titel, sonst den Original-/englischen.
     */
    private fun episodeTitles(doc: Document): Map<String, String> {
        val out = mutableMapOf<String, String>()
        for (row in doc.select("tr.episode-row[onclick]")) {
            val path = onclickPath(row.attr("onclick")) ?: continue
            val ger = row.selectFirst("strong.episode-title-ger")?.text()?.trim().orEmpty()
            val eng = row.selectFirst("span.episode-title-eng")?.text()?.trim().orEmpty()
            val title = ger.ifEmpty { eng }
            if (title.isNotEmpty()) out[path] = title
        }
        for (a in doc.select("td.seasonEpisodeTitle a[href]")) {
            val path = Support.path(a.attr("href"))
            if (path in out) continue
            val strong = a.selectFirst("strong")?.text().orEmpty()
            val span = a.selectFirst("span")?.text().orEmpty()
            val title = strong.ifEmpty { span }
            if (title.isNotEmpty()) out[path] = title
        }
        return out
    }
}
