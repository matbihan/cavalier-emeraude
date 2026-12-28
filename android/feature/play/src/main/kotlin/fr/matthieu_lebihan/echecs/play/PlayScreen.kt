package fr.matthieu_lebihan.echecs.play

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AllInclusive
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.SportsMartialArts
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fr.matthieu_lebihan.echecs.common.LocalAppNavigator
import fr.matthieu_lebihan.echecs.common.data.AppSettings
import fr.matthieu_lebihan.echecs.common.data.CommonServices
import fr.matthieu_lebihan.echecs.common.design.ArenaCard
import fr.matthieu_lebihan.echecs.common.design.ArenaScrollScreen
import fr.matthieu_lebihan.echecs.common.design.AvatarView
import fr.matthieu_lebihan.echecs.common.design.PrimaryButton
import fr.matthieu_lebihan.echecs.common.design.SecondaryButton
import fr.matthieu_lebihan.echecs.common.design.SectionTitle
import fr.matthieu_lebihan.echecs.common.design.Theme
import fr.matthieu_lebihan.echecs.common.design.symbolIcon
import fr.matthieu_lebihan.echecs.common.model.Assists
import fr.matthieu_lebihan.echecs.common.model.GameMode
import fr.matthieu_lebihan.echecs.common.model.GameSetup
import fr.matthieu_lebihan.echecs.common.model.Opponent
import fr.matthieu_lebihan.echecs.common.model.TimeControlPresets
import fr.matthieu_lebihan.echecs.common.model.nameRes
import fr.matthieu_lebihan.echecs.common.model.symbol
import fr.matthieu_lebihan.echecs.core.PieceColor
import fr.matthieu_lebihan.echecs.core.TimeControl
import kotlin.random.Random
import fr.matthieu_lebihan.echecs.common.R as CommonR

/**
 * Contenu de l'onglet « Jouer » : section en ligne fournie par l'hôte, adversaires virtuels et partie à deux.
 * La barre de navigation inférieure appartient à l'hôte.
 */
@Composable
fun PlayScreen(onlineSection: @Composable () -> Unit) {
    val navigator = LocalAppNavigator.current
    val settings = CommonServices.get(LocalContext.current).settings
    var selectedOpponentId by rememberSaveable { mutableStateOf<Int?>(null) }
    var showLocalSetup by rememberSaveable { mutableStateOf(false) }

    // La marge basse du système est déjà prise par la barre d'onglets de l'hôte.
    ArenaScrollScreen(stringResource(R.string.play_title), Modifier.consumeWindowInsets(WindowInsets.navigationBars)) {
        onlineSection()

        ArenaCard {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SectionTitle(stringResource(R.string.play_computer_title))
                Text(stringResource(R.string.play_computer_intro), style = Theme.footnote, color = Theme.colors.textSecondary)
                Column {
                    for (opponent in Opponent.all) {
                        OpponentRow(opponent, onClick = { selectedOpponentId = opponent.id })
                    }
                }
            }
        }

        ArenaCard {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SectionTitle(stringResource(R.string.play_local_title))
                Text(stringResource(R.string.play_local_intro), style = Theme.footnote, color = Theme.colors.textSecondary)
                SecondaryButton(
                    stringResource(R.string.play_local_game),
                    onClick = { showLocalSetup = true },
                    modifier = Modifier.testTag("play_local"),
                    icon = Icons.Filled.Group,
                )
            }
        }
    }

    val opponent = selectedOpponentId?.let { Opponent.byId(it) }
    if (opponent != null) {
        ComputerSetupSheet(
            opponent = opponent,
            settings = settings,
            onDismiss = { selectedOpponentId = null },
            onStart = { setup ->
                selectedOpponentId = null
                navigator.startGame(setup)
            },
        )
    }
    if (showLocalSetup) {
        LocalSetupSheet(
            settings = settings,
            onDismiss = { showLocalSetup = false },
            onStart = { setup ->
                showLocalSetup = false
                navigator.startGame(setup)
            },
        )
    }
}

@Composable
private fun OpponentRow(opponent: Opponent, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(Theme.radiusSmall))
            .clickable(role = Role.Button, onClick = onClick)
            .testTag("opponent_${opponent.id}")
            .defaultMinSize(minHeight = 56.dp)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        AvatarView(opponent.symbol, opponent.color, size = 44.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                opponent.name,
                style = Theme.subheadline.copy(fontWeight = FontWeight.SemiBold),
                color = Theme.colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                stringResource(R.string.play_opponent_level_format, opponent.id, opponent.estimatedElo),
                style = Theme.caption,
                color = Theme.colors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        LevelDots(opponent.id)
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = Theme.colors.textSecondary, modifier = Modifier.size(18.dp))
    }
}

