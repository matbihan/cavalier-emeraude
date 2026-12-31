package fr.matthieu_lebihan.echecs.app

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.VolumeDown
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.MilitaryTech
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import fr.matthieu_lebihan.echecs.common.LocalAppNavigator
import fr.matthieu_lebihan.echecs.common.data.AppSettings
import fr.matthieu_lebihan.echecs.common.data.CommonServices
import fr.matthieu_lebihan.echecs.common.design.AppearanceMode
import fr.matthieu_lebihan.echecs.common.design.ArenaCard
import fr.matthieu_lebihan.echecs.common.design.ArenaScrollScreen
import fr.matthieu_lebihan.echecs.common.design.AvatarView
import fr.matthieu_lebihan.echecs.common.design.BoardTheme
import fr.matthieu_lebihan.echecs.common.design.PieceStyle
import fr.matthieu_lebihan.echecs.common.design.PieceView
import fr.matthieu_lebihan.echecs.common.design.SectionTitle
import fr.matthieu_lebihan.echecs.common.design.Theme
import fr.matthieu_lebihan.echecs.common.design.hexColor
import fr.matthieu_lebihan.echecs.common.design.symbolIcon
import fr.matthieu_lebihan.echecs.core.Piece
import fr.matthieu_lebihan.echecs.core.PieceColor
import fr.matthieu_lebihan.echecs.core.PieceKind
import fr.matthieu_lebihan.echecs.core.Achievement
import fr.matthieu_lebihan.echecs.learn.LearnRoutes
import fr.matthieu_lebihan.echecs.learn.LearnServices
import fr.matthieu_lebihan.echecs.learn.NotificationSettingsSection
import fr.matthieu_lebihan.echecs.online.OnlineServices
import fr.matthieu_lebihan.echecs.online.ui.AccountSection
import fr.matthieu_lebihan.echecs.online.ui.OnlineRatingCard
import fr.matthieu_lebihan.echecs.play.PlayRoutes
import kotlin.math.roundToInt
import fr.matthieu_lebihan.echecs.common.R as CommonR

