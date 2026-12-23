package io.github.emanschi.aniworldandroid.sync

import io.github.emanschi.aniworldandroid.core.json.SafeFile
import io.github.emanschi.aniworldandroid.core.sync.SettingEntry
import io.github.emanschi.aniworldandroid.core.sync.SettingsJson
import io.github.emanschi.aniworldandroid.core.sync.SettingsMerge
import io.github.emanschi.aniworldandroid.data.SettingsRepository
import java.io.File
import java.time.Instant

/** Verbindet die Einstellungen mit dem Abgleich: merkt sich, wann welche zuletzt geändert wurde. */
class SettingsSync(private val settings: SettingsRepository, private val file: File) {
    private var entries: Map<String, SettingEntry>

    /** Eine Einstellung wurde auf diesem Gerät geändert. */
    var onChange: (() -> Unit)? = null

    /** Werte eines anderen Geräts wurden übernommen. */
    var onApplied: (() -> Unit)? = null

    init {
        val known = runCatching { file.takeIf { it.isFile }?.readText()?.let(SettingsJson::decode) }.getOrNull()
        entries = SettingsMerge.track(settings.storedValues(), known, Instant.now())
        if (entries != known) save()
        settings.onChange = { if (detectChanges()) onChange?.invoke() }
    }

    /** Was dieses Gerät in seine Sync-Datei schreibt. */
    fun export(): Map<String, SettingEntry> {
        detectChanges()
        return entries.filterValues { it.updatedAt != SettingEntry.UNDATED }
    }

    /** Für den Export in eine Datei: alles, auch was nie datiert wurde. */
    fun exportAll(now: Instant): Map<String, SettingEntry> {
        detectChanges()
        return entries.mapValues { (_, e) -> if (e.updatedAt == SettingEntry.UNDATED) e.copy(updatedAt = now) else e }
    }

    fun merge(remote: List<Map<String, SettingEntry>>, complete: Boolean) {
        detectChanges()
        apply(SettingsMerge.merge(entries, remote, SettingsRepository.SYNCED, Instant.now(), complete))
    }

    fun adopt(remote: List<Map<String, SettingEntry>>) {
        detectChanges()
        apply(SettingsMerge.adopt(entries, remote, SettingsRepository.SYNCED))
    }

    fun assertLocal(over: List<Map<String, SettingEntry>>) {
        detectChanges()
        apply(SettingsMerge.assertLocal(entries, over, Instant.now()))
    }

    private fun detectChanges(): Boolean {
        val updated = SettingsMerge.track(settings.storedValues(), entries, Instant.now())
        if (updated == entries) return false
        entries = updated
        save()
        return true
    }

    private fun apply(merged: Map<String, SettingEntry>) {
        if (merged == entries) return
        val changed = merged.filter { (key, e) -> entries[key]?.value != e.value }
        entries = merged
        save()
        if (changed.isEmpty()) return
        settings.applySynced(changed.mapValues { it.value.value })
        onApplied?.invoke()
    }

    private fun save() {
        runCatching { SafeFile.write(file, SettingsJson.encodeText(entries)) }
    }
}
