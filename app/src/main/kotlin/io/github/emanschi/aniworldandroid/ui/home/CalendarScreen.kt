package io.github.emanschi.aniworldandroid.ui.home

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Stars
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.edit
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import io.github.emanschi.aniworldandroid.core.AniworldService
import io.github.emanschi.aniworldandroid.core.CalendarDay
import io.github.emanschi.aniworldandroid.core.CalendarEntry
import io.github.emanschi.aniworldandroid.core.CalendarRelease
import io.github.emanschi.aniworldandroid.core.SeriesSummary
import io.github.emanschi.aniworldandroid.core.StreamLanguage
import io.github.emanschi.aniworldandroid.data.LibraryRepository
import io.github.emanschi.aniworldandroid.ui.appViewModel
import io.github.emanschi.aniworldandroid.ui.components.BackBar
import io.github.emanschi.aniworldandroid.ui.components.EmptyStateView
import io.github.emanschi.aniworldandroid.ui.components.ErrorStateView
import io.github.emanschi.aniworldandroid.ui.components.LoadPhase
import io.github.emanschi.aniworldandroid.ui.components.SectionHeader
import io.github.emanschi.aniworldandroid.ui.components.SeriesCover
import io.github.emanschi.aniworldandroid.ui.components.SkeletonBox
import io.github.emanschi.aniworldandroid.ui.theme.AniworldColors
import io.github.emanschi.aniworldandroid.ui.theme.Metrics
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class CalendarViewModel(private val service: AniworldService, val library: LibraryRepository) : ViewModel() {
    private val _days = MutableStateFlow<List<CalendarDay>>(emptyList())
    val days = _days.asStateFlow()
    private val _phase = MutableStateFlow<LoadPhase>(LoadPhase.Loading)
    val phase = _phase.asStateFlow()
    private val _refreshing = MutableStateFlow(false)
    val refreshing = _refreshing.asStateFlow()

    init { load() }

    fun load(pull: Boolean = false) {
        viewModelScope.launch {
            if (pull) _refreshing.value = true else _phase.value = LoadPhase.Loading
            try {
                _days.value = service.releaseCalendar()
                _phase.value = LoadPhase.Loaded
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _phase.value = LoadPhase.Failed(e)
            } finally {
                _refreshing.value = false
            }
        }
    }
}

/** Kommende Veröffentlichungen nach Tagen (Gegenstück zu `ReleaseCalendarView`). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CalendarScreen(onBack: () -> Unit, onOpenSeries: (SeriesSummary) -> Unit) {
    val vm = appViewModel { CalendarViewModel(it.service, it.library) }
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("settings", Context.MODE_PRIVATE) }
    var onlyMine by remember { mutableStateOf(prefs.getBoolean(ONLY_MINE_KEY, false)) }
    val library by vm.library.state.collectAsStateWithLifecycle()
    val allDays by vm.days.collectAsStateWithLifecycle()
    val phase by vm.phase.collectAsStateWithLifecycle()
    val refreshing by vm.refreshing.collectAsStateWithLifecycle()

    Column(Modifier.fillMaxSize()) {
        BackBar("Kalender", onBack) {
            IconButton(onClick = {
                onlyMine = !onlyMine
                prefs.edit { putBoolean(ONLY_MINE_KEY, onlyMine) }
            }) {
                Icon(
                    if (onlyMine) Icons.Filled.Stars else Icons.Outlined.StarOutline,
                    contentDescription = if (onlyMine) "Alle Serien zeigen" else "Nur meine Serien zeigen",
                    tint = if (onlyMine) AniworldColors.Accent else Color.White,
                )
            }
        }
        PullToRefreshBox(isRefreshing = refreshing, onRefresh = { vm.load(pull = true) }, modifier = Modifier.fillMaxSize()) {
            when (val p = phase) {
                LoadPhase.Loading -> Column(
                    Modifier.fillMaxSize().padding(horizontal = Metrics.ScreenPadding, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    repeat(6) { SkeletonBox(Modifier.fillMaxWidth().height(78.dp), cornerRadius = 12.dp) }
                }
                is LoadPhase.Failed -> ErrorStateView(p.error) { vm.load() }
                LoadPhase.Loaded -> {
                    fun isMine(slug: String) = library.isFavorite(slug) || library.lastWatched(slug) != null
                    val days = allDays
                        .map { day -> if (onlyMine) day.copy(entries = day.entries.filter { isMine(it.series.slug) }) else day }
                        .filter { it.entries.isNotEmpty() }
                    if (days.isEmpty()) {
                        EmptyStateView(
                            Icons.Outlined.CalendarMonth,
                            if (onlyMine) "Nichts von deinen Serien" else "Kein Kalender",
                            if (onlyMine) "In den nächsten Tagen erscheint nichts von deinen Favoriten oder Serien in „Weiterschauen“."
                            else "Aktuell sind keine Veröffentlichungen eingetragen.",
                            Modifier.padding(top = 40.dp),
                        )
                    } else {
                        LazyColumn(
                            Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(top = 8.dp, bottom = 32.dp),
                            verticalArrangement = Arrangement.spacedBy(22.dp),
                        ) {
                            items(days, key = { it.title }) { day ->
                                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    SectionHeader(day.displayTitle())
                                    Column(
                                        Modifier.padding(horizontal = Metrics.ScreenPadding),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        day.entries.forEach { entry -> EntryRow(entry) { onOpenSeries(entry.series) } }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private const val ONLY_MINE_KEY = "calendarOnlyMine"

@Composable
private fun EntryRow(entry: CalendarEntry, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(AniworldColors.Surface, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SeriesCover(entry.series, Modifier.width(44.dp), cornerRadius = 8.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                entry.series.title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = Color.White,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (entry.releases.isNotEmpty()) {
                releaseLines(entry.releases).forEach { ReleaseLine(it) }
            } else if (entry.info.isNotEmpty()) {
                Text(entry.info, style = MaterialTheme.typography.bodySmall, color = AniworldColors.TextSecondary, maxLines = 2)
            }
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = AniworldColors.TextTertiary)
    }
}

/** Eine Zeile im Kalender: gleiche Folge und Uhrzeit, ggf. mehrere Untertitel-Sprachen. */
internal data class ReleaseLineData(val code: String, val time: String, val languages: List<StreamLanguage?>) {
    private fun parsed(): Pair<Int, Int>? {
        val upper = code.uppercase()
        val e = upper.indexOf('E')
        if (!upper.startsWith("S") || e < 1) return null
        val season = upper.substring(1, e).toIntOrNull() ?: return null
        val episode = upper.substring(e + 1).toIntOrNull() ?: return null
        return season to episode
    }

