package io.github.emanschi.aniworldandroid.core.sync

import io.github.emanschi.aniworldandroid.core.library.IntroLength
import io.github.emanschi.aniworldandroid.core.library.LibraryState
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant

/** Portiert aus `SettingsMergeTests` und den Intro-Dauer-Tests (iOS). */
class SettingsMergeTest {
    private val now = Instant.ofEpochSecond(1_780_000_000)
    private val settings = listOf(
        SyncedSetting.bool("on"), SyncedSetting.int("days", 1..7), SyncedSetting.text("mode", listOf("ask", "off")),
        SyncedSetting.items("order", listOf("a", "b")),
    )
    private fun b(v: Boolean, at: Long) = SettingEntry(SettingValue.Bool(v), now.plusSeconds(at))
    private fun i(v: Int, at: Long) = SettingEntry(SettingValue.Number(v), now.plusSeconds(at))
    private fun s(v: String, at: Long) = SettingEntry(SettingValue.Text(v), now.plusSeconds(at))
    private fun l(v: String, at: Long) = SettingEntry(SettingValue.Items(v.split(',')), now.plusSeconds(at))
    private fun merge(local: Map<String, SettingEntry>, vararg remote: Map<String, SettingEntry>) =
        SettingsMerge.merge(local, remote.toList(), settings, now)

    @Test
    fun valuesKeepTheirTypeInJson() {
        val entries = mapOf("on" to b(true, 0), "days" to i(1, 0), "mode" to s("ask", 0), "order" to l("b,a", 0))
        val snapshot = SyncSnapshot(deviceId = "A", deviceName = "", writtenAt = now, state = LibraryState(), settings = entries)
        assertEquals(entries, SyncSnapshotJson.decode(SyncSnapshotJson.encode(snapshot))!!.settings)
        assertTrue(SyncSnapshotJson.decode("""{"schemaVersion":1,"deviceID":"B"}""")!!.settings.isEmpty())
        val odd = """{"schemaVersion":1,"deviceID":"B","settings":{"x":{"value":{}},"on":{"value":false,"updatedAt":5}}}"""
        assertEquals(setOf("on"), SyncSnapshotJson.decode(odd)!!.settings.keys)
    }

    @Test
    fun newestChangeWinsInAnyOrder() {
        val a = mapOf("on" to b(true, -10), "days" to i(2, -50))
        val c = mapOf("on" to b(false, -20), "days" to i(5, -40))
        val expected = mapOf("on" to a.getValue("on"), "days" to c.getValue("days"))
        assertEquals(expected, merge(a, c))
        assertEquals(expected, merge(c, a))
        val x = mapOf("on" to b(true, 0))
        val y = mapOf("on" to b(false, 0))
        assertEquals(merge(x, y), merge(y, x))
    }

    @Test
    fun firstSyncedDeviceSetsTheStartValue() {
        val phone = SettingsMerge.track(mapOf("on" to SettingValue.Bool(true)), null, now)
        val synced = merge(phone)
        assertEquals(b(true, 0), synced["on"])
        assertEquals(phone, SettingsMerge.merge(phone, emptyList(), settings, now, complete = false))
        val later = now.plusSeconds(86_400)
        val pad = SettingsMerge.track(mapOf("on" to SettingValue.Bool(false), "days" to SettingValue.Number(3)), null, later)
        val padSynced = SettingsMerge.merge(pad, listOf(synced), settings, later)
        assertEquals(synced["on"], padSynced["on"])
        assertEquals(i(3, 86_400), padSynced["days"])
    }

    @Test
    fun trackDatesOnlyRealChanges() {
        val known = mapOf("on" to b(true, -10), "days" to i(3, 500))
        assertEquals(known, SettingsMerge.track(mapOf("on" to SettingValue.Bool(true), "days" to SettingValue.Number(3)), known, now))
        val changed = SettingsMerge.track(mapOf("on" to SettingValue.Bool(false), "days" to SettingValue.Number(4)), known, now)
        assertEquals(b(false, 0), changed["on"])
        assertTrue(changed.getValue("days").updatedAt > known.getValue("days").updatedAt)
    }

    @Test
    fun invalidValuesAreIgnoredAndChoicesApply() {
        val remote = mapOf("on" to s("x", 9), "days" to i(99, 9), "mode" to s("new", 9), "order" to l("c", 9), "future" to b(true, 9))
        val local = mapOf("mode" to s("off", -9))
        assertEquals(local, merge(local, remote))
        val mine = mapOf("on" to b(true, 10), "days" to i(1, 0))
        assertEquals(mapOf("on" to b(false, 5), "days" to i(1, 0)), SettingsMerge.adopt(mine, listOf(mapOf("on" to b(false, 5))), settings))
        val ahead = mapOf("on" to b(false, 900))
        val kept = SettingsMerge.assertLocal(mine, listOf(ahead), now)
        assertEquals(SettingValue.Bool(true), merge(ahead, kept)["on"]!!.value)
    }

    @Test
    fun introLengths() {
        fun length(sec: Int, at: Long, ep: Int? = null) = IntroLength("a", ep?.let { 1 }, ep, sec, now.plusSeconds(at))
        val a = LibraryState(introLengths = listOf(length(80, -100), length(60, -10, 2)))
        val c = LibraryState(introLengths = listOf(length(95, -50)))
        val merged = LibraryMerge.merge(listOf(a, c), now)
        assertEquals(merged, LibraryMerge.merge(listOf(c, a), now))
        assertEquals(listOf(60, 95), merged.introLengths.map { it.seconds }.sorted())
        val removed = LibraryState(introLengthTombstones = mapOf("a|series" to now.minusSeconds(5)))
        assertEquals(listOf(60), LibraryMerge.merge(listOf(merged, removed), now).introLengths.map { it.seconds })
        val snapshot = SyncSnapshot(deviceId = "A", deviceName = "", writtenAt = now, state = merged)
        assertEquals(merged, SyncSnapshotJson.decode(SyncSnapshotJson.encode(snapshot))!!.state)
        val kept = SyncPlanner.assertLocal(a, listOf(LibraryState(resetAt = now.minusSeconds(1))), now)
        assertEquals(2, kept.introLengths.size)
        assertEquals(90, IntroLength.measured(61.2, 150.9))
        assertNull(IntroLength.measured(100.0, 90.0))
        assertNull(IntroLength.measured(0.0, 2.0))
        assertNull(IntroLength.measured(0.0, 900.0))
    }
}
