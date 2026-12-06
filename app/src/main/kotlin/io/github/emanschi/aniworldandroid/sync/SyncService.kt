package io.github.emanschi.aniworldandroid.sync

import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.Settings
import io.github.emanschi.aniworldandroid.core.library.LibraryState
import io.github.emanschi.aniworldandroid.core.stats.StatsState
import io.github.emanschi.aniworldandroid.core.sync.LibraryMerge
import io.github.emanschi.aniworldandroid.core.sync.SyncConflictChoice
import io.github.emanschi.aniworldandroid.core.sync.SyncDevice
import io.github.emanschi.aniworldandroid.core.sync.SyncLosses
import io.github.emanschi.aniworldandroid.core.sync.SyncPlanner
import io.github.emanschi.aniworldandroid.core.sync.SyncReason
import io.github.emanschi.aniworldandroid.core.sync.SyncSnapshot
import io.github.emanschi.aniworldandroid.core.sync.SyncStateSummary
import io.github.emanschi.aniworldandroid.core.stats.StatsMerge
import io.github.emanschi.aniworldandroid.data.LibraryRepository
import io.github.emanschi.aniworldandroid.data.StatsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Duration
import java.time.Instant

/** Was die Rückfrage „Gespeicherte Stände unterscheiden sich“ anzeigt. */
data class SyncConflict(
    val local: SyncStateSummary,
    val remote: SyncStateSummary,
    val losses: SyncLosses,
    val reasons: List<SyncReason>,
    val remoteSnapshots: List<SyncSnapshot>,
)

data class SyncUiState(
    val isConfigured: Boolean = false,
    val folderName: String? = null,
    val isSyncing: Boolean = false,
    val lastSyncAt: Instant? = null,
    val lastError: String? = null,
    val devices: List<SyncDevice> = emptyList(),
    val conflict: SyncConflict? = null,
    val lastBackupAt: Instant? = null,
    val showOnboarding: Boolean = false,
)

/**
 * Gleicht die Bibliothek über einen per Storage Access Framework gewählten Ordner mit anderen Geräten ab
 * (Gegenstück zu `LibrarySyncService`). Jedes Gerät schreibt seine eigene Datei; beim Lesen werden alle
 * zusammengeführt. Würde das lokale Daten entfernen, wird nichts angewendet, bis der User entschieden hat.
 */
