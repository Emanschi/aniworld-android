package io.github.emanschi.aniworldandroid.ui.settings

import io.github.emanschi.aniworldandroid.core.library.IntroLength
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.emanschi.aniworldandroid.core.library.CustomSkip
import io.github.emanschi.aniworldandroid.data.LibraryRepository
import io.github.emanschi.aniworldandroid.ui.Format
import io.github.emanschi.aniworldandroid.ui.appViewModel
import io.github.emanschi.aniworldandroid.ui.components.BackBar
import io.github.emanschi.aniworldandroid.ui.components.RowDivider
import io.github.emanschi.aniworldandroid.ui.components.SettingsRow
import io.github.emanschi.aniworldandroid.ui.components.SettingsSection
import io.github.emanschi.aniworldandroid.ui.theme.AniworldColors

class CustomSkipViewModel(private val library: LibraryRepository) : ViewModel() {
    val state = library.state
    fun title(slug: String) = library.knownTitle(slug) ?: slug
    fun remove(key: String) = library.removeCustomSkip(key)
    fun removeLength(key: String) = library.removeIntroLength(key)
    fun resetMuted() = library.resetMutedSkipPrompts()
}

/** Eigene Intro-Zeiten und Intro-Dauern (Gegenstück zu `CustomSkipListView`). */
@Composable
fun CustomSkipListScreen(onBack: () -> Unit) {
    val vm = appViewModel { CustomSkipViewModel(it.library) }
    val state by vm.state.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        BackBar("Eigene Intro-Zeiten", onBack)
        if (state.customSkips.isEmpty() && state.introLengths.isEmpty()) {
            SettingsSection(null) {
                Text(
                    "Noch keine eigenen Intro-Zeiten. Du kannst sie im Player über „Intro festlegen“ oder „Intro bearbeiten“ anlegen.",
                    color = AniworldColors.TextSecondary,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(16.dp),
                )
            }
        }
        if (state.customSkips.isNotEmpty()) {
            SettingsSection("Feste Zeiten") {
                state.customSkips.forEachIndexed { i, skip ->
                    if (i > 0) RowDivider()
                    Row(Modifier.fillMaxWidth().padding(start = 16.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(vm.title(skip.seriesSlug), color = Color.White, fontWeight = FontWeight.SemiBold)
                            Text(scopeText(skip), color = AniworldColors.TextSecondary, style = MaterialTheme.typography.bodySmall)
                            Text(timesText(skip), color = AniworldColors.Accent, style = MaterialTheme.typography.bodySmall)
                        }
                        IconButton(onClick = { vm.remove(skip.key) }) {
                            Icon(Icons.Outlined.Delete, contentDescription = "Löschen", tint = AniworldColors.AccentPink)
                        }
                    }
                }
            }
        }
        if (state.introLengths.isNotEmpty()) {
            SettingsSection("Intro-Dauer", "So weit springt „Intro überspringen“, wenn keine genauen Zeiten festgelegt sind.") {
                state.introLengths.forEachIndexed { i, item ->
                    if (i > 0) RowDivider()
                    Row(Modifier.fillMaxWidth().padding(start = 16.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(vm.title(item.seriesSlug), color = Color.White, fontWeight = FontWeight.SemiBold)
                            Text(lengthScope(item), color = AniworldColors.TextSecondary, style = MaterialTheme.typography.bodySmall)
                            Text("${item.seconds} s", color = AniworldColors.Accent, style = MaterialTheme.typography.bodySmall)
                        }
                        IconButton(onClick = { vm.removeLength(item.key) }) {
                            Icon(Icons.Outlined.Delete, contentDescription = "Löschen", tint = AniworldColors.AccentPink)
                        }
                    }
                }
            }
        }
        if (state.mutedSkipPromptSlugs.isNotEmpty()) {
            SettingsSection(
                null,
                "Für ${state.mutedSkipPromptSlugs.size} Serien wird der Hinweis „Kein Intro hinterlegt“ nicht mehr angezeigt.",
            ) {
                SettingsRow("„Nicht mehr fragen“ zurücksetzen", color = AniworldColors.Accent, onClick = vm::resetMuted)
            }
        }
    }
}

private fun scopeText(skip: CustomSkip): String {
    val season = if (skip.season == 0) "Filme" else "Staffel ${skip.season}"
    return if (skip.episode != null) "$season · Folge ${skip.episode}" else "$season · ganze Staffel"
}

private fun lengthScope(item: IntroLength): String {
    val episode = item.episode ?: return "Ganze Serie"
    return if (item.season == 0) "Film $episode" else "Staffel ${item.season} · Folge $episode"
}

private fun timesText(skip: CustomSkip): String {
    val parts = mutableListOf<String>()
    if (skip.hasIntro) parts += "Intro ${Format.time(skip.introStart!!)} – ${Format.time(skip.introEnd!!)}"
    if (skip.hasOutro) parts += "Outro ${Format.time(skip.outroStart!!)} – ${Format.time(skip.outroEnd!!)}"
    return parts.joinToString("  ·  ")
}
