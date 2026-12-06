package io.github.emanschi.aniworldandroid.ui.components

import androidx.compose.foundation.clickable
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

