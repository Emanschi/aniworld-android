package io.github.emanschi.aniworldandroid.core.json

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.Instant

/** Lädt JSON-Dateien, ohne je zu verlieren, was sich nicht lesen ließ (Gegenstück zu `SafeStorage.swift`). */
object SafeFile {
    const val KEEP_COPIES = 3
    private const val MARKER = "-unlesbar-"

    /**
     * @property value null, wenn es keine (lesbare) Datei gab.
     * @property damaged Die Datei war unlesbar; sie liegt jetzt als Kopie daneben.
     */
    data class Loaded<T>(val value: T?, val damaged: Boolean)

    /**
     * @param decode null = Inhalt unbrauchbar.
     * @param counts gelesene Einträge pro Schlüssel (leerer Schlüssel = die Datei selbst ist eine Liste). Sind es
     * weniger als in der Datei, wird das Original einmal aufgehoben, denn das nächste Speichern verwirft den Rest.
     */
    fun <T : Any> load(file: File, now: Instant = Instant.now(), counts: (T) -> Map<String, Int>, decode: (String) -> T?): Loaded<T> {
        if (!file.isFile) return Loaded(null, damaged = false)
        val text = runCatching { file.readText() }.getOrNull()
        val value = text?.let { runCatching { decode(it) }.getOrNull() }
        if (value == null) {
            preserve(file, now)
            return Loaded(null, damaged = true)
        }
        if (droppedEntries(text, counts(value))) preserve(file, now)
        return Loaded(value, damaged = false)
    }

    /** Legt `<Name>-unlesbar-<Zeit>.json` daneben und behält die neuesten Kopien. */
    fun preserve(file: File, now: Instant = Instant.now()): File? {
        val folder = file.absoluteFile.parentFile ?: return null
        val prefix = file.nameWithoutExtension + MARKER
        val copy = File(folder, "$prefix${now.epochSecond}.${file.extension}")
        if (!copy.exists()) {
            // Lässt sie sich nicht kopieren (nicht lesbar), wird sie umbenannt; überschrieben wird sie nie.
            val saved = runCatching { file.copyTo(copy) }.isSuccess || run {
                copy.delete()
                file.renameTo(copy)
            }
            if (!saved) return null
        }
        folder.listFiles { f -> f.name.startsWith(prefix) }.orEmpty()
            .sortedByDescending { it.name }.drop(KEEP_COPIES).forEach { it.delete() }
        return copy
    }

    /** Ersetzt die Datei in einem Schritt; bei einem Abbruch bleibt der alte Inhalt ganz. */
    fun write(file: File, text: String) {
        file.absoluteFile.parentFile?.mkdirs()
        val tmp = File(file.absoluteFile.parentFile, "${file.name}.tmp")
        tmp.writeText(text)
        Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }

    private fun droppedEntries(text: String, counts: Map<String, Int>): Boolean {
        val root = runCatching { Json.parseToJsonElement(text) }.getOrNull() ?: return false
        return counts.any { (key, count) ->
            when (val raw = if (key.isEmpty()) root else (root as? JsonObject)?.get(key)) {
                null, JsonNull -> false
                is JsonArray -> raw.size != count
                is JsonObject -> raw.size != count
                else -> true
            }
        }
    }
}
