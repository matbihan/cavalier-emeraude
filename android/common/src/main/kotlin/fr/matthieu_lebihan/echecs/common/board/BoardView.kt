package fr.matthieu_lebihan.echecs.common.board

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import fr.matthieu_lebihan.echecs.common.R
import fr.matthieu_lebihan.echecs.common.design.BoardTheme
import fr.matthieu_lebihan.echecs.common.design.PieceStyle
import fr.matthieu_lebihan.echecs.common.design.PieceView
import fr.matthieu_lebihan.echecs.common.design.Theme
import fr.matthieu_lebihan.echecs.common.design.hexColor
import fr.matthieu_lebihan.echecs.common.design.nameRes
import fr.matthieu_lebihan.echecs.core.Move
import fr.matthieu_lebihan.echecs.core.Piece
import fr.matthieu_lebihan.echecs.core.PieceColor
import fr.matthieu_lebihan.echecs.core.PieceKind
import fr.matthieu_lebihan.echecs.core.Position
import fr.matthieu_lebihan.echecs.core.Square
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Pièce affichée, dotée d'une identité stable pour que ses déplacements soient animés. */
data class BoardPiece(val id: Int, val piece: Piece, val square: Square) {
    companion object {
        /**
         * Met à jour la liste des pièces affichées pour refléter `position`, en conservant l'identité
         * des pièces qui se déplacent (coups, roque, annulation) ou se transforment (promotion).
         * Renvoie la nouvelle liste et le prochain identifiant libre.
         */
        fun reconcile(old: List<BoardPiece>, position: Position, nextId: Int): Pair<List<BoardPiece>, Int> {
            val remaining = old.toMutableList()
            val result = ArrayList<BoardPiece>(32)
            val unmatched = ArrayList<Pair<Square, Piece>>()
            var next = nextId

            for (square in Square.all) {
                val piece = position[square] ?: continue
                val index = remaining.indexOfFirst { it.square == square && it.piece == piece }
                if (index >= 0) result.add(remaining.removeAt(index)) else unmatched.add(square to piece)
            }

            fun distance(a: Square, b: Square) = max(abs(a.file - b.file), abs(a.rank - b.rank))

            for ((square, piece) in unmatched) {
                val same = remaining.indices.filter { remaining[it].piece == piece }
                    .minByOrNull { distance(remaining[it].square, square) }
                val promotedPawn = if (piece.kind == PieceKind.pawn) null else remaining.indexOfFirst {
                    it.piece == Piece(piece.color, PieceKind.pawn) && distance(it.square, square) == 1
                }.takeIf { it >= 0 }
                val index = same ?: promotedPawn
                if (index != null) {
                    result.add(remaining.removeAt(index).copy(piece = piece, square = square))
                } else {
                    result.add(BoardPiece(next, piece, square))
                    next += 1
                }
            }
            return result.sortedBy { it.id } to next
        }
    }
}

/** Réglages d'affichage de l'échiquier, fournis par l'application à partir des préférences. */
@Immutable
data class BoardStyle(
    val theme: BoardTheme = BoardTheme.emerald,
    val pieceStyle: PieceStyle = PieceStyle.arena,
    val showCoordinates: Boolean = true,
    val showLegalMoves: Boolean = true,
)

val LocalBoardStyle = staticCompositionLocalOf { BoardStyle() }

private class PieceTracker {
    var pieces: List<BoardPiece> = emptyList()
    var nextId = 0
    var last: Position? = null

    fun update(position: Position): List<BoardPiece> {
        if (position != last) {
            val (list, next) = BoardPiece.reconcile(pieces, position, nextId)
            pieces = list
            nextId = next
            last = position
        }
        return pieces
    }
}

private data class DragState(val from: Square?, val location: Offset, val moved: Boolean = false, val wasSelected: Boolean = false)

private data class PendingPromotion(val from: Square, val to: Square, val dragged: Boolean)

/**
 * Échiquier interactif : glisser-déposer, sélection en deux temps, coups possibles,
 * dernier coup, échec, prémouvement, indice, menaces et choix de promotion.
 *
 * @param interactiveColor camp que l'utilisateur peut jouer maintenant (`null` : lecture seule).
 * @param premoveColor camp pour lequel un prémouvement peut être saisi.
 * @param marks cases mises en valeur (leçons, indices).
 */
