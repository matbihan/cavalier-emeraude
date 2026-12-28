package fr.matthieu_lebihan.echecs.learn

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DirectionsWalk
import androidx.compose.material.icons.automirrored.filled.Help
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.filled.ShowChart
import androidx.compose.material.icons.filled.AllInclusive
import androidx.compose.material.icons.filled.AltRoute
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Balance
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Dangerous
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.EventAvailable
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.GppMaybe
import androidx.compose.material.icons.filled.GpsFixed
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material.icons.filled.HourglassBottom
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.MilitaryTech
import androidx.compose.material.icons.filled.Nightlight
import androidx.compose.material.icons.filled.OpenWith
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Sailing
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material.icons.filled.SportsScore
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Stars
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.WorkspacePremium
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import fr.matthieu_lebihan.echecs.common.design.Theme
import fr.matthieu_lebihan.echecs.common.design.hexColor
import fr.matthieu_lebihan.echecs.core.Achievement
import fr.matthieu_lebihan.echecs.core.Evaluation
import fr.matthieu_lebihan.echecs.core.GamePhase
import fr.matthieu_lebihan.echecs.core.Lesson
import fr.matthieu_lebihan.echecs.core.Mission
import fr.matthieu_lebihan.echecs.core.MoveQuality
import fr.matthieu_lebihan.echecs.core.PieceColor
import fr.matthieu_lebihan.echecs.core.PuzzleTheme
import fr.matthieu_lebihan.echecs.core.Weakness
import fr.matthieu_lebihan.echecs.core.WeaknessKind
import java.util.Locale
import kotlin.math.abs

// Textes et icônes des modèles de `:core` (qui ne connaît ni les ressources ni Compose).

/** Nombre décimal dans la langue de l'appareil (« 1,3 »). */
internal fun decimal(value: Double, digits: Int): String = String.format(Locale.getDefault(), "%.${digits}f", value)

/** Texte court d'une évaluation : « +1,3 », « Mat en 3 pour les Noirs », « 1-0 ». */
internal fun Evaluation.label(context: Context): String = when (this) {
    is Evaluation.Centipawns -> {
        val pawns = value / 100.0
        // Pas de signe devant une valeur arrondie à zéro.
        if (abs(pawns) < 0.05) decimal(0.0, 1) else String.format(Locale.getDefault(), "%+.1f", pawns)
    }
    is Evaluation.Mate ->
        if (n > 0) context.getString(R.string.learn_eval_mate_white, n) else context.getString(R.string.learn_eval_mate_black, -n)
    is Evaluation.Finished -> if (whiteScore > 0.5) "1-0" else if (whiteScore < 0.5) "0-1" else "½-½"
}

@get:StringRes
internal val MoveQuality.titleRes: Int
    get() = when (this) {
        MoveQuality.excellent -> R.string.learn_quality_excellent
        MoveQuality.good -> R.string.learn_quality_good
        MoveQuality.inaccuracy -> R.string.learn_quality_inaccuracy
        MoveQuality.mistake -> R.string.learn_quality_mistake
        MoveQuality.blunder -> R.string.learn_quality_blunder
    }

internal val MoveQuality.color: Color
    @Composable @ReadOnlyComposable get() = when (this) {
        MoveQuality.excellent -> Theme.colors.emerald
        MoveQuality.good -> Theme.colors.textSecondary
        MoveQuality.inaccuracy -> Theme.colors.gold
        MoveQuality.mistake -> hexColor(0xE0803A)
        MoveQuality.blunder -> Theme.colors.danger
    }

internal val MoveQuality.icon: ImageVector
    get() = when (this) {
        MoveQuality.excellent -> Icons.Filled.Star
        MoveQuality.good -> Icons.Filled.CheckCircle
        MoveQuality.inaccuracy -> Icons.AutoMirrored.Filled.Help
        MoveQuality.mistake -> Icons.Filled.Warning
        MoveQuality.blunder -> Icons.Filled.Dangerous
    }

@get:StringRes
internal val PuzzleTheme.titleRes: Int
    get() = when (this) {
        PuzzleTheme.mateIn1 -> R.string.learn_theme_mate1
        PuzzleTheme.mateIn2 -> R.string.learn_theme_mate2
        PuzzleTheme.mateIn3 -> R.string.learn_theme_mate3
        PuzzleTheme.advantage -> R.string.learn_theme_advantage
    }

