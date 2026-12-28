package fr.matthieu_lebihan.echecs.online.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import fr.matthieu_lebihan.echecs.common.design.Theme
import fr.matthieu_lebihan.echecs.common.design.hexColor
import fr.matthieu_lebihan.echecs.common.design.symbolIcon
import fr.matthieu_lebihan.echecs.common.model.TimeControlPresets
import fr.matthieu_lebihan.echecs.common.model.nameRes
import fr.matthieu_lebihan.echecs.common.model.symbol
import fr.matthieu_lebihan.echecs.core.TimeControl
import fr.matthieu_lebihan.echecs.online.OnlineServices
import fr.matthieu_lebihan.echecs.common.R as CommonR

/** Couleur d'avatar des autres joueurs. */
internal val neutralAvatar = hexColor(0x5B6480)

@Composable
internal fun rememberOnlineServices(): OnlineServices {
    val context = LocalContext.current
    return remember(context) { OnlineServices.get(context) }
}

/** Texte secondaire explicatif. */
@Composable
internal fun Footnote(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Theme.colors.textSecondary,
    align: TextAlign = TextAlign.Start,
    style: TextStyle = Theme.footnote,
) {
    Text(text, style = style, color = color, textAlign = align, modifier = modifier.fillMaxWidth())
}

/** Message d'erreur : pictogramme d'avertissement et texte en rouge. */
@Composable
internal fun ErrorLabel(text: String, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Filled.Warning, contentDescription = null, tint = Theme.colors.danger, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        Text(text, style = Theme.footnote, color = Theme.colors.danger)
    }
}

/** Champ de saisie sur surface relevée, sans trait de soulignement. */
@Composable
internal fun OnlineField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    isPassword: Boolean = false,
    enabled: Boolean = true,
    singleLine: Boolean = true,
    minLines: Int = 1,
    maxLines: Int = if (singleLine) 1 else 6,
    textStyle: TextStyle = Theme.subheadline,
) {
    TextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth(),
        enabled = enabled,
        textStyle = textStyle,
        placeholder = { Text(placeholder, style = Theme.subheadline, color = Theme.colors.textSecondary) },
        singleLine = singleLine,
        minLines = minLines,
        maxLines = maxLines,
        visualTransformation = if (isPassword) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = keyboardOptions,
        shape = RoundedCornerShape(12.dp),
        colors = TextFieldDefaults.colors(
            focusedContainerColor = Theme.colors.surfaceRaised,
            unfocusedContainerColor = Theme.colors.surfaceRaised,
            disabledContainerColor = Theme.colors.surfaceRaised,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
            disabledIndicatorColor = Color.Transparent,
            focusedTextColor = Theme.colors.textPrimary,
            unfocusedTextColor = Theme.colors.textPrimary,
            disabledTextColor = Theme.colors.textSecondary,
            cursorColor = Theme.colors.emerald,
        ),
    )
}

/**
 * Feuille modale du jeu en ligne : titre, bouton de fermeture et contenu défilant.
 * La fermer (bouton, geste ou retour) appelle `onDismiss`.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun OnlineSheet(
    title: String,
    onDismiss: () -> Unit,
    closeLabel: String = stringResource(CommonR.string.action_close),
    content: @Composable ColumnScope.() -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Theme.colors.background,
        contentColor = Theme.colors.textPrimary,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .imePadding()
                .padding(horizontal = Theme.spacing)
                .padding(bottom = Theme.spacing),
            verticalArrangement = Arrangement.spacedBy(Theme.spacing),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    title,
                    style = Theme.headline,
                    color = Theme.colors.textPrimary,
                    modifier = Modifier.weight(1f).semantics { heading() },
                )
                TextButton(onClick = onDismiss) { Text(closeLabel, color = Theme.colors.emerald) }
            }
            content()
        }
    }
}

/** Choix exclusif en segments. `tagFor` donne un `testTag` à une option. */
@Composable
internal fun <T> SegmentedChoice(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    tagFor: (T) -> String? = { null },
) {
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Theme.colors.surfaceRaised)
            .padding(3.dp)
            .selectableGroup(),
    ) {
        for ((value, label) in options) {
            val isSelected = value == selected
            val tag = tagFor(value)
            Box(
                Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = 48.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (isSelected) Theme.colors.emerald else Color.Transparent)
                    .selectable(selected = isSelected, role = Role.RadioButton, onClick = { onSelect(value) })
                    .then(if (tag != null) Modifier.testTag(tag) else Modifier)
                    .padding(horizontal = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label,
                    style = Theme.footnote.copy(fontWeight = FontWeight.SemiBold),
                    color = if (isSelected) Theme.colors.onAccent else Theme.colors.textPrimary,
                    maxLines = 1,
                )
            }
        }
    }
}

/** Petit bouton de ligne (« Accepter », « Annuler ») : plein s'il est `prominent`, discret sinon. */
@Composable
internal fun CompactButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    prominent: Boolean = false,
    enabled: Boolean = true,
) {
    Button(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        colors = ButtonDefaults.buttonColors(
            containerColor = if (prominent) Theme.colors.emerald else Theme.colors.surfaceRaised,
            contentColor = if (prominent) Theme.colors.onAccent else Theme.colors.textPrimary,
            disabledContainerColor = Theme.colors.surfaceRaised,
            disabledContentColor = Theme.colors.textSecondary,
        ),
    ) {
        Text(text, style = Theme.footnote.copy(fontWeight = FontWeight.SemiBold), maxLines = 1)
    }
}

/** Choix d'une cadence parmi les cadences standards (le jeu en ligne impose une pendule). */
@Composable
internal fun OnlineTimeControlPicker(selection: TimeControl, onSelect: (TimeControl) -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        for ((category, controls) in TimeControlPresets.all) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.width(92.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        symbolIcon(category.symbol), contentDescription = null,
                        tint = Theme.colors.textSecondary, modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        stringResource(category.nameRes),
                        style = Theme.caption.copy(fontWeight = FontWeight.SemiBold),
                        color = Theme.colors.textSecondary,
                    )
                }
                FlowRow(Modifier.weight(1f)) {
                for (control in controls) {
                    val isSelected = control == selection
                    Box(
                        Modifier
                            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                            .selectable(selected = isSelected, role = Role.RadioButton, onClick = { onSelect(control) })
                            .testTag("online_cadence_${control.label}")
                            .padding(horizontal = 4.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            control.label,
                            maxLines = 1,
                            softWrap = false,
                            style = Theme.subheadline.copy(fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"),
                            color = if (isSelected) Theme.colors.onAccent else Theme.colors.textPrimary,
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(if (isSelected) Theme.colors.emerald else Theme.colors.surfaceRaised)
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                        )
                    }
                }
                }
            }
        }
    }
}
