package fr.matthieu_lebihan.echecs.learn

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import fr.matthieu_lebihan.echecs.common.data.GameStore
import fr.matthieu_lebihan.echecs.common.data.JsonFile
import fr.matthieu_lebihan.echecs.common.model.GameMode
import fr.matthieu_lebihan.echecs.common.model.HumanResult
import fr.matthieu_lebihan.echecs.common.model.SavedGame
import fr.matthieu_lebihan.echecs.core.CoachGame
import fr.matthieu_lebihan.echecs.core.CoachReport
import fr.matthieu_lebihan.echecs.core.CoachResult
import fr.matthieu_lebihan.echecs.core.DailyMissions
import fr.matthieu_lebihan.echecs.core.Evaluation
import fr.matthieu_lebihan.echecs.core.Game
import fr.matthieu_lebihan.echecs.core.Move
import fr.matthieu_lebihan.echecs.core.PieceColor
import fr.matthieu_lebihan.echecs.core.PlanActivity
import fr.matthieu_lebihan.echecs.core.PlanStep
import fr.matthieu_lebihan.echecs.core.TrainingPlan
import fr.matthieu_lebihan.echecs.core.TrainingProgress
import fr.matthieu_lebihan.echecs.core.parse
import fr.matthieu_lebihan.echecs.engine.ChessEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import java.io.File

/** Erreur du joueur à rejouer : la position, le coup joué et le premier choix de Stockfish. */
data class MistakeExercise(
    val record: SavedGame,
    val ply: Int,
    val fen: String,
    val player: PieceColor,
    /** Coup joué dans la partie (SAN ; l'affichage le passe en notation française). */
    val playedSAN: String,
    /** Premier choix du moteur (UCI) et sa variante principale, telle qu'il l'a calculée. */
    val best: String,
    val engineLine: List<String>,
    val before: Evaluation,
    val after: Evaluation,
    val depth: Int,
    val engineName: String,
) {
    val id: String get() = "${record.id}-$ply"
    val moveNumber: Int get() = ply / 2 + 1
    val opponentName: String get() = record.setup.name(player.opposite)
}

/** Avancement de la séance du jour, conservé sur l'appareil. */
@Serializable
data class CoachDay(
    val day: Int,
    val plan: TrainingPlan,
    /** Avancement par étape : erreurs revues, problèmes travaillés. */
    val progress: Map<String, Int> = emptyMap(),
    /** Erreurs déjà revues (tous jours confondus), pour en proposer de nouvelles. */
    val reviewed: Set<String> = emptySet(),
)

/**
 * Coach personnel : diagnostic tiré des parties analysées par Stockfish, et séance du jour (`coach.json`).
 * Méthode et seuils : docs/ARCHITECTURE.md, « Coach ».
 */
