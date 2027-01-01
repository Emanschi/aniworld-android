package io.github.emanschi.aniworldandroid.update

import kotlinx.coroutines.delay
import java.lang.ref.WeakReference
import io.github.emanschi.aniworldandroid.core.diagnostics.LogStep
import io.github.emanschi.aniworldandroid.core.diagnostics.EventLog
import androidx.core.content.FileProvider
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import io.github.emanschi.aniworldandroid.core.http.HttpDefaults
import io.github.emanschi.aniworldandroid.core.update.AppUpdate
import io.github.emanschi.aniworldandroid.core.update.GitHubReleases
import io.github.emanschi.aniworldandroid.core.update.PatchNoteEntry
import io.github.emanschi.aniworldandroid.core.update.PatchNotes
import io.github.emanschi.aniworldandroid.notify.Notifier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Prüft GitHub auf neue Versionen (Gegenstück zu `AppUpdateChecker`) und installiert sie auf Knopfdruck:
 * die signierte APK aus dem Release wird geladen und an den System-Installer übergeben. Android prüft
 * dabei, dass sie mit demselben Schlüssel signiert ist wie die installierte App.
 */
class UpdateManager(context: Context, private val installedVersion: String, private val log: EventLog) {
    sealed interface CheckState {
        data object Idle : CheckState
        data object Checking : CheckState
        data object UpToDate : CheckState
        data class Available(val update: AppUpdate) : CheckState
        /** Offline, kein Release oder Limit der GitHub-API: nichts anzeigen. */
        data object Unavailable : CheckState
    }

    sealed interface InstallState {
        data object None : InstallState
        data class Downloading(val progress: Float?) : InstallState
        /**
         * An Android übergeben. [confirm] öffnet das Bestätigungsfenster (noch einmal); [waiting] heißt: Es ist
         * seit einer Weile nichts passiert, manche Geräte zeigen das Fenster nicht von selbst.
         */
        data class Installing(val confirm: Intent? = null, val waiting: Boolean = false) : InstallState
        /** Die App darf noch keine Updates installieren; der User muss es in den Einstellungen erlauben. */
        data object NeedsPermission : InstallState
        data class Failed(val message: String) : InstallState
    }

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("updates", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    private val _check = MutableStateFlow<CheckState>(CheckState.Idle)
    val check: StateFlow<CheckState> = _check.asStateFlow()
    private val _install = MutableStateFlow<InstallState>(InstallState.None)
    val install: StateFlow<InstallState> = _install.asStateFlow()

    /** Version, für die „Später“ gewählt wurde; der Hinweis kommt beim nächsten App-Start wieder. */
    private val _postponed = MutableStateFlow<String?>(null)
    val postponed: StateFlow<String?> = _postponed.asStateFlow()

    private var downloadJob: Job? = null
    private var waitJob: Job? = null
    @Volatile private var sessionId: Int? = null
    private var loadedApk: File? = null
    /** Aus diesem Fenster wurde das Update gestartet; einige Geräte lassen Fenster nur von dort aus öffnen. */
    private var screen = WeakReference<Context>(null)

    val version get() = installedVersion
    private val updatesDir get() = File(appContext.cacheDir, "updates")

    init {
        // Reste eines früheren Updates; eine gerade laufende Installation braucht ihre Datei noch.
        scope.launch(Dispatchers.IO) {
            val old = System.currentTimeMillis() - 24 * 60 * 60 * 1000L
            updatesDir.listFiles()?.filter { it.lastModified() < old }?.forEach { it.delete() }
        }
        prefs.getString(KEY_CACHE, null)?.let { body ->
            runCatching { GitHubReleases.parseLatest(body, installedVersion) }.getOrNull()
                ?.let { _check.value = CheckState.Available(it) }
        }
    }

    /** Prüft bei jedem App-Start; kurz hintereinander nur einmal pro Minute (außer [force]). */
    fun check(force: Boolean = false) {
        if (_check.value == CheckState.Checking) return
        val last = prefs.getLong(KEY_LAST_CHECK, 0)
        if (!force && System.currentTimeMillis() - last < THROTTLE_MILLIS) {
            if (_check.value == CheckState.Idle) _check.value = CheckState.Unavailable
            return
        }
        val previous = _check.value
        _check.value = CheckState.Checking
        scope.launch {
            _check.value = fetchLatest() ?: (previous as? CheckState.Available ?: CheckState.Unavailable)
        }
    }

    /** Fragt GitHub nach dem neuesten Release; `null` bei Fehlern (offline, Limit, kein Release). */
    private suspend fun fetchLatest(): CheckState? = withContext(Dispatchers.IO) {
        try {
            val request = Request.Builder()
                .url(GitHubReleases.API_LATEST)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "AniWorld-Android/$installedVersion")
                .build()
            client.newCall(request).execute().use { response ->
                prefs.edit().putLong(KEY_LAST_CHECK, System.currentTimeMillis()).apply()
                // 404 ohne Release, 403 beim Limit: still bleiben.
                if (!response.isSuccessful) return@use null
                val body = response.body.string()
                prefs.edit().putString(KEY_CACHE, body).apply()
                GitHubReleases.parseLatest(body, installedVersion)
                    ?.let { CheckState.Available(it) } ?: CheckState.UpToDate
            }
        } catch (e: Exception) {
            null
        }
    }

