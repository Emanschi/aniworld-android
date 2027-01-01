package io.github.emanschi.aniworldandroid.notify

import android.app.ActivityManager
import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import io.github.emanschi.aniworldandroid.AniworldApplication
import io.github.emanschi.aniworldandroid.core.notify.StreakReminders
import io.github.emanschi.aniworldandroid.data.SettingsRepository
import io.github.emanschi.aniworldandroid.data.StatsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.TimeUnit

/** Regelmäßige Prüfung im Hintergrund (Gegenstück zum `BGAppRefreshTask`): neue Folgen, App-Updates und Ankündigungen. */
class RefreshWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val container = (applicationContext as AniworldApplication).container
        val s = container.settings.current
        if (s.notifyNewEpisodes) container.episodeWatcher.runAuto()
        if (s.notifyAppUpdates) container.updates.checkAndNotify()
        // Ist die App offen, erscheint dort die Ankündigung selbst.
        if (s.notifyAnnouncements && !isAppOpen()) {
            container.announcements.checkAndNotify()
        }
        return Result.success()
    }

    private fun isAppOpen(): Boolean {
        val info = ActivityManager.RunningAppProcessInfo().also(ActivityManager::getMyMemoryState)
        return info.importance == ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
    }

    companion object {
        private const val NAME = "refresh"

        /** Plant die Prüfung alle drei Stunden (mit Netz) bzw. bricht sie ab, wenn nichts davon an ist. */
        fun schedule(context: Context, settings: SettingsRepository) {
            val work = WorkManager.getInstance(context)
            val s = settings.current
            if (!s.notifyNewEpisodes && !s.notifyAppUpdates && !s.notifyAnnouncements) {
                work.cancelUniqueWork(NAME)
                return
            }
            val request = PeriodicWorkRequestBuilder<RefreshWorker>(3, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setInitialDelay(1, TimeUnit.HOURS)
                .build()
            work.enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.KEEP, request)
        }
    }
}

/** Zeigt eine geplante Streak-Erinnerung, sofern der Tag bis dahin nicht schon zählt. */
class StreakReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val container = (applicationContext as AniworldApplication).container
        if (!container.settings.current.streakReminders) return Result.success()
        val title = inputData.getString(KEY_TITLE) ?: return Result.success()
        val body = inputData.getString(KEY_BODY).orEmpty()
        // Wurde inzwischen geschaut, ist die Erinnerung für heute hinfällig.
        if (container.stats.streak().todayDone && inputData.getBoolean(KEY_TODAY_ONLY, true)) return Result.success()
        Notifier.post(applicationContext, Notifier.CHANNEL_STREAK, "streak", title, body)
        return Result.success()
    }

    companion object {
        const val KEY_TITLE = "title"
        const val KEY_BODY = "body"
        const val KEY_TODAY_ONLY = "todayOnly"
    }
}

/**
 * Plant die Streak-Erinnerungen für heute und die nächsten zwei Tage voraus (Gegenstück zu
 * `StreakReminderScheduler`). Wird bei jeder Änderung der Statistik und der Einstellungen neu berechnet.
 */
class StreakReminderScheduler(
    context: Context,
    private val stats: StatsRepository,
    private val settings: SettingsRepository,
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @OptIn(FlowPreview::class)
    fun start() {
        combine(stats.version, settings.state.map { it.streakReminders to it.streakReminderMinutes }.distinctUntilChanged()) { _, _ -> }
            .debounce(1_000)
            .onEach { reschedule() }
            .launchIn(scope)
    }

    fun reschedule() {
        val work = WorkManager.getInstance(appContext)
        work.cancelAllWorkByTag(TAG)
        val s = settings.current
        if (!s.streakReminders) return
        val now = Instant.now()
        for (reminder in StreakReminders.plan(stats.streak(now), now, s.streakReminderMinutes, ZoneId.systemDefault())) {
            val data = Data.Builder()
                .putString(StreakReminderWorker.KEY_TITLE, reminder.title)
                .putString(StreakReminderWorker.KEY_BODY, reminder.body)
                // Nur die Erinnerungen für heute entfallen, wenn heute schon geschaut wurde.
                .putBoolean(StreakReminderWorker.KEY_TODAY_ONLY, reminder.id.startsWith("0."))
                .build()
            val request = OneTimeWorkRequestBuilder<StreakReminderWorker>()
                .setInitialDelay(Duration.between(now, reminder.at).toMillis(), TimeUnit.MILLISECONDS)
                .setInputData(data)
                .addTag(TAG)
                .build()
            work.enqueueUniqueWork("streak.${reminder.id}", ExistingWorkPolicy.REPLACE, request)
        }
    }

    private companion object {
        const val TAG = "streak-reminder"
    }
}
