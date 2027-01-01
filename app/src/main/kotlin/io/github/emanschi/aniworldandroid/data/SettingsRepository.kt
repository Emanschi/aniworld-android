package io.github.emanschi.aniworldandroid.data

import android.content.SharedPreferences
import androidx.core.content.edit
import io.github.emanschi.aniworldandroid.core.StreamLanguage
import io.github.emanschi.aniworldandroid.core.StreamPreferences
import io.github.emanschi.aniworldandroid.core.sync.SettingValue
import io.github.emanschi.aniworldandroid.core.sync.SyncedSetting
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

/** Höchste Qualität beim Streamen; wirkt nur bei Streams mit mehreren Qualitätsstufen. */
enum class StreamQuality(val key: String, val title: String, val maxHeight: Int, val maxBitrate: Int) {
    Auto("auto", "Automatisch", Int.MAX_VALUE, Int.MAX_VALUE),
    High("high", "Hoch (1080p)", 1080, 5_000_000),
    Medium("medium", "Mittel (720p)", 720, 2_500_000),
    Low("low", "Datensparend (480p)", 480, 1_200_000),
    ;

    /** Für Schätzungen; „Automatisch“ rechnet mit einem üblichen Full-HD-Stream. */
    private val estimatedBitrate: Double get() = if (this == Auto) 6_000_000.0 else maxBitrate.toDouble()

    fun estimatedBytes(seconds: Double): Double = estimatedBitrate * seconds.coerceAtLeast(0.0) / 8

    /** z. B. „ca. 1,1 GB/Std.“ */
    val perHour: String
        get() = (if (this == Auto) "bis ca. " else "ca. ") + String.format(Locale.GERMANY, "%.1f GB/Std.", estimatedBytes(3600.0) / 1e9)

    companion object {
        /** „ca. 450 MB“ bzw. „ca. 1,2 GB“ */
        fun approx(bytes: Double): String =
            if (bytes >= 1e9) String.format(Locale.GERMANY, "ca. %.1f GB", bytes / 1e9)
            else "ca. ${maxOf(Math.round(bytes / 1e7) * 10, 10)} MB"
    }
}

/** Nachschub für heruntergeladene Serien. */
enum class RefillMode(val key: String, val title: String) {
    Ask("ask", "Pro Serie fragen"),
    Always("always", "Immer"),
    Off("off", "Aus"),
}

enum class FavoritesSort(val key: String, val title: String) {
    Recent("recent", "Zuletzt hinzugefügt"),
    Alphabetical("alphabetical", "A–Z"),
}