    /** Im Hintergrund: meldet eine neue Version einmal per Mitteilung (Gegenstück zu `checkAndNotify`). */
    suspend fun checkAndNotify() {
        val outcome = fetchLatest()
        if (outcome != null && _check.value != CheckState.Checking) _check.value = outcome
        val update = (outcome as? CheckState.Available)?.update ?: return
        if (prefs.getString(KEY_NOTIFIED, null) == update.version) return
        if (!Notifier.canNotify(appContext)) return
        Notifier.post(
            appContext, Notifier.CHANNEL_UPDATES, "app-update",
            "Update verfügbar: AniWorld ${update.version}", "Tippe, um die neue Version zu installieren.",
        )
        prefs.edit().putString(KEY_NOTIFIED, update.version).apply()
    }

    fun postpone() {
        _postponed.value = (_check.value as? CheckState.Available)?.update?.version
    }

    /** Lädt die APK des Updates und startet die Installation. */
    fun installUpdate(update: AppUpdate, from: Context) {
        val url = update.apkUrl ?: return
        screen = WeakReference(from)
        if (downloadJob?.isActive == true) return
        if (!canInstall()) {
            _install.value = InstallState.NeedsPermission
            return
        }
        downloadJob = scope.launch {
            _install.value = InstallState.Downloading(null)
            val file = File(updatesDir, "AniWorld-${update.version}.apk")
            val ok = withContext(Dispatchers.IO) {
                runCatching { download(url, file, update.apkSize) }.isSuccess
            }
            if (!ok) {
                _install.value = InstallState.Failed("Der Download ist fehlgeschlagen. Prüfe deine Verbindung und versuche es erneut.")
                return@launch
            }
            log.add(LogStep.UpdateLoaded)
            loadedApk = file
            _install.value = InstallState.Installing()
            watchForAnswer()
            withContext(Dispatchers.IO) { runCatching { startInstall(file) } }.exceptionOrNull()?.let {
                log.addError(LogStep.UpdateFailed, it)
                // Der andere Weg kommt ohne diese Schnittstelle aus.
                _install.value = InstallState.Installing(waiting = true)
            }
        }
    }

    /** Kommt keine Antwort, bietet die Oberfläche andere Wege an, statt endlos zu warten. */
    private fun watchForAnswer() {
        waitJob?.cancel()
        waitJob = scope.launch {
            delay(WAIT_MILLIS)
            val state = _install.value as? InstallState.Installing ?: return@launch
            if (state.confirm == null) log.addError(LogStep.UpdateSilent, null)
            _install.value = state.copy(waiting = true)
        }
    }

    /** Android will die Bestätigung des Users: Fenster öffnen und für einen zweiten Versuch merken. */
    internal fun onConfirmationNeeded(confirm: Intent) {
        if (_install.value !is InstallState.Installing) return
        log.add(LogStep.UpdateAsked)
        _install.value = InstallState.Installing(confirm)
        watchForAnswer()
        openConfirmation(screen.get() ?: appContext)
    }

    fun openConfirmation(from: Context) {
        val state = _install.value as? InstallState.Installing ?: return
        val confirm = state.confirm ?: return
        if (!open(from, Intent(confirm))) _install.value = state.copy(waiting = true)
    }

    /** Anderer Weg: die geladene APK wie aus einem Dateimanager öffnen. */
    fun openApk(from: Context) {
        val apk = loadedApk?.takeIf { it.isFile } ?: return run {
            _install.value = InstallState.Failed("Die geladene Datei ist nicht mehr da. Versuche es erneut.")
        }
        // Die erste Installation verwerfen, ihre Absage zählt dann nicht mehr.
        sessionId?.let { id -> sessionId = null; runCatching { appContext.packageManager.packageInstaller.abandonSession(id) } }
        waitJob?.cancel()
        log.add(LogStep.UpdateOtherWay)
        val uri = FileProvider.getUriForFile(appContext, "${appContext.packageName}.files", apk)
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        _install.value = if (open(from, intent)) InstallState.Installing(waiting = true)
        else InstallState.Failed("Android konnte die Datei nicht öffnen. Lade das Update über GitHub herunter.")
    }

