package io.github.emanschi.aniworldandroid.sync

import io.github.emanschi.aniworldandroid.core.json.SafeFile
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
    /**
     * Tägliche Kopie für den Fall, dass die Bibliothek beschädigt wird. Eigene Dateien, damit sie die Sicherungen
     * vor einer Entscheidung nicht verdrängen.
     */
    fun writeAutomatic(backup: LibraryBackup) {
        directory.mkdirs()
        val file = File(directory, "$AUTO_PREFIX${FORMAT.format(backup.createdAt)}.json")
        SafeFile.write(file, encode(backup))
        automatic().drop(KEEP_AUTOMATIC).forEach { it.delete() }
    }

    fun latestAutomatic(): LibraryBackup? = automatic().firstNotNullOfOrNull(::read)

    fun deleteAutomatic() = automatic().forEach { it.delete() }

    private fun automatic(): List<File> =
        directory.listFiles { f -> f.name.startsWith(AUTO_PREFIX) && f.name.endsWith(".json") }.orEmpty().sortedByDescending { it.name }

    private fun encode(b: LibraryBackup): String =
        SyncSnapshotJson.encode(SyncSnapshot(deviceId = "backup", deviceName = b.reason, writtenAt = b.createdAt, state = b.library, stats = b.stats))

    private fun read(file: File): LibraryBackup? = runCatching { SyncSnapshotJson.decode(file.readText()) }.getOrNull()
        ?.let { LibraryBackup(it.writtenAt, it.deviceName, it.state, it.stats) }

    fun write(backup: LibraryBackup) {
        directory.mkdirs()
        val stamp = FORMAT.format(backup.createdAt)
        var file = File(directory, "$PREFIX$stamp.json")
        var n = 1
        // Zwei Sicherungen in derselben Sekunde überschreiben sich nicht ("_1" sortiert nach ".json").
        while (file.exists()) file = File(directory, "$PREFIX${stamp}_${n++}.json")
        SafeFile.write(file, encode(backup))
        files().drop(KEEP_COUNT).forEach { it.delete() }
    }

    /** Neueste zuerst. */
    fun files(): List<File> =
        directory.listFiles { f -> f.name.startsWith(PREFIX) && f.name.endsWith(".json") }.orEmpty().sortedByDescending { it.name }

    fun latest(): LibraryBackup? = files().firstNotNullOfOrNull(::read)

    companion object {
        const val KEEP_COUNT = 5
        private const val KEEP_AUTOMATIC = 3
        private const val AUTO_PREFIX = "library-auto-"
        private const val PREFIX = "library-backup-"
        private val FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HHmmss").withZone(ZoneOffset.UTC)
    }
}
