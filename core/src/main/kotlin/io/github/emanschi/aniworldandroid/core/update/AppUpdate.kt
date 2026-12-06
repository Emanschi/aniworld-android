package io.github.emanschi.aniworldandroid.core.update

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull

/** Eine neuere Version auf GitHub (Gegenstück zu `AppUpdate`). */
data class AppUpdate(
    val version: String,
    val name: String,
    val notes: String,
    /** Release-Seite auf GitHub. */
    val pageUrl: String,
    /** Direkter Download der signierten APK, falls dem Release eine angehängt ist. */
    val apkUrl: String?,
    val apkSize: Long?,
) {
    /** Kurzer Text aus den (Markdown-)Release-Notizen für den Hinweis. */
    val excerpt: String
        get() {
            val lines = notes.lines().mapNotNull { raw ->
                var line = raw.trim().trimStart('#').replace("**", "").replace("`", "").trim()
                if (line.startsWith("- ") || line.startsWith("* ")) line = "• " + line.drop(2)
                line.ifEmpty { null }
            }
            val joined = lines.joinToString("\n")
            return if (joined.length <= 280) joined else joined.take(280) + "…"
        }
}

/** Vergleich von Versionsnummern wie „0.10.0“ > „0.9.1“; fehlende Teile zählen als 0. */
object SemanticVersion {
    fun compare(a: String, b: String): Int {
        val x = components(a)
        val y = components(b)
        for (i in 0 until maxOf(x.size, y.size)) {
            val c = x.getOrElse(i) { 0 }.compareTo(y.getOrElse(i) { 0 })
            if (c != 0) return c
        }
        return 0
    }

    fun isNewer(candidate: String, than: String) = compare(candidate, than) > 0

    fun components(version: String): List<Int> {
        var text = version.trim().removePrefix("v").removePrefix("V")
        text = text.substringBefore('-').substringBefore('+')
        return text.split('.').map { part -> part.filter(Char::isDigit).toIntOrNull() ?: 0 }
    }
}

/** Liest die Antwort von `GET /repos/{owner}/{repo}/releases/latest`. */
object GitHubReleases {
    const val OWNER_REPO = "Emanschi/aniworld-android"
    const val API_LATEST = "https://api.github.com/repos/$OWNER_REPO/releases/latest"
    const val RELEASES_PAGE = "https://github.com/$OWNER_REPO/releases"

    private val json = Json { ignoreUnknownKeys = true }

    /**
     * Das Release als [AppUpdate], wenn es neuer als [installedVersion] ist; sonst `null`. Entwürfe und
     * Vorabversionen zählen nicht.
     */
    fun parseLatest(body: String, installedVersion: String): AppUpdate? {
        val release = json.parseToJsonElement(body).jsonObject
        fun JsonObject.str(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull
        fun JsonObject.bool(key: String) = (this[key] as? JsonPrimitive)?.booleanOrNull == true
        if (release.bool("draft") || release.bool("prerelease")) return null
        val version = release.str("tag_name")?.trim()?.removePrefix("v")?.removePrefix("V") ?: return null
        if (!SemanticVersion.isNewer(version, installedVersion)) return null
        val apk = (release["assets"] as? JsonArray).orEmpty()
            .mapNotNull { it as? JsonObject }
            .filter { a ->
                val url = a.str("browser_download_url").orEmpty()
                a.str("name").orEmpty().endsWith(".apk", ignoreCase = true) && isTrustedDownload(url)
            }
            .sortedBy { if (it.str("name").orEmpty().contains("unsigned", ignoreCase = true)) 1 else 0 }
            .firstOrNull()
        return AppUpdate(
            version = version,
            name = release.str("name")?.takeIf { it.isNotBlank() } ?: "AniWorld $version",
            notes = release.str("body").orEmpty(),
            pageUrl = release.str("html_url") ?: RELEASES_PAGE,
            apkUrl = apk?.str("browser_download_url"),
            apkSize = (apk?.get("size") as? JsonPrimitive)?.longOrNull,
        )
    }

    /** Downloads nur direkt von GitHub aus diesem Repository. */
    fun isTrustedDownload(url: String): Boolean =
        url.startsWith("https://github.com/$OWNER_REPO/releases/download/")
}
