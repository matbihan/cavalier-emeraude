package fr.matthieu_lebihan.echecs.common.design

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.text.TextStyle
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Carte standard : fond de surface, bord fin, coins arrondis. */
@Composable
fun ArenaCard(
    modifier: Modifier = Modifier,
    padding: Dp = Theme.spacing,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(Theme.radius)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Theme.colors.surface)
            .border(1.dp, Theme.colors.border, shape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(padding),
        content = content,
    )
}

@Composable
private fun ArenaButton(
    onClick: () -> Unit,
    modifier: Modifier,
    enabled: Boolean,
    container: Color,
    content: Color,
    minHeight: Dp,
    body: @Composable RowScope.() -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.97f else 1f, tween(Theme.quickMillis), label = "press")
    Row(
        modifier = modifier
            .scale(scale)
            .alpha(if (enabled) 1f else 0.4f)
            .defaultMinSize(minHeight = minHeight)
            .clip(RoundedCornerShape(Theme.radiusSmall + 2.dp))
            .background(container)
            .clickable(interactionSource = interaction, indication = androidx.compose.material3.ripple(), enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CompositionLocalProvider(LocalContentColor provides content) { body() }
    }
}

/** Bouton principal : aplat émeraude (ou `tint`), pleine largeur. */
@Composable
fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: ImageVector? = null,
    tint: Color = Theme.colors.emerald,
    busy: Boolean = false,
) {
    ArenaButton(onClick, modifier.fillMaxWidth(), enabled && !busy, tint, Theme.colors.onAccent, 52.dp) {
        if (busy) {
            CircularProgressIndicator(Modifier.size(18.dp), color = Theme.colors.onAccent, strokeWidth = 2.dp)
            Spacer(Modifier.width(8.dp))
        } else if (icon != null) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(text, style = Theme.headline, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** Bouton secondaire : surface relevée. */
@Composable
fun SecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: ImageVector? = null,
    contentColor: Color = Theme.colors.textPrimary,
) {
    ArenaButton(onClick, modifier.fillMaxWidth(), enabled, Theme.colors.surfaceRaised, contentColor, 48.dp) {
        if (icon != null) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(text, style = Theme.headline, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = Theme.headline,
        color = Theme.colors.textPrimary,
        modifier = modifier.fillMaxWidth().semantics { heading() },
    )
}

/** Avatar vectoriel : symbole sur pastille colorée. `symbol` est un nom de symbole (voir [symbolIcon]). */
@Composable
fun AvatarView(symbol: String, color: Color, modifier: Modifier = Modifier, size: Dp = 48.dp) {
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(Brush.linearGradient(listOf(color, color.copy(alpha = 0.6f))))
            .border(1.dp, Color.White.copy(alpha = 0.15f), CircleShape)
            .clearAndSetSemantics { },
        contentAlignment = Alignment.Center,
    ) {
        Icon(symbolIcon(symbol), contentDescription = null, tint = Color.White, modifier = Modifier.size(size * 0.5f))
    }
}

/** Ligne « libellé … valeur » des écrans de réglages et de statistiques. */
@Composable
fun LabeledRow(label: String, modifier: Modifier = Modifier, trailing: @Composable RowScope.() -> Unit) {
    Row(modifier.fillMaxWidth().defaultMinSize(minHeight = 44.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = Theme.subheadline, color = Theme.colors.textPrimary, modifier = Modifier.weight(1f))
        trailing()
    }
}

/** Pastille de texte (cadence, état). */
@Composable
fun Pill(text: String, modifier: Modifier = Modifier, container: Color = Theme.colors.surfaceRaised, content: Color = Theme.colors.textPrimary) {
    Text(
        text,
        style = Theme.caption.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold),
        color = content,
        modifier = modifier.clip(CircleShape).background(container).padding(horizontal = 10.dp, vertical = 5.dp),
    )
}

/**
 * Texte qui rétrécit jusqu'à tenir dans la place disponible (écran étroit, texte agrandi), au lieu
 * d'être coupé ou de déborder. Il ne descend pas sous [minScale] fois sa taille. S'il déborde encore,
 * il gagne des lignes de [startLines] jusqu'à [maxLines], puis finit par « … ».
 */
@Composable
fun FittedText(
    text: String,
    style: TextStyle,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    maxLines: Int = 1,
    startLines: Int = maxLines,
    minScale: Float = 0.6f,
    textAlign: TextAlign? = null,
) {
    var shrink by remember(text, style, maxLines) { mutableFloatStateOf(1f) }
    var lines by remember(text, style, maxLines, startLines) { mutableIntStateOf(startLines.coerceIn(1, maxLines)) }
    Text(
        text,
        modifier = modifier,
        color = color,
        style = style.copy(fontSize = style.fontSize * shrink),
        maxLines = lines,
        softWrap = lines > 1,
        overflow = TextOverflow.Ellipsis,
        textAlign = textAlign,
        onTextLayout = {
            if (it.hasVisualOverflow) {
                if (shrink > minScale) shrink = (shrink * 0.93f).coerceAtLeast(minScale)
                else if (lines < maxLines) lines += 1
            }
        },
    )
}
