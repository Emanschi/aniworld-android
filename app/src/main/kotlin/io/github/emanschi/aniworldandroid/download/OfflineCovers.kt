package io.github.emanschi.aniworldandroid.download

import io.github.emanschi.aniworldandroid.core.AniworldService
import io.github.emanschi.aniworldandroid.core.SeriesSummary
import io.github.emanschi.aniworldandroid.core.http.HttpDefaults
import io.github.emanschi.aniworldandroid.ui.components.CoverProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File

/** Cover der heruntergeladenen Serien, damit sie auch ohne Internet zu sehen sind. */
class OfflineCovers(private val directory: File, private val service: AniworldService) {
    private val client by lazy { OkHttpClient() }
    private val _files = MutableStateFlow(
        directory.listFiles().orEmpty().filter { it.extension == "img" }.associateBy { it.nameWithoutExtension },
    )
    private val files: StateFlow<Map<String, File>> = _files.asStateFlow()

    fun file(slug: String): File? = files.value[name(slug)]

    /** Lädt das Cover, falls es noch fehlt; alte Links ersetzt die Serienseite. */
    suspend fun save(series: SeriesSummary) {
        if (file(series.slug) != null) return
        val bytes = series.coverUrl?.let { fetch(it) }
            ?: CoverProvider.coverUrl(series.slug, service)?.takeIf { it != series.coverUrl }?.let { fetch(it) }
            ?: return
        val target = File(directory, name(series.slug) + ".img")
        val ok = withContext(Dispatchers.IO) { runCatching { directory.mkdirs(); target.writeBytes(bytes) }.isSuccess }
        if (ok) _files.update { it + (name(series.slug) to target) }
    }

    /** Entfernt Cover von Serien ohne Downloads. */
    fun keepOnly(slugs: Set<String>) {
        val keep = slugs.mapTo(HashSet(), ::name)
        val gone = _files.value.filterKeys { it !in keep }
        if (gone.isEmpty()) return
        _files.update { it - gone.keys }
        gone.values.forEach { it.delete() }
    }

    private suspend fun fetch(url: String): ByteArray? = withContext(Dispatchers.IO) {
        try {
            val request = Request.Builder().url(url).header("User-Agent", HttpDefaults.USER_AGENT).build()
            client.newCall(request).execute().use { r ->
                if (!r.isSuccessful || r.body.contentType()?.type != "image") null else r.body.bytes().takeIf { it.isNotEmpty() }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    private fun name(slug: String) = slug.replace(Regex("[^A-Za-z0-9._-]"), "_")
}
