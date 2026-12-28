package fr.matthieu_lebihan.echecs.common.design

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Couleur opaque à partir d'une valeur hexadécimale RVB (`0x19C28A`). */
fun hexColor(rgb: Long): Color = Color(0xFF000000 or rgb)

/** Jetons de couleur du design system, repris de l'application iOS (cavalier émeraude sur fond nuit). */
@Immutable
data class ArenaColors(
    val background: Color,
    val surface: Color,
    val surfaceRaised: Color,
    val border: Color,
    val emerald: Color,
    val gold: Color,
    val danger: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    /** Texte posé sur un aplat émeraude ou doré. */
    val onAccent: Color = hexColor(0x04130D),
    val isDark: Boolean,
)

val DarkArenaColors = ArenaColors(
    background = hexColor(0x060A18), surface = hexColor(0x0E152E), surfaceRaised = hexColor(0x18213F),
    border = hexColor(0x232D52), emerald = hexColor(0x19C28A), gold = hexColor(0xE3B85C), danger = hexColor(0xF0616D),
    textPrimary = hexColor(0xF2F4FA), textSecondary = hexColor(0x9AA3BF), isDark = true,
)

val LightArenaColors = ArenaColors(
    background = hexColor(0xF3F5FA), surface = hexColor(0xFFFFFF), surfaceRaised = hexColor(0xE9EDF6),
    border = hexColor(0xD9DEEA), emerald = hexColor(0x0E9F6E), gold = hexColor(0xB0812A), danger = hexColor(0xD33F4E),
    textPrimary = hexColor(0x0B1020), textSecondary = hexColor(0x5B6480), isDark = false,
)

private val LocalArenaColors = staticCompositionLocalOf { DarkArenaColors }

/** Accès aux jetons : `Theme.colors.emerald`, `Theme.spacing`. */
object Theme {
    val colors: ArenaColors
        @Composable @ReadOnlyComposable get() = LocalArenaColors.current

    val spacing: Dp = 16.dp
    val spacingSmall: Dp = 8.dp
    val radius: Dp = 18.dp
    val radiusSmall: Dp = 12.dp

    /** Durée des animations rapides (déplacement d'une pièce, apparition d'un panneau). */
    const val quickMillis = 220

    val title = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.Bold)
    val headline = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
    val number = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum")
    val subheadline = TextStyle(fontSize = 15.sp)
    val footnote = TextStyle(fontSize = 13.sp)
    val caption = TextStyle(fontSize = 12.sp)
    val caption2 = TextStyle(fontSize = 11.sp)
}

enum class AppearanceMode { dark, light, system }

@Composable
fun ArenaTheme(appearance: AppearanceMode = AppearanceMode.dark, content: @Composable () -> Unit) {
    val dark = when (appearance) {
        AppearanceMode.dark -> true
        AppearanceMode.light -> false
        AppearanceMode.system -> isSystemInDarkTheme()
    }
    val colors = if (dark) DarkArenaColors else LightArenaColors
    val scheme = if (dark) {
        darkColorScheme(
            primary = colors.emerald, onPrimary = colors.onAccent, secondary = colors.gold, onSecondary = colors.onAccent,
            tertiary = colors.gold, background = colors.background, onBackground = colors.textPrimary,
            surface = colors.surface, onSurface = colors.textPrimary, surfaceVariant = colors.surfaceRaised,
            onSurfaceVariant = colors.textSecondary, outline = colors.border, outlineVariant = colors.border,
            error = colors.danger, onError = colors.onAccent, surfaceContainer = colors.surface,
            surfaceContainerHigh = colors.surfaceRaised, surfaceContainerHighest = colors.surfaceRaised,
            surfaceContainerLow = colors.surface, surfaceContainerLowest = colors.background,
            primaryContainer = colors.surfaceRaised, onPrimaryContainer = colors.textPrimary,
            secondaryContainer = colors.surfaceRaised, onSecondaryContainer = colors.textPrimary,
        )
    } else {
        lightColorScheme(
            primary = colors.emerald, onPrimary = Color.White, secondary = colors.gold, onSecondary = Color.White,
            tertiary = colors.gold, background = colors.background, onBackground = colors.textPrimary,
            surface = colors.surface, onSurface = colors.textPrimary, surfaceVariant = colors.surfaceRaised,
            onSurfaceVariant = colors.textSecondary, outline = colors.border, outlineVariant = colors.border,
            error = colors.danger, onError = Color.White, surfaceContainer = colors.surface,
            surfaceContainerHigh = colors.surfaceRaised, surfaceContainerHighest = colors.surfaceRaised,
            surfaceContainerLow = colors.surface, surfaceContainerLowest = colors.background,
            primaryContainer = colors.surfaceRaised, onPrimaryContainer = colors.textPrimary,
            secondaryContainer = colors.surfaceRaised, onSecondaryContainer = colors.textPrimary,
        )
    }
    CompositionLocalProvider(LocalArenaColors provides colors) {
        MaterialTheme(colorScheme = scheme, typography = Typography(), content = content)
    }
}
