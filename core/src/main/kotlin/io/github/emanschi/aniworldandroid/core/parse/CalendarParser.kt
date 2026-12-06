package io.github.emanschi.aniworldandroid.core.parse

import io.github.emanschi.aniworldandroid.core.Aniworld
import io.github.emanschi.aniworldandroid.core.CalendarDay
import io.github.emanschi.aniworldandroid.core.CalendarEntry
import io.github.emanschi.aniworldandroid.core.CalendarRelease
import io.github.emanschi.aniworldandroid.core.SeriesSummary
import io.github.emanschi.aniworldandroid.core.StreamLanguage
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import java.time.DateTimeException
import java.time.LocalDate
import java.util.Locale

/**
 * Anime-Kalender: liest `GET /api/calendar` (JSON `{ "YYYY-MM-DD": [...] }`) und das alte
 * HTML von `/animekalender` (Gegenstück zu `CalendarParser.swift`).
 */
object CalendarParser {
    /** Montag zuerst, passend zu `DayOfWeek.value` (1 = Montag). */
    private val WEEKDAYS = listOf("Montag", "Dienstag", "Mittwoch", "Donnerstag", "Freitag", "Samstag", "Sonntag")

    private class Group(val series: SeriesSummary, val releases: MutableList<CalendarRelease>)

    fun parseJson(json: String, baseUrl: String = Aniworld.BASE_URL): List<CalendarDay> {
        val root = runCatching { Json.parseToJsonElement(json) }.getOrNull() as? JsonObject ?: return emptyList()
        val days = mutableListOf<Pair<String, CalendarDay>>()
        for (key in root.keys.sorted()) {
            val rawItems = (root[key] as? JsonArray)?.filterIsInstance<JsonObject>() ?: continue
            val dayDate = isoDate(key) ?: continue
            val heading = formatHeading(dayDate)
            val order = mutableListOf<String>()
            val groups = mutableMapOf<String, Group>()
            for (item in rawItems) {
                val urlPath = item.string("url") ?: continue
                val parts = Support.path(urlPath).split('/').filter { it.isNotEmpty() }
                if (parts.size < 2 || parts[0] != "anime") continue
                val slug = if (parts[1] == "stream") parts.getOrNull(2).orEmpty() else parts[1]
                if (slug.isEmpty()) continue
                val seriesUrl = Support.absoluteUrl("/anime/$slug", baseUrl) ?: continue
                val id = "$heading|/anime/$slug"
                val release = releaseFromJson(item)
                val existing = groups[id]
                if (existing != null) {
                    if (release !in existing.releases) existing.releases += release
                    continue
                }
                val title = Support.cleanHtmlText(item.string("title").orEmpty().trim()).ifEmpty { slug }
                val coverPath = item.string("cover_url") ?: item.string("poster")?.let { "/media/images/channel/desktop/$it" }
                val cover = coverPath?.let { Support.jpgMediaUrl(it, baseUrl) }
                order += id
                groups[id] = Group(SeriesSummary(slug, title, seriesUrl, coverUrl = cover), mutableListOf(release))
            }
            val entries = entries(order, groups)
            if (entries.isNotEmpty()) days += key to CalendarDay(heading, entries, dayDate)
        }
        return days.sortedBy { it.first }.map { it.second }
    }

    fun parse(html: String, baseUrl: String = Aniworld.BASE_URL): List<CalendarDay> {
        val days = mutableListOf<CalendarDay>()
        for (section in Jsoup.parse(html).select("section.calendarList")) {
            val title = section.selectFirst("h3")?.text()?.trim().orEmpty()
            if (title.isEmpty()) continue
            // Ein Eintrag pro Serie und Tag; die Seite führt jede Sprache als eigenen Eintrag.
            val order = mutableListOf<String>()
            val groups = mutableMapOf<String, Group>()
            for (a in section.select(".seriesListContainer a[href]")) {
                val parts = Support.path(a.attr("href")).split('/').filter { it.isNotEmpty() }
                if (parts.size < 3 || parts[0] != "anime" || parts[1] != "stream") continue
                val slug = parts[2]
                val id = "$title|/anime/stream/$slug"
                val release = release(a)
                val existing = groups[id]
                if (existing != null) {
                    if (release !in existing.releases) existing.releases += release
                    continue
                }
                val url = Support.absoluteUrl("/anime/stream/$slug", baseUrl) ?: continue
                val name = a.selectFirst("h3")?.text()?.trim().orEmpty()
                val cover = Support.imageSource(a.selectFirst("img"))?.let { Support.absoluteUrl(it, baseUrl) }
                order += id
                groups[id] = Group(SeriesSummary(slug, name.ifEmpty { slug }, url, coverUrl = cover), mutableListOf(release))
            }
            val entries = entries(order, groups)
            if (entries.isNotEmpty()) days += CalendarDay(title, entries, date(title))
        }
        return days
    }

    /** Der Tag aus einer Überschrift wie „Donnerstag, 05.11.2026 (heute)“, sonst null. */
    fun date(title: String): LocalDate? {
        val m = Support.match("""(\d{1,2})\.(\d{1,2})\.(\d{4})""", title) ?: return null
        return safeDate(m[3].toInt(), m[2].toInt(), m[1].toInt())
    }

