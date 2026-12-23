package io.github.emanschi.aniworldandroid.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import io.github.emanschi.aniworldandroid.core.AniworldService
import io.github.emanschi.aniworldandroid.core.SeriesSummary
import io.github.emanschi.aniworldandroid.ui.LocalAppContainer
import io.github.emanschi.aniworldandroid.ui.theme.AniworldColors
import io.github.emanschi.aniworldandroid.ui.theme.Metrics
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/** Farbverlauf mit Initialen, solange (oder statt) ein Cover geladen wird. */
@Composable
fun CoverPlaceholder(title: String, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize().background(AniworldColors.placeholderGradient(title)), contentAlignment = Alignment.Center) {
        Text(
            AniworldColors.initials(title),
            color = Color.White.copy(alpha = 0.55f),
            fontSize = 30.sp,
            fontWeight = FontWeight.ExtraBold,
            maxLines = 1,
        )
    }
}

/** Cover mit festem Seitenverhältnis; der Platzhalter bleibt sichtbar, bis das Bild da ist. */
@Composable
fun CoverImage(
    url: Any?,
    title: String,
    modifier: Modifier = Modifier,
    aspect: Float = 2f / 3f,
    cornerRadius: Dp = Metrics.CardRadius,
    onError: (() -> Unit)? = null,
) {
    val shape = RoundedCornerShape(cornerRadius)
    Box(
        modifier
            .aspectRatio(aspect)
            .clip(shape)
            .border(1.dp, Color.White.copy(alpha = 0.08f), shape),
    ) {
        CoverPlaceholder(title)
        if (url != null) {
            AsyncImage(
                model = url,
                contentDescription = title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
                onError = { onError?.invoke() },
            )
        }
    }
}

/**
 * Cover einer Serie (Gegenstück zu `SeriesCover`). Fehlt das Cover oder lädt es nicht (z. B. alte Links),
 * wird es einmal von der Serienseite geholt.
 */
@Composable
fun SeriesCover(
    series: SeriesSummary,
    modifier: Modifier = Modifier,
    aspect: Float = 2f / 3f,
    cornerRadius: Dp = Metrics.CardRadius,
) {
    val container = LocalAppContainer.current
    var fetched by remember(series.slug) { mutableStateOf(CoverProvider.cached(series.slug)) }
    var needsFetch by remember(series.slug, series.coverUrl) { mutableStateOf(series.coverUrl == null) }
    LaunchedEffect(series.slug, needsFetch) {
        if (!needsFetch || fetched != null) return@LaunchedEffect
        val fresh = CoverProvider.coverUrl(series.slug, container.service)
        if (fresh != null && fresh != series.coverUrl) {
            fetched = fresh
            container.onCoverRefreshed(series.copy(coverUrl = fresh))
        }
    }
    // Cover heruntergeladener Serien liegen auf dem Gerät und sind auch offline da.
    CoverImage(
        url = container.covers.file(series.slug) ?: fetched ?: series.coverUrl,
        title = series.title,
        modifier = modifier,
        aspect = aspect,
        cornerRadius = cornerRadius,
        onError = { if (fetched == null) needsFetch = true },
    )
}

/** Holt fehlende Cover von der Serienseite, höchstens drei gleichzeitig, jedes nur einmal. */
object CoverProvider {
    private val semaphore = Semaphore(3)
    private val found = java.util.concurrent.ConcurrentHashMap<String, String>()
    private val failed = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    fun cached(slug: String): String? = found[slug]

    suspend fun coverUrl(slug: String, service: AniworldService): String? {
        found[slug]?.let { return it }
        if (slug in failed) return null
        val detail = semaphore.withPermit { runCatching { service.seriesDetail(slug) }.getOrNull() } ?: return null
        val url = detail.coverUrl ?: detail.summary.coverUrl
        if (url != null) found[slug] = url else failed += slug
        return url
    }
}
