package io.github.emanschi.aniworldandroid.core.sync

import io.github.emanschi.aniworldandroid.core.EpisodeRef
import io.github.emanschi.aniworldandroid.core.SeriesSummary
import io.github.emanschi.aniworldandroid.core.StreamLanguage
import io.github.emanschi.aniworldandroid.core.library.CustomSkip
import io.github.emanschi.aniworldandroid.core.library.EpisodeProgress
import io.github.emanschi.aniworldandroid.core.library.FavoriteEntry
import io.github.emanschi.aniworldandroid.core.library.LanguageChoice
import io.github.emanschi.aniworldandroid.core.library.Library
import io.github.emanschi.aniworldandroid.core.library.LibraryState
import io.github.emanschi.aniworldandroid.core.library.WatchEntry
import io.github.emanschi.aniworldandroid.core.library.apply
import io.github.emanschi.aniworldandroid.core.library.exportState
import io.github.emanschi.aniworldandroid.core.stats.StatsState
import io.github.emanschi.aniworldandroid.core.stats.WatchSession
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant

/** Portiert aus `SyncConflictTests` und den Szenarien von `LibraryMerge` (iOS). */
class SyncTest {
    private val now = Instant.ofEpochSecond(1_800_000_000)
    private fun t(offset: Long): Instant = now.plusSeconds(offset)
    private val url = "https://example.org/x"

    private fun series(slug: String) = SeriesSummary(slug, slug, url)
    private fun fav(slug: String, at: Instant) = FavoriteEntry(series(slug), at)
    private fun watch(slug: String, at: Instant) =
        WatchEntry(series(slug), EpisodeRef(slug, 1, 1, url = url), null, 100.0, 1400.0, at, false)
    private fun progress(pos: Double, watched: Boolean, at: Instant) = EpisodeProgress(pos, 1400.0, watched, at)
    private fun skip(slug: String, at: Instant) = CustomSkip(slug, 1, null, introStart = 5.0, introEnd = 80.0, updatedAt = at)
    private fun snapshot(id: String, state: LibraryState, stats: StatsState = StatsState()) =
        SyncSnapshot(deviceId = id, deviceName = "Gerät $id", writtenAt = now, state = state, stats = stats)
    private fun plan(local: LibraryState, remote: List<SyncSnapshot>) =
        SyncPlanner.plan(local, StatsState(), "Ich", remote, now)
    private fun session() = WatchSession(
        id = "s1", seriesSlug = "a", seriesTitle = "A", season = 1, episode = 1, hoster = "VOE",
        startedAt = t(-5000), endedAt = t(-3800), watchedSeconds = 1200.0, episodeDuration = 1400.0,
        completed = true, deviceId = "L",
    )

    // Zusammenführen

    @Test
    fun mergeScenarios() {
        // 1. Entfernt auf A (t=10), B hat den alten Favoriten noch → weg.
        val a = LibraryState(favoriteTombstones = mapOf("x" to t(10)))
        val b = LibraryState(favorites = listOf(fav("x", t(1))))
        assertTrue(LibraryMerge.merge(listOf(a, b), now).favorites.isEmpty())
        // 2. B fügt ihn neu hinzu (t=20) → wieder da.
        val b2 = LibraryState(favorites = listOf(fav("x", t(20))))
        assertEquals(listOf("x"), LibraryMerge.merge(listOf(a, b2), now).favorites.map { it.id })
        // 3. Verlauf geleert bei t=30: Eintrag von t=25 fällt weg, von t=40 bleibt.
        val cleared = LibraryState(historyClearedAt = t(30))
        val other = LibraryState(history = listOf(watch("y", t(25)), watch("z", t(40))))
        assertEquals(listOf("z"), LibraryMerge.merge(listOf(cleared, other), now).history.map { it.id })
        // 4. Zurücksetzen bei t=50 entfernt alles bis dahin.
        val reset = LibraryState(resetAt = t(50))
        val full = LibraryState(
            favorites = listOf(fav("x", t(20))),
            progress = mapOf("x-s1e1" to progress(10.0, false, t(45)), "x-s1e2" to progress(10.0, false, t(60))),
        )
        val merged = LibraryMerge.merge(listOf(reset, full), now)
        assertTrue(merged.favorites.isEmpty())
        assertEquals(setOf("x-s1e2"), merged.progress.keys)
    }

