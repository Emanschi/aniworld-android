package io.github.emanschi.aniworldandroid.ui.components

import io.github.emanschi.aniworldandroid.ui.theme.AniworldColors
import io.github.emanschi.aniworldandroid.player.CaughtUp
import io.github.emanschi.aniworldandroid.ui.LocalAppContainer
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.material3.IconButton
import androidx.compose.material.icons.outlined.Info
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
        Box {
            SeriesCover(series, Modifier.fillMaxWidth())
            NewEpisodeBadge(series.slug, Modifier.align(Alignment.TopStart))
        }
        Text(
            series.title,
            style = AppFont.Caption,
            color = Color.White,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Markierung am Cover eines Favoriten mit neuen Folgen, seit er zuletzt offen war. */
@Composable
fun NewEpisodeBadge(slug: String, modifier: Modifier = Modifier) {
    val container = LocalAppContainer.current
    val entries by container.episodeWatcher.entries.collectAsStateWithLifecycle()
    val library by container.library.state.collectAsStateWithLifecycle()
    val count = container.episodeWatcher.newEpisodeCount(slug, entries, library)
    if (count == 0) return
    Text(
        if (count == 1) "Neue Folge" else "$count neue Folgen",
        fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, color = Color.White, maxLines = 1,
        modifier = modifier.padding(6.dp).background(AniworldColors.AccentGradient, CircleShape).padding(horizontal = 8.dp, vertical = 3.dp),
    )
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
    caughtUp: CaughtUp? = null,
    onInfo: (() -> Unit)? = null,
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
        if (onInfo != null) {
            IconButton(onClick = onInfo, modifier = Modifier.align(Alignment.TopStart).size(48.dp)) {
                Box(Modifier.size(30.dp).background(Color.Black.copy(alpha = 0.45f), CircleShape), contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.Info, contentDescription = "Zur Serie ${entry.series.title}", tint = Color.White, modifier = Modifier.size(20.dp))
                }
            }
        }
        if (caughtUp == null) Box(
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
            Text(continueSubtitle(entry, caughtUp), style = AppFont.Caption.copy(fontWeight = FontWeight.Normal), color = Color.White.copy(alpha = 0.75f), maxLines = 1)
        }
        ProgressBar(
            if (entry.isFinished) 1.0 else entry.fraction,
            Modifier.align(Alignment.BottomCenter).padding(horizontal = 12.dp).padding(bottom = 8.dp),
        )
    }
}

internal fun continueSubtitle(entry: WatchEntry, caughtUp: CaughtUp? = null): String {
    if (caughtUp != null) return caughtUp.label
    if (entry.isFinished) return "Nächste Folge nach ${entry.episode.code}"
    val remaining = Format.remaining(entry.remaining)
    return if (remaining.isEmpty()) entry.episode.code else "${entry.episode.code} · $remaining"
}
