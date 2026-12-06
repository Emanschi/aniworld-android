package io.github.emanschi.aniworldandroid.core.parse

import io.github.emanschi.aniworldandroid.core.Aniworld
import io.github.emanschi.aniworldandroid.core.GenreRef
import io.github.emanschi.aniworldandroid.core.SeriesSummary
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import java.net.URI

/** Genres, Genre-Seiten (mit Seitennummern) und die A–Z-Liste (Gegenstück zu `GenreParser.swift`). */
object GenreParser {
    /** Sprach-Pseudo-Genres, die keine echten Genres sind. */
    val languageSlugs = setOf("ger", "gersub", "gerdub", "eng", "engsub", "engdub")

    /**
     * Ein Genre für einen Link `/genre/<slug>` (absolut oder relativ); null für Sprach-Pseudo-Genres,
     * Seitenlinks (`/genre/<slug>/2` oder `?page=...`) und alles andere.
     */
    fun genreRef(href: String, name: String): GenreRef? {
        val trimmed = href.trim()
        if ("?page=" in trimmed || "&page=" in trimmed) return null
        val parts = Support.path(trimmed).split('/').filter { it.isNotEmpty() }
        if (parts.size != 2 || parts[0] != "genre") return null
        val slug = parts[1]
        if (slug.isEmpty() || slug.lowercase() in languageSlugs) return null
        return GenreRef(slug, name.trim().ifEmpty { slug })
    }

    /** Alle verschiedenen Genres, die die Seite verlinkt, in Seitenreihenfolge, ohne Sprach-Pseudo-Genres. */
    fun parseGenres(html: String): List<GenreRef> {
        val seen = mutableSetOf<String>()
        return Jsoup.parse(html).select("a[href]")
            .mapNotNull { genreRef(it.attr("href"), it.text()) }
            .filter { seen.add(it.slug) }
    }

    /** Höchste Seitennummer der Seitenleiste einer Genre-Seite (1, wenn es keine gibt). */
    fun lastPage(html: String, slug: String): Int {
        var last = 1
        for (a in Jsoup.parse(html).select("a[href]")) {
            val href = a.attr("href")
            val parts = Support.path(href).split('/').filter { it.isNotEmpty() }
            if (parts.size < 2 || parts[0] != "genre" || parts[1] != slug) continue
            val n = when (parts.size) {
                2 -> pageParam(href)
                3 -> parts[2].toIntOrNull()
                else -> null
            }
            if (n != null && n > last) last = n
        }
        return last
    }

    private fun pageParam(href: String): Int? {
        val query = runCatching { URI(href.trim()).rawQuery }.getOrNull() ?: return null
        return query.split('&').firstOrNull { it.substringBefore('=') == "page" }
            ?.substringAfter('=', "")?.toIntOrNull()
    }

    /** Serien einer Genre-Seite: `a.show-card[href=/anime/<slug>]` (alt `.seriesListContainer`). */
    fun parseGenrePage(html: String, baseUrl: String = Aniworld.BASE_URL): List<SeriesSummary> {
        val doc = Jsoup.parse(html)
        val newCards = doc.select("a.show-card[href]")
        val seen = mutableSetOf<String>()
        val out = mutableListOf<SeriesSummary>()
        if (newCards.isNotEmpty()) {
            for (a in newCards) {
                val slug = Support.seriesSlug(a.attr("href")) ?: continue
                if (!seen.add(slug)) continue
                val url = Support.absoluteUrl("/anime/$slug", baseUrl) ?: continue
                val img = a.selectFirst("img")
                val alt = img?.attr("alt")?.trim().orEmpty()
                val title = a.selectFirst("h3")?.text()?.trim().orEmpty().ifEmpty { alt }
                val cover = Support.imageSource(img)?.let { Support.jpgMediaUrl(it, baseUrl) }
                out += SeriesSummary(slug, title.ifEmpty { slug }, url, coverUrl = cover)
            }
            return out
        }
        for (a in doc.select(".seriesListContainer a[href]")) {
            val slug = Support.seriesSlug(Support.path(a.attr("href"))) ?: continue
            if (!seen.add(slug)) continue
            val url = Support.absoluteUrl("/anime/stream/$slug", baseUrl) ?: continue
            val title = a.selectFirst("h3")?.text().orEmpty()
            val genre = a.selectFirst("small")?.text().orEmpty()
            val cover = Support.imageSource(a.selectFirst("img"))?.let { Support.absoluteUrl(it, baseUrl) }
            out += SeriesSummary(slug, title.ifEmpty { slug }, url, description = genre, coverUrl = cover)
        }
        return out
    }

    /** Einfache Listen (`/animes`): `li.series-item > a` (alt `#seriesContainer li a`). */
    fun parseSeriesList(html: String, baseUrl: String = Aniworld.BASE_URL): List<SeriesSummary> {
        val doc = Jsoup.parse(html)
        val newAnchors: List<Element> = doc.select("li.series-item a[href]")
        val isNew = newAnchors.isNotEmpty()
        val anchors: List<Element> = if (isNew) newAnchors else doc.select("#seriesContainer li a[href]")
        val seen = mutableSetOf<String>()
        val out = mutableListOf<SeriesSummary>()
        for (a in anchors) {
            val slug = Support.seriesSlug(a.attr("href")) ?: continue
            if (!seen.add(slug)) continue
            val url = Support.absoluteUrl(if (isNew) "/anime/$slug" else "/anime/stream/$slug", baseUrl) ?: continue
            out += SeriesSummary(slug, a.text().trim().ifEmpty { slug }, url)
        }
        return out
    }
}
