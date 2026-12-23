package io.github.emanschi.aniworldandroid.core.download

import io.github.emanschi.aniworldandroid.core.EpisodeRef
import io.github.emanschi.aniworldandroid.core.library.EpisodeProgress
import java.time.Instant

/** Welche Downloads noch gebraucht werden, je nachdem was (auf irgendeinem Gerät) gesehen wurde. */
object WatchedDownloads {
    data class Item(val id: String, val createdAt: Instant)

    private val order = compareBy<EpisodeRef>({ it.season }, { it.number })

    /**
     * Was „Gesehene Folgen automatisch löschen“ entfernen darf: nach dem Laden gesehen. Eine danach noch einmal
     * geladene Folge bleibt, ebenso die gerade laufende.
     */
    fun removable(items: List<Item>, progress: Map<String, EpisodeProgress>, playing: String?): List<String> = items.filter { item ->
        val p = progress[item.id]
        item.id != playing && p != null && p.watched && p.updatedAt > item.createdAt
    }.map { it.id }

    /** Erschienen und noch nicht gesehen. */
    fun worthLoading(episodes: List<EpisodeRef>, progress: Map<String, EpisodeProgress>): List<EpisodeRef> =
        episodes.filter { !it.isUpcoming && progress[it.id]?.watched != true }

    /** Von Hand als „gesehen“ löschbar, egal wann gesehen. */
    fun watched(ids: List<String>, progress: Map<String, EpisodeProgress>): List<String> =
        ids.filter { progress[it]?.watched == true }

    /**
     * Die nächsten [count] Folgen zum Bereithalten ab Staffel/Nummer: erschienen, ungesehen. [skipped] hat der
     * User von Hand entfernt; sie kommen nicht von selbst wieder.
     */
    fun refillTargets(
        episodes: List<EpisodeRef>,
        season: Int,
        number: Int,
        count: Int,
        progress: Map<String, EpisodeProgress>,
        skipped: Set<String>,
    ): List<EpisodeRef> = worthLoading(episodes, progress)
        .filter { it.season > 0 && (it.season > season || (it.season == season && it.number >= number)) && it.id !in skipped }
        .sortedWith(order)
        .take(maxOf(count, 0))

    /** Serie aus einer Folgen-ID („<slug>-s<Staffel>e<Nummer>“). */
    fun slugOf(episodeId: String): String? = episodeId.substringBeforeLast("-s", "").ifEmpty { null }

    /**
     * Nächste Folge, wenn nur die Downloads bekannt sind (offline): die direkt folgende, nie eine nach einer
     * Lücke, sonst würde die fehlende unbemerkt übersprungen.
     */
    fun next(after: EpisodeRef, downloaded: List<EpisodeRef>): EpisodeRef? {
        downloaded.firstOrNull { it.season == after.season && it.number == after.number + 1 }?.let { return it }
        if (after.season <= 0 || hasGap(after, downloaded)) return null
        return downloaded.firstOrNull { it.season == after.season + 1 && it.number == 1 }
    }

    /** Spätere Folgen der Staffel sind geladen, die direkt folgende aber nicht. */
    fun hasGap(after: EpisodeRef, downloaded: List<EpisodeRef>): Boolean =
        downloaded.any { it.season == after.season && it.number > after.number } &&
            downloaded.none { it.season == after.season && it.number == after.number + 1 }
}
