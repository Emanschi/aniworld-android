package io.github.emanschi.aniworldandroid.sync

import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.Settings
import io.github.emanschi.aniworldandroid.core.diagnostics.EventLog
import io.github.emanschi.aniworldandroid.core.diagnostics.LogStep
import io.github.emanschi.aniworldandroid.core.library.LibraryState
import io.github.emanschi.aniworldandroid.core.stats.StatsState
import io.github.emanschi.aniworldandroid.core.sync.LibraryMerge
import io.github.emanschi.aniworldandroid.core.sync.SettingEntry
import io.github.emanschi.aniworldandroid.core.sync.SyncConflictChoice
import io.github.emanschi.aniworldandroid.core.sync.SyncDevice
import io.github.emanschi.aniworldandroid.core.sync.SyncLosses
import io.github.emanschi.aniworldandroid.core.sync.SyncPlanner
import io.github.emanschi.aniworldandroid.core.sync.SyncReason
import io.github.emanschi.aniworldandroid.core.sync.SyncSnapshot
import io.github.emanschi.aniworldandroid.core.sync.SyncSnapshotJson
import io.github.emanschi.aniworldandroid.core.sync.SyncStateSummary
import io.github.emanschi.aniworldandroid.core.sync.SyncStore
import io.github.emanschi.aniworldandroid.core.sync.WebDavAccount
import io.github.emanschi.aniworldandroid.core.sync.WebDavException
import io.github.emanschi.aniworldandroid.core.sync.WebDavStore
import io.github.emanschi.aniworldandroid.core.stats.StatsMerge
import io.github.emanschi.aniworldandroid.data.LibraryRepository
import io.github.emanschi.aniworldandroid.data.StatsRepository
import kotlinx.coroutines.CancellationException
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
import okhttp3.OkHttpClient
import java.io.File
import java.io.IOException
import java.net.UnknownHostException
import java.time.Duration
import java.time.Instant
import javax.net.ssl.SSLException

/** Was die Rückfrage „Gespeicherte Stände unterscheiden sich“ anzeigt. */
data class SyncConflict(
    val local: SyncStateSummary,
    val remote: SyncStateSummary,
    val losses: SyncLosses,
    val reasons: List<SyncReason>,
    val remoteSnapshots: List<SyncSnapshot>,
    /** Die anderen Daten kommen aus einer importierten Datei, nicht aus dem Abgleich. */
    val fromFile: Boolean = false,
)

/** Wohin abgeglichen wird. */
enum class SyncKind { Folder, WebDav }

/** Beim Start war eine gespeicherte Datei unlesbar. */
data class StorageDamage(val library: Boolean, val stats: Boolean, val backupAt: Instant?)

data class SyncUiState(
    val kind: SyncKind? = null,
    val folderName: String? = null,
    val isSyncing: Boolean = false,
    val lastSyncAt: Instant? = null,
    val lastError: String? = null,
    val devices: List<SyncDevice> = emptyList(),
    val conflict: SyncConflict? = null,
    val lastBackupAt: Instant? = null,
    val showOnboarding: Boolean = false,
    val damage: StorageDamage? = null,
    /** Kurze Rückmeldung nach Import oder Export. */
    val notice: String? = null,
) {
    val isConfigured: Boolean get() = kind != null
}

/**
 * Gleicht Bibliothek, Statistik und Einstellungen mit anderen Geräten ab (Gegenstück zu `LibrarySyncService`):
 * über einen per Storage Access Framework gewählten Ordner oder einen eigenen Online-Speicher (WebDAV). Jedes Gerät schreibt seine eigene Datei; beim Lesen werden alle
 * zusammengeführt. Würde das lokale Daten entfernen, wird nichts angewendet, bis der User entschieden hat.
 */
