package io.github.emanschi.aniworldandroid.core.parse

import io.github.emanschi.aniworldandroid.core.Aniworld
import io.github.emanschi.aniworldandroid.core.SeriesSummary
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull

/**
 * Liest die Antwort von `GET /api/search/suggest?term=...` (`{shows: [{name, url, poster, year}]}`)
 * und zur Abwärtskompatibilität das alte Array-Format (`[{title, description, link}]`).
 * Gegenstück zu `SearchParser.swift`.
 */
object SearchParser {
    fun parse(json: String, query: String = "", baseUrl: String = Aniworld.BASE_URL): List<SeriesSummary> {
        val root = runCatching { Json.parseToJsonElement(json) }.getOrNull() ?: return emptyList()
        return when (root) {
            is JsonObject -> (root["shows"] as? JsonArray)?.let { parseShows(it.objects(), query, baseUrl) }.orEmpty()
            is JsonArray -> parseLegacy(root.objects(), query, baseUrl)
            else -> emptyList()
        }
    }

    private fun parseShows(shows: List<JsonObject>, query: String, baseUrl: String): List<SeriesSummary> {
        val seen = mutableSetOf<String>()
        val out = mutableListOf<SeriesSummary>()
        for (entry in shows) {
            val slug = entry.string("url")?.let(Support::seriesSlug) ?: continue
            if (!seen.add(slug)) continue
            val url = Support.absoluteUrl("/anime/$slug", baseUrl) ?: continue
            val title = Support.cleanHtmlText(entry.string("name").orEmpty())
            val year = (entry["year"] as? JsonPrimitive)?.takeUnless { it.isString }?.intOrNull?.toString().orEmpty()
            val poster = entry.string("poster").orEmpty().trim()
            val cover = if (poster.isEmpty()) null else Support.jpgMediaUrl("/media/images/channel/desktop/$poster", baseUrl)
            out += SeriesSummary(slug, title.ifEmpty { slug }, url, description = year, coverUrl = cover)
        }
        return prioritizeMatches(out, query)
    }

    private fun parseLegacy(entries: List<JsonObject>, query: String, baseUrl: String): List<SeriesSummary> {
        val seen = mutableSetOf<String>()
        val out = mutableListOf<SeriesSummary>()
        for (entry in entries) {
            val link = entry.string("url") ?: entry.string("link") ?: continue
            val slug = Support.seriesSlug(link) ?: continue
            if (!seen.add(slug)) continue
            val url = Support.absoluteUrl("/anime/$slug", baseUrl) ?: continue
            val title = Support.cleanHtmlText(entry.string("name") ?: entry.string("title").orEmpty())
            val description = Support.cleanHtmlText(entry.string("description").orEmpty())
            out += SeriesSummary(slug, title, url, description = description)
        }
        return prioritizeMatches(out, query)
    }

    /** Die Seite sortiert locker; Serien, deren Titel die Suche enthält, kommen (stabil) nach vorn. */
    private fun prioritizeMatches(items: List<SeriesSummary>, query: String): List<SeriesSummary> {
        val needle = query.trim().lowercase()
        if (needle.isEmpty()) return items
        val (hits, rest) = items.partition { needle in it.title.lowercase() }
        return hits + rest
    }

    private fun JsonArray.objects(): List<JsonObject> = filterIsInstance<JsonObject>()

    private fun JsonObject.string(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
}
