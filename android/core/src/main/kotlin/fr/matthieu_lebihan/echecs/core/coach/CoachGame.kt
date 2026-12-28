package fr.matthieu_lebihan.echecs.core

import kotlinx.serialization.Serializable

/** Moment de la partie où un coup est joué. */
@Serializable
enum class GamePhase {
    opening, middlegame, endgame;

    val rawValue: String get() = name

    companion object {
        operator fun invoke(rawValue: String): GamePhase? = entries.firstOrNull { it.name == rawValue }

        /**
         * Dix premiers coups : ouverture. Finale dès que chaque camp a au plus 13 points de pièces
         * (pions et roi non comptés), soit au plus une dame et une pièce mineure. Sinon : milieu de partie.
         */
        operator fun invoke(position: Position, ply: Int): GamePhase =
            if (pieceMaterial(position, PieceColor.white) <= 13 && pieceMaterial(position, PieceColor.black) <= 13 && ply >= 12) {
                endgame
            } else {
                if (ply < 20) opening else middlegame
            }

        internal fun pieceMaterial(position: Position, color: PieceColor): Int =
            position.pieces(of = color).sumOf { if (it.piece.kind == PieceKind.pawn) 0 else it.piece.kind.value }
    }
}

/** Un coup du joueur, avec ce que l'analyse du moteur permet d'en dire. */
data class CoachMove(
    /** Rang du coup dans la partie (0 = premier demi-coup). */
    val ply: Int,
    val phase: GamePhase,
    /** Finale où il ne reste que les rois et des pions. */
    val isPawnEnding: Boolean,
    /** Espérance de gain perdue par le coup (≥ 0), d'après les évaluations du moteur. */
    val expectedLoss: Double,
    val quality: MoveQuality,
    /** Temps de réflexion en secondes, s'il a été mesuré. */
    val seconds: Double?,
    /** Erreur après laquelle le premier choix du moteur prend aussitôt une pièce mal défendue. */
    val hungPiece: Boolean,
    /** Erreur alors que le premier choix du moteur prenait une pièce mal défendue. */
    val missedCapture: Boolean,
    /** Le moteur annonçait un mat forcé avant le coup, et plus après. */
    val missedMate: Boolean,
    /** Erreur suivie d'un échec immédiat (premier choix du moteur) sur le roi resté au centre, non roqué. */
    val exposedKing: Boolean,
    /** Premier choix du moteur dans la position (UCI), s'il diffère du coup joué. */
    val betterMove: String?,
) {
    val isError: Boolean get() = quality >= MoveQuality.mistake
}

@Serializable
enum class CoachResult {
    win, draw, loss;

    val rawValue: String get() = name

    companion object {
        operator fun invoke(rawValue: String): CoachResult? = entries.firstOrNull { it.name == rawValue }
    }
}