class CoachStore(
    private val store: GameStore,
    private val training: TrainingStore,
    private val cache: AnalysisCache,
    directory: File,
    private val engine: ChessEngine,
    private val scope: CoroutineScope,
    private val engineName: () -> String = { "Stockfish" },
    private val dayNumber: () -> Int = { DailyMissions.dayNumber() },
) {
    sealed interface Batch {
        data object Idle : Batch
        data class Running(val game: Int, val of: Int, val position: Int, val positions: Int) : Batch
        data object Failed : Batch
    }

    var report: CoachReport by mutableStateOf(CoachReport(emptyList()))
        private set

    /** Erreurs rejouables, classées : celles de la faiblesse principale d'abord. */
    var exercises: List<MistakeExercise> by mutableStateOf(emptyList())
        private set

    /** Parties récentes pas encore analysées. */
    var pending: List<SavedGame> by mutableStateOf(emptyList())
        private set
    var batch: Batch by mutableStateOf(Batch.Idle)
        private set

    private val file = JsonFile(File(directory, "coach.json"), CoachDay.serializer())

    var today: CoachDay by mutableStateOf(
        file.load() ?: CoachDay(
            day = -1,
            plan = TrainingPlan(report = CoachReport(emptyList()), progress = TrainingProgress(), day = 0, reviewableErrors = 0),
        )
    )
        private set

    /** Appelé pour chaque partie dont l'analyse vient d'aboutir. */
    var onAnalysis: () -> Unit = {}

    private var job: Job? = null

    private class Source(val record: SavedGame, val game: Game, val analysis: GameAnalysis)

    init {
        refresh()
    }

    /** Parties dont le coach peut tirer quelque chose : jouées par le joueur, terminées, assez longues. */
    private val eligible: List<SavedGame>
        get() = store.games.asSequence()
            .filter { it.setup.mode != GameMode.Local && it.outcome != null && it.plyCount >= minimumPlies }
            .take(window).toList()

    /** Relit les analyses en cache, refait le diagnostic et, si la séance du jour n'est pas entamée, le programme. */
    fun refresh() {
        val samples = ArrayList<CoachGame>()
        val sources = HashMap<String, Source>()
        val waiting = ArrayList<SavedGame>()
        for (record in eligible) {
            val game = runCatching { Game.parse(record.pgn).game }.getOrNull()
            val analysis = if (game == null) null else cache.load(record.id)?.takeIf { it.evaluations.size == game.moves.size + 1 }
            val result = record.humanResult
            if (game == null || analysis == null || result == null) {
                waiting.add(record)
                continue
            }
            samples.add(
                CoachGame(
                    id = record.id, game = game, player = record.setup.humanColor,
                    result = when (result) {
                        HumanResult.win -> CoachResult.win
                        HumanResult.loss -> CoachResult.loss
                        HumanResult.draw -> CoachResult.draw
                    },
                    evaluations = analysis.evaluations, bestMoves = analysis.lines.map { it.firstOrNull() },
                    moveTimes = record.moveTimes, initialSeconds = record.setup.timeControl?.initialSeconds?.toDouble(),
                )
            )
            sources[record.id] = Source(record, game, analysis)
        }
        pending = waiting
        val report = CoachReport(samples)
        this.report = report

        // Les erreurs qui illustrent la faiblesse principale passent en premier.
        val first = report.weaknesses.firstOrNull()?.examples ?: emptyList()
        val seen = first.toSet()
        exercises = (first + report.errors.filter { !seen.contains(it) }).mapNotNull { reference ->
            val source = sources[reference.gameID] ?: return@mapNotNull null
            if (reference.ply >= source.game.moves.size) return@mapNotNull null
            val best = source.analysis.lines.getOrNull(reference.ply)?.firstOrNull() ?: return@mapNotNull null
            val position = source.game.position(atPly = reference.ply)
            val move = Move(best)
            if (move == null || !position.isLegal(move)) return@mapNotNull null
            MistakeExercise(
                record = source.record, ply = reference.ply, fen = position.fen, player = source.record.setup.humanColor,
                playedSAN = source.game.moves[reference.ply].san, best = best,
                engineLine = source.analysis.lines[reference.ply],
                before = source.analysis.evaluations[reference.ply], after = source.analysis.evaluations[reference.ply + 1],
                depth = source.analysis.depth, engineName = source.analysis.engineName,
            )
        }
        rollDay()
    }

    private fun rollDay() {
        val day = dayNumber()
        val fresh = TrainingPlan(report = report, progress = training.progress, day = day, reviewableErrors = exercises.size)
        // Une séance entamée ne change plus dans la journée : le joueur finit ce qu'il a commencé.
        val started = today.progress.values.any { it > 0 } || completedLesson(today.plan)
        // Sauf si elle ne peut plus être finie : l'historique a été effacé et il n'y a plus d'erreur à rejouer.
        val stuck = exercises.isEmpty() && today.plan.steps.any { it.activity is PlanActivity.Mistakes && !isDone(it) }
        if (today.day != day) {
            today = CoachDay(day = day, plan = fresh, reviewed = today.reviewed)
            save()
        } else if ((!started || stuck) && today.plan != fresh) {
            // Le même jour, ce qui a déjà été fait sur une étape conservée reste acquis.
            val kept = today.progress.filter { entry -> fresh.steps.any { it.id == entry.key } }
            today = CoachDay(day = day, plan = fresh, progress = kept, reviewed = today.reviewed)
            save()
        }
    }

    private fun completedLesson(plan: TrainingPlan): Boolean = plan.steps.any { step ->
        val activity = step.activity
        activity is PlanActivity.Lesson && training.progress.completedLessons.contains(activity.id)
    }

    // Séance du jour

    fun target(step: PlanStep): Int = when (val activity = step.activity) {
        is PlanActivity.Mistakes -> activity.count
        is PlanActivity.Puzzles -> activity.count
        is PlanActivity.Lesson -> 1
    }

    fun progress(step: PlanStep): Int {
        val activity = step.activity
        if (activity is PlanActivity.Lesson) return if (training.progress.completedLessons.contains(activity.id)) 1 else 0
        return minOf(today.progress[step.id] ?: 0, target(step))
    }

    fun isDone(step: PlanStep): Boolean = progress(step) >= target(step)

    val isSessionDone: Boolean get() = today.plan.steps.all { isDone(it) }

    fun advance(step: PlanStep) {
        if (!today.plan.steps.contains(step) || isDone(step)) return
        today = today.copy(progress = today.progress + (step.id to (today.progress[step.id] ?: 0) + 1))
        save()
    }

    /** Erreurs proposées pour l'étape du jour : d'abord celles qui n'ont jamais été revues. */
    fun exercises(count: Int): List<MistakeExercise> {
        val (seen, fresh) = exercises.partition { today.reviewed.contains(it.id) }
        return (fresh + seen).take(count)
    }

    fun markReviewed(exercise: MistakeExercise) {
        if (today.reviewed.contains(exercise.id)) return
        today = today.copy(reviewed = today.reviewed + exercise.id)
        save()
    }

    private fun save() = file.save(today)

    // Analyse en série

    /** Analyse les parties récentes qui ne l'ont pas encore été, l'une après l'autre. */
    fun analyzePending() {
        if (job != null || pending.isEmpty()) return
        val queue = pending
        batch = Batch.Running(game = 1, of = queue.size, position = 0, positions = 1)
        lateinit var mine: Job
        mine = scope.launch(start = CoroutineStart.LAZY) {
            var failed = false
            try {
                for ((index, record) in queue.withIndex()) {
                    val game = runCatching { Game.parse(record.pgn).game }.getOrNull() ?: continue
                    val positions = game.moves.size + 1
                    val analysis = GameAnalysis.compute(game, engine, engineName) { done ->
                        batch = Batch.Running(game = index + 1, of = queue.size, position = done, positions = positions)
                    }
                    if (analysis == null) {
                        failed = true
                        break
                    }
                    // La partie a pu être supprimée pendant son analyse : rien n'est alors conservé.
                    if (store.game(record.id) == null) continue
                    cache.save(analysis, record.id)
                    onAnalysis()
                    refresh()
                }
            } finally {
                job = null
                batch = if (failed) Batch.Failed else Batch.Idle
            }
        }
        job = mine
        mine.start()
    }

    fun cancelAnalysis() {
        job?.cancel()
    }

    companion object {
        /** Nombre de parties récentes prises en compte. */
        const val window = 10

        /** Une partie plus courte que dix coups par camp n'apprend rien au coach. */
        const val minimumPlies = 20
    }
}