class SyncService(
    context: Context,
    private val library: LibraryRepository,
    private val stats: StatsRepository,
    private val settings: SettingsSync,
    private val log: EventLog,
) {
    private enum class Mode { Full, WriteOnly }

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("sync", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val backups = SyncBackups(appContext.filesDir)
    private val credentials = WebDavCredentials(File(appContext.noBackupFilesDir, "webdav"))
    private val webDavClient by lazy { OkHttpClient() }
    private var webDav: WebDavAccount? = credentials.load()

    /**
     * Die Bibliothek war beim Start beschädigt: Bis zum ersten vollständigen Abgleich wird auch die eigene Datei
     * gelesen und nichts geschrieben, sonst überschriebe der leere Stand die letzte gute Kopie.
     */
    private var recovering = library.wasDamaged || stats.wasDamaged || (kind() != null && prefs.getBoolean(KEY_RECOVERING, false))
        set(value) {
            field = value
            prefs.edit().putBoolean(KEY_RECOVERING, value).apply()
        }

    private val _state = MutableStateFlow(
        SyncUiState(
            kind = kind(),
            folderName = targetName(),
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
    private var lastWrittenSettings: Map<String, SettingEntry>? = null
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
        settings.onChange = { libraryDidChange() }
        library.onReset = { backups.deleteAutomatic() }
        val backupAt = backups.latest()?.createdAt
        val offer = kind() == null && !prefs.getBoolean(KEY_DISMISSED, false)
        // Gemerkt, falls die App vor dem Abgleich beendet wird und die Datei beim nächsten Start wieder lesbar (aber leer) ist.
        if (recovering) recovering = true
        val damage = if (library.wasDamaged || stats.wasDamaged) {
            log.addError(LogStep.FileDamaged, null)
            StorageDamage(library.wasDamaged, stats.wasDamaged, newestBackup()?.createdAt)
        } else {
            null
        }
        _state.update { it.copy(lastBackupAt = backupAt, showOnboarding = offer && damage == null, damage = damage) }
        backUpDaily()
    }

    /** Einmal am Tag eine Kopie, damit es nach einer beschädigten Datei etwas zum Wiederherstellen gibt. */
    private fun backUpDaily() {
        if (recovering) return
        val state = library.exportState()
        if (state.favorites.isEmpty() && state.history.isEmpty() && state.progress.isEmpty()) return
        val now = Instant.now()
        val statsState = stats.exportState()
        scope.launch(Dispatchers.IO) {
            val last = backups.latestAutomatic()?.createdAt
            if (last != null && Duration.between(last, now) < Duration.ofDays(1)) return@launch
            runCatching { backups.writeAutomatic(LibraryBackup(now, "Automatisch", state, statsState)) }
        }
    }

    private fun newestBackup(): LibraryBackup? =
        listOfNotNull(backups.latest(), backups.latestAutomatic()).maxByOrNull { it.createdAt }

    /** Nach einer beschädigten Datei: neueste Sicherung mit dem zusammenführen, was inzwischen da ist. */
    fun recoverFromBackup() {
        val backup = newestBackup()
        _state.update { it.copy(damage = null) }
        if (backup == null) return
        library.apply(LibraryMerge.merge(listOf(library.exportState(), backup.library), Instant.now()))
        stats.apply(StatsMerge.merge(listOf(stats.exportState(), backup.stats), Instant.now()))
        library.flush()
        stats.flush()
        requestSync(Mode.Full, force = true)
    }

    fun dismissDamage() {
        _state.update { it.copy(damage = null) }
        // Die Kopie daneben bleibt; die Datei selbst wird lesbar, sonst käme die Meldung bei jedem Start wieder.
        if (library.wasDamaged) library.flush()
        if (stats.wasDamaged) stats.flush()
        if (kind() == null) recovering = false
    }

    fun dismissNotice() = _state.update { it.copy(notice = null) }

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
        webDav = null
        credentials.clear()
        targetChanged()
    }

    /**
     * Prüft die Zugangsdaten eines Online-Speichers und stellt den Abgleich darauf um. Gibt eine Fehlermeldung
     * zurück oder null, wenn alles geklappt hat.
     */
    suspend fun connectWebDav(account: WebDavAccount): String? {
        val connected = withContext(Dispatchers.IO) {
            try {
                Result.success(WebDavStore(account, webDavClient).connect().also(credentials::save))
            } catch (e: Exception) {
                Result.failure(e)
            }
        }.getOrElse { return message(it) }
        releaseFolder()
        prefs.edit().remove(KEY_TREE).remove(KEY_FOLDER_NAME).putBoolean(KEY_DISMISSED, true).apply()
        webDav = connected
        targetChanged()
        return null
    }

    private fun targetChanged() {
        lastRemoteSnapshots = emptyList()
        lastWrittenState = null
        lastWrittenStatsRevision = null
        lastWrittenSettings = null
        _state.update { it.copy(kind = kind(), folderName = targetName(), showOnboarding = false, conflict = null, lastError = null, devices = emptyList()) }
        requestSync(Mode.Full, force = true)
    }

    private fun releaseFolder() {
        treeUri()?.let { runCatching { appContext.contentResolver.releasePersistableUriPermission(it, SyncFolder.PERMISSION_FLAGS) } }
    }

    // Export und Import

    /** Schreibt alles in eine Datei, z. B. für den Umzug auf ein neues Handy. */
    fun export(uri: Uri) {
        val now = Instant.now()
        val snapshot = SyncSnapshot(
            deviceId = deviceId, deviceName = deviceName, writtenAt = now,
            state = library.exportState(), stats = stats.exportState(), settings = settings.exportAll(now),
        )
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val out = appContext.contentResolver.openOutputStream(uri, "wt") ?: error("nicht schreibbar")
                    out.use { it.write(SyncSnapshotJson.encode(snapshot).toByteArray()) }
                }.isSuccess
            }
            _state.update { it.copy(notice = if (ok) "Deine Daten wurden gespeichert." else "Die Datei konnte nicht geschrieben werden.") }
        }
    }

    /** Führt eine exportierte Datei (oder die Sync-Datei eines Geräts) mit diesem Gerät zusammen. */
    fun import(uri: Uri) {
        scope.launch {
            val snapshot = withContext(Dispatchers.IO) {
                runCatching {
                    appContext.contentResolver.openInputStream(uri)?.use { it.readBytes().decodeToString() }?.let(SyncSnapshotJson::decode)
                }.getOrNull()
            }
            if (snapshot == null || snapshot.schemaVersion > SyncSnapshot.CURRENT_SCHEMA_VERSION) {
                val text = if (snapshot == null) "Das ist keine Sicherung von AniWorld." else "Diese Datei stammt aus einer neueren App-Version."
                _state.update { it.copy(notice = text) }
                return@launch
            }
            val plan = SyncPlanner.plan(library.exportState(), stats.exportState(), deviceName, listOf(snapshot))
            if (plan.needsDecision) {
                _state.update {
                    it.copy(conflict = SyncConflict(plan.local, plan.remote, plan.losses, plan.reasons, listOf(snapshot), fromFile = true))
                }
                return@launch
            }
            library.apply(plan.merged)
            stats.apply(plan.mergedStats)
            settings.merge(listOf(snapshot.settings), complete = false)
            library.flush()
            _state.update { it.copy(notice = "Die Daten wurden übernommen.") }
            requestSync(Mode.Full, force = true)
        }
    }

    fun skipOnboarding() {
        prefs.edit().putBoolean(KEY_DISMISSED, true).apply()
        _state.update { it.copy(showOnboarding = false) }
    }

    /** Schaltet den Abgleich aus; die lokalen Daten bleiben. */
    fun disable() {
        releaseFolder()
        webDav = null
        credentials.clear()
        prefs.edit().remove(KEY_TREE).remove(KEY_FOLDER_NAME).remove(KEY_LAST_SYNC).putBoolean(KEY_DISMISSED, true).apply()
        debounceJob?.cancel()
        lastRemoteSnapshots = emptyList()
        lastWrittenState = null
        lastWrittenStatsRevision = null
        lastWrittenSettings = null
        _state.update { SyncUiState(lastBackupAt = it.lastBackupAt) }
    }

    fun syncNow() = requestSync(Mode.Full, force = true)

    // Rückfrage und Sicherungen

    fun resolveConflict(choice: SyncConflictChoice) {
        val info = _state.value.conflict ?: return
        _state.update { it.copy(conflict = null) }
        if (info.fromFile && choice == SyncConflictChoice.KeepLocal) return
        val now = Instant.now()
        val local = library.exportState()
        val localStats = stats.exportState()
        val remoteStates = info.remoteSnapshots.map { it.state }
        val remoteStats = info.remoteSnapshots.map { it.stats }
        val remoteSettings = info.remoteSnapshots.map { it.settings }
        // Was jetzt passiert, kann lokale Daten entfernen: vorher sichern.
        val reason = when (choice) {
            SyncConflictChoice.Merge -> "Vor dem Zusammenführen"
            SyncConflictChoice.AdoptRemote -> "Vor dem Übernehmen der anderen Daten"
            SyncConflictChoice.KeepLocal -> "Vor dem Behalten dieses Geräts"
        }
        writeBackup(reason, local, localStats)
        when (choice) {
            SyncConflictChoice.Merge -> {
                library.apply(LibraryMerge.merge(listOf(local) + remoteStates, now))
                stats.apply(StatsMerge.merge(listOf(localStats) + remoteStats, now))
                settings.merge(remoteSettings, complete = false)
            }
            SyncConflictChoice.AdoptRemote -> {
                val (lib, st) = SyncPlanner.adoptRemote(info.remoteSnapshots, localStats, now)
                library.apply(lib)
                stats.apply(st)
                settings.adopt(remoteSettings)
            }
            SyncConflictChoice.KeepLocal -> {
                library.apply(SyncPlanner.assertLocal(local, remoteStates, now))
                stats.assertLocal(floor = remoteStats.mapNotNull { it.resetAt }.maxOrNull())
                settings.assertLocal(remoteSettings)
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
        if (kind() == null) return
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
        if (kind() == null) return
        if (_state.value.isSyncing) {
            // Danach erneut; ein vollständiger Abgleich ersetzt ein reines Schreiben.
            if (queuedMode != Mode.Full) queuedMode = mode
            return
        }
        scope.launch { run(mode, force) }
    }

    private fun store(): SyncStore? =
        webDav?.let { WebDavStore(it, webDavClient) } ?: treeUri()?.let { SyncFolder(appContext, it) }

    private fun kind(): SyncKind? = when {
        webDav != null -> SyncKind.WebDav
        treeUri() != null -> SyncKind.Folder
        else -> null
    }

    private fun targetName(): String? =
        webDav?.let { listOf(it.host, it.folder.trim('/')).filter(String::isNotEmpty).joinToString("/") } ?: prefs.getString(KEY_FOLDER_NAME, null)

    private suspend fun run(requested: Mode, force: Boolean) {
        if (kind() == null) return
        // Erst die Frage zur importierten Datei beantworten, sonst ginge sie verloren.
        if (_state.value.isSyncing || _state.value.conflict?.fromFile == true) return
        val mode = if (recovering) Mode.Full else requested
        _state.update { it.copy(isSyncing = true) }
        val ownId = deviceId
        try {
            // Hier drin, damit auch ein unbrauchbares Ziel nur als Fehler in den Einstellungen landet.
            val folder = checkNotNull(store())
            if (mode == Mode.Full) {
                val read = withContext(Dispatchers.IO) { folder.readRemote(if (recovering) "" else ownId) }
                val remote = read.snapshots
                lastRemoteSnapshots = remote
                // Mit dem jetzigen lokalen Stand vergleichen (er kann sich beim Lesen geändert haben).
                val plan = SyncPlanner.plan(library.exportState(), stats.exportState(), deviceName, remote)
                if (plan.needsDecision) {
                    _state.update { it.copy(conflict = SyncConflict(plan.local, plan.remote, plan.losses, plan.reasons, remote)) }
                } else {
                    _state.update { it.copy(conflict = null) }
                    library.apply(plan.merged)
                    stats.apply(plan.mergedStats)
                    settings.merge(remote.map { it.settings }, complete = read.complete)
                    if (read.complete) recovering = false
                }
                val devices = remote.filter { it.deviceId != ownId }.map { SyncDevice(it.deviceId, it.deviceName, it.writtenAt) }.sortedByDescending { it.writtenAt }
                _state.update { it.copy(devices = devices) }
            }
            // Solange der User nicht entschieden hat, bleibt die eigene Datei, wie sie ist.
            val current = library.exportState()
            val revision = stats.localRevision
            val ownSettings = settings.export()
            val stale = lastWriteAt?.let { Duration.between(it, Instant.now()) > HEARTBEAT } ?: true
            val changed = current != lastWrittenState || revision != lastWrittenStatsRevision || ownSettings != lastWrittenSettings
            if (_state.value.conflict == null && !recovering && (force || stale || changed)) {
                val snapshot = SyncSnapshot(
                    deviceId = ownId, deviceName = deviceName, writtenAt = Instant.now(),
                    state = current, stats = stats.exportOwnState(), settings = ownSettings,
                )
                withContext(Dispatchers.IO) { folder.write(snapshot) }
                lastWrittenState = current
                lastWrittenStatsRevision = revision
                lastWrittenSettings = ownSettings
                lastWriteAt = Instant.now()
            }
            val now = Instant.now()
            val finished = mode == Mode.Full && _state.value.conflict == null
            if (finished) prefs.edit().putLong(KEY_LAST_SYNC, now.toEpochMilli()).apply()
            _state.update { it.copy(lastError = null, lastSyncAt = if (finished) now else it.lastSyncAt) }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            log.addError(LogStep.SyncFailed, e)
            _state.update { it.copy(lastError = message(e)) }
        }
        _state.update { it.copy(isSyncing = false) }
        queuedMode?.let {
            queuedMode = null
            run(it, false)
        }
    }

    private fun message(e: Throwable): String = when (e) {
        is SyncFolder.Unavailable, is SyncFolder.NotWritable, is WebDavException -> e.message.orEmpty()
        is UnknownHostException -> "Der Speicher ist nicht erreichbar. Prüfe die Adresse und deine Internetverbindung."
        is SSLException -> "Die Verbindung zum Speicher ist nicht sicher (Zertifikat ungültig)."
        is IOException -> "Der Speicher antwortet gerade nicht. Versuche es später noch einmal."
        else -> "Der Abgleich ist fehlgeschlagen" + (e.message?.let { " ($it)" } ?: ".")
    }

    private fun treeUri(): Uri? = prefs.getString(KEY_TREE, null)?.let(Uri::parse)

    private companion object {
        const val KEY_TREE = "treeUri"
        const val KEY_FOLDER_NAME = "folderName"
        const val KEY_RECOVERING = "recovering"
        const val KEY_DISMISSED = "onboardingDismissed"
        const val KEY_LAST_SYNC = "lastSyncAt"
        const val DEBOUNCE_MILLIS = 5_000L
        const val MAX_DEBOUNCE_MILLIS = 60_000L
        val HEARTBEAT: Duration = Duration.ofHours(1)
    }
}
