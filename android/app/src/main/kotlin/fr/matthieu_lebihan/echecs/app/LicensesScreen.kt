package fr.matthieu_lebihan.echecs.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import fr.matthieu_lebihan.echecs.common.LocalAppNavigator
import fr.matthieu_lebihan.echecs.common.design.ArenaCard
import fr.matthieu_lebihan.echecs.common.design.ArenaScrollScreen
import fr.matthieu_lebihan.echecs.common.design.Theme

/** Licences et crédits : Stockfish et la GPL-3.0 (qui s'applique donc à l'application), créations originales, bibliothèques. */
@Composable
fun LicensesScreen() {
    val navigator = LocalAppNavigator.current
    val context = LocalContext.current
    ArenaScrollScreen(stringResource(R.string.app_profile_licenses), Modifier.testTag("licenses"), onBack = { navigator.back() }) {
        ArenaCard {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.app_licenses_stockfish_title), style = Theme.headline, color = Theme.colors.textPrimary)
                Text(stringResource(R.string.app_licenses_stockfish_text), style = Theme.footnote, color = Theme.colors.textPrimary)
                LinkText(stringResource(R.string.app_licenses_stockfish_site)) { openLink(context, "https://stockfishchess.org") }
                LinkText(stringResource(R.string.app_licenses_gpl)) { openLink(context, "https://www.gnu.org/licenses/gpl-3.0.html") }
                if (BuildConfig.SOURCE_URL.isNotEmpty()) {
                    LinkText(stringResource(R.string.app_licenses_source)) { openLink(context, BuildConfig.SOURCE_URL) }
                }
            }
        }
        ArenaCard {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.app_licenses_original_title), style = Theme.headline, color = Theme.colors.textPrimary)
                Text(stringResource(R.string.app_licenses_original_text), style = Theme.footnote, color = Theme.colors.textPrimary)
            }
        }
        ArenaCard {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.app_licenses_libraries_title), style = Theme.headline, color = Theme.colors.textPrimary)
                Text(stringResource(R.string.app_licenses_libraries_text), style = Theme.footnote, color = Theme.colors.textPrimary)
                LinkText(stringResource(R.string.app_licenses_apache)) { openLink(context, "https://www.apache.org/licenses/LICENSE-2.0") }
                LinkText(stringResource(R.string.app_licenses_protobuf)) { openLink(context, "https://github.com/protocolbuffers/protobuf/blob/main/LICENSE") }
            }
        }
    }
}

@Composable
private fun LinkText(text: String, onClick: () -> Unit) {
    Text(
        text,
        style = Theme.footnote.copy(fontWeight = FontWeight.SemiBold),
        color = Theme.colors.emerald,
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .wrapContentHeight(Alignment.CenterVertically),
    )
}
