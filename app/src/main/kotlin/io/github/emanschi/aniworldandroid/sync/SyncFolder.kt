package io.github.emanschi.aniworldandroid.sync

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import io.github.emanschi.aniworldandroid.core.sync.SyncRead
import io.github.emanschi.aniworldandroid.core.sync.SyncSnapshot
import io.github.emanschi.aniworldandroid.core.sync.SyncSnapshotJson
import io.github.emanschi.aniworldandroid.core.sync.SyncStore

/**
 * Lesen und Schreiben im gewählten Ordner über das Storage Access Framework (Gegenstück zu `SyncFolderIO`):
 * `<Ordner>/.aniworld-sync/devices/<deviceID>.json`, eine Datei pro Gerät. Blockiert; nur im Hintergrund aufrufen.
 */
class SyncFolder(context: Context, private val tree: Uri) : SyncStore {
    private val resolver: ContentResolver = context.contentResolver

    class Unavailable : Exception("Der gewählte Ordner ist nicht mehr erreichbar. Bitte wähle ihn erneut.")

    class NotWritable : Exception("In diesem Ordner kann AniWorld keine Dateien anlegen. Wähle einen anderen Ordner.")

    private data class Child(val id: String, val name: String, val isDir: Boolean)

    /** Liest die Stände aller anderen Geräte. */
    override fun readRemote(ownDeviceId: String): SyncRead {
        val dir = devicesDirectory()
        var complete = true
        val snapshots = children(dir)
            .filter { !it.isDir && !it.name.startsWith(".") && it.name.endsWith(".json") && it.name != "$ownDeviceId.json" }
            .mapNotNull { child ->
                val text = runCatching {
                    resolver.openInputStream(docUri(child.id))?.use { it.readBytes().decodeToString() }
                }.getOrNull()
                val snapshot = text?.let(SyncSnapshotJson::decode)
                // Noch nicht geladen oder halb geschrieben: beim nächsten Mal wieder.
                if (snapshot == null) complete = false
                // Dateien eines neueren Formats werden übergangen statt halb verstanden.
                snapshot?.takeIf { it.schemaVersion <= SyncSnapshot.CURRENT_SCHEMA_VERSION && it.deviceId != ownDeviceId }
            }
        return SyncRead(snapshots, complete)
    }

    /** Schreibt den Stand dieses Geräts (überschreibt die eigene Datei). */
    override fun write(snapshot: SyncSnapshot) {
        val dir = devicesDirectory()
        val name = snapshot.deviceId + ".json"
        val id = children(dir).firstOrNull { !it.isDir && it.name == name }?.id
            ?: runCatching { DocumentsContract.createDocument(resolver, docUri(dir), "application/json", name) }.getOrNull()
                ?.let(DocumentsContract::getDocumentId)
            ?: throw NotWritable()
        val bytes = SyncSnapshotJson.encode(snapshot).encodeToByteArray()
        val stream = runCatching { resolver.openOutputStream(docUri(id), "wt") }.getOrNull()
            ?: resolver.openOutputStream(docUri(id), "w")
            ?: throw NotWritable()
        stream.use { it.write(bytes) }
    }

    /**
     * `<Ordner>/.aniworld-sync/devices`, wird bei Bedarf angelegt. Erlaubt der Speicherdienst keine Unterordner,
     * liegen die Dateien direkt im gewählten Ordner (dann nur zwischen Android-Geräten).
     */
    private fun devicesDirectory(): String {
        val rootId = runCatching { DocumentsContract.getTreeDocumentId(tree) }.getOrNull() ?: throw Unavailable()
        val rootName = runCatching { children(rootId); displayName(rootId) }.getOrElse { throw Unavailable() }
        return runCatching {
            val syncDir = if (rootName == SyncStore.FOLDER_NAME) rootId else directory(rootId, SyncStore.FOLDER_NAME)
            directory(syncDir, SyncStore.DEVICES)
        }.getOrDefault(rootId)
    }

    private fun directory(parent: String, name: String): String =
        children(parent).firstOrNull { it.isDir && it.name == name }?.id
            ?: DocumentsContract.createDocument(resolver, docUri(parent), Document.MIME_TYPE_DIR, name)
                ?.let(DocumentsContract::getDocumentId)
            ?: throw NotWritable()

    private fun displayName(id: String): String? =
        resolver.query(docUri(id), arrayOf(Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }

    private fun children(parent: String): List<Child> {
        val uri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parent)
        val cols = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE)
        val cursor = resolver.query(uri, cols, null, null, null) ?: throw Unavailable()
        return cursor.use { c ->
            buildList {
                while (c.moveToNext()) add(Child(c.getString(0), c.getString(1).orEmpty(), c.getString(2) == Document.MIME_TYPE_DIR))
            }
        }
    }

    private fun docUri(id: String): Uri = DocumentsContract.buildDocumentUriUsingTree(tree, id)

    companion object {
        const val PERMISSION_FLAGS = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
    }
}
