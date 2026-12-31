package fr.matthieu_lebihan.echecs.learn

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import fr.matthieu_lebihan.echecs.common.data.JsonFile
import fr.matthieu_lebihan.echecs.common.data.SoundEffect
import fr.matthieu_lebihan.echecs.core.EngagementEvent
import fr.matthieu_lebihan.echecs.core.Lesson
import fr.matthieu_lebihan.echecs.core.Move
import fr.matthieu_lebihan.echecs.core.PieceColor
import fr.matthieu_lebihan.echecs.core.Position
import fr.matthieu_lebihan.echecs.core.Puzzle
import fr.matthieu_lebihan.echecs.core.PuzzleLibrary
import fr.matthieu_lebihan.echecs.core.Square
import fr.matthieu_lebihan.echecs.core.TrainingLine
import fr.matthieu_lebihan.echecs.core.TrainingLineError
import fr.matthieu_lebihan.echecs.core.SyncTraining
import fr.matthieu_lebihan.echecs.core.TrainingProgress
import fr.matthieu_lebihan.echecs.core.merge
import fr.matthieu_lebihan.echecs.core.TrainingRun
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

/** Progression dans les leçons et les problèmes, conservée en JSON (`training.json`) dans le dossier de données. */
class TrainingStore(directory: File, val puzzles: List<Puzzle> = PuzzleLibrary.bundled) {
    private val file = JsonFile(File(directory, "training.json"), TrainingProgress.serializer())

    var progress: TrainingProgress by mutableStateOf(file.load() ?: TrainingProgress())
        private set

    /** Appelé pour chaque problème résolu et chaque leçon terminée. */
    var onEvent: (EngagementEvent) -> Unit = {}

    fun record(puzzle: Puzzle, result: TrainingProgress.PuzzleResult) {
        progress = progress.record(puzzle, result).copy(levelAt = System.currentTimeMillis())
        file.save(progress)
        when (result) {
            TrainingProgress.PuzzleResult.firstTry -> onEvent(EngagementEvent.PuzzleSolved(firstTry = true))
            TrainingProgress.PuzzleResult.withHelp -> onEvent(EngagementEvent.PuzzleSolved(firstTry = false))
            TrainingProgress.PuzzleResult.revealed -> Unit
        }
    }

    fun complete(lesson: Lesson) {
        if (!progress.completedLessons.contains(lesson.id)) {
            progress = progress.copy(completedLessons = progress.completedLessons + lesson.id)
            file.save(progress)
        }
        onEvent(EngagementEvent.LessonCompleted)
    }

    /** Ajoute la progression venue du compte, sans la compter pour les missions du jour. Vrai si elle apporte quelque chose. */
    fun merge(remote: SyncTraining): Boolean {
        val merged = progress.merge(remote)
        if (merged == progress) return false
        progress = merged
        file.save(progress)
        return true
    }

    fun forgetLevelDate() {
        progress = progress.copy(levelAt = null)
        file.save(progress)
    }

    fun reset() {
        progress = TrainingProgress()
        file.save(progress)
    }
}

/** Déroule une suite d'entraînement à l'écran : contrôle des coups, réponse adverse différée, aides. */
class LinePlayer private constructor(private val run: TrainingRun) {
    enum class Status { waiting, wrong, replying, solved }

    var position: Position by mutableStateOf(run.position)
        private set
    var lastMove: Move? by mutableStateOf(null)
        private set
    var status: Status by mutableStateOf(Status.waiting)
        private set

    /** Le joueur s'est trompé ou a demandé un indice. */
    var usedHelp: Boolean by mutableStateOf(false)
        private set
    var solutionShown: Boolean by mutableStateOf(false)
        private set

    /** Case de départ du coup attendu (indice). */
    var hintSquare: Square? by mutableStateOf(null)
        private set

    /** Coup attendu, affiché en flèche (solution). */
    var arrow: Move? by mutableStateOf(null)
        private set

    /** Nombre de coups du joueur déjà trouvés. */
    var solvedMoveCount: Int by mutableStateOf(0)
        private set

    val solver: PieceColor = run.solver
    val solverMoveCount: Int get() = run.line.solverMoveCount

    val interactiveColor: PieceColor?
        get() = if (status == Status.waiting || status == Status.wrong) solver else null

    /**
     * Joue un coup du joueur. La réponse adverse éventuelle est affichée après un court délai, dans `scope`.
     * @param feedback son à jouer (déplacement, prise, fin).
     */
    fun play(move: Move, scope: CoroutineScope, feedback: (SoundEffect) -> Unit = {}) {
        if (interactiveColor == null) return
        val before = run.position
        val verdict = run.play(move)
        if (verdict !is TrainingRun.Verdict.Correct) {
            status = Status.wrong
            usedHelp = true
            return
        }
        hintSquare = null
        arrow = null
        solvedMoveCount = run.solvedMoveCount
        feedback(if (before.capturedPiece(by = move) == null) SoundEffect.move else SoundEffect.capture)
        val afterMove = before.applying(move)
        position = afterMove
        lastMove = move
        val reply = verdict.reply
        if (reply == null) {
            status = if (verdict.solved) Status.solved else Status.waiting
            if (verdict.solved) feedback(SoundEffect.gameEnd)
            return
        }
        status = Status.replying
        scope.launch {
            delay(replyDelayMillis)
            position = run.position
            lastMove = reply
            feedback(if (afterMove.capturedPiece(by = reply) == null) SoundEffect.move else SoundEffect.capture)
            status = Status.waiting
        }
    }

    fun showHint() {
        val move = run.expectedMove
        if (interactiveColor == null || move == null) return
        usedHelp = true
        hintSquare = move.from
    }

    fun showSolution() {
        val move = run.expectedMove
        if (interactiveColor == null || move == null) return
        usedHelp = true
        solutionShown = true
        hintSquare = null
        arrow = move
    }

    companion object {
        const val replyDelayMillis = 550L

        /** `null` si la suite est invalide. */
        fun create(line: TrainingLine): LinePlayer? = try {
            LinePlayer(TrainingRun(line))
        } catch (_: TrainingLineError) {
            null
        }
    }
}