    @Test
    fun mergeIsCommutativeAndIdempotent() {
        val a = LibraryState(
            favorites = listOf(fav("a", t(-100)), fav("b", t(-50))),
            history = listOf(watch("a", t(-30))),
            progress = mapOf("a-s1e1" to progress(500.0, false, t(-30))),
            languages = mapOf("a" to LanguageChoice(StreamLanguage.GermanSub, t(-20))),
        )
        val b = LibraryState(
            favoriteTombstones = mapOf("b" to t(-40)),
            history = listOf(watch("a", t(-10)), watch("c", t(-5))),
            progress = mapOf("a-s1e1" to progress(500.0, true, t(-30))),
            languages = mapOf("a" to LanguageChoice(StreamLanguage.GermanDub, t(-15))),
            customSkips = listOf(skip("c", t(-1))),
        )
        val ab = LibraryMerge.merge(listOf(a, b), now)
        assertEquals(ab, LibraryMerge.merge(listOf(b, a), now))
        assertEquals(ab, LibraryMerge.merge(listOf(ab, a), now))
        assertEquals(listOf("a"), ab.favorites.map { it.id })
        assertEquals(listOf("c", "a"), ab.history.map { it.id })
        assertTrue(ab.progress.getValue("a-s1e1").watched)
        assertEquals(StreamLanguage.GermanDub, ab.languages.getValue("a").language)
    }

    @Test
    fun libraryExportAndApplyRoundTrip() {
        val lib = Library { now }
        lib.toggleFavorite(series("a"))
        lib.setPreferredLanguage(StreamLanguage.EnglishSub, "a")
        val state = lib.exportState()
        val other = Library { now }
        assertTrue(other.apply(state))
        assertEquals(state, other.exportState())
        assertFalse(other.apply(state))
    }

    // Dateiformat

    @Test
    fun snapshotJsonRoundTripAndOldFiles() {
        val state = LibraryState(
            favorites = listOf(fav("a", t(-100))),
            favoriteTombstones = mapOf("b" to t(-50)),
            history = listOf(watch("a", t(-10))),
            historyClearedAt = t(-500),
            progress = mapOf("a-s1e1" to progress(500.0, false, t(-10))),
            languages = mapOf("a" to LanguageChoice(StreamLanguage.GermanDub, t(-20))),
            customSkips = listOf(skip("a", t(-5))),
        )
        val snap = snapshot("X", state, StatsState(sessions = listOf(session()), resetAt = t(-9000)))
        val back = SyncSnapshotJson.decode(SyncSnapshotJson.encode(snap))
        assertEquals(snap, back)

        val old = SyncSnapshotJson.decode("""{"schemaVersion":1,"deviceID":"X"}""")
        assertNotNull(old)
        assertNull(old!!.stats.restoredAt)
        assertTrue(old.state.favorites.isEmpty())
        assertNull(SyncSnapshotJson.decode("""{"deviceID":"X"}"""))
    }

    // Rückfrage oder still

    @Test
    fun purelyAdditiveMergeNeedsNoDecision() {
        val p = plan(
            LibraryState(favorites = listOf(fav("a", t(-100)))),
            listOf(snapshot("R", LibraryState(favorites = listOf(fav("b", t(-50))), history = listOf(watch("b", t(-50)))))),
        )
        assertFalse(p.needsDecision)
        assertEquals(2, p.merged.favorites.size)
    }

    @Test
    fun remoteResetWipingLocalDataNeedsDecision() {
        val local = LibraryState(
            favorites = listOf(fav("a", t(-100))),
            history = listOf(watch("a", t(-100))),
            progress = mapOf("a-s1e1" to progress(900.0, false, t(-100))),
        )
        val p = plan(local, listOf(snapshot("R", LibraryState(resetAt = t(-10)))))
        assertTrue(p.needsDecision)
        assertTrue(SyncReason.RemoteReset in p.reasons)
        assertEquals(SyncLosses(favorites = 1, history = 1, progressRemoved = 1), p.losses)
        assertEquals(1, p.local.favorites)
        assertEquals("Gerät R", p.remote.deviceName)
    }

    @Test
    fun progressBackwardsWithinToleranceIsSilent() {
        val local = LibraryState(
            progress = mapOf(
                "e1" to progress(1400.0, true, t(-100)),
                "e2" to progress(800.0, false, t(-100)),
                "e3" to progress(800.0, false, t(-100)),
            ),
        )
        val remote = LibraryState(
            progress = mapOf(
                "e1" to progress(0.0, false, t(-10)),
                "e2" to progress(100.0, false, t(-10)),
                "e3" to progress(770.0, false, t(-10)),
            ),
        )
        val p = plan(local, listOf(snapshot("R", remote)))
        assertEquals(2, p.losses.progressBackwards)
        assertEquals(0, p.losses.progressRemoved)
        assertFalse(p.needsDecision)
    }

    @Test
    fun singleRemovalsAreSilent() {
        val local = LibraryState(
            favorites = listOf(fav("a", t(-100)), fav("b", t(-100))),
            customSkips = listOf(skip("a", t(-100))),
        )
        val remote = LibraryState(favoriteTombstones = mapOf("a" to t(-10)), customSkipTombstones = mapOf(skip("a", now).key to t(-10)))
        val p = plan(local, listOf(snapshot("R", remote)))
        assertEquals(1, p.losses.favorites)
        assertEquals(1, p.losses.customSkips)
        assertFalse(p.needsDecision)
        assertEquals(listOf("b"), p.merged.favorites.map { it.id })
    }