/** Onglet « Profil » : identité locale, compte en ligne, progression, statistiques et réglages. */
@Composable
fun ProfileScreen() {
    val context = LocalContext.current
    val services = CommonServices.get(context)
    val settings = services.settings
    val store = services.gameStore
    val engagement = LearnServices.get(context).engagement
    val navigator = LocalAppNavigator.current
    val stats = store.stats
    var confirmErase by remember { mutableStateOf(false) }

    ArenaScrollScreen(stringResource(R.string.app_tab_profile)) {
        // Cible de focus neutre : sans elle, fermer une feuille rend le focus au champ « Pseudo » et ouvre le clavier.
        Box(Modifier.size(1.dp).focusable())
        Section(stringResource(R.string.app_profile_section)) { IdentityEditor(settings) }

        AccountSection()
        OnlineRatingCard()

        Section(stringResource(R.string.app_profile_progress)) {
            LinkRow(
                stringResource(R.string.app_profile_achievements),
                value = "${engagement.unlockedCount} / ${Achievement.all.size}",
                tag = "profile_achievements",
                leading = { Icon(Icons.Filled.MilitaryTech, contentDescription = null, tint = Theme.colors.gold) },
            ) { navigator.navigate(LearnRoutes.achievements) }
        }

        NotificationSettingsSection()

        Section(stringResource(R.string.app_profile_stats_section)) {
            val none = stringResource(R.string.app_value_none)
            StatRow(stringResource(R.string.app_profile_wins), "${stats.wins}")
            StatRow(stringResource(R.string.app_profile_losses), "${stats.losses}")
            StatRow(stringResource(R.string.app_profile_draws), "${stats.draws}")
            StatRow(stringResource(R.string.app_profile_win_rate), stats.winRate?.let { "${(it * 100).roundToInt()} %" } ?: none)
            StatRow(stringResource(R.string.app_profile_as_white), "${stats.winsAsWhite} / ${stats.gamesAsWhite}")
            StatRow(stringResource(R.string.app_profile_as_black), "${stats.winsAsBlack} / ${stats.gamesAsBlack}")
            LinkRow(stringResource(R.string.app_profile_detailed_stats), tag = "profile_stats") { navigator.navigate(LearnRoutes.stats) }
            LinkRow(stringResource(R.string.app_profile_history, store.games.size), tag = "profile_history") { navigator.navigate(PlayRoutes.history) }
        }

        Section(stringResource(R.string.app_profile_appearance)) { AppearanceEditor(settings) }

        Section(stringResource(R.string.app_profile_board)) {
            ToggleRow(stringResource(R.string.app_profile_show_legal), settings.showLegalMoves, "setting_legal") { settings.showLegalMoves = it }
            ToggleRow(stringResource(R.string.app_profile_show_coordinates), settings.showCoordinates, "setting_coordinates") { settings.showCoordinates = it }
            ToggleRow(stringResource(R.string.app_profile_premoves), settings.premovesEnabled, "setting_premoves") { settings.premovesEnabled = it }
        }

        Section(stringResource(R.string.app_profile_sound_section)) {
            ToggleRow(stringResource(R.string.app_profile_sounds), settings.soundsEnabled, "setting_sounds") { settings.soundsEnabled = it }
            if (settings.soundsEnabled) {
                val volume = stringResource(R.string.app_profile_volume)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.AutoMirrored.Filled.VolumeDown, contentDescription = null, tint = Theme.colors.textSecondary)
                    Slider(
                        value = settings.soundVolume.toFloat(),
                        onValueChange = { settings.soundVolume = it.toDouble() },
                        modifier = Modifier.weight(1f).semantics { contentDescription = volume },
                        colors = SliderDefaults.colors(thumbColor = Theme.colors.emerald, activeTrackColor = Theme.colors.emerald),
                    )
                    Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = null, tint = Theme.colors.textSecondary)
                }
            }
            ToggleRow(stringResource(R.string.app_profile_haptics), settings.hapticsEnabled, "setting_haptics") { settings.hapticsEnabled = it }
        }

        Section(stringResource(R.string.app_profile_data)) {
            val enabled = store.games.isNotEmpty()
            Text(
                stringResource(R.string.app_profile_erase),
                style = Theme.subheadline,
                color = Theme.colors.danger,
                modifier = Modifier
                    .fillMaxWidth()
                    .alpha(if (enabled) 1f else 0.4f)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(enabled = enabled, role = Role.Button) { confirmErase = true }
                    .testTag("profile_erase")
                    .padding(vertical = 14.dp),
            )
        }

        Section(stringResource(R.string.app_profile_about)) {
            val base = BuildConfig.API_BASE_URL.trimEnd('/')
            if (base.isNotEmpty()) {
                LinkRow(stringResource(R.string.app_profile_privacy), tag = "profile_privacy") { openLink(context, "$base/confidentialite.html") }
                LinkRow(stringResource(R.string.app_profile_support), tag = "profile_support") { openLink(context, "$base/assistance.html") }
            }
            LinkRow(stringResource(R.string.app_profile_licenses), tag = "profile_licenses") { navigator.navigate(AppRoutes.licenses) }
            StatRow(stringResource(R.string.app_profile_version), BuildConfig.VERSION_NAME)
        }
    }

    if (confirmErase) {
        AlertDialog(
            onDismissRequest = { confirmErase = false },
            containerColor = Theme.colors.surface,
            text = {
                val linked = OnlineServices.get(context).progress?.isLinked == true
                Text(
                    listOfNotNull(
                        stringResource(R.string.app_profile_erase_confirm),
                        if (linked) stringResource(R.string.app_profile_erase_account) else null,
                    ).joinToString("\n\n"),
                    color = Theme.colors.textPrimary,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        store.deleteAll()
                        confirmErase = false
                    },
                    modifier = Modifier.testTag("profile_erase_confirm"),
                ) { Text(stringResource(R.string.app_profile_erase_action), color = Theme.colors.danger) }
            },
            dismissButton = {
                TextButton(onClick = { confirmErase = false }) { Text(stringResource(CommonR.string.action_cancel), color = Theme.colors.textPrimary) }
            },
        )
    }
}

/** Ouvre une page web dans le navigateur de l'utilisateur. */
fun openLink(context: Context, url: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, R.string.app_link_failed, Toast.LENGTH_LONG).show()
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    ArenaCard {
        SectionTitle(title)
        Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { content() }
    }
}

@Composable
private fun StatRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth().defaultMinSize(minHeight = 36.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = Theme.subheadline, color = Theme.colors.textPrimary, modifier = Modifier.weight(1f))
        Text(value, style = Theme.subheadline, color = Theme.colors.textSecondary)
    }
}

@Composable
private fun LinkRow(label: String, tag: String, value: String? = null, leading: (@Composable () -> Unit)? = null, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        leading?.invoke()
        Text(label, style = Theme.subheadline, color = Theme.colors.textPrimary, modifier = Modifier.weight(1f))
        if (value != null) Text(value, style = Theme.subheadline, color = Theme.colors.textSecondary)
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = Theme.colors.textSecondary)
    }
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, tag: String, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = Theme.subheadline, color = Theme.colors.textPrimary, modifier = Modifier.weight(1f))
        Switch(
            checked, onChange,
            modifier = Modifier.testTag(tag).semantics { contentDescription = label },
            colors = SwitchDefaults.colors(checkedTrackColor = Theme.colors.emerald, checkedThumbColor = Color.White),
        )
    }
}