/** « Les Blancs » / « Les Noirs ». */
@get:StringRes
internal val PieceColor.sideNameRes: Int
    get() = if (this == PieceColor.white) R.string.learn_side_white else R.string.learn_side_black

internal val Lesson.icon: ImageVector
    get() = when (symbol) {
        "arrow.up.and.down.and.arrow.left.and.right" -> Icons.Filled.OpenWith
        "sparkles" -> Icons.Filled.AutoAwesome
        "crown.fill" -> Icons.Filled.WorkspacePremium
        "scalemass.fill" -> Icons.Filled.Balance
        "flag.checkered" -> Icons.Filled.SportsScore
        "arrow.triangle.branch" -> Icons.Filled.AltRoute
        "pin.fill" -> Icons.Filled.PushPin
        "arrow.right.to.line" -> Icons.Filled.SkipNext
        "eye.fill" -> Icons.Filled.Visibility
        "play.fill" -> Icons.Filled.PlayArrow
        "flag.2.crossed.fill" -> Icons.Filled.Flag
        else -> Icons.AutoMirrored.Filled.MenuBook
    }

// Missions

internal fun Mission.title(context: Context): String = when (kind) {
    Mission.Kind.playGame ->
        if (target == 1) context.getString(R.string.learn_mission_play_one) else context.getString(R.string.learn_mission_play_many, target)
    Mission.Kind.winGame -> context.getString(R.string.learn_mission_win)
    Mission.Kind.solvePuzzles -> context.getString(R.string.learn_mission_puzzles, target)
    Mission.Kind.firstTryPuzzles -> context.getString(R.string.learn_mission_first_try, target)
    Mission.Kind.completeLesson -> context.getString(R.string.learn_mission_lesson)
    Mission.Kind.analyseGame -> context.getString(R.string.learn_mission_analyse)
}

internal val Mission.icon: ImageVector
    get() = when (kind) {
        Mission.Kind.playGame -> Icons.Filled.SportsEsports
        Mission.Kind.winGame -> Icons.Filled.WorkspacePremium
        Mission.Kind.solvePuzzles -> Icons.Filled.Extension
        Mission.Kind.firstTryPuzzles -> Icons.Filled.GpsFixed
        Mission.Kind.completeLesson -> Icons.AutoMirrored.Filled.MenuBook
        Mission.Kind.analyseGame -> Icons.AutoMirrored.Filled.ShowChart
    }

// Succès

@get:StringRes
internal val Achievement.titleRes: Int
    get() = when (id) {
        "first-game" -> R.string.learn_achievement_first_game_title
        "first-win" -> R.string.learn_achievement_first_win_title
        "ten-wins" -> R.string.learn_achievement_ten_wins_title
        "fifty-games" -> R.string.learn_achievement_fifty_games_title
        "streak-3" -> R.string.learn_achievement_streak_3_title
        "black-win" -> R.string.learn_achievement_black_win_title
        "quick-mate" -> R.string.learn_achievement_quick_mate_title
        "level-5" -> R.string.learn_achievement_level_5_title
        "level-8" -> R.string.learn_achievement_level_8_title
        "online-debut" -> R.string.learn_achievement_online_debut_title
        "online-wins-5" -> R.string.learn_achievement_online_wins_5_title
        "tournament" -> R.string.learn_achievement_tournament_title
        "puzzles-10" -> R.string.learn_achievement_puzzles_10_title
        "puzzles-50" -> R.string.learn_achievement_puzzles_50_title
        "first-try-10" -> R.string.learn_achievement_first_try_10_title
        "first-lesson" -> R.string.learn_achievement_first_lesson_title
        "all-lessons" -> R.string.learn_achievement_all_lessons_title
        "analyst" -> R.string.learn_achievement_analyst_title
        "perfect-week" -> R.string.learn_achievement_perfect_week_title
        else -> R.string.learn_achievements_title
    }