    /**
     * „S01E02 GerDub · S01E05 GerSub/EngSub · 17:10“: Veröffentlichungen mit gleichem Code und gleicher
     * Uhrzeit werden zusammengefasst, außer eine ist die deutsche Synchro (Dub nie mit Sub, wie in der
     * Oberfläche). Die Uhrzeit steht einmal am Ende, wenn alle Gruppen sie teilen, sonst je Gruppe.
     */
    fun info(releases: List<CalendarRelease>): String {
        class InfoGroup(val code: String, val time: String, val isDub: Boolean, val langs: MutableList<String>)
        val groups = mutableListOf<InfoGroup>()
        for (r in releases) {
            val lang = r.language?.shortName
            val isDub = r.language == StreamLanguage.GermanDub
            val g = groups.firstOrNull { it.code == r.code && it.time == r.time && it.isDub == isDub }
            if (g != null) {
                if (lang != null && lang !in g.langs) g.langs += lang
            } else {
                groups += InfoGroup(r.code, r.time, isDub, listOfNotNull(lang).toMutableList())
            }
        }
        val times = groups.map { it.time }.toSet()
        val shared = if (times.size == 1) times.first() else null
        val parts = groups.map { g ->
            val p = mutableListOf(g.code, g.langs.joinToString("/"))
            if (shared == null) p += g.time
            p.filter { it.isNotEmpty() }.joinToString(" ")
        }.toMutableList()
        if (!shared.isNullOrEmpty()) parts += shared
        return parts.filter { it.isNotEmpty() }.joinToString(" · ")
    }

    private fun entries(order: List<String>, groups: Map<String, Group>): List<CalendarEntry> =
        order.mapNotNull { id ->
            val group = groups[id] ?: return@mapNotNull null
            val releases = sorted(group.releases)
            CalendarEntry(id, group.series, info(releases), releases)
        }

    private fun isoDate(raw: String): LocalDate? {
        val m = Support.match("""^(\d{4})-(\d{2})-(\d{2})$""", raw) ?: return null
        return safeDate(m[1].toInt(), m[2].toInt(), m[3].toInt())
    }

    private fun safeDate(year: Int, month: Int, day: Int): LocalDate? =
        try {
            LocalDate.of(year, month, day)
        } catch (_: DateTimeException) {
            null
        }

    private fun formatHeading(date: LocalDate): String =
        WEEKDAYS[date.dayOfWeek.value - 1] +
            String.format(Locale.ROOT, ", %02d.%02d.%04d", date.dayOfMonth, date.monthValue, date.year)

    private fun releaseFromJson(item: JsonObject): CalendarRelease {
        val season = item.int("season")
        val episode = item.int("episode")
        val code = when {
            season == null || episode == null -> ""
            season == 0 -> "Film $episode"
            else -> String.format(Locale.ROOT, "S%02dE%02d", season, episode)
        }
        val time = item.string("time").orEmpty().trim()
        val trackKey = (item["track"] as? JsonObject)?.string("key")
        val language = trackKey?.let(EpisodeParser::classifyTrack)
            ?: when (item.int("language_id")) {
                1 -> StreamLanguage.GermanDub
                2 -> StreamLanguage.EnglishSub
                3 -> StreamLanguage.GermanSub
                else -> null
            }
            ?: EpisodeParser.classifyLanguage(item.string("language").orEmpty())
        return CalendarRelease(code, language, time)
    }

    /** Code, Uhrzeit und Sprache eines Kalender-Eintrags (altes HTML). */
    private fun release(anchor: Element): CalendarRelease {
        var code = ""
        var time = ""
        for (small in anchor.select("small")) {
            val text = small.text().trim()
            if (code.isEmpty()) Support.match("""(S\d+E\d+)""", text, ignoreCase = true)?.let { code = it[1].uppercase() }
            if (time.isEmpty()) Support.match("""(\d{1,2}:\d{2})""", text)?.let { time = it[1] }
        }
        var language: StreamLanguage? = null
        for (img in anchor.select("img.flag")) {
            language = EpisodeParser.classifyLanguage(img.attr("data-src"), img.attr("src"), img.attr("alt"), img.attr("title"))
            if (language != null) break
        }
        return CalendarRelease(code, language, time)
    }

    /**
     * Deutsche Synchro, deutsche Untertitel, englische Untertitel, unbekannt zuletzt; innerhalb einer
     * Sprache nach (Staffel, Folge) aus dem Code, dann Uhrzeit. Nicht lesbare Codes behalten ihre Reihenfolge.
     */
    private fun sorted(releases: List<CalendarRelease>): List<CalendarRelease> {
        fun rank(l: StreamLanguage?) = when (l) {
            StreamLanguage.GermanDub -> 0
            StreamLanguage.GermanSub -> 1
            StreamLanguage.EnglishSub -> 2
            null -> 3
        }
        data class Key(val season: Int, val episode: Int, val time: String)
        fun key(r: CalendarRelease): Key {
            val upper = r.code.uppercase()
            Support.match("""^S(\d+)E(\d+)$""", upper)?.let { m ->
                val s = m[1].toIntOrNull()
                val e = m[2].toIntOrNull()
                if (s != null && e != null) return Key(s, e, r.time)
            }
            Support.match("""^FILM\s+(\d+)$""", upper)?.get(1)?.toIntOrNull()?.let { return Key(0, it, r.time) }
            return Key(Int.MAX_VALUE, Int.MAX_VALUE, "")
        }
        // sortedWith ist stabil: gleiche Schlüssel behalten die ursprüngliche Reihenfolge.
        return releases.sortedWith(
            compareBy<CalendarRelease> { rank(it.language) }
                .thenBy { key(it).season }
                .thenBy { key(it).episode }
                .thenBy { key(it).time },
        )
    }

    private fun JsonObject.string(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

    private fun JsonObject.int(key: String): Int? =
        (this[key] as? JsonPrimitive)?.takeUnless { it.isString }?.intOrNull
}
