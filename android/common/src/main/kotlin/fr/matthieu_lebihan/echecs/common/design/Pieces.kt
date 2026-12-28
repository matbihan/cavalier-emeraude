package fr.matthieu_lebihan.echecs.common.design

import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import fr.matthieu_lebihan.echecs.common.R
import fr.matthieu_lebihan.echecs.core.Piece
import fr.matthieu_lebihan.echecs.core.PieceColor
import fr.matthieu_lebihan.echecs.core.PieceKind

/** Thèmes de couleurs de l'échiquier. */
enum class BoardTheme(@StringRes val label: Int, val light: Color, val dark: Color) {
    emerald(R.string.board_theme_emerald, hexColor(0xE6EBD8), hexColor(0x2E8B68)),
    night(R.string.board_theme_night, hexColor(0xB4BFDB), hexColor(0x3D4C7D)),
    sand(R.string.board_theme_sand, hexColor(0xEADCC2), hexColor(0xA87B52)),
    slate(R.string.board_theme_slate, hexColor(0xD6DAE0), hexColor(0x67748A)),
}

/**
 * Jeux de pièces. « Arena » et « Duo » sont des dessins vectoriels originaux ;
 * « Glyphes » utilise les symboles d'échecs Unicode de la police système.
 */
enum class PieceStyle(@StringRes val label: Int) {
    arena(R.string.piece_style_arena),
    duo(R.string.piece_style_duo),
    glyphs(R.string.piece_style_glyphs),
}

/** Silhouettes originales des pièces, dessinées dans un repère 100 × 100 (mêmes tracés que l'application iOS). */
object PiecePaths {
    private val shapes = HashMap<PieceKind, Path>()
    private val details = HashMap<PieceKind, Path>()

    fun shape(kind: PieceKind): Path = synchronized(shapes) { shapes.getOrPut(kind) { buildShape(kind) } }
    fun detail(kind: PieceKind): Path = synchronized(details) { details.getOrPut(kind) { buildDetail(kind) } }

    private fun Path.polygon(vararg points: Pair<Float, Float>) {
        moveTo(points[0].first, points[0].second)
        for (i in 1 until points.size) lineTo(points[i].first, points[i].second)
        close()
    }

    private fun Path.roundedRect(x: Float, y: Float, w: Float, h: Float, r: Float) =
        addRoundRect(RoundRect(Rect(Offset(x, y), Size(w, h)), CornerRadius(r, r)))

    private fun Path.ellipse(x: Float, y: Float, w: Float, h: Float) = addOval(Rect(Offset(x, y), Size(w, h)))

    private fun buildShape(kind: PieceKind): Path = Path().apply {
        // Socle commun à toutes les pièces.
        polygon(33f to 70f, 67f to 70f, 74f to 81f, 26f to 81f)
        roundedRect(19f, 81f, 62f, 10f, 4f)
        when (kind) {
            PieceKind.pawn -> {
                ellipse(35f, 17f, 30f, 30f)
                polygon(42f to 44f, 58f to 44f, 65f to 70f, 35f to 70f)
            }
            PieceKind.rook -> polygon(
                27f to 15f, 38f to 15f, 38f to 23f, 45f to 23f, 45f to 15f, 55f to 15f, 55f to 23f, 62f to 23f, 62f to 15f, 73f to 15f,
                73f to 33f, 64f to 39f, 66f to 70f, 34f to 70f, 36f to 39f, 27f to 33f,
            )
            PieceKind.knight -> {
                moveTo(33f, 70f)
                cubicTo(33f, 58f, 45f, 54f, 47f, 45f)
                lineTo(33f, 51f); lineTo(22f, 43f); lineTo(25f, 34f); lineTo(44f, 17f); lineTo(46f, 6f); lineTo(55f, 14f)
                cubicTo(72f, 22f, 78f, 48f, 70f, 70f)
                close()
            }
            PieceKind.bishop -> {
                ellipse(45f, 5f, 10f, 10f)
                moveTo(50f, 14f)
                cubicTo(60f, 21f, 67f, 32f, 65f, 42f)
                cubicTo(63f, 51f, 57f, 57f, 50f, 57f)
                cubicTo(43f, 57f, 37f, 51f, 35f, 42f)
                cubicTo(33f, 32f, 40f, 21f, 50f, 14f)
                close()
                roundedRect(35f, 55f, 30f, 7f, 3f)
                polygon(42f to 61f, 58f to 61f, 66f to 70f, 34f to 70f)
            }
            PieceKind.queen -> {
                polygon(
                    27f to 62f, 20f to 27f, 31f to 46f, 36f to 21f, 43f to 44f, 50f to 18f, 57f to 44f, 64f to 21f, 69f to 46f, 80f to 27f,
                    73f to 62f, 67f to 70f, 33f to 70f,
                )
                for ((x, y) in listOf(20f to 24f, 36f to 18f, 50f to 14f, 64f to 18f, 80f to 24f)) ellipse(x - 5f, y - 5f, 10f, 10f)
            }
            PieceKind.king -> {
                roundedRect(46f, 3f, 8f, 26f, 2f)
                roundedRect(38f, 9f, 24f, 8f, 2f)
                moveTo(34f, 70f)
                lineTo(25f, 44f)
                quadraticTo(27f, 24f, 50f, 30f)
                quadraticTo(73f, 24f, 75f, 44f)
                lineTo(66f, 70f)
                close()
            }
        }
    }