    @Test
    fun tombstoneWithinClockToleranceIsSilentButFarFutureAsks() {
        val local = LibraryState(favorites = listOf(fav("a", t(-100)), fav("b", t(-100))))
        assertFalse(plan(local, listOf(snapshot("R", LibraryState(favoriteTombstones = mapOf("a" to t(60)))))).needsDecision)
        val p = plan(local, listOf(snapshot("R", LibraryState(favoriteTombstones = mapOf("a" to t(600))))))
        assertTrue(SyncReason.FutureTimestamp in p.reasons)
        // Ein Leeren in der Zukunft fragt auch, wenn es lokal nichts entfernt.
        val q = plan(
            local.copy(history = listOf(watch("a", t(-100)))),
            listOf(snapshot("R", LibraryState(favoriteTombstones = mapOf("a" to t(-10)), historyClearedAt = t(86_400)))),
        )
        assertTrue(SyncReason.FutureTimestamp in q.reasons)
    }

    @Test
    fun historyClearedAndManyRemovalsAsk() {
        val local = LibraryState(favorites = listOf(fav("x", t(-100))), history = listOf(watch("a", t(-100))))
        assertEquals(listOf<SyncReason>(SyncReason.HistoryCleared), plan(local, listOf(snapshot("R", LibraryState(historyClearedAt = t(-10))))).reasons)

        val favs = (0 until SyncPlanner.FAVORITES_THRESHOLD + 2).map { fav("f$it", t(-100)) }
        val tombs = favs.take(SyncPlanner.FAVORITES_THRESHOLD).associate { it.id to t(-10) }
        val p = plan(LibraryState(favorites = favs), listOf(snapshot("R", LibraryState(favoriteTombstones = tombs))))
        assertEquals(listOf<SyncReason>(SyncReason.TooMany("Favoriten", SyncPlanner.FAVORITES_THRESHOLD)), p.reasons)

        val three = LibraryState(favorites = listOf(fav("a", t(-100)), fav("b", t(-100)), fav("c", t(-100))))
        val wipe = LibraryState(favoriteTombstones = mapOf("a" to t(-10), "b" to t(-10), "c" to t(-10)))
        assertEquals(listOf<SyncReason>(SyncReason.Wholesale), plan(three, listOf(snapshot("R", wipe))).reasons)
    }

    @Test
    fun statsResetAsks() {
        val p = SyncPlanner.plan(
            LibraryState(), StatsState(sessions = listOf(session())), "Ich",
            listOf(snapshot("R", LibraryState(), StatsState(resetAt = t(-10)))), now,
        )
        assertEquals(1, p.losses.statsSessions)
        assertTrue(SyncReason.StatsReset in p.reasons)
    }

    @Test
    fun assertLocalSurvivesRemoteMarkersAndKeepsOrder() {
        val local = LibraryState(
            favorites = listOf(fav("b", t(-10)), fav("a", t(-100))),
            history = listOf(watch("b", t(-10)), watch("a", t(-100))),
        )
        val remote = LibraryState(favoriteTombstones = mapOf("a" to t(-5)), resetAt = t(-1), customSkipTombstones = mapOf("x" to t(3600)))
        val auth = SyncPlanner.assertLocal(local, listOf(remote), now)
        val merged = LibraryMerge.merge(listOf(auth, remote), now)
        assertEquals(listOf("b", "a"), merged.favorites.map { it.id })
        assertEquals(listOf("b", "a"), merged.history.map { it.id })
        val there = LibraryMerge.merge(listOf(LibraryState(favorites = listOf(fav("old", t(-500))), resetAt = t(-1)), auth), now)
        assertEquals(setOf("a", "b"), there.favorites.map { it.id }.toSet())
        assertTrue(plan(auth, listOf(snapshot("R", remote))).losses.isEmpty)

        val future = LibraryState(resetAt = t(86_400 * 10))
        val auth2 = SyncPlanner.assertLocal(LibraryState(favorites = listOf(fav("a", t(-100)))), listOf(future), now)
        assertTrue(auth2.resetAt!! > future.resetAt!!)
        assertEquals(1, LibraryMerge.merge(listOf(auth2, future), now).favorites.size)
    }

    @Test
    fun adoptRemoteReplacesLocal() {
        val (library, _) = SyncPlanner.adoptRemote(listOf(snapshot("R", LibraryState(favorites = listOf(fav("b", t(-50)))))), StatsState(), now)
        assertEquals(listOf("b"), library.favorites.map { it.id })
    }
}