    /** „S01E05“ → „Staffel 1 · Folge 5“, „S00E01“ → „Film 1“. */
    val episodeText: String
        get() = parsed()?.let { (s, e) -> if (s == 0) "Film $e" else "Staffel $s · Folge $e" } ?: code

    /** „S01E05“ → „S1 · F5“ für schmale Zeilen. */
    val compactEpisodeText: String
        get() = parsed()?.let { (s, e) -> if (s == 0) "Film $e" else "S$s · F$e" } ?: code

    val detailText: String
        get() = listOf(episodeText, if (time.isEmpty()) "" else "$time Uhr").filter { it.isNotEmpty() }.joinToString(" · ")

    val compactDetailText: String
        get() = listOf(compactEpisodeText, time).filter { it.isNotEmpty() }.joinToString(" · ")
}

private fun isSub(language: StreamLanguage?) = language == StreamLanguage.GermanSub || language == StreamLanguage.EnglishSub

/** Fasst Untertitel-Veröffentlichungen mit gleicher Folge und Uhrzeit zusammen; die Synchro bleibt allein. */
internal fun releaseLines(releases: List<CalendarRelease>): List<ReleaseLineData> {
    val lines = mutableListOf<ReleaseLineData>()
    for (release in releases) {
        val index = if (isSub(release.language)) {
            lines.indexOfFirst { it.code == release.code && it.time == release.time && it.languages.all(::isSub) }
        } else -1
        if (index >= 0) lines[index] = lines[index].copy(languages = lines[index].languages + release.language)
        else lines += ReleaseLineData(release.code, release.time, listOf(release.language))
    }
    return lines
}

@Composable
private fun ReleaseLine(line: ReleaseLineData) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        line.languages.forEach { language ->
            val isDub = language == StreamLanguage.GermanDub
            Text(
                language?.shortName ?: "?",
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = if (isDub) Color.White else AniworldColors.TextSecondary,
                maxLines = 1,
                modifier = Modifier
                    .background(if (isDub) AniworldColors.Accent else AniworldColors.SurfaceHigh, RoundedCornerShape(50))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }
        var compact by remember(line) { mutableStateOf(false) }
        Text(
            if (compact) line.compactDetailText else line.detailText,
            style = MaterialTheme.typography.bodySmall,
            color = AniworldColors.TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            onTextLayout = { if (it.hasVisualOverflow && !compact) compact = true },
        )
    }
}