/** Einstellungen der App (Gegenstück zu `SettingsStore`). */
data class AppSettings(
    val languagePriority: List<StreamLanguage> = StreamPreferences.Default.languagePriority,
    val hosterPriority: List<String> = StreamPreferences.Default.hosterPriority,
    /** Nächste Folge automatisch abspielen. */
    val autoplayNext: Boolean = true,
    /** Countdown vor dem Autoplay in Sekunden. */
    val autoplayCountdown: Int = 8,
    /** Erster Vorschlag des Schlaf-Timers in Minuten, 0 = nach der Folge. Er startet nie von selbst. */
    val sleepTimerMinutes: Int = 30,
    /** Knopf „Intro überspringen“ im Player. */
    val enableSkipDetection: Boolean = true,
    val autoSkipIntro: Boolean = false,
    /** Vor dem Abspielen prüfen, ob die Segmente laden (langsamer, zuverlässiger). */
    val verifyStreams: Boolean = true,
    /** Downloads nur im WLAN (bzw. ohne getaktete Verbindung). */
    val downloadOnlyOnWiFi: Boolean = true,
    /** Heruntergeladene Folge löschen, sobald sie (auf irgendeinem Gerät) gesehen wurde. */
    val autoDeleteWatchedDownloads: Boolean = false,
    val refillMode: RefillMode = RefillMode.Ask,
    /** So viele ungesehene Folgen hält das Nachladen bereit. */
    val refillCount: Int = 3,
    val streamQualityWiFi: StreamQuality = StreamQuality.Auto,
    val streamQualityCellular: StreamQuality = StreamQuality.Medium,
    /** Einmal pro App-Start auf den Verbrauch über mobile Daten hinweisen. */
    val warnOnCellularStreaming: Boolean = true,
    /** Mitteilung bei neuen Folgen der Favoriten (Prüfung im Hintergrund). */
    val notifyNewEpisodes: Boolean = false,
    /** Mitteilung bei einer neuen App-Version. */
    val notifyAppUpdates: Boolean = true,
    /** Mitteilung bei einer Ankündigung des Entwicklers. */
    val notifyAnnouncements: Boolean = true,
    /** Tägliche Erinnerung, solange der Streak offen ist. */
    val streakReminders: Boolean = false,
    /** Uhrzeit der Streak-Erinnerung in Minuten ab Mitternacht. */
    val streakReminderMinutes: Int = 19 * 60,
    /** App-ID des eigenen Chromecast-Empfängers; leer = Standard-Player von Google. */
    val castReceiverAppId: String = "",
    val favoritesSort: FavoritesSort = FavoritesSort.Recent,
    val calendarOnlyMine: Boolean = false,
    /** Beim Laden einer Staffel auch gesehene Folgen. */
    val loadWatchedToo: Boolean = false,
    /** Beim Löschen der Downloads einer Serie nur gesehene Folgen. */
    val deleteWatchedOnly: Boolean = false,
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

    /** Nach jeder Änderung auf diesem Gerät, nicht nach [applySynced]. */
    var onChange: (() -> Unit)? = null

    /** Speichert nur, was sich ändert: Nie angefasste Einstellungen übernehmen beim Abgleich die Werte anderer Geräte. */
    fun update(transform: (AppSettings) -> AppSettings) {
        val old = _state.value
        val new = transform(old).let { it.copy(languagePriority = AppSettings.normalize(it.languagePriority)) }
        if (new == old) return
        store(FIELDS.filter { it.read(new) != it.read(old) }.associate { it.key to it.read(new) })
        _state.value = new
        onChange?.invoke()
    }

    /** Gespeicherte Werte, die abgeglichen werden. */
    fun storedValues(): Map<String, SettingValue> = FIELDS.mapNotNull { f -> stored(f)?.let { f.key to it } }.toMap()

    /** Werte von einem anderen Gerät. */
    fun applySynced(values: Map<String, SettingValue>) {
        val known = values.filterKeys { key -> FIELDS.any { it.key == key } }
        if (known.isEmpty()) return
        store(known)
        _state.value = load()
    }

    private fun store(values: Map<String, SettingValue>) = prefs.edit {
        for ((key, value) in values) when (value) {
            is SettingValue.Bool -> putBoolean(key, value.value)
            is SettingValue.Number -> putInt(key, value.value)
            is SettingValue.Text -> putString(key, value.value)
            is SettingValue.Items -> putString(key, value.value.joinToString(","))
        }
    }

    private fun load(): AppSettings = FIELDS.fold(AppSettings()) { s, f -> stored(f)?.let { f.write(s, it) } ?: s }

    private fun stored(field: Field): SettingValue? {
        val value = when (val raw = prefs.all[field.key]) {
            is Boolean -> SettingValue.Bool(raw)
            is Int -> SettingValue.Number(raw)
            is String ->
                if (field.isList) SettingValue.Items(raw.split(',').filter { it.isNotBlank() }) else SettingValue.Text(raw)
            else -> return null
        }
        return value.takeIf { field.setting.accepts(it) }
    }

    private class Field(
        val setting: SyncedSetting,
        val isList: Boolean,
        val read: (AppSettings) -> SettingValue,
        val write: (AppSettings, SettingValue) -> AppSettings,
    ) {
        val key: String get() = setting.key
    }

    companion object {
        private fun bool(key: String, get: (AppSettings) -> Boolean, set: AppSettings.(Boolean) -> AppSettings) =
            Field(SyncedSetting.bool(key), false, { SettingValue.Bool(get(it)) }) { s, v -> s.set((v as SettingValue.Bool).value) }

        private fun int(key: String, range: IntRange, get: (AppSettings) -> Int, set: AppSettings.(Int) -> AppSettings) =
            Field(SyncedSetting.int(key, range), false, { SettingValue.Number(get(it)) }) { s, v -> s.set((v as SettingValue.Number).value) }

        private fun text(key: String, allowed: Collection<String>?, get: (AppSettings) -> String, set: AppSettings.(String) -> AppSettings) =
            Field(SyncedSetting.text(key, allowed), false, { SettingValue.Text(get(it)) }) { s, v -> s.set((v as SettingValue.Text).value) }

        private fun items(key: String, allowed: Collection<String>?, get: (AppSettings) -> List<String>, set: AppSettings.(List<String>) -> AppSettings) =
            Field(SyncedSetting.items(key, allowed), true, { SettingValue.Items(get(it)) }) { s, v -> s.set((v as SettingValue.Items).value) }

        /** Alles, was gespeichert und abgeglichen wird. Neue Einstellungen gehören hier hinein. */
        private val FIELDS: List<Field> = listOf(
            items("settings.languagePriority", StreamLanguage.entries.map { it.key }, { s -> s.languagePriority.map { it.key } }) { v ->
                copy(languagePriority = AppSettings.normalize(v.mapNotNull(StreamLanguage::fromKey)))
            },
            items("settings.hosterPriority", null, { it.hosterPriority }) { copy(hosterPriority = it) },
            bool("settings.autoplayNext", { it.autoplayNext }) { copy(autoplayNext = it) },
            int("settings.autoplayCountdown", 1..60, { it.autoplayCountdown }) { copy(autoplayCountdown = it) },
            int("settings.sleepTimerMinutes", 0..180, { it.sleepTimerMinutes }) { copy(sleepTimerMinutes = it) },
            text("settings.castReceiverAppID", null, { it.castReceiverAppId }) { copy(castReceiverAppId = it) },
            bool("settings.enableSkipDetection", { it.enableSkipDetection }) { copy(enableSkipDetection = it) },
            bool("settings.autoSkipIntro", { it.autoSkipIntro }) { copy(autoSkipIntro = it) },
            bool("settings.verifyStreams", { it.verifyStreams }) { copy(verifyStreams = it) },
            bool("settings.notifyNewEpisodes", { it.notifyNewEpisodes }) { copy(notifyNewEpisodes = it) },
            bool("settings.notifyAppUpdates", { it.notifyAppUpdates }) { copy(notifyAppUpdates = it) },
            bool("settings.notifyAnnouncements", { it.notifyAnnouncements }) { copy(notifyAnnouncements = it) },
            bool("settings.streakReminders", { it.streakReminders }) { copy(streakReminders = it) },
            int("settings.streakReminderMinutes", 0..<24 * 60, { it.streakReminderMinutes }) { copy(streakReminderMinutes = it) },
            bool("settings.autoDeleteWatchedDownloads", { it.autoDeleteWatchedDownloads }) { copy(autoDeleteWatchedDownloads = it) },
            text("settings.refillMode", RefillMode.entries.map { it.key }, { it.refillMode.key }) { k ->
                copy(refillMode = RefillMode.entries.first { it.key == k })
            },
            int("settings.refillCount", 1..10, { it.refillCount }) { copy(refillCount = it) },
            bool("settings.downloadOnlyOnWiFi", { it.downloadOnlyOnWiFi }) { copy(downloadOnlyOnWiFi = it) },
            text("settings.streamQualityWiFi", StreamQuality.entries.map { it.key }, { it.streamQualityWiFi.key }) { k ->
                copy(streamQualityWiFi = StreamQuality.entries.first { it.key == k })
            },
            text("settings.streamQualityCellular", StreamQuality.entries.map { it.key }, { it.streamQualityCellular.key }) { k ->
                copy(streamQualityCellular = StreamQuality.entries.first { it.key == k })
            },
            bool("settings.warnOnCellularStreaming", { it.warnOnCellularStreaming }) { copy(warnOnCellularStreaming = it) },
            text("favoritesSort", FavoritesSort.entries.map { it.key }, { it.favoritesSort.key }) { k ->
                copy(favoritesSort = FavoritesSort.entries.first { it.key == k })
            },
            bool("calendarOnlyMine", { it.calendarOnlyMine }) { copy(calendarOnlyMine = it) },
            bool("downloads.loadWatchedToo", { it.loadWatchedToo }) { copy(loadWatchedToo = it) },
            bool("downloads.deleteWatchedOnly", { it.deleteWatchedOnly }) { copy(deleteWatchedOnly = it) },
        )

        val SYNCED: List<SyncedSetting> = FIELDS.map { it.setting }
    }
}
