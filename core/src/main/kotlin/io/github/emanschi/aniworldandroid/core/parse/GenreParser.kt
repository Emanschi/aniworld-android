package io.github.emanschi.aniworldandroid.core.parse

import io.github.emanschi.aniworldandroid.core.GenreRef

/**
 * Genres der Seite (Gegenstück zu `GenreParser.swift`). Bisher nur [genreRef] für die Serienseite;
 * Genre-Listen, Genre-Seiten mit Paging und A–Z folgen mit TODO 1.7.
 */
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
}