/** Dix barres de hauteur croissante ; celles du niveau atteint sont dorées. */
@Composable
private fun LevelDots(level: Int) {
    Row(Modifier.clearAndSetSemantics { }, horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.Bottom) {
        for (index in 1..10) {
            Box(
                Modifier
                    .size(width = 3.dp, height = (6 + index).dp)
                    .clip(CircleShape)
                    .background(if (index <= level) Theme.colors.gold else Theme.colors.surfaceRaised),
            )
        }
    }
}

// Choix de la cadence

/** Sélecteur de cadence : sans pendule, cadences usuelles par catégorie ou cadence personnalisée. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TimeControlPicker(selection: TimeControl?, onSelect: (TimeControl?) -> Unit) {
    val presets = remember { TimeControlPresets.all.flatMap { it.second } }
    // Une cadence reprise de la dernière partie et absente des cadences usuelles est une cadence personnalisée.
    var isCustom by rememberSaveable { mutableStateOf(selection != null && selection !in presets) }
    var customMinutes by rememberSaveable { mutableIntStateOf(if (isCustom && selection != null) (selection.initialSeconds / 60).coerceIn(1, 180) else 20) }
    var customIncrement by rememberSaveable { mutableIntStateOf(if (isCustom && selection != null) selection.incrementSeconds.coerceIn(0, 60) else 5) }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Chip(
            stringResource(CommonR.string.no_clock), Icons.Filled.AllInclusive, selected = selection == null && !isCustom, tag = "time_none",
            onClick = {
                isCustom = false
                onSelect(null)
            },
        )
        for ((category, controls) in TimeControlPresets.all) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.width(96.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(symbolIcon(category.symbol), contentDescription = null, tint = Theme.colors.textSecondary, modifier = Modifier.size(18.dp))
                    Text(
                        stringResource(category.nameRes),
                        style = Theme.caption.copy(fontWeight = FontWeight.SemiBold),
                        color = Theme.colors.textSecondary,
                        maxLines = 1,
                    )
                }
                FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (control in controls) {
                        Chip(
                            control.label, icon = null, selected = selection == control && !isCustom, tag = "time_${control.label}",
                            onClick = {
                                isCustom = false
                                onSelect(control)
                            },
                        )
                    }
                }
            }
        }
        Chip(
            stringResource(R.string.play_setup_custom_time_control), Icons.Filled.Tune, selected = isCustom, tag = "time_custom",
            onClick = {
                isCustom = true
                onSelect(TimeControl(minutes = customMinutes, increment = customIncrement))
            },
        )
        if (isCustom) {
            Stepper(
                stringResource(R.string.play_setup_custom_minutes_format, customMinutes), customMinutes, 1..180, tag = "time_custom_minutes",
                onChange = {
                    customMinutes = it
                    onSelect(TimeControl(minutes = it, increment = customIncrement))
                },
            )
            Stepper(
                stringResource(R.string.play_setup_custom_increment_format, customIncrement), customIncrement, 0..60, tag = "time_custom_increment",
                onChange = {
                    customIncrement = it
                    onSelect(TimeControl(minutes = customMinutes, increment = it))
                },
            )
        }
    }
}

@Composable
private fun Chip(title: String, icon: ImageVector?, selected: Boolean, tag: String, onClick: () -> Unit) {
    val content = if (selected) Theme.colors.onAccent else Theme.colors.textPrimary
    Row(
        Modifier
            .minimumInteractiveComponentSize()
            .clip(CircleShape)
            .background(if (selected) Theme.colors.emerald else Theme.colors.surfaceRaised)
            .clickable(role = Role.RadioButton, onClick = onClick)
            .semantics { this.selected = selected }
            .testTag(tag)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        if (icon != null) Icon(icon, contentDescription = null, tint = content, modifier = Modifier.size(16.dp))
        Text(title, style = Theme.footnote.copy(fontWeight = FontWeight.SemiBold), color = content, maxLines = 1)
    }
}

/** Valeur entière réglée par deux boutons, bornée à `range`. */
@Composable
private fun Stepper(label: String, value: Int, range: IntRange, tag: String, onChange: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().testTag(tag), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = Theme.subheadline, color = Theme.colors.textPrimary, modifier = Modifier.weight(1f))
        IconButton(onClick = { onChange(value - 1) }, enabled = value > range.first, modifier = Modifier.testTag("${tag}_minus")) {
            Icon(Icons.Filled.Remove, contentDescription = stringResource(R.string.play_setup_decrease), tint = Theme.colors.textPrimary)
        }
        IconButton(onClick = { onChange(value + 1) }, enabled = value < range.last, modifier = Modifier.testTag("${tag}_plus")) {
            Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.play_setup_increase), tint = Theme.colors.textPrimary)
        }
    }
}

