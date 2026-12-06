package io.github.emanschi.aniworldandroid.core.parse

import io.github.emanschi.aniworldandroid.core.Aniworld
import io.github.emanschi.aniworldandroid.core.HomeSection
import io.github.emanschi.aniworldandroid.core.SeriesSummary
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

/**
 * Zeilen der Startseite: Abschnitte `section.v2-section` (`a.v2-poster` sowie `div.v2-listcard` / `a.v2-row`),
 * sonst das alte Design (`div.pageTitle15 > h2` + `div.previews` / `.coverListItem`).
 * Gegenstück zu `HomeParser.swift`.
 */
object HomeParser {
    fun parse(html: String, baseUrl: String = Aniworld.BASE_URL): List<HomeSection> {
        val doc = Jsoup.parse(html)
        return parseV2(doc, baseUrl).ifEmpty { parseLegacy(doc, baseUrl) }
    }

    private fun parseV2(doc: Document, baseUrl: String): List<HomeSection> {
        val out = mutableListOf<HomeSection>()
        for (section in doc.select("section.v2-section")) {
            val cards = section.select("div.v2-listcard")
            if (cards.isNotEmpty()) {
                for (card in cards) {
                    val title = card.selectFirst("h3.v2-listcard__title")?.text()?.trim().orEmpty()
                    if (title.isEmpty()) continue
                    val items = parseAnchors(card.select("a.v2-row[href]"), ".v2-row__title", ".v2-row__meta", baseUrl)
                    if (items.isNotEmpty()) out += HomeSection(title, items)
                }
                continue
            }
            val title = section.selectFirst("h2.v2-head__title")?.text()?.trim().orEmpty()
            if (title.isEmpty()) continue
            // Abschnitte mit Reitern (z. B. „Angesagt“) wiederholen Serien; nur den aktiven Reiter lesen.
            val container = section.selectFirst(".tab-pane.active") ?: section
            val items = parseAnchors(
                container.select("a.v2-poster[href]"), ".v2-poster__title", ".v2-poster__sub, .v2-poster__meta", baseUrl,
            )
            if (items.isNotEmpty()) out += HomeSection(title, items)
        }
        return out
    }

    private fun parseAnchors(anchors: List<Element>, titleSel: String, metaSel: String, baseUrl: String): List<SeriesSummary> {
        val seen = mutableSetOf<String>()
        val items = mutableListOf<SeriesSummary>()
        for (a in anchors) {
            val slug = Support.seriesSlug(a.attr("href")) ?: continue
            if (!seen.add(slug)) continue
            val url = Support.absoluteUrl("/anime/$slug", baseUrl) ?: continue
            val titleEl = a.selectFirst(titleSel)
            val name = titleEl?.attr("title")?.trim().orEmpty().ifEmpty { titleEl?.text()?.trim().orEmpty() }
            val meta = a.selectFirst(metaSel)?.text()?.trim().orEmpty()
            val cover = Support.imageSource(a.selectFirst("img"))?.let { Support.jpgMediaUrl(it, baseUrl) }
            items += SeriesSummary(slug, name.ifEmpty { slug }, url, description = meta, coverUrl = cover)
        }
        return items
    }

    private fun parseLegacy(doc: Document, baseUrl: String): List<HomeSection> {
        val sections = mutableListOf<HomeSection>()
        for (header in doc.select("div.pageTitle15")) {
            val title = header.selectFirst("h2")?.text().orEmpty()
            if (title.isEmpty()) continue
            val previews = header.nextElementSibling()?.takeIf { it.hasClass("previews") } ?: continue
            val seen = mutableSetOf<String>()
            val items = mutableListOf<SeriesSummary>()
            for (item in previews.select(".coverListItem")) {
                val a = item.selectFirst("a[href]") ?: continue
                val slug = Support.seriesSlug(Support.path(a.attr("href"))) ?: continue
                if (!seen.add(slug)) continue
                val url = Support.absoluteUrl("/anime/stream/$slug", baseUrl) ?: continue
                val name = a.selectFirst("h3")?.text().orEmpty()
                val genre = a.selectFirst("small")?.text().orEmpty()
                val cover = Support.imageSource(a.selectFirst("img"))?.let { Support.absoluteUrl(it, baseUrl) }
                items += SeriesSummary(slug, name.ifEmpty { slug }, url, description = genre, coverUrl = cover)
            }
            if (items.isNotEmpty()) sections += HomeSection(title, items)
        }
        return sections
    }
}
