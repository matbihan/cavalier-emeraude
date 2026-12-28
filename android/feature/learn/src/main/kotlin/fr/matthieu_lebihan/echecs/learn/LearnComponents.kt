package fr.matthieu_lebihan.echecs.learn

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import fr.matthieu_lebihan.echecs.common.design.PrimaryButton
import fr.matthieu_lebihan.echecs.common.design.Theme

@Composable
internal fun rememberLearnServices(): LearnServices {
    val context = LocalContext.current
    return remember(context) { LearnServices.get(context) }
}

/** Message d'état d'un exercice (« À toi de jouer », « Résolu »…), annoncé par le lecteur d'écran quand il change. */
@Composable
internal fun StatusRow(icon: ImageVector, text: String, color: Color, modifier: Modifier = Modifier) {
    Row(
        modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 44.dp)
            .clip(RoundedCornerShape(Theme.radiusSmall))
            .background(Theme.colors.surface)
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Text(text, style = Theme.subheadline.copy(fontWeight = FontWeight.SemiBold), color = color)
    }
}

/** Barre d'avancement « fait / total ». */
@Composable
internal fun ProgressBar(progress: Int, total: Int, modifier: Modifier = Modifier, color: Color = Theme.colors.emerald) {
    val fraction = if (total <= 0) 0f else (progress.toFloat() / total).coerceIn(0f, 1f)
    LinearProgressIndicator(
        progress = { fraction },
        modifier = modifier.fillMaxWidth().height(4.dp),
        color = color,
        trackColor = Theme.colors.surfaceRaised,
        strokeCap = StrokeCap.Round,
        gapSize = 0.dp,
        drawStopIndicator = {},
    )
}

/** Pictogramme sur pastille carrée arrondie (leçons, étapes du coach). */
@Composable
internal fun IconTile(icon: ImageVector, container: Color, modifier: Modifier = Modifier, size: Dp = 40.dp, tint: Color = Theme.colors.onAccent) {
    Box(
        modifier.size(size).clip(RoundedCornerShape(10.dp)).background(container),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(size * 0.55f))
    }
}

@Composable
internal fun Chevron() {
    Icon(Icons.Filled.ChevronRight, contentDescription = null, tint = Theme.colors.textSecondary, modifier = Modifier.size(18.dp))
}

/** Action secondaire sous forme de texte, avec une cible tactile de 48 dp. */
@Composable
internal fun TextAction(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, color: Color = Theme.colors.textSecondary) {
    Box(
        modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .clip(RoundedCornerShape(Theme.radiusSmall))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = Theme.footnote.copy(fontWeight = FontWeight.SemiBold), color = color)
    }
}

/** Écran de fin d'une leçon ou d'une étape : sceau, titre, texte et bouton de retour. */
@Composable
internal fun DoneView(title: String, text: String, buttonText: String, onBack: () -> Unit, extra: @Composable () -> Unit = {}) {
    Column(
        Modifier.fillMaxWidth().padding(top = 40.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(Icons.Filled.Verified, contentDescription = null, tint = Theme.colors.emerald, modifier = Modifier.size(56.dp))
        Text(title, style = Theme.title, color = Theme.colors.textPrimary, textAlign = TextAlign.Center)
        Text(text, style = Theme.subheadline, color = Theme.colors.textSecondary, textAlign = TextAlign.Center)
        PrimaryButton(buttonText, onClick = onBack)
        extra()
    }
}
