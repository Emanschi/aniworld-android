package io.github.emanschi.aniworldandroid.core.update

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import java.time.Duration

class AnnouncementTest {
    private fun issue(number: Int, user: String = "Emanschi", label: String = "announcement", date: String = "2027-01-01T12:00:00Z", extra: String = "") =
        """{"number":$number,"title":"Titel $number","body":"Hallo","created_at":"$date","user":{"login":"$user"},"labels":[{"name":"$label"}]$extra}"""

    private fun list(vararg issues: String) = issues.joinToString(",", "[", "]")

    @Test
    fun `nur markierte Issues des Besitzers zählen`() {
        val json = list(
            issue(1, date = "2026-12-30T12:00:00Z"), issue(2), issue(3, user = "jemand"), issue(4, label = "bug"),
            issue(5, extra = ""","pull_request":{"url":"x"}"""), issue(6, date = "2026-12-29T12:00:00Z").replace("\"Hallo\"", "null"),
        )
        assertEquals(listOf(2, 1, 6), Announcement.parse(json).map { it.id })
        assertEquals(emptyList<Announcement>(), Announcement.parse("[]"))
        assertThrows(Exception::class.java) { Announcement.parse("""{"message":"API rate limit exceeded"}""") }
    }

    @Test
    fun `ungelesen ist, was neu und aktuell ist`() {
        val all = Announcement.parse(list(issue(1, date = "2026-11-01T12:00:00Z"), issue(2), issue(3)))
        val now = all[0].date.plus(Duration.ofHours(1))
        assertEquals(listOf(2), Announcement.unread(all, setOf(3), now).map { it.id })
        assertEquals(emptyList<Announcement>(), Announcement.unread(all, emptySet(), now.plus(Duration.ofDays(40))))
    }

    @Test
    fun `Text wird auf das reduziert, was die App zeigt`() {
        val text = "<!-- intern -->\r\n## Wartung\r\n- **Heute** ab [hier](https://x.de)\r\n![Bild](https://x.de/a.png)\r\n\r\n\r\n\r\nDanke"
        assertEquals("**Wartung**\n• **Heute** ab [hier](https://x.de)\n\nDanke", Announcement.simplify(text))
    }

    @Test
    fun `Markdown wird in Stücke zerlegt`() {
        assertEquals(
            listOf(TextSpan("Ab "), TextSpan("heute", bold = true), TextSpan(" "), TextSpan("hier", url = "https://x.de/a"), TextSpan(" oder "), TextSpan("https://y.de", url = "https://y.de"), TextSpan(".")),
            TextSpan.parse("Ab **heute** [hier](https://x.de/a) oder https://y.de."),
        )
        assertEquals(listOf(TextSpan("Seite", bold = true, url = "https://x.de")), TextSpan.parse("**[Seite](https://x.de)**"))
        // Andere Schemata werden nie zu Links.
        assertEquals(listOf(TextSpan("[x](javascript:alert)")), TextSpan.parse("[x](javascript:alert)"))
    }
}
