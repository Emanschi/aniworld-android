package io.github.emanschi.aniworldandroid.core

import io.github.emanschi.aniworldandroid.core.extract.ExtractedStream
import io.github.emanschi.aniworldandroid.core.extract.ExtractorRegistry
import io.github.emanschi.aniworldandroid.core.http.HttpFetching
import io.github.emanschi.aniworldandroid.core.http.HttpRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.net.URI

/**
 * Wählt aus den Hostern einen abspielbaren Stream und löst ihn auf (Gegenstück zu `StreamResolver.swift`).
 *
 * Reihenfolge: erst Sprach-, dann Hoster-Priorität, sodass die Hoster der besten Sprache zuerst
 * durchprobiert werden. Fehlschläge gehen zum nächsten Kandidaten. Aufgelöste Streams werden geprüft:
 * Besonders VOE liefert manchmal eine Master-Playlist, deren Segmente von einem toten CDN-Knoten mit 403
 * antworten; deshalb wird ein echtes Segment angefragt.
 */
class StreamResolver(private val http: HttpFetching, private val extractors: ExtractorRegistry) {

    suspend fun resolve(
        hosters: List<HosterLink>,
        language: StreamLanguage?,
        preferences: StreamPreferences,
        verify: Boolean,
        excluding: Set<String>,
    ): ResolvedStream {
        val skipped = excluding.map { it.lowercase() }.toSet()
        var challengeUrl: String? = null
        for (hoster in orderHosters(hosters, language, preferences)) {
            currentCoroutineContext().ensureActive()
            if (hoster.name.lowercase() in skipped) continue
            val extractor = extractors.extractor(hoster.name) ?: continue
            val stream = try {
                extractor.extract(hoster.redirectUrl, http)
            } catch (e: CancellationException) {
                throw e
            } catch (e: AniworldException.CloudflareChallenge) {
                if (challengeUrl == null) challengeUrl = e.url
                continue
            } catch (_: Exception) {
                continue
            } ?: continue
            if (verify && !isLive(stream)) continue
            return ResolvedStream(stream.url, stream.headers, hoster.name, hoster.language)
        }
        challengeUrl?.let { throw AniworldException.CloudflareChallenge(it) }
        throw AniworldException.NoPlayableStream()
    }

    suspend fun resolveVerified(url: String, hoster: String, language: StreamLanguage?, verify: Boolean): ResolvedStream {
        currentCoroutineContext().ensureActive()
        val extractor = extractors.extractor(hoster) ?: throw AniworldException.NoPlayableStream()
        val stream = extractor.extract(url, http) ?: throw AniworldException.NoPlayableStream()
        if (verify && !isLive(stream)) throw AniworldException.NoPlayableStream()
        return ResolvedStream(stream.url, stream.headers, hoster, language)
    }

    /**
     * Prüft nach bestem Wissen, ob der Stream Daten liefert und nicht nur eine 200. Bei HLS geht es
     * Master -> Variante -> erstes Segment (dort zeigt sich VOEs 403); MP4-Adressen werden direkt geprüft.
     * Segmente werden ohne Inhalt angefragt. Fehler gelten als „nicht erreichbar“.
     */
    suspend fun isLive(stream: ExtractedStream): Boolean {
        fun request(url: String) = HttpRequest(url, headers = stream.headers)
        return try {
            var target = stream.url
            if (".m3u8" in target.lowercase()) {
                val master = http.send(request(target))
                if (master.status !in OK_STATUS) return false
                target = firstEntry(master.text, target) ?: return true
                if (".m3u8" in target.lowercase()) {
                    val variant = http.send(request(target))
                    if (variant.status !in OK_STATUS) return false
                    target = firstEntry(variant.text, target) ?: return true
                }
            }
            http.probeStatus(request(target)) in OK_STATUS
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
    }

    companion object {
        /** Status, die bedeuten „das CDN hat Daten geliefert“ (206 = Teil-Antwort auf Range). */
        val OK_STATUS = setOf(200, 206)

        /** Sprachen der Hoster nach `preferences.languagePriority`; nicht aufgeführte zuletzt (in Seitenreihenfolge). */
        fun availableLanguages(hosters: List<HosterLink>, preferences: StreamPreferences): List<StreamLanguage> {
            val unique = hosters.mapNotNull { it.language }.distinct()
            val pri = preferences.languagePriority
            fun rank(l: StreamLanguage) = pri.indexOf(l).takeIf { it >= 0 } ?: pri.size
            return unique.withIndex().sortedWith(compareBy({ rank(it.value) }, { it.index })).map { it.value }
        }

        /**
         * Mit `language` nur diese Sprache, sortiert nach Hoster-Priorität. Ohne nach (Sprach-, Hoster-Priorität);
         * nicht erkannte oder nicht aufgeführte Sprachen fallen weg.
         */
        fun orderHosters(hosters: List<HosterLink>, language: StreamLanguage?, preferences: StreamPreferences): List<HosterLink> {
            val hostPri = preferences.hosterPriority.map { it.lowercase() }
            fun hostRank(h: HosterLink) = hostPri.indexOf(h.name.lowercase()).takeIf { it >= 0 } ?: hostPri.size
            fun langRank(h: HosterLink) = h.language?.let { preferences.languagePriority.indexOf(it) }?.takeIf { it >= 0 } ?: 0
            val candidates = if (language != null) {
                hosters.filter { it.language == language }
            } else {
                hosters.filter { it.language != null && it.language in preferences.languagePriority }
            }
            return candidates.withIndex()
                .sortedWith(compareBy({ langRank(it.value) }, { hostRank(it.value) }, { it.index }))
                .map { it.value }
        }

        /** Erste Zeile einer m3u8, die kein Kommentar ist, aufgelöst gegen `base`. */
        fun firstEntry(playlist: String, base: String): String? {
            for (line in playlist.lineSequence()) {
                val trimmed = line.trim()
                if (trimmed.isNotEmpty() && !trimmed.startsWith("#")) {
                    return runCatching { URI(base).resolve(trimmed).toString() }.getOrNull()
                }
            }
            return null
        }
    }
}