    /** Détails intérieurs (œil du cavalier, entaille du fou), tracés dans la couleur du contour. */
    private fun buildDetail(kind: PieceKind): Path = Path().apply {
        when (kind) {
            PieceKind.knight -> ellipse(39.5f, 25.5f, 6f, 6f)
            PieceKind.bishop -> polygon(51f to 25f, 58f to 36f, 55f to 38f, 48f to 27f)
            else -> Unit
        }
    }
}

fun pieceFill(style: PieceStyle, color: PieceColor): Color = when {
    style == PieceStyle.duo && color == PieceColor.white -> hexColor(0xFBF3DC)
    style == PieceStyle.duo -> hexColor(0x0C2A24)
    color == PieceColor.white -> hexColor(0xF6F3EA)
    else -> hexColor(0x1B2133)
}

fun pieceOutline(style: PieceStyle, color: PieceColor): Color = when {
    style == PieceStyle.duo && color == PieceColor.white -> hexColor(0x9C6F1E)
    style == PieceStyle.duo -> hexColor(0x3FD9A4)
    color == PieceColor.white -> hexColor(0x1B2133)
    else -> hexColor(0xD5DAE8)
}

/** Dessine une pièce vectorielle dans le carré de côté `side` dont le coin haut gauche est `topLeft`. */
fun DrawScope.drawPiece(piece: Piece, style: PieceStyle, topLeft: Offset, side: Float) {
    val scale = side / 100f
    val fill = pieceFill(style, piece.color)
    val outline = pieceOutline(style, piece.color)
    withTransform({
        translate(topLeft.x, topLeft.y)
        scale(scale, scale, pivot = Offset.Zero)
    }) {
        val shape = PiecePaths.shape(piece.kind)
        drawPath(shape, fill)
        drawPath(shape, outline, style = Stroke(width = 3.5f, join = StrokeJoin.Round))
        drawPath(PiecePaths.detail(piece.kind), outline)
    }
}

/** Symbole Unicode plein, suivi du sélecteur de variante texte pour éviter le rendu emoji. */
fun pieceGlyph(kind: PieceKind): String = when (kind) {
    PieceKind.king -> "♚"
    PieceKind.queen -> "♛"
    PieceKind.rook -> "♜"
    PieceKind.bishop -> "♝"
    PieceKind.knight -> "♞"
    PieceKind.pawn -> "♟"
} + "\uFE0E"

@Composable
fun PieceView(piece: Piece, modifier: Modifier = Modifier, style: PieceStyle = PieceStyle.arena) {
    val context = LocalContext.current
    val label = remember(piece) { piece.accessibilityName(context) }
    if (style == PieceStyle.glyphs) {
        BoxWithConstraints(modifier.aspectRatio(1f).semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
            val side = minOf(maxWidth, maxHeight)
            val fontSize = with(LocalDensity.current) { (side * 0.74f).toSp() }
            val outline = pieceOutline(style, piece.color)
            val stroke = with(LocalDensity.current) { side.toPx() } * 0.07f
            // Contour puis remplissage : les symboles de la police système restent lisibles sur toutes les cases.
            Text(
                pieceGlyph(piece.kind),
                style = TextStyle(fontSize = fontSize, color = outline, drawStyle = Stroke(stroke, join = StrokeJoin.Round)),
                maxLines = 1,
                softWrap = false,
            )
            Text(
                pieceGlyph(piece.kind),
                style = TextStyle(fontSize = fontSize, color = pieceFill(style, piece.color)),
                maxLines = 1,
                softWrap = false,
            )
        }
    } else {
        Canvas(modifier.aspectRatio(1f).semantics { contentDescription = label }) {
            val side = minOf(size.width, size.height)
            drawPiece(piece, style, Offset((size.width - side) / 2, (size.height - side) / 2), side)
        }
    }
}

@StringRes
fun PieceKind.nameRes(): Int = when (this) {
    PieceKind.pawn -> R.string.piece_pawn
    PieceKind.knight -> R.string.piece_knight
    PieceKind.bishop -> R.string.piece_bishop
    PieceKind.rook -> R.string.piece_rook
    PieceKind.queen -> R.string.piece_queen
    PieceKind.king -> R.string.piece_king
}

@StringRes
fun PieceColor.nameRes(): Int = if (this == PieceColor.white) R.string.color_white_side else R.string.color_black_side

fun Piece.accessibilityName(context: android.content.Context): String =
    context.getString(
        if (color == PieceColor.white) R.string.piece_white_format else R.string.piece_black_format,
        context.getString(kind.nameRes()),
    )

/** Convertit un coup SAN (lettres anglaises du PGN) vers les initiales françaises : R, D, T, F, C. */
fun frenchSAN(san: String): String = buildString(san.length) {
    for (ch in san) append(
        when (ch) {
            'K' -> 'R'
            'Q' -> 'D'
            'R' -> 'T'
            'B' -> 'F'
            'N' -> 'C'
            else -> ch
        },
    )
}
