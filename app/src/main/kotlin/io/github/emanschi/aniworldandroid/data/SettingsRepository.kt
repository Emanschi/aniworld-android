package io.github.emanschi.aniworldandroid.data

import android.content.SharedPreferences
import io.github.emanschi.aniworldandroid.core.StreamLanguage
import io.github.emanschi.aniworldandroid.core.StreamPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Einstellungen der App (Gegenstück zu `SettingsStore`). */
data class AppSettings(
    val languagePriority: List<StreamLanguage> = StreamPreferences.Default.languagePriority,
    val hosterPriority: List<String> = StreamPreferences.Default.hosterPriority,
    /** Nächste Folge automatisch abspielen. */
    val autoplayNext: Boolean = true,
    /** Countdown vor dem Autoplay in Sekunden. */
    val autoplayCountdown: Int = 8,
    /** Länge des manuellen „Intro überspringen“ in Sekunden. */
    val introSkipSeconds: Int = 85,
    /** Sprung-Button bei Intro und Outro. */
    val enableSkipDetection: Boolean = true,
    val autoSkipIntro: Boolean = false,
    val autoSkipEnding: Boolean = false,
    /** Mit Autoplay: beim Outro gleich zur nächsten Folge. */
    val autoNextOnOutro: Boolean = false,
    /** Vor dem Abspielen prüfen, ob die Segmente laden (langsamer, zuverlässiger). */
    val verifyStreams: Boolean = true,
    /** Downloads nur im WLAN (bzw. ohne getaktete Verbindung). */
    val downloadOnlyOnWiFi: Boolean = true,
    /** Heruntergeladene Folge löschen, sobald sie fast ganz gesehen und der Player geschlossen ist. */
    val autoDeleteWatchedDownloads: Boolean = false,
    /** Mitteilung bei neuen Folgen der Favoriten (Prüfung im Hintergrund). */
    val notifyNewEpisodes: Boolean = false,
    /** Mitteilung bei einer neuen App-Version. */
    val notifyAppUpdates: Boolean = true,
    /** Tägliche Erinnerung, solange der Streak offen ist. */
    val streakReminders: Boolean = false,
    /** Uhrzeit der Streak-Erinnerung in Minuten ab Mitternacht. */
    val streakReminderMinutes: Int = 19 * 60,
    /** App-ID des eigenen Chromecast-Empfängers; leer = Standard-Player von Google. */
    val castReceiverAppId: String = "",
) {
    val streamPreferences: StreamPreferences get() = StreamPreferences(languagePriority, hosterPriority)

    companion object {
        /** Entfernt Doppelte und hängt fehlende Sprachen an, damit immer alle drei da sind. */
        fun normalize(list: List<StreamLanguage>): List<StreamLanguage> =
            list.distinct() + StreamLanguage.entries.filter { it !in list }
    }
}

/** Einstellungen in SharedPreferences, mit denselben Schlüsseln wie die iOS-App (`settings.*`). */
class SettingsRepository(private val prefs: SharedPreferences) {
    private val _state = MutableStateFlow(load())
    val state: StateFlow<AppSettings> = _state.asStateFlow()
    val current: AppSettings get() = _state.value

    fun update(transform: (AppSettings) -> AppSettings) {
        val old = _state.value
        val new = transform(old).let { it.copy(languagePriority = AppSettings.normalize(it.languagePriority)) }
        if (new == old) return
        _state.value = new
        save(new)
    }