@Composable
private fun IdentityEditor(settings: AppSettings) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        AvatarView(settings.avatarSymbol, hexColor(settings.avatarColorHex), size = 56.dp)
        OutlinedTextField(
            value = settings.playerName,
            onValueChange = { settings.playerName = it },
            label = { Text(stringResource(R.string.app_profile_name)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, autoCorrectEnabled = false),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = Theme.colors.emerald, focusedLabelColor = Theme.colors.emerald, cursorColor = Theme.colors.emerald,
                focusedTextColor = Theme.colors.textPrimary, unfocusedTextColor = Theme.colors.textPrimary,
            ),
            modifier = Modifier.weight(1f).testTag("profile_name"),
        )
    }
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        AppSettings.avatarSymbols.forEachIndexed { index, symbol ->
            val isSelected = settings.avatarSymbol == symbol
            val description = stringResource(R.string.app_profile_avatar_symbol, index + 1)
            Box(
                Modifier
                    .size(48.dp)
                    .padding(4.dp)
                    .clip(CircleShape)
                    .background(if (isSelected) Theme.colors.emerald else Theme.colors.surfaceRaised)
                    .clickable(role = Role.RadioButton) { settings.avatarSymbol = symbol }
                    .semantics {
                        contentDescription = description
                        selected = isSelected
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(symbolIcon(symbol), contentDescription = null, tint = if (isSelected) Theme.colors.onAccent else Theme.colors.textPrimary, modifier = Modifier.size(22.dp))
            }
        }
    }
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        AppSettings.avatarColors.forEachIndexed { index, hex ->
            val isSelected = settings.avatarColorHex == hex
            val description = stringResource(R.string.app_profile_avatar_color, index + 1)
            Box(
                Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .clickable(role = Role.RadioButton) { settings.avatarColorHex = hex }
                    .semantics {
                        contentDescription = description
                        selected = isSelected
                    },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(hexColor(hex))
                        .border(if (isSelected) 3.dp else 0.dp, if (isSelected) Theme.colors.textPrimary else Color.Transparent, CircleShape),
                )
            }
        }
    }
}

@Composable
private fun AppearanceEditor(settings: AppSettings) {
    val modes = listOf(
        AppearanceMode.dark to R.string.app_appearance_dark,
        AppearanceMode.light to R.string.app_appearance_light,
        AppearanceMode.system to R.string.app_appearance_system,
    )
    Text(stringResource(R.string.app_profile_theme), style = Theme.subheadline, color = Theme.colors.textPrimary)
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        modes.forEachIndexed { index, (mode, label) ->
            SegmentedButton(
                selected = settings.appearance == mode,
                onClick = { settings.appearance = mode },
                shape = SegmentedButtonDefaults.itemShape(index, modes.size),
                modifier = Modifier.testTag("appearance_${mode.name}"),
                colors = SegmentedButtonDefaults.colors(
                    activeContainerColor = Theme.colors.emerald, activeContentColor = Theme.colors.onAccent,
                    inactiveContainerColor = Theme.colors.surface, inactiveContentColor = Theme.colors.textPrimary,
                ),
            ) { Text(stringResource(label)) }
        }
    }

    Text(stringResource(R.string.app_profile_board), style = Theme.subheadline, color = Theme.colors.textPrimary, modifier = Modifier.padding(top = 6.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        for (theme in BoardTheme.entries) {
            val isSelected = settings.boardTheme == theme
            val name = stringResource(theme.label)
            Column(
                Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(role = Role.RadioButton) { settings.boardTheme = theme }
                    .testTag("board_theme_${theme.name}")
                    .semantics {
                        contentDescription = name
                        selected = isSelected
                    }
                    .padding(2.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Column(
                    Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .border(if (isSelected) 3.dp else 0.dp, if (isSelected) Theme.colors.gold else Color.Transparent, RoundedCornerShape(8.dp)),
                ) {
                    for (row in 0 until 2) {
                        Row {
                            for (column in 0 until 2) {
                                Box(Modifier.size(26.dp).background(if ((row + column) % 2 == 0) theme.light else theme.dark))
                            }
                        }
                    }
                }
                Text(name, style = Theme.caption2, color = Theme.colors.textSecondary, modifier = Modifier.clearAndSetSemantics { })
            }
        }
    }

    Text(stringResource(R.string.app_profile_pieces), style = Theme.subheadline, color = Theme.colors.textPrimary, modifier = Modifier.padding(top = 6.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (style in PieceStyle.entries) {
            val isSelected = settings.pieceStyle == style
            val name = stringResource(style.label)
            Column(
                Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(role = Role.RadioButton) { settings.pieceStyle = style }
                    .testTag("piece_style_${style.name}")
                    .semantics {
                        contentDescription = name
                        selected = isSelected
                    }
                    .padding(2.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(settings.boardTheme.dark)
                        .border(if (isSelected) 3.dp else 0.dp, if (isSelected) Theme.colors.gold else Color.Transparent, RoundedCornerShape(8.dp))
                        .padding(6.dp),
                ) {
                    PieceView(Piece(PieceColor.white, PieceKind.knight), Modifier.size(30.dp).clearAndSetSemantics { }, style)
                    PieceView(Piece(PieceColor.black, PieceKind.queen), Modifier.size(30.dp).clearAndSetSemantics { }, style)
                }
                Text(name, style = Theme.caption2, color = Theme.colors.textSecondary, modifier = Modifier.clearAndSetSemantics { })
            }
        }
    }
}
