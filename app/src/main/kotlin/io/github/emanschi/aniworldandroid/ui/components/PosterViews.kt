package io.github.emanschi.aniworldandroid.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import io.github.emanschi.aniworldandroid.core.library.WatchEntry
import io.github.emanschi.aniworldandroid.ui.Format
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.emanschi.aniworldandroid.core.SeriesSummary
import io.github.emanschi.aniworldandroid.ui.theme.AppFont
import io.github.emanschi.aniworldandroid.ui.theme.Metrics

/** Cover mit Titel darunter (Gegenstück zu `PosterCard`). */
@Composable
fun PosterCard(series: SeriesSummary, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.clickable(onClick = onClick), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SeriesCover(series, Modifier.fillMaxWidth())
        Text(
            series.title,
            style = AppFont.Caption,
            color = Color.White,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Waagerechte Reihe von Postern mit Überschrift. */
@Composable
fun PosterRow(
    title: String,
    items: List<SeriesSummary>,
    onOpen: (SeriesSummary) -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    cardWidth: Dp = 130.dp,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionHeader(title, subtitle = subtitle)
        LazyRow(
            contentPadding = PaddingValues(horizontal = Metrics.ScreenPadding, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            items(items, key = { it.slug }) { series ->
                PosterCard(series, onClick = { onOpen(series) }, modifier = Modifier.width(cardWidth))
            }
        }
    }
}


/** 16:9-Karte für „Weiterschauen“ mit Fortschritt (Gegenstück zu `ContinueCard`). */
@Composable
fun ContinueCard(
    entry: WatchEntry,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    width: Dp = 260.dp,
    onLongClick: (() -> Unit)? = null,
) {
    Box(
        modifier
            .width(width)
            .clip(RoundedCornerShape(Metrics.CardRadius))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
    ) {
        SeriesCover(entry.series, Modifier.fillMaxWidth(), aspect = 16f / 9f, cornerRadius = 0.dp)
        Box(
            Modifier
                .matchParentSize()
                .background(Brush.verticalGradient(0.5f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.85f))),
        )
        Box(
            Modifier
                .align(Alignment.TopEnd)
                .padding(10.dp)
                .size(30.dp)
                .background(Color.Black.copy(alpha = 0.45f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Filled.PlayArrow, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
        }
        Column(
            Modifier.align(Alignment.BottomStart).padding(start = 12.dp, end = 12.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(entry.series.title, style = AppFont.Caption.copy(fontSize = 14.sp, fontWeight = FontWeight.Bold), color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(continueSubtitle(entry), style = AppFont.Caption.copy(fontWeight = FontWeight.Normal), color = Color.White.copy(alpha = 0.75f), maxLines = 1)
        }
        ProgressBar(
            if (entry.isFinished) 1.0 else entry.fraction,
            Modifier.align(Alignment.BottomCenter).padding(horizontal = 12.dp).padding(bottom = 8.dp),
        )
    }
}

internal fun continueSubtitle(entry: WatchEntry): String {
    if (entry.isFinished) return "Nächste Folge nach ${entry.episode.code}"
    val remaining = Format.remaining(entry.remaining)
    return if (remaining.isEmpty()) entry.episode.code else "${entry.episode.code} · $remaining"
}