    private fun open(from: Context, intent: Intent): Boolean =
        runCatching { from.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess

    fun cancelDownload() {
        downloadJob?.cancel()
        waitJob?.cancel()
        sessionId?.let { id -> sessionId = null; runCatching { appContext.packageManager.packageInstaller.abandonSession(id) } }
        _install.value = InstallState.None
    }

    fun resetInstallState() {
        if (_install.value !is InstallState.Downloading) _install.value = InstallState.None
    }

    fun canInstall(): Boolean = appContext.packageManager.canRequestPackageInstalls()

    /** Öffnet die System-Einstellung „Unbekannte Apps installieren“ für diese App. */
    fun openInstallPermissionSettings(context: Context) {
        val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${appContext.packageName}"))
        runCatching { context.startActivity(intent) }
        _install.value = InstallState.None
    }

    private suspend fun download(url: String, file: File, expectedSize: Long?) {
        require(GitHubReleases.isTrustedDownload(url))
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, file.name + ".part")
        val request = Request.Builder().url(url).header("User-Agent", HttpDefaults.USER_AGENT).build()
        client.newCall(request).execute().use { response ->
            check(response.isSuccessful) { "HTTP ${response.code}" }
            val total = response.body.contentLength().takeIf { it > 0 } ?: expectedSize
            response.body.byteStream().use { input ->
                tmp.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var done = 0L
                    var lastReport = 0L
                    while (true) {
                        kotlin.coroutines.coroutineContext.ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        done += read
                        if (total != null && done - lastReport > 256 * 1024) {
                            lastReport = done
                            _install.value = InstallState.Downloading((done.toFloat() / total).coerceIn(0f, 1f))
                        }
                    }
                }
            }
        }
        check(tmp.renameTo(file) || (file.delete() && tmp.renameTo(file)))
    }

    private fun startInstall(apk: File) {
        val installer = appContext.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(appContext.packageName)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
        }
        // Hängengebliebene Versuche von früher aufräumen.
        installer.mySessions.forEach { runCatching { installer.abandonSession(it.sessionId) } }
        val sessionId = installer.createSession(params)
        this.sessionId = sessionId
        installer.openSession(sessionId).use { session ->
            apk.inputStream().use { input ->
                session.openWrite("base.apk", 0, apk.length()).use { out ->
                    input.copyTo(out)
                    session.fsync(out)
                }
            }
            val intent = Intent(appContext, UpdateInstallReceiver::class.java)
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0)
            val pending = PendingIntent.getBroadcast(appContext, sessionId, intent, flags)
            session.commit(pending.intentSender)
        }
    }

    /** Rückmeldung des System-Installers. */
    internal fun onInstallStatus(session: Int, status: Int, message: String?) {
        if (session != sessionId) return // verworfen, weil inzwischen ein anderer Weg läuft
        sessionId = null
        waitJob?.cancel()
        if (status != PackageInstaller.STATUS_SUCCESS && status != PackageInstaller.STATUS_FAILURE_ABORTED) {
            log.addError(LogStep.UpdateFailed, null, "Code$status")
        }
        _install.value = when (status) {
            PackageInstaller.STATUS_SUCCESS -> InstallState.None
            PackageInstaller.STATUS_FAILURE_ABORTED -> InstallState.None
            PackageInstaller.STATUS_FAILURE_CONFLICT, PackageInstaller.STATUS_FAILURE_INCOMPATIBLE ->
                InstallState.Failed("Das Update passt nicht zur installierten App (andere Signatur). Lade es über GitHub herunter.")
            PackageInstaller.STATUS_FAILURE_STORAGE -> InstallState.Failed("Nicht genug Speicherplatz für das Update.")
            else -> InstallState.Failed("Die Installation ist fehlgeschlagen" + (message?.let { ": $it" } ?: "."))
        }
        cleanup()
    }

    private fun cleanup() {
        updatesDir.listFiles()?.forEach { it.delete() }
    }

    // ---- Patchnotes nach einem Update ----

    /** Neue Patchnotes seit dem letzten Start (nur nach einem Update, nicht bei Neuinstallation). */
    fun consumePatchNotes(hasExistingLibrary: Boolean): List<PatchNoteEntry>? {
        val all = loadPatchNotes()
        val stored = prefs.getStringSet(KEY_SEEN_NOTES, null)
        val result = PatchNotes.pending(all, stored.orEmpty(), wasInstalled = stored != null || hasExistingLibrary)
        prefs.edit().putStringSet(KEY_SEEN_NOTES, result.seen).apply()
        return result.entries
    }

    fun loadPatchNotes(): List<PatchNoteEntry> = runCatching {
        appContext.assets.open("patchnotes.json").bufferedReader().use { PatchNotes.parse(it.readText()) }
    }.getOrDefault(emptyList())

    companion object {
        private const val KEY_LAST_CHECK = "lastCheck"
        private const val KEY_CACHE = "cachedRelease"
        private const val KEY_SEEN_NOTES = "seenPatchNotes"
        private const val KEY_NOTIFIED = "notifiedVersion"
        private const val THROTTLE_MILLIS = 60_000L

        /** So lange braucht auch ein langsames Gerät, um die Datei zu übernehmen und nachzufragen. */
        private const val WAIT_MILLIS = 12_000L
    }
}