@Composable
fun BoardView(
    position: Position,
    modifier: Modifier = Modifier,
    bottomColor: PieceColor = PieceColor.white,
    lastMove: Move? = null,
    interactiveColor: PieceColor? = null,
    premoveColor: PieceColor? = null,
    premove: Move? = null,
    hint: Move? = null,
    threatened: Set<Square> = emptySet(),
    marks: Set<Square> = emptySet(),
    onMove: (Move) -> Unit = {},
    onPremove: (Move?) -> Unit = {},
    onSelect: () -> Unit = {},
) {
    val style = LocalBoardStyle.current
    val tracker = remember { PieceTracker() }
    val pieces = tracker.update(position)

    var selected by remember { mutableStateOf<Square?>(null) }
    var drag by remember { mutableStateOf<DragState?>(null) }
    var promotion by remember { mutableStateOf<PendingPromotion?>(null) }
    var unanimatedId by remember { mutableStateOf<Int?>(null) }

    LaunchedEffect(position) {
        selected = null
        promotion = null
    }
    LaunchedEffect(interactiveColor, premoveColor) {
        if (interactiveColor == null && premoveColor == null) selected = null
    }

    val current = rememberUpdatedState(
        BoardInputs(position, bottomColor, interactiveColor, premoveColor, premove, onMove, onPremove, onSelect),
    )

    fun commit(move: Move, dragged: Boolean) {
        unanimatedId = if (dragged) tracker.pieces.firstOrNull { it.square == move.from }?.id else null
        selected = null
        promotion = null
        current.value.onMove(move)
    }

    fun attempt(from: Square, to: Square, dragged: Boolean) {
        val inputs = current.value
        if (inputs.interactiveColor != null) {
            val candidates = inputs.position.legalMoves(from).filter { it.to == to }
            when {
                candidates.size > 1 -> promotion = PendingPromotion(from, to, dragged)
                candidates.size == 1 -> commit(candidates[0], dragged)
                else -> selected = null
            }
        } else if (inputs.premoveColor != null) {
            selected = null
            inputs.onPremove(Move(from, to, null))
        }
    }

    val description = stringResource(R.string.board_description)
    val turn = stringResource(if (position.sideToMove == PieceColor.white) R.string.board_white_to_move else R.string.board_black_to_move)
    val measurer = rememberTextMeasurer()

    BoxWithConstraints(
        modifier
            .aspectRatio(1f)
            .clip(RoundedCornerShape(10.dp))
            .testTag("board")
            .semantics {
                contentDescription = description
                stateDescription = turn
            },
    ) {
        val sidePx = with(LocalDensity.current) { minOf(maxWidth, maxHeight).toPx() }
        val cell = sidePx / 8f
        val cellDp = with(LocalDensity.current) { cell.toDp() }

        fun center(square: Square): Offset {
            val column = if (bottomColor == PieceColor.white) square.file else 7 - square.file
            val row = if (bottomColor == PieceColor.white) 7 - square.rank else square.rank
            return Offset((column + 0.5f) * cell, (row + 0.5f) * cell)
        }

        val targets: Set<Square> = remember(selected, position, interactiveColor, style.showLegalMoves) {
            val from = selected
            if (from != null && interactiveColor != null && style.showLegalMoves) position.legalMoves(from).map { it.to }.toSet() else emptySet()
        }
        val checkSquare = remember(position) { if (position.isCheck) position.kingSquare(position.sideToMove) else null }

        Canvas(
            Modifier.fillMaxSize().pointerInput(sidePx) {
                fun squareAt(point: Offset): Square? {
                    if (point.x < 0 || point.y < 0 || point.x >= sidePx || point.y >= sidePx) return null
                    val column = (point.x / cell).toInt().coerceIn(0, 7)
                    val row = (point.y / cell).toInt().coerceIn(0, 7)
                    return if (current.value.bottomColor == PieceColor.white) Square(column, 7 - row) else Square(7 - column, row)
                }
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    if (promotion != null) return@awaitEachGesture
                    val inputs = current.value
                    val active = inputs.interactiveColor ?: inputs.premoveColor
                    val startSquare = squareAt(down.position)
                    var state = DragState(null, down.position)
                    if (startSquare != null && active != null && inputs.position[startSquare]?.color == active) {
                        state = state.copy(from = startSquare, wasSelected = selected == startSquare)
                        if (selected != startSquare) {
                            selected = startSquare
                            inputs.onSelect()
                        }
                    }
                    drag = state
                    var last = down.position
                    var total = Offset.Zero
                    var cancelled = false
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id }
                        if (change == null) { cancelled = true; break }
                        if (!change.pressed) { last = change.position; break }
                        total += change.positionChange()
                        last = change.position
                        val moved = state.moved || (state.from != null && total.getDistanceSquared() > 36f * density * density)
                        state = state.copy(location = last, moved = moved)
                        drag = state
                        if (state.from != null) change.consume()
                    }
                    drag = null
                    if (cancelled) return@awaitEachGesture
                    val target = squareAt(last)
                    val from = state.from
                    val sel = selected
                    if (from != null) {
                        if (state.moved) {
                            if (target != null && target != from) attempt(from, target, dragged = true)
                        } else if (state.wasSelected) {
                            selected = null
                        }
                    } else if (sel != null && startSquare != null) {
                        attempt(sel, startSquare, dragged = false)
                    } else {
                        selected = null
                        if (current.value.premove != null) current.value.onPremove(null)
                    }
                }
            },
        ) {
            val coordinateStyle = TextStyle(fontSize = (cell * 0.2f).toSp(), fontWeight = FontWeight.Bold)
            for (square in Square.all) {
                val column = if (bottomColor == PieceColor.white) square.file else 7 - square.file
                val row = if (bottomColor == PieceColor.white) 7 - square.rank else square.rank
                val topLeft = Offset(column * cell, row * cell)
                val cellSize = Size(cell, cell)
                drawRect(if (square.isLight) style.theme.light else style.theme.dark, topLeft, cellSize)

                if (lastMove != null && (square == lastMove.from || square == lastMove.to)) {
                    drawRect(hexColor(0xE3B85C).copy(alpha = 0.5f), topLeft, cellSize)
                }
                if (premove != null && (square == premove.from || square == premove.to)) {
                    drawRect(hexColor(0x5B8DEF).copy(alpha = 0.6f), topLeft, cellSize)
                }
                if (square == selected) drawRect(hexColor(0x19C28A).copy(alpha = 0.55f), topLeft, cellSize)
                if (square == checkSquare) {
                    val c = topLeft + Offset(cell / 2, cell / 2)
                    drawCircle(
                        Brush.radialGradient(
                            0.27f to hexColor(0xF0616D), 1f to hexColor(0xF0616D).copy(alpha = 0f),
                            center = c, radius = cell * 0.55f,
                        ),
                        radius = cell * 0.55f, center = c,
                    )
                }
                if (square in marks) drawRect(hexColor(0x19C28A).copy(alpha = 0.42f), topLeft, cellSize)
                if (square in threatened) {
                    val inset = cell * 0.05f
                    drawRoundRect(
                        hexColor(0xF0616D), topLeft + Offset(inset, inset), Size(cell - 2 * inset, cell - 2 * inset),
                        CornerRadius(cell * 0.12f), style = Stroke(cell * 0.07f),
                    )
                }
                if (square in targets) {
                    val c = topLeft + Offset(cell / 2, cell / 2)
                    if (position[square] != null) {
                        drawCircle(Color.Black.copy(alpha = 0.28f), cell * 0.43f, c, style = Stroke(cell * 0.09f))
                    } else {
                        drawCircle(Color.Black.copy(alpha = 0.28f), cell * 0.15f, c)
                    }
                }

                if (!style.showCoordinates) continue
                val ink = if (square.isLight) style.theme.dark else style.theme.light
                if (row == 7) {
                    val layout = measurer.measure(square.name.take(1), coordinateStyle)
                    drawText(layout, ink, Offset(topLeft.x + cell - cell * 0.06f - layout.size.width, topLeft.y + cell - cell * 0.02f - layout.size.height))
                }
                if (column == 0) {
                    val layout = measurer.measure(square.name.takeLast(1), coordinateStyle)
                    drawText(layout, ink, Offset(topLeft.x + cell * 0.06f, topLeft.y + cell * 0.02f))
                }
            }
        }

        val dragging = drag
        for (item in pieces) {
            key(item.id) {
                val target = center(item.square) - Offset(cell / 2, cell / 2)
                val animated = remember { Animatable(target, Offset.VectorConverter) }
                LaunchedEffect(target) {
                    if (item.id == unanimatedId) animated.snapTo(target) else animated.animateTo(target, tween(Theme.quickMillis))
                }
                val hidden = dragging != null && dragging.moved && dragging.from == item.square
                if (!hidden) {
                    PieceView(
                        item.piece,
                        Modifier
                            .zIndex(if (lastMove?.to == item.square) 1f else 0f)
                            .offset { IntOffset(animated.value.x.roundToInt(), animated.value.y.roundToInt()) }
                            .size(cellDp)
                            .clearAndSetSemantics { },
                        style.pieceStyle,
                    )
                }
            }
        }

        if (hint != null) {
            val color = Theme.colors.emerald.copy(alpha = 0.85f)
            Canvas(Modifier.fillMaxSize().zIndex(2f)) {
                drawPath(arrowPath(center(hint.from), center(hint.to), cell * 0.18f), color)
            }
        }

        if (dragging != null && dragging.moved && dragging.from != null) {
            val piece = position[dragging.from]
            if (piece != null) {
                val big = cell * 1.7f
                PieceView(
                    piece,
                    Modifier
                        .zIndex(3f)
                        .offset { IntOffset((dragging.location.x - big / 2).roundToInt(), (dragging.location.y - cell * 0.45f - big / 2).roundToInt()) }
                        .size(cellDp * 1.7f)
                        .clearAndSetSemantics { },
                    style.pieceStyle,
                )
            }
        }

        AnimatedVisibility(promotion != null, Modifier.zIndex(4f), enter = fadeIn(), exit = fadeOut()) {
            val pending = promotion
            if (pending != null) {
                val color = position[pending.from]?.color ?: PieceColor.white
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.45f))
                        .clickable(remember { MutableInteractionSource() }, indication = null) {
                            promotion = null
                            selected = null
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        Modifier
                            .shadow(8.dp, RoundedCornerShape(Theme.radius))
                            .clip(RoundedCornerShape(Theme.radius))
                            .background(Theme.colors.surface)
                            .padding(14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(stringResource(R.string.board_promotion), style = Theme.headline, color = Theme.colors.textPrimary)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            for (kind in listOf(PieceKind.queen, PieceKind.rook, PieceKind.bishop, PieceKind.knight)) {
                                val name = stringResource(kind.nameRes())
                                Box(
                                    Modifier
                                        .size(cellDp * 1.3f)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(Theme.colors.surfaceRaised)
                                        .testTag("promotion_${kind.name}")
                                        .clickable(onClickLabel = name) { commit(Move(pending.from, pending.to, kind), pending.dragged) }
                                        .semantics { contentDescription = name },
                                ) {
                                    PieceView(Piece(color, kind), Modifier.fillMaxSize().clearAndSetSemantics { }, style.pieceStyle)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private data class BoardInputs(
    val position: Position,
    val bottomColor: PieceColor,
    val interactiveColor: PieceColor?,
    val premoveColor: PieceColor?,
    val premove: Move?,
    val onMove: (Move) -> Unit,
    val onPremove: (Move?) -> Unit,
    val onSelect: () -> Unit,
)

/** Flèche pleine entre deux points (indice du moteur). */
fun arrowPath(from: Offset, to: Offset, width: Float): Path {
    val dx = to.x - from.x
    val dy = to.y - from.y
    val length = max(1f, sqrt(dx * dx + dy * dy))
    val ux = dx / length
    val uy = dy / length
    val px = -uy
    val py = ux
    val head = width * 2.2f
    val shaftEnd = Offset(to.x - ux * head, to.y - uy * head)
    val half = width / 2
    return Path().apply {
        moveTo(from.x + px * half, from.y + py * half)
        lineTo(shaftEnd.x + px * half, shaftEnd.y + py * half)
        lineTo(shaftEnd.x + px * head * 0.55f, shaftEnd.y + py * head * 0.55f)
        lineTo(to.x, to.y)
        lineTo(shaftEnd.x - px * head * 0.55f, shaftEnd.y - py * head * 0.55f)
        lineTo(shaftEnd.x - px * half, shaftEnd.y - py * half)
        lineTo(from.x - px * half, from.y - py * half)
        close()
    }
}
