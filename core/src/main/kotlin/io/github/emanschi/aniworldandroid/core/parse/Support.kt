package io.github.emanschi.aniworldandroid.core.parse

import org.jsoup.nodes.Element
import org.jsoup.parser.Parser
import java.net.URI

// Gegenstück zu `Support.swift` im iOS-Repo (nur die bisher gebrauchten Helfer).

internal object Support {
    /** Absolute Adresse von `link` relativ zu `base`, oder null, wenn der Link ungültig ist. */
    fun absoluteUrl(link: String, base: String): String? =
        runCatching { URI(base).resolve(link.trim()).toString() }.getOrNull()

    /** Pfad eines relativen oder absoluten Links ohne Query und Fragment. */
    fun path(of: String): String {
        if (of.startsWith("/")) return of.split('?', '#').first()
        return runCatching { URI(of).path }.getOrNull() ?: of
    }

    /** Entfernt Tags (z. B. die `<em>`-Hervorhebung der Suche) und entschlüsselt HTML-Entitäten. */
    fun cleanHtmlText(text: String): String {
        val stripped = text.replace(TAG, "")
        return Parser.unescapeEntities(stripped, false).trim()
    }

    /** Quelle eines (ggf. nachgeladenen) Bildes; überspringt den 1×1-Platzhalter `data:`. */
    fun imageSource(img: Element?): String? {
        if (img == null) return null
        for (attr in listOf("data-src", "src")) {
            val value = img.attr(attr)
            if (value.isNotEmpty() && !value.startsWith("data:")) return value
        }
        return null
    }

    /** Der Slug, wenn `link` die Wurzel einer Serie ist (`/anime/<slug>` oder alt `/anime/stream/<slug>`). */
    fun seriesSlug(link: String): String? {
        val parts = path(link).split('/').filter { it.isNotEmpty() }
        if (parts.size == 2 && parts[0] == "anime" && parts[1] != "stream") return parts[1]
        if (parts.size == 3 && parts[0] == "anime" && parts[1] == "stream") return parts[2]
        return null
    }

    /** Bilder unter `/media/images/` als JPEG anfordern (`?format=jpg`), sonst unverändert. */
    fun jpgMediaUrl(link: String, base: String): String? {
        val url = absoluteUrl(link, base) ?: return null
        val uri = runCatching { URI(url) }.getOrNull() ?: return url
        if (uri.path?.startsWith("/media/images/") != true) return url
        val query = uri.rawQuery
        if (query != null && query.split('&').any { it.substringBefore('=') == "format" }) return url
        val withFormat = if (query.isNullOrEmpty()) "format=jpg" else "$query&format=jpg"
        val fragment = uri.rawFragment?.let { "#$it" }.orEmpty()
        return url.substringBefore('#').substringBefore('?') + "?" + withFormat + fragment
    }

    private val TAG = Regex("<[^>]+>")
}
