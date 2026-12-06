package io.github.emanschi.aniworldandroid.ui.settings

import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import io.github.emanschi.aniworldandroid.ui.components.BackBar
import io.github.emanschi.aniworldandroid.ui.components.RowDivider
import io.github.emanschi.aniworldandroid.ui.components.SettingsRow
import io.github.emanschi.aniworldandroid.ui.components.SettingsSection
import io.github.emanschi.aniworldandroid.ui.theme.AniworldColors
import io.github.emanschi.aniworldandroid.ui.theme.Metrics

/** „Lizenzen & rechtliche Hinweise“: die Hinweise, die GPL-3.0 §5(d) und die übrigen Lizenzen verlangen. */
@Composable
fun LicensesScreen(onBack: () -> Unit, onOpenItem: (Int) -> Unit) {
    val context = LocalContext.current
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        BackBar("Lizenzen", onBack)
        SettingsSection("Lizenz") {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("AniWorld für Android", style = MaterialTheme.typography.titleSmall, color = Color.White)
                Small("Copyright © 2026 Emanschi und Mitwirkende")
                Small(
                    "Dieses Programm ist freie Software: Du kannst es unter den Bedingungen der GNU General Public License, " +
                        "Version 3 oder (nach deiner Wahl) jeder späteren Version, weitergeben und/oder verändern.",
                )
                Small(
                    "Es wird OHNE JEDE GEWÄHRLEISTUNG bereitgestellt, sogar ohne die implizite Gewährleistung der MARKTREIFE " +
                        "oder der EIGNUNG FÜR EINEN BESTIMMTEN ZWECK. Details stehen in der GNU General Public License.",
                )
            }
            RowDivider()
            SettingsRow("Quellcode dieser App", icon = Icons.Outlined.Code, onClick = {
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, LicenseCatalog.SOURCE_URL.toUri())) }
            })
        }
        SettingsSection("Verwendete Software") {
            LicenseCatalog.items.forEachIndexed { i, item ->
                if (i > 0) RowDivider()
                Column(Modifier.fillMaxWidth().clickable { onOpenItem(i) }.padding(horizontal = 16.dp, vertical = 10.dp)) {
                    Text(item.name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, color = Color.White)
                    Text(item.license, style = MaterialTheme.typography.bodySmall, color = AniworldColors.Accent)
                    Text(item.role, style = MaterialTheme.typography.bodySmall, color = AniworldColors.TextSecondary)
                }
            }
        }
        SettingsSection("Haftungsausschluss") {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Small(
                    "Die App hostet, speichert und verbreitet keine Inhalte. Sie ruft ausschließlich öffentlich erreichbare " +
                        "Seiten von aniworld.to und der dort verlinkten Hoster auf.",
                )
                Small("Diese App steht in keiner Verbindung zu aniworld.to, den Hostern oder Google. Alle genannten Marken gehören ihren jeweiligen Inhabern.")
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
fun LicenseDetailScreen(index: Int, onBack: () -> Unit) {
    val item = LicenseCatalog.items.getOrNull(index) ?: return
    val context = LocalContext.current
    val text = remember(item) { LicenseCatalog.text(context, item) }
    Column(Modifier.fillMaxSize()) {
        BackBar(item.license, onBack)
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Metrics.ScreenPadding),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(item.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = Color.White)
            Small(item.copyright)
            Text(
                item.url,
                style = MaterialTheme.typography.bodySmall,
                color = AniworldColors.Accent,
                modifier = Modifier.clickable { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, item.url.toUri())) } },
            )
            HorizontalDivider(color = Color.White.copy(alpha = 0.1f))
            if (text != null) {
                SelectionContainer {
                    Text(text, fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = AniworldColors.TextSecondary)
                }
            } else {
                Small("Der Lizenztext (${item.license}) ist unter dem Link oben abrufbar.")
            }
        }
    }
}

@Composable
private fun Small(text: String) = Text(text, style = MaterialTheme.typography.bodySmall, color = AniworldColors.TextSecondary)
