package io.github.emanschi.aniworldandroid.core.parse

import io.github.emanschi.aniworldandroid.core.Aniworld
import io.github.emanschi.aniworldandroid.core.HosterLink
import io.github.emanschi.aniworldandroid.core.StreamLanguage
import org.jsoup.Jsoup

/**
 * Folgenseite: Sprachwahl und Hoster-Liste (Gegenstück zu `EpisodeParser.swift`).
 *
 * Neues Design (`#episode-links.host-bar`): Knöpfe `.hb-langs .hb-lang[data-track-key]` und
 * `button.hb-host-item[data-play-url][data-provider-name]`, die auf `/r?t=<token>` zeigen.
 * Das alte Design (`div.changeLanguageBox` + `li[data-link-target="/redirect/<id>"]`) bleibt als Rückfall.
 */
object EpisodeParser {
    /** Ordnet Spur-Schlüssel (`de`, `ja+de`, `ja+en`, …) einer [StreamLanguage] zu. */
    fun classifyTrack(trackKey: String): StreamLanguage? = when (trackKey.trim().lowercase()) {
        "de" -> StreamLanguage.GermanDub
        "ja+de", "de-sub", "ger-sub", "gersub" -> StreamLanguage.GermanSub
        "ja+en", "en-sub", "eng-sub", "engsub" -> StreamLanguage.EnglishSub
        else -> null
    }

    /**
     * Reihenfolge wichtig: Die Untertitel-Varianten enthalten auch „german“/„deutsch“
     * (`japanese-german.svg`, „mit Untertitel Deutsch“, „Deutsch · Untertitel“) und werden daher vor
     * der reinen Synchronisation geprüft.
     */
    fun classifyLanguage(vararg texts: String): StreamLanguage? {
        val blob = texts.filter { it.isNotEmpty() }.joinToString(" ").lowercase()
        val isSub = "untertitel" in blob || "sub" in blob
        if ("japanese-german" in blob || "ger-sub" in blob || "gersub" in blob ||
            (isSub && ("deutsch" in blob || "german" in blob))
        ) {
            return StreamLanguage.GermanSub
        }
        if ("japanese-english" in blob || "eng-sub" in blob || "engsub" in blob ||
            "english" in blob || "englisch" in blob
        ) {
            return StreamLanguage.EnglishSub
        }
        if ("german" in blob || "deutsch" in blob) return StreamLanguage.GermanDub
        return null
    }

    /** Sprach-Schlüssel → Sprache; nicht erkannte Flaggen ergeben null (Schlüssel bleibt in der Map). */
    fun parseLanguageMap(html: String): Map<Int, StreamLanguage?> {
        val doc = Jsoup.parse(html)
        val map = linkedMapOf<Int, StreamLanguage?>()
        for (btn in doc.select("#episode-links [data-play-url][data-language-id]")) {
            val key = btn.attr("data-language-id").toIntOrNull() ?: continue
            map[key] = classifyTrack(btn.attr("data-track-key")) ?: classifyLanguage(btn.attr("data-language-label"))
        }
        if (map.isEmpty()) {
            for (img in doc.select(".changeLanguageBox img[data-lang-key]")) {
                val key = img.attr("data-lang-key").toIntOrNull() ?: continue
                map[key] = classifyLanguage(img.attr("src"), img.attr("alt"), img.attr("title"))
            }
        }
        return map
    }

    fun parseHosters(html: String, baseUrl: String = Aniworld.BASE_URL): List<HosterLink> {
        val doc = Jsoup.parse(html)
        val buttons = doc.select("#episode-links button[data-play-url], button.hb-host-item[data-play-url]")
        if (buttons.isNotEmpty()) {
            val trackMap = mutableMapOf<String, StreamLanguage?>()
            for (b in doc.select("#episode-links .hb-langs .hb-lang[data-track-key]")) {
                val key = b.attr("data-track-key")
                if (key.isEmpty()) continue
                trackMap[key] = classifyTrack(key) ?: classifyLanguage(b.attr("title"), b.text())
            }
            val out = mutableListOf<HosterLink>()
            for (btn in buttons) {
                val target = btn.attr("data-play-url")
                if (target.isEmpty()) continue
                val url = Support.absoluteUrl(target, baseUrl) ?: continue
                val name = btn.attr("data-provider-name").trim()
                    .ifEmpty { btn.selectFirst(".hb-item__text")?.text()?.trim().orEmpty() }
                if (name.isEmpty()) continue
                val track = btn.attr("data-track-key")
                val key = btn.attr("data-language-id").toIntOrNull() ?: 0
                val language = trackMap[track] ?: classifyTrack(track) ?: classifyLanguage(btn.attr("data-language-label"))
                out += HosterLink(name, language, key, url)
            }
            if (out.isNotEmpty()) return out
        }

        val langMap = parseLanguageMap(html)
        val out = mutableListOf<HosterLink>()
        for (li in doc.select("li[data-link-target][data-lang-key]")) {
            val target = li.attr("data-link-target")
            if (!target.startsWith("/redirect/")) continue
            val key = li.attr("data-lang-key").toIntOrNull() ?: continue
            val name = li.selectFirst("h4")?.text()?.trim().orEmpty()
            if (name.isEmpty()) continue
            val url = Support.absoluteUrl(target, baseUrl) ?: continue
            out += HosterLink(name, langMap[key], key, url)
        }
        return out
    }
}