class SyncService(
    context: Context,
    private val library: LibraryRepository,
    private val stats: StatsRepository,
) {
    private enum class Mode { Full, WriteOnly }

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("sync", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val backups = SyncBackups(appContext.filesDir)

    private val _state = MutableStateFlow(
        SyncUiState(
            isConfigured = treeUri() != null,
            folderName = prefs.getString(KEY_FOLDER_NAME, null),
            lastSyncAt = prefs.getLong(KEY_LAST_SYNC, 0).takeIf { it > 0 }?.let(Instant::ofEpochMilli),
        ),
    )
    val state: StateFlow<SyncUiState> = _state.asStateFlow()

    private var started = false
    private var debounceJob: Job? = null
    private var pendingSince: Instant? = null
    private var queuedMode: Mode? = null
    private var lastWrittenState: LibraryState? = null
    private var lastWrittenStatsRevision: Int? = null
    private var lastWriteAt: Instant? = null
    private var lastRemoteSnapshots: List<SyncSnapshot> = emptyList()

    val deviceId: String get() = stats.deviceId

    val deviceName: String
        get() = runCatching { Settings.Global.getString(appContext.contentResolver, Settings.Global.DEVICE_NAME) }.getOrNull()
            ?.takeIf { it.isNotBlank() } ?: Build.MODEL

    /** Einmal beim Start der App. */
    fun start() {
        if (started) return
        started = true
        library.onChange = { libraryDidChange() }
        stats.onChange = { scope.launch { libraryDidChange() } }
        val backupAt = backups.latest()?.createdAt
        val offer = treeUri() == null && !prefs.getBoolean(KEY_DISMISSED, false)
        _state.update { it.copy(lastBackupAt = backupAt, showOnboarding = offer) }
    }

    /** App kommt in den Vordergrund. */
    fun onForeground() = requestSync(Mode.Full)

    /** App geht in den Hintergrund. */
    fun onBackground() = requestSync(Mode.WriteOnly)

    // Einrichtung

    /** Der User hat einen Ordner gewählt. */
    fun configure(uri: Uri) {
        val resolver = appContext.contentResolver
        val name = runCatching {
            val doc = DocumentsContract.buildDocumentUriUsingTree(uri, DocumentsContract.getTreeDocumentId(uri))
            resolver.query(doc, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)
                ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        }.getOrNull()
        treeUri()?.takeIf { it != uri }?.let { old ->
            runCatching { resolver.releasePersistableUriPermission(old, SyncFolder.PERMISSION_FLAGS) }
        }
        val ok = runCatching { resolver.takePersistableUriPermission(uri, SyncFolder.PERMISSION_FLAGS) }.isSuccess
        if (!ok) {
            _state.update { it.copy(lastError = "Der Ordner konnte nicht gespeichert werden.") }
            return
        }
        prefs.edit().putString(KEY_TREE, uri.toString()).putString(KEY_FOLDER_NAME, name).putBoolean(KEY_DISMISSED, true).apply()
        lastRemoteSnapshots = emptyList()
        lastWrittenState = null
        lastWrittenStatsRevision = null
        _state.update { it.copy(isConfigured = true, folderName = name, showOnboarding = false, conflict = null, lastError = null, devices = emptyList()) }
        requestSync(Mode.Full, force = true)
    }

    fun skipOnboarding() {
        prefs.edit().putBoolean(KEY_DISMISSED, true).apply()
        _state.update { it.copy(showOnboarding = false) }
    }

    /** Schaltet den Abgleich aus; die lokalen Daten bleiben. */
    fun disable() {
        treeUri()?.let { runCatching { appContext.contentResolver.releasePersistableUriPermission(it, SyncFolder.PERMISSION_FLAGS) } }
        prefs.edit().remove(KEY_TREE).remove(KEY_FOLDER_NAME).remove(KEY_LAST_SYNC).putBoolean(KEY_DISMISSED, true).apply()
        debounceJob?.cancel()
        lastRemoteSnapshots = emptyList()
        lastWrittenState = null
        lastWrittenStatsRevision = null
        _state.update { SyncUiState(lastBackupAt = it.lastBackupAt) }
    }

    fun syncNow() = requestSync(Mode.Full, force = true)

    // Rückfrage und Sicherungen

    fun resolveConflict(choice: SyncConflictChoice) {
        val info = _state.value.conflict ?: return
        _state.update { it.copy(conflict = null) }
        val now = Instant.now()
        val local = library.exportState()
        val localStats = stats.exportState()
        val remoteStates = info.remoteSnapshots.map { it.state }
        val remoteStats = info.remoteSnapshots.map { it.stats }
        // Was jetzt passiert, kann lokale Daten entfernen: vorher sichern.
        val reason = when (choice) {
            SyncConflictChoice.Merge -> "Vor dem Zusammenführen"
            SyncConflictChoice.AdoptRemote -> "Vor dem Übernehmen aus dem Ordner"
            SyncConflictChoice.KeepLocal -> "Vor dem Behalten dieses Geräts"
        }
        writeBackup(reason, local, localStats)
        when (choice) {
            SyncConflictChoice.Merge -> {
                library.apply(LibraryMerge.merge(listOf(local) + remoteStates, now))
                stats.apply(StatsMerge.merge(listOf(localStats) + remoteStats, now))
            }
            SyncConflictChoice.AdoptRemote -> {
                val (lib, st) = SyncPlanner.adoptRemote(info.remoteSnapshots, localStats, now)
                library.apply(lib)
                stats.apply(st)
            }
            SyncConflictChoice.KeepLocal -> {
                library.apply(SyncPlanner.assertLocal(local, remoteStates, now))
                stats.assertLocal(floor = remoteStats.mapNotNull { it.resetAt }.maxOrNull())
            }
        }
        library.flush()
        requestSync(Mode.Full, force = true)
    }

    /** Spielt die neueste Sicherung zurück und macht dieses Gerät wieder maßgeblich. */
    fun restoreLastBackup(): Boolean {
        val backup = backups.latest() ?: return false
        _state.update { it.copy(conflict = null) }
        // Der jetzige Stand wird vorher gesichert, damit sich auch das Wiederherstellen rückgängig machen lässt.
        writeBackup("Vor dem Wiederherstellen", library.exportState(), stats.exportState())
        library.apply(SyncPlanner.assertLocal(backup.library, lastRemoteSnapshots.map { it.state }))
        stats.assertLocal(backup.stats, lastRemoteSnapshots.mapNotNull { it.stats.resetAt }.maxOrNull())
        library.flush()
        requestSync(Mode.Full, force = true)
        return true
    }

    private fun writeBackup(reason: String, library: LibraryState, stats: StatsState) {
        val backup = LibraryBackup(Instant.now(), reason, library, stats)
        if (runCatching { backups.write(backup) }.isSuccess) _state.update { it.copy(lastBackupAt = backup.createdAt) }
    }

    // Auslöser

    private fun libraryDidChange() {
        if (treeUri() == null) return
        val now = Instant.now()
        val since = pendingSince ?: now.also { pendingSince = it }
        val waited = Duration.between(since, now).toMillis()
        val delayMillis = (MAX_DEBOUNCE_MILLIS - waited).coerceIn(0, DEBOUNCE_MILLIS)
        debounceJob?.cancel()
        debounceJob = scope.launch {
            delay(delayMillis)
            pendingSince = null
            requestSync(Mode.WriteOnly)
        }
    }

    private fun requestSync(mode: Mode, force: Boolean = false) {
        if (treeUri() == null) return
        if (_state.value.isSyncing) {
            // Danach erneut; ein vollständiger Abgleich ersetzt ein reines Schreiben.
            if (queuedMode != Mode.Full) queuedMode = mode
            return
        }
        scope.launch { run(mode, force) }
    }

    private suspend fun run(mode: Mode, force: Boolean) {
        val tree = treeUri() ?: return
        if (_state.value.isSyncing) return
        _state.update { it.copy(isSyncing = true) }
        val folder = SyncFolder(appContext, tree)
        val ownId = deviceId
        try {
            if (mode == Mode.Full) {
                val remote = withContext(Dispatchers.IO) { folder.readRemote(ownId) }
                lastRemoteSnapshots = remote
                // Mit dem jetzigen lokalen Stand vergleichen (er kann sich beim Lesen geändert haben).
                val plan = SyncPlanner.plan(library.exportState(), stats.exportState(), deviceName, remote)
                if (plan.needsDecision) {
                    _state.update { it.copy(conflict = SyncConflict(plan.local, plan.remote, plan.losses, plan.reasons, remote)) }
                } else {
                    _state.update { it.copy(conflict = null) }
                    library.apply(plan.merged)
                    stats.apply(plan.mergedStats)
                }
                val devices = remote.map { SyncDevice(it.deviceId, it.deviceName, it.writtenAt) }.sortedByDescending { it.writtenAt }
                _state.update { it.copy(devices = devices) }
            }
            // Solange der User nicht entschieden hat, bleibt die eigene Datei, wie sie ist.
            val current = library.exportState()
            val revision = stats.localRevision
            val stale = lastWriteAt?.let { Duration.between(it, Instant.now()) > HEARTBEAT } ?: true
            if (_state.value.conflict == null && (force || stale || current != lastWrittenState || revision != lastWrittenStatsRevision)) {
                val snapshot = SyncSnapshot(deviceId = ownId, deviceName = deviceName, writtenAt = Instant.now(), state = current, stats = stats.exportOwnState())
                withContext(Dispatchers.IO) { folder.write(snapshot) }
                lastWrittenState = current
                lastWrittenStatsRevision = revision
                lastWriteAt = Instant.now()
            }
            val now = Instant.now()
            val finished = mode == Mode.Full && _state.value.conflict == null
            if (finished) prefs.edit().putLong(KEY_LAST_SYNC, now.toEpochMilli()).apply()
            _state.update { it.copy(lastError = null, lastSyncAt = if (finished) now else it.lastSyncAt) }
        } catch (e: Exception) {
            val message = when (e) {
                is SyncFolder.Unavailable, is SyncFolder.NotWritable -> e.message
                else -> "Der Abgleich ist fehlgeschlagen" + (e.message?.let { " ($it)" } ?: ".")
            }
            _state.update { it.copy(lastError = message) }
        }
        _state.update { it.copy(isSyncing = false) }
        queuedMode?.let {
            queuedMode = null
            run(it, false)
        }
    }

    private fun treeUri(): Uri? = prefs.getString(KEY_TREE, null)?.let(Uri::parse)

    private companion object {
        const val KEY_TREE = "treeUri"
        const val KEY_FOLDER_NAME = "folderName"
        const val KEY_DISMISSED = "onboardingDismissed"
        const val KEY_LAST_SYNC = "lastSyncAt"
        const val DEBOUNCE_MILLIS = 5_000L
        const val MAX_DEBOUNCE_MILLIS = 60_000L
        val HEARTBEAT: Duration = Duration.ofHours(1)
    }
}