/** Une partie vue par le coach : uniquement des faits mesurés sur la partie et sur l'analyse du moteur. */
data class CoachGame(
    val id: String,
    val player: PieceColor,
    val result: CoachResult,
    /** Coups du joueur, dans l'ordre. */
    val moves: List<CoachMove>,
    /** Numéro du coup où le joueur a roqué ; `null` s'il n'a pas roqué. */
    val castledAtMove: Int?,
    /** Le joueur a eu, à son tour de jouer, une position gagnante selon le moteur. */
    val hadWinningPosition: Boolean,
    /** Temps initial de la pendule en secondes, s'il y en avait une. */
    val initialSeconds: Double?,
) {
    /** Nombre de coups joués par le joueur. */
    val moveCount: Int get() = moves.size

    companion object {
        /** Seuil d'espérance de gain à partir duquel une position est dite gagnante (environ +3,8 pions). */
        const val winningExpectation = 0.9

        /** Coup avant lequel le roque est attendu. */
        const val castlingDeadline = 12

        /**
         * Construit la fiche d'une partie à partir de ses coups et de l'analyse du moteur.
         * @param evaluations une évaluation par position, de la position initiale à la position finale.
         * @param bestMoves premier choix du moteur (UCI) pour chaque position ; `null` s'il est inconnu.
         * @param moveTimes temps de réflexion par demi-coup, en secondes, si la partie a été chronométrée
         *   coup par coup. Ignoré s'il ne couvre pas tous les coups.
         */
        operator fun invoke(
            id: String, game: Game, player: PieceColor, result: CoachResult,
            evaluations: List<Evaluation>, bestMoves: List<String?>, moveTimes: List<Double>? = null,
            initialSeconds: Double? = null,
        ): CoachGame {
            val played = game.moves
            val times = moveTimes?.takeIf { it.size == played.size }
            val review = GameReview(
                evaluations = evaluations, firstMover = game.initialPosition.sideToMove,
                playedBest = played.mapIndexed { offset, element ->
                    offset < bestMoves.size && bestMoves[offset] == element.move.uci
                },
            )
            val moves = ArrayList<CoachMove>()
            var castledAt: Int? = null
            var hadWinning = false

            for (item in review.moves) {
                if (item.mover != player || item.ply >= played.size) continue
                val ply = item.ply
                val before = game.position(atPly = ply)
                val after = played[ply].positionAfter
                val moveNumber = ply / 2 + 1
                if (played[ply].isCastling && castledAt == null) castledAt = moveNumber
                if (evaluations[ply].expectedScore(player) >= winningExpectation) hadWinning = true

                val best = if (ply < bestMoves.size) bestMoves[ply] else null
                val reply = if (ply + 1 < bestMoves.size) bestMoves[ply + 1]?.let { Move(it) } else null
                val isError = item.quality >= MoveQuality.mistake
                var hungPiece = false
                var missedCapture = false
                var missedMate = false
                var exposedKing = false
                if (isError) {
                    if (reply != null) hungPiece = winsPiece(reply, after)
                    val bestMove = best?.let { Move(it) }
                    if (bestMove != null && !item.isBest) missedCapture = winsPiece(bestMove, before)
                    val evaluationBefore = evaluations[ply]
                    if (evaluationBefore is Evaluation.Mate && (evaluationBefore.n > 0) == (player == PieceColor.white)) {
                        val evaluationAfter = evaluations[ply + 1]
                        val stillMating =
                            evaluationAfter is Evaluation.Mate && (evaluationAfter.n > 0) == (player == PieceColor.white)
                        if (!stillMating && evaluationAfter !is Evaluation.Finished) missedMate = true
                    }
                    if (castledAt == null && moveNumber >= 8 && reply != null && isKingInCenter(after, player) &&
                        after.isLegal(reply) && after.applying(reply).isCheck
                    ) {
                        exposedKing = true
                    }
                }
                moves.add(
                    CoachMove(
                        ply = ply, phase = GamePhase(position = before, ply = ply),
                        isPawnEnding = GamePhase.pieceMaterial(before, PieceColor.white) == 0 &&
                            GamePhase.pieceMaterial(before, PieceColor.black) == 0,
                        expectedLoss = item.expectedLoss, quality = item.quality, seconds = times?.get(ply),
                        hungPiece = hungPiece, missedCapture = missedCapture, missedMate = missedMate,
                        exposedKing = exposedKing, betterMove = if (item.isBest) null else best,
                    )
                )
            }
            return CoachGame(
                id = id, player = player, result = result, moves = moves, castledAtMove = castledAt,
                hadWinningPosition = hadWinning, initialSeconds = initialSeconds,
            )
        }

        /** Le coup prend une pièce (pas un pion) qui n'est pas défendue, ou qui vaut plus que la pièce qui la prend. */
        internal fun winsPiece(move: Move, position: Position): Boolean {
            if (!position.isLegal(move)) return false
            val captured = position.capturedPiece(by = move) ?: return false
            if (captured.kind == PieceKind.pawn) return false
            val target = position.captureSquare(of = move) ?: return false
            val capturer = position.pieces(of = position.sideToMove).firstOrNull { it.square == move.from }?.piece
                ?: return false
            if (captured.kind.value > capturer.kind.value) return true
            // Défenseurs de la case une fois la prise jouée (les pièces en batterie sont alors comptées).
            val after = position.applying(move)
            return after.attackers(of = target, by = captured.color).isEmpty()
        }

        /** Roi sur sa rangée de départ, entre les colonnes c et f. */
        internal fun isKingInCenter(position: Position, color: PieceColor): Boolean {
            val king = position.kingSquare(of = color)
            return king.rank == (if (color == PieceColor.white) 0 else 7) && king.file in 2..5
        }
    }
}