// Feuilles de configuration

/** Feuille de configuration : titre, contenu défilant et bouton de lancement toujours visible. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SetupSheet(title: String, onDismiss: () -> Unit, onStart: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Theme.colors.background,
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = Theme.spacing), verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = Theme.headline, color = Theme.colors.textPrimary, modifier = Modifier.weight(1f))
            TextButton(onClick = onDismiss, modifier = Modifier.testTag("setup_cancel")) {
                Text(stringResource(CommonR.string.action_cancel), color = Theme.colors.emerald)
            }
        }
        Column(
            Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(Theme.spacing),
            verticalArrangement = Arrangement.spacedBy(Theme.spacing),
            content = content,
        )
        PrimaryButton(
            stringResource(R.string.play_setup_start),
            onClick = onStart,
            modifier = Modifier.padding(Theme.spacing).testTag("setup_start"),
        )
    }
}

private enum class ColorChoice(@param:StringRes val title: Int) {
    white(R.string.play_setup_color_white),
    random(R.string.play_setup_color_random),
    black(R.string.play_setup_color_black);

    fun resolve(): PieceColor = when (this) {
        white -> PieceColor.white
        black -> PieceColor.black
        random -> if (Random.nextBoolean()) PieceColor.white else PieceColor.black
    }
}

/** Préparation d'une partie contre l'ordinateur : couleur, cadence et aides (reprises de la dernière partie). */
@Composable
private fun ComputerSetupSheet(opponent: Opponent, settings: AppSettings, onDismiss: () -> Unit, onStart: (GameSetup) -> Unit) {
    val last = remember { settings.lastSetup?.takeIf { it.mode is GameMode.Ai } }
    var colorChoice by rememberSaveable { mutableStateOf(ColorChoice.white) }
    var timeControl by remember { mutableStateOf(last?.timeControl) }
    var assists by remember { mutableStateOf(last?.assists ?: Assists()) }

    SetupSheet(
        title = stringResource(R.string.play_setup_new_game),
        onDismiss = onDismiss,
        onStart = { onStart(GameSetup.againstComputer(opponent, colorChoice.resolve(), settings.displayName, timeControl, assists)) },
    ) {
        ArenaCard {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    AvatarView(opponent.symbol, opponent.color, size = 56.dp)
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(opponent.name, style = Theme.title, color = Theme.colors.textPrimary)
                        Text(
                            stringResource(R.string.play_opponent_level_long_format, opponent.id, opponent.estimatedElo),
                            style = Theme.caption,
                            color = Theme.colors.textSecondary,
                        )
                    }
                }
                Text(stringResource(opponent.personality), style = Theme.footnote, color = Theme.colors.textPrimary)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Filled.SportsMartialArts, contentDescription = null, tint = Theme.colors.textSecondary, modifier = Modifier.size(18.dp))
                    Text(stringResource(opponent.style), style = Theme.footnote, color = Theme.colors.textSecondary)
                }
            }
        }

        ArenaCard {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionTitle(stringResource(R.string.play_setup_your_color))
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    ColorChoice.entries.forEachIndexed { index, choice ->
                        SegmentedButton(
                            selected = colorChoice == choice,
                            onClick = { colorChoice = choice },
                            shape = SegmentedButtonDefaults.itemShape(index, ColorChoice.entries.size),
                            modifier = Modifier.height(48.dp).testTag("setup_color_${choice.name}"),
                            colors = SegmentedButtonDefaults.colors(
                                activeContainerColor = Theme.colors.emerald,
                                activeContentColor = Theme.colors.onAccent,
                                activeBorderColor = Theme.colors.emerald,
                                inactiveContainerColor = Theme.colors.surfaceRaised,
                                inactiveContentColor = Theme.colors.textPrimary,
                                inactiveBorderColor = Theme.colors.border,
                            ),
                            icon = {},
                        ) {
                            Text(stringResource(choice.title), style = Theme.footnote.copy(fontWeight = FontWeight.SemiBold), maxLines = 1)
                        }
                    }
                }
            }
        }

        ArenaCard {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionTitle(stringResource(R.string.play_setup_time_control))
                TimeControlPicker(timeControl) { timeControl = it }
            }
        }

        ArenaCard {
            Column {
                SectionTitle(stringResource(R.string.play_setup_assists))
                SwitchRow(R.string.play_setup_assist_hints, assists.hints, "setup_assist_hints") { assists = assists.copy(hints = it) }
                SwitchRow(R.string.play_setup_assist_undo, assists.undo, "setup_assist_undo") { assists = assists.copy(undo = it) }
                SwitchRow(R.string.play_setup_assist_threats, assists.threats, "setup_assist_threats") { assists = assists.copy(threats = it) }
                SwitchRow(R.string.play_setup_assist_explanations, assists.explanations, "setup_assist_explanations") { assists = assists.copy(explanations = it) }
            }
        }
    }
}