@get:StringRes
internal val Achievement.detailRes: Int
    get() = when (id) {
        "first-game" -> R.string.learn_achievement_first_game_detail
        "first-win" -> R.string.learn_achievement_first_win_detail
        "ten-wins" -> R.string.learn_achievement_ten_wins_detail
        "fifty-games" -> R.string.learn_achievement_fifty_games_detail
        "streak-3" -> R.string.learn_achievement_streak_3_detail
        "black-win" -> R.string.learn_achievement_black_win_detail
        "quick-mate" -> R.string.learn_achievement_quick_mate_detail
        "level-5" -> R.string.learn_achievement_level_5_detail
        "level-8" -> R.string.learn_achievement_level_8_detail
        "online-debut" -> R.string.learn_achievement_online_debut_detail
        "online-wins-5" -> R.string.learn_achievement_online_wins_5_detail
        "tournament" -> R.string.learn_achievement_tournament_detail
        "puzzles-10" -> R.string.learn_achievement_puzzles_10_detail
        "puzzles-50" -> R.string.learn_achievement_puzzles_50_detail
        "first-try-10" -> R.string.learn_achievement_first_try_10_detail
        "first-lesson" -> R.string.learn_achievement_first_lesson_detail
        "all-lessons" -> R.string.learn_achievement_all_lessons_detail
        "analyst" -> R.string.learn_achievement_analyst_detail
        "perfect-week" -> R.string.learn_achievement_perfect_week_detail
        else -> R.string.learn_achievement_locked
    }

internal val Achievement.icon: ImageVector
    get() = when (id) {
        "first-game" -> Icons.AutoMirrored.Filled.DirectionsWalk
        "first-win" -> Icons.Filled.SportsScore
        "ten-wins" -> Icons.Filled.Stars
        "fifty-games" -> Icons.Filled.AllInclusive
        "streak-3" -> Icons.Filled.LocalFireDepartment
        "black-win" -> Icons.Filled.Nightlight
        "quick-mate" -> Icons.Filled.Bolt
        "level-5" -> Icons.Filled.Sailing
        "level-8" -> Icons.Filled.WorkspacePremium
        "online-debut" -> Icons.Filled.Public
        "online-wins-5" -> Icons.Filled.MilitaryTech
        "tournament" -> Icons.Filled.EmojiEvents
        "puzzles-10" -> Icons.Filled.Visibility
        "puzzles-50" -> Icons.Filled.Extension
        "first-try-10" -> Icons.Filled.GpsFixed
        "first-lesson" -> Icons.AutoMirrored.Filled.MenuBook
        "all-lessons" -> Icons.Filled.School
        "analyst" -> Icons.AutoMirrored.Filled.ShowChart
        "perfect-week" -> Icons.Filled.EventAvailable
        else -> Icons.Filled.Star
    }

/**
 * Symbole de la bannière d'annonce : `symbolIcon` de `:common` ne connaît que quelques noms, les autres
 * succès sont annoncés avec l'étoile.
 */
internal val Achievement.bannerSymbol: String
    get() = when (id) {
        "streak-3" -> "flame.fill"
        "black-win" -> "moon.fill"
        "quick-mate" -> "bolt.fill"
        "level-5" -> "sailboat.fill"
        "level-8" -> "crown.fill"
        "all-lessons" -> "graduationcap.fill"
        else -> "star.fill"
    }

@get:StringRes
internal val Achievement.Category.titleRes: Int
    get() = when (this) {
        Achievement.Category.play -> R.string.learn_category_play
        Achievement.Category.online -> R.string.learn_category_online
        Achievement.Category.training -> R.string.learn_category_training
    }

// Coach

@get:StringRes
internal val GamePhase.titleRes: Int
    get() = when (this) {
        GamePhase.opening -> R.string.learn_phase_opening
        GamePhase.middlegame -> R.string.learn_phase_middlegame
        GamePhase.endgame -> R.string.learn_phase_endgame
    }

@get:StringRes
internal val WeaknessKind.titleRes: Int
    get() = when (this) {
        WeaknessKind.hangingPieces -> R.string.learn_weakness_hanging_title
        WeaknessKind.missedTactics -> R.string.learn_weakness_missed_title
        WeaknessKind.kingSafety -> R.string.learn_weakness_king_title
        WeaknessKind.conversion -> R.string.learn_weakness_conversion_title
        WeaknessKind.opening -> R.string.learn_weakness_opening_title
        WeaknessKind.middlegame -> R.string.learn_weakness_middlegame_title
        WeaknessKind.endgame -> R.string.learn_weakness_endgame_title
        WeaknessKind.pawnEndings -> R.string.learn_weakness_pawn_endings_title
        WeaknessKind.hastyErrors -> R.string.learn_weakness_hasty_title
        WeaknessKind.openingTime -> R.string.learn_weakness_opening_time_title
    }

