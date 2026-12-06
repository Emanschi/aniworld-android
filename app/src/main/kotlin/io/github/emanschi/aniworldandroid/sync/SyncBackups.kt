package io.github.emanschi.aniworldandroid.sync

import io.github.emanschi.aniworldandroid.core.library.LibraryState
import io.github.emanschi.aniworldandroid.core.stats.StatsState
import io.github.emanschi.aniworldandroid.core.sync.SyncSnapshot
import io.github.emanschi.aniworldandroid.core.sync.SyncSnapshotJson
import java.io.File
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/** Eine Kopie von Bibliothek und Statistik, angelegt bevor der Abgleich Daten ersetzt oder entfernt. */
data class LibraryBackup(val createdAt: Instant, val reason: String, val library: LibraryState, val stats: StatsState)

/**
 * Schreibt `library-backup-<Zeit>.json` in den App-Ordner und behält die neuesten [KEEP_COUNT]
 * (Gegenstück zu `LibraryBackupStore`). Gespeichert im Format eines Sync-Stands.
 */
class SyncBackups(private val directory: File) {
    fun write(backup: LibraryBackup) {
        directory.mkdirs()
        val stamp = FORMAT.format(backup.createdAt)
        var file = File(directory, "$PREFIX$stamp.json")
        var n = 1
        // Zwei Sicherungen in derselben Sekunde überschreiben sich nicht ("_1" sortiert nach ".json").
        while (file.exists()) file = File(directory, "$PREFIX${stamp}_${n++}.json")
        val snapshot = SyncSnapshot(deviceId = "backup", deviceName = backup.reason, writtenAt = backup.createdAt, state = backup.library, stats = backup.stats)
        file.writeText(SyncSnapshotJson.encode(snapshot))
        files().drop(KEEP_COUNT).forEach { it.delete() }
    }

    /** Neueste zuerst. */
    fun files(): List<File> =
        directory.listFiles { f -> f.name.startsWith(PREFIX) && f.name.endsWith(".json") }.orEmpty().sortedByDescending { it.name }

    fun latest(): LibraryBackup? = files().firstNotNullOfOrNull { f ->
        runCatching { SyncSnapshotJson.decode(f.readText()) }.getOrNull()
            ?.let { LibraryBackup(it.writtenAt, it.deviceName, it.state, it.stats) }
    }

    companion object {
        const val KEEP_COUNT = 5
        private const val PREFIX = "library-backup-"
        private val FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HHmmss").withZone(ZoneOffset.UTC)
    }
}