/** Préparation d'une partie à deux sur le même appareil. */
@Composable
private fun LocalSetupSheet(settings: AppSettings, onDismiss: () -> Unit, onStart: (GameSetup) -> Unit) {
    var whiteName by rememberSaveable { mutableStateOf(settings.displayName) }
    var blackName by rememberSaveable { mutableStateOf("") }
    var timeControl by remember { mutableStateOf<TimeControl?>(null) }
    var autoFlip by rememberSaveable { mutableStateOf(true) }
    val defaultWhite = stringResource(R.string.play_setup_color_white)
    val defaultBlack = stringResource(R.string.play_setup_color_black)

    SetupSheet(
        title = stringResource(R.string.play_local_game),
        onDismiss = onDismiss,
        onStart = {
            onStart(
                GameSetup(
                    mode = GameMode.Local,
                    timeControl = timeControl,
                    whiteName = whiteName.trim().ifEmpty { defaultWhite },
                    blackName = blackName.trim().ifEmpty { defaultBlack },
                    assists = Assists.none,
                    autoFlip = autoFlip,
                ),
            )
        },
    ) {
        ArenaCard {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionTitle(stringResource(R.string.play_setup_players))
                NameField(whiteName, defaultWhite, "setup_white_name") { whiteName = it }
                NameField(blackName, defaultBlack, "setup_black_name") { blackName = it }
            }
        }

        ArenaCard {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionTitle(stringResource(R.string.play_setup_time_control))
                TimeControlPicker(timeControl) { timeControl = it }
            }
        }

        ArenaCard {
            SwitchRow(R.string.play_setup_auto_flip, autoFlip, "setup_auto_flip") { autoFlip = it }
        }
    }
}

@Composable
private fun NameField(value: String, label: String, tag: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = { onChange(it.take(20)) },
        label = { Text(label) },
        singleLine = true,
        shape = RoundedCornerShape(Theme.radiusSmall),
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = Theme.colors.textPrimary,
            unfocusedTextColor = Theme.colors.textPrimary,
            focusedContainerColor = Theme.colors.surfaceRaised,
            unfocusedContainerColor = Theme.colors.surfaceRaised,
            focusedBorderColor = Theme.colors.emerald,
            unfocusedBorderColor = Theme.colors.border,
            focusedLabelColor = Theme.colors.emerald,
            unfocusedLabelColor = Theme.colors.textSecondary,
            cursorColor = Theme.colors.emerald,
        ),
        modifier = Modifier.fillMaxWidth().testTag(tag),
    )
}

/** Ligne à interrupteur : toute la ligne est cliquable. */
@Composable
private fun SwitchRow(@StringRes label: Int, checked: Boolean, tag: String, onChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .clickable(role = Role.Switch) { onChange(!checked) }
            .semantics { toggleableState = if (checked) ToggleableState.On else ToggleableState.Off }
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(stringResource(label), style = Theme.subheadline, color = Theme.colors.textPrimary, modifier = Modifier.weight(1f))
        Switch(
            checked = checked,
            onCheckedChange = null,
            colors = SwitchDefaults.colors(
                checkedTrackColor = Theme.colors.emerald,
                checkedThumbColor = Theme.colors.onAccent,
                uncheckedTrackColor = Theme.colors.surfaceRaised,
                uncheckedThumbColor = Theme.colors.textSecondary,
                uncheckedBorderColor = Theme.colors.border,
            ),
        )
    }
}