/** Nom court, pour dire ce qu'une étape du programme travaille. */
@get:StringRes
internal val WeaknessKind.shortNameRes: Int
    get() = when (this) {
        WeaknessKind.hangingPieces -> R.string.learn_weakness_hanging_short
        WeaknessKind.missedTactics -> R.string.learn_weakness_missed_short
        WeaknessKind.kingSafety -> R.string.learn_weakness_king_short
        WeaknessKind.conversion -> R.string.learn_weakness_conversion_short
        WeaknessKind.opening -> R.string.learn_weakness_opening_short
        WeaknessKind.middlegame -> R.string.learn_weakness_middlegame_short
        WeaknessKind.endgame -> R.string.learn_weakness_endgame_short
        WeaknessKind.pawnEndings -> R.string.learn_weakness_pawn_endings_short
        WeaknessKind.hastyErrors -> R.string.learn_weakness_hasty_short
        WeaknessKind.openingTime -> R.string.learn_weakness_opening_time_short
    }

/** Conseil pratique, formulé à partir de ce que la mesure établit, sans rien y ajouter. */
@get:StringRes
internal val WeaknessKind.adviceRes: Int
    get() = when (this) {
        WeaknessKind.hangingPieces -> R.string.learn_weakness_hanging_advice
        WeaknessKind.missedTactics -> R.string.learn_weakness_missed_advice
        WeaknessKind.kingSafety -> R.string.learn_weakness_king_advice
        WeaknessKind.conversion -> R.string.learn_weakness_conversion_advice
        WeaknessKind.opening -> R.string.learn_weakness_opening_advice
        WeaknessKind.middlegame -> R.string.learn_weakness_middlegame_advice
        WeaknessKind.endgame, WeaknessKind.pawnEndings -> R.string.learn_weakness_endgame_advice
        WeaknessKind.hastyErrors -> R.string.learn_weakness_hasty_advice
        WeaknessKind.openingTime -> R.string.learn_weakness_opening_time_advice
    }

internal val WeaknessKind.icon: ImageVector
    get() = when (this) {
        WeaknessKind.hangingPieces -> Icons.Filled.GppMaybe
        WeaknessKind.missedTactics -> Icons.Filled.GpsFixed
        WeaknessKind.kingSafety -> Icons.Filled.WorkspacePremium
        WeaknessKind.conversion -> Icons.Filled.SportsScore
        WeaknessKind.opening -> Icons.AutoMirrored.Filled.MenuBook
        WeaknessKind.middlegame -> Icons.Filled.GridOn
        WeaknessKind.endgame, WeaknessKind.pawnEndings -> Icons.Filled.HourglassBottom
        WeaknessKind.hastyErrors -> Icons.Filled.Speed
        WeaknessKind.openingTime -> Icons.Filled.Timer
    }

/** Constat chiffré, tiré des parties et de l'analyse de Stockfish. */
internal fun Weakness.evidence(context: Context, averageLoss: Double?): String {
    fun percent(value: Double) = decimal(value * 100, 1)
    return when (kind) {
        WeaknessKind.hangingPieces -> context.getString(R.string.learn_evidence_hanging, occurrences, sample)
        WeaknessKind.missedTactics -> context.getString(R.string.learn_evidence_missed, occurrences, sample)
        WeaknessKind.kingSafety -> {
            val base = context.getString(R.string.learn_evidence_king, occurrences, sample)
            if (examples.isEmpty()) base else base + " " + context.getString(R.string.learn_evidence_king_checks, examples.size)
        }
        WeaknessKind.conversion -> context.getString(R.string.learn_evidence_conversion, sample, occurrences)
        WeaknessKind.opening, WeaknessKind.middlegame, WeaknessKind.endgame ->
            context.getString(R.string.learn_evidence_phase, percent(measure ?: 0.0), percent(averageLoss ?: 0.0), sample, occurrences)
        WeaknessKind.pawnEndings -> context.getString(R.string.learn_evidence_pawn_endings, occurrences, sample)
        WeaknessKind.hastyErrors -> context.getString(R.string.learn_evidence_hasty, occurrences, sample)
        WeaknessKind.openingTime -> context.getString(R.string.learn_evidence_opening_time, percent(measure ?: 0.0), sample)
    }
}
