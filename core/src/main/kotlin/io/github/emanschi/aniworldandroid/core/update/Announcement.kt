package io.github.emanschi.aniworldandroid.core.update

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import java.time.Duration
import java.time.Instant

/**
 * Nachricht des Entwicklers an alle, ohne App-Update (Gegenstück zu `Announcement` unter iOS): ein offenes
 * GitHub-Issue des Repo-Besitzers mit dem Label `announcement`. Beide Apps lesen dieselbe Quelle, das iOS-Repo.
 * Issue schließen = zurückziehen.
 */
data class Announcement(val id: Int, val title: String, /** Einfaches Markdown. */ val text: String, val date: Instant) {
    companion object {
        private const val AUTHOR = "Emanschi"
        private const val LABEL = "announcement"
        const val SOURCE = "https://api.github.com/repos/Emanschi/aniworld-ios/issues?state=open&labels=$LABEL&creator=$AUTHOR&per_page=20"

        /** Ältere stehen nur noch in der Liste und springen z. B. nach einer Neuinstallation nicht auf. */
        private val POPUP_AGE: Duration = Duration.ofDays(30)
        private val json = Json { ignoreUnknownKeys = true }

        /**
         * Neueste zuerst; wirft bei einer unerwarteten Antwort. Verfasser und Label werden noch einmal geprüft,
         * damit niemand sonst über ein Issue alle Nutzer ansprechen kann.
         */
        fun parse(body: String): List<Announcement> = json.parseToJsonElement(body).jsonArray.map { it.jsonObject }
            .filter { issue ->
                (issue["user"] as? JsonObject)?.str("login") == AUTHOR && issue["pull_request"] !is JsonObject &&
                    (issue["labels"] as? JsonArray).orEmpty().any { (it as? JsonObject)?.str("name").equals(LABEL, ignoreCase = true) }
            }
            .mapNotNull { issue ->
                Announcement(
                    id = (issue["number"] as? JsonPrimitive)?.intOrNull ?: return@mapNotNull null,
                    title = issue.str("title").orEmpty(),
                    text = simplify(issue.str("body").orEmpty()),
                    date = Instant.parse(issue.str("created_at") ?: return@mapNotNull null),
                )
            }
            .sortedByDescending { it.date }

        private fun JsonObject.str(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull

        /** Behält Links, Fettes und Listen; Kommentare und Bilder fallen weg, Überschriften werden fett. */
        fun simplify(markdown: String): String = markdown.replace("\r\n", "\n")
            .replace(Regex("<!--[\\s\\S]*?-->"), "")
            .replace(Regex("!\\[[^\\]]*]\\([^)]*\\)|<img[^>]*>"), "")
            .replace(Regex("(?m)^#{1,6}[ \\t]+(.+?)[ \\t]*$"), "**$1**")
            .replace(Regex("(?m)^[ \\t]*[-*][ \\t]+"), "• ")
            .replace(Regex("\\n{3,}"), "\n\n")
            .trim()

        /** Was jetzt aufspringen soll, neueste zuerst. */
        fun unread(all: List<Announcement>, seen: Set<Int>, now: Instant): List<Announcement> =
            all.filter { it.id !in seen && Duration.between(it.date, now) < POPUP_AGE }
    }
}

/** Ein Stück Text aus einfachem Markdown: normal, fett oder ein Link. */
data class TextSpan(val text: String, val bold: Boolean = false, val url: String? = null) {
    companion object {
        private val TOKEN = Regex("\\*\\*(.+?)\\*\\*|\\[([^\\]]+)]\\((https?://[^)\\s]+)\\)|(https?://[^\\s)>*]*[^\\s)>*.,;:!?])")

        fun parse(markdown: String, bold: Boolean = false): List<TextSpan> = buildList {
            var at = 0
            for (m in TOKEN.findAll(markdown)) {
                if (m.range.first > at) add(TextSpan(markdown.substring(at, m.range.first), bold))
                val (strong, label, target, plain) = m.destructured
                when {
                    strong.isNotEmpty() -> addAll(parse(strong, bold = true))
                    label.isNotEmpty() -> add(TextSpan(label.replace("**", ""), bold || "**" in label, target))
                    else -> add(TextSpan(plain, bold, plain))
                }
                at = m.range.last + 1
            }
            if (at < markdown.length) add(TextSpan(markdown.substring(at), bold))
        }
    }
}