    private fun load(): AppSettings {
        val d = AppSettings()
        return AppSettings(
            languagePriority = prefs.getString(K_LANGUAGES, null)?.split(',')?.mapNotNull(StreamLanguage::fromKey)
                ?.let(AppSettings::normalize) ?: d.languagePriority,
            hosterPriority = prefs.getString(K_HOSTERS, null)?.split(',')?.filter { it.isNotBlank() }?.takeIf { it.isNotEmpty() }
                ?: d.hosterPriority,
            autoplayNext = prefs.getBoolean(K_AUTOPLAY, d.autoplayNext),
            autoplayCountdown = prefs.getInt(K_COUNTDOWN, d.autoplayCountdown).coerceIn(3, 20),
            introSkipSeconds = prefs.getInt(K_INTRO_SECONDS, d.introSkipSeconds).coerceIn(30, 150),
            enableSkipDetection = prefs.getBoolean(K_SKIP_DETECTION, d.enableSkipDetection),
            autoSkipIntro = prefs.getBoolean(K_AUTO_INTRO, d.autoSkipIntro),
            autoSkipEnding = prefs.getBoolean(K_AUTO_ENDING, d.autoSkipEnding),
            autoNextOnOutro = prefs.getBoolean(K_NEXT_ON_OUTRO, d.autoNextOnOutro),
            verifyStreams = prefs.getBoolean(K_VERIFY, d.verifyStreams),
            downloadOnlyOnWiFi = prefs.getBoolean(K_WIFI_ONLY, d.downloadOnlyOnWiFi),
            autoDeleteWatchedDownloads = prefs.getBoolean(K_AUTO_DELETE, d.autoDeleteWatchedDownloads),
            notifyNewEpisodes = prefs.getBoolean(K_NOTIFY_EPISODES, d.notifyNewEpisodes),
            notifyAppUpdates = prefs.getBoolean(K_NOTIFY_UPDATES, d.notifyAppUpdates),
            streakReminders = prefs.getBoolean(K_STREAK_REMINDERS, d.streakReminders),
            streakReminderMinutes = prefs.getInt(K_STREAK_MINUTES, d.streakReminderMinutes).coerceIn(0, 24 * 60 - 1),
            castReceiverAppId = prefs.getString(K_CAST_APP_ID, null) ?: d.castReceiverAppId,
        )
    }

    private fun save(s: AppSettings) {
        prefs.edit()
            .putString(K_LANGUAGES, s.languagePriority.joinToString(",") { it.key })
            .putString(K_HOSTERS, s.hosterPriority.joinToString(","))
            .putBoolean(K_AUTOPLAY, s.autoplayNext)
            .putInt(K_COUNTDOWN, s.autoplayCountdown)
            .putInt(K_INTRO_SECONDS, s.introSkipSeconds)
            .putBoolean(K_SKIP_DETECTION, s.enableSkipDetection)
            .putBoolean(K_AUTO_INTRO, s.autoSkipIntro)
            .putBoolean(K_AUTO_ENDING, s.autoSkipEnding)
            .putBoolean(K_NEXT_ON_OUTRO, s.autoNextOnOutro)
            .putBoolean(K_VERIFY, s.verifyStreams)
            .putBoolean(K_WIFI_ONLY, s.downloadOnlyOnWiFi)
            .putBoolean(K_AUTO_DELETE, s.autoDeleteWatchedDownloads)
            .putBoolean(K_NOTIFY_EPISODES, s.notifyNewEpisodes)
            .putBoolean(K_NOTIFY_UPDATES, s.notifyAppUpdates)
            .putBoolean(K_STREAK_REMINDERS, s.streakReminders)
            .putInt(K_STREAK_MINUTES, s.streakReminderMinutes)
            .putString(K_CAST_APP_ID, s.castReceiverAppId)
            .apply()
    }

    private companion object {
        const val K_LANGUAGES = "settings.languagePriority"
        const val K_HOSTERS = "settings.hosterPriority"
        const val K_AUTOPLAY = "settings.autoplayNext"
        const val K_COUNTDOWN = "settings.autoplayCountdown"
        const val K_INTRO_SECONDS = "settings.introSkipSeconds"
        const val K_SKIP_DETECTION = "settings.enableSkipDetection"
        const val K_AUTO_INTRO = "settings.autoSkipIntro"
        const val K_AUTO_ENDING = "settings.autoSkipEnding"
        const val K_NEXT_ON_OUTRO = "settings.autoNextOnOutro"
        const val K_VERIFY = "settings.verifyStreams"
        const val K_WIFI_ONLY = "settings.downloadOnlyOnWiFi"
        const val K_AUTO_DELETE = "settings.autoDeleteWatchedDownloads"
        const val K_NOTIFY_EPISODES = "settings.notifyNewEpisodes"
        const val K_NOTIFY_UPDATES = "settings.notifyAppUpdates"
        const val K_STREAK_REMINDERS = "settings.streakReminders"
        const val K_STREAK_MINUTES = "settings.streakReminderMinutes"
        const val K_CAST_APP_ID = "settings.castReceiverAppID"
    }
}
