package be.noulez.body.ui

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import be.noulez.body.MainActivity
import be.noulez.body.R
import be.noulez.body.data.db.NoulezDatabase
import be.noulez.body.data.db.entity.ExerciseEntity
import be.noulez.body.data.db.entity.ExerciseLogEntity
import be.noulez.body.data.db.entity.PlannedSetEntity
import be.noulez.body.data.db.entity.ProgramEntity
import be.noulez.body.data.db.entity.SessionEntity
import be.noulez.body.data.db.entity.SessionExerciseEntity
import be.noulez.body.data.db.entity.SetLogEntity
import be.noulez.body.data.db.entity.WorkoutLogEntity
import be.noulez.body.data.repository.SettingsRepository
import be.noulez.body.domain.model.Equipment
import be.noulez.body.domain.model.MuscleGroup
import be.noulez.body.domain.model.WorkoutStatus
import be.noulez.body.domain.usecase.StartWorkoutResult
import be.noulez.body.domain.usecase.StartWorkoutUseCase
import be.noulez.body.timer.RestTimerManager
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import javax.inject.Inject

/**
 * Séance en cours, de bout en bout (1.2.0) : libellé « Ensuite », dernière séance par série, repos
 * adapté, repos entre exercices = dernière série, minuteur qui continue hors de l'écran, pause /
 * reprise, retour sur l'exercice courant, muet, changement d'ordre, remplacement, objectif ;
 * ajout d'un exercice en cours de séance (1.5.0).
 */
@OptIn(ExperimentalTestApi::class)
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WorkoutFeaturesUiTest {
    private companion object {
        const val EX_A = "Presse à cuisses T"
        const val EX_B = "Tirage vertical T"
        const val EX_C = "Fentes marchées T"
    }

    @get:Rule(order = 0) val hilt = HiltAndroidRule(this)
    @get:Rule(order = 1) val compose = createAndroidComposeRule<MainActivity>()

    @Inject lateinit var db: NoulezDatabase
    @Inject lateinit var startWorkout: StartWorkoutUseCase
    @Inject lateinit var timer: RestTimerManager
    @Inject lateinit var settings: SettingsRepository

    private var workoutId = 0L
    private var setIds = emptyList<Long>()

    @Before fun setUp() {
        hilt.inject()
        runBlocking {
            val ex = db.exerciseDao()
            val a = ex.insert(ExerciseEntity(name = EX_A, muscleGroup = MuscleGroup.QUADRICEPS, equipment = Equipment.MACHINE))
            val b = ex.insert(ExerciseEntity(name = EX_B, muscleGroup = MuscleGroup.BACK, equipment = Equipment.CABLE))
            ex.insert(ExerciseEntity(name = EX_C, muscleGroup = MuscleGroup.QUADRICEPS, equipment = Equipment.DUMBBELL))
            val p = db.programDao()
            val pid = p.insertProgram(ProgramEntity(name = "Force"))
            val sid = p.insertSession(SessionEntity(programId = pid, name = "Séance A"))
            // « Repos après l'exercice » ancien champ à 300 s : il ne doit plus être utilisé.
            val seA = p.insertSessionExercise(SessionExerciseEntity(sessionId = sid, exerciseId = a, position = 0, restAfterExerciseSec = 300))
            p.insertPlannedSets(
                listOf(
                    PlannedSetEntity(sessionExerciseId = seA, position = 0, targetWeightKg = 40.0, targetReps = 10, restAfterSetSec = 30, isWarmup = true),
                    PlannedSetEntity(sessionExerciseId = seA, position = 1, targetWeightKg = 80.0, targetReps = 8, restAfterSetSec = 60),
                    PlannedSetEntity(sessionExerciseId = seA, position = 2, targetWeightKg = 80.0, targetReps = 8, restAfterSetSec = 120),
                ),
            )
            val seB = p.insertSessionExercise(SessionExerciseEntity(sessionId = sid, exerciseId = b, position = 1))
            p.insertPlannedSets(
                listOf(
                    PlannedSetEntity(sessionExerciseId = seB, position = 0, targetWeightKg = 50.0, targetReps = 10, restAfterSetSec = 90),
                    PlannedSetEntity(sessionExerciseId = seB, position = 1, targetWeightKg = 50.0, targetReps = 10, restAfterSetSec = 90),
                ),
            )
            // Séance précédente (autre séance du programme) : 80 kg × 8 sur deux séries.
            val w = db.workoutDao()
            val old = w.insertWorkout(
                WorkoutLogEntity(
                    programId = pid, sessionId = null, programNameSnapshot = "Force", sessionNameSnapshot = "Ancienne",
                    startedAt = 1_000, endedAt = 3_600_000, status = WorkoutStatus.COMPLETED,
                ),
            )
            val el = w.insertExerciseLog(ExerciseLogEntity(workoutLogId = old, exerciseId = a, exerciseNameSnapshot = EX_A))
            repeat(2) { i ->
                w.insertSetLog(
                    SetLogEntity(
                        exerciseLogId = el, position = i, targetWeightKg = 80.0, targetReps = 8, restAfterSetSec = if (i == 0) 60 else 120,
                        actualWeightKg = 80.0, actualReps = 8, completed = true, completedAt = 2_000L + i,
                    ),
                )
            }
            workoutId = (startWorkout(sid) as StartWorkoutResult.Started).workoutId
            setIds = w.getWorkoutFull(workoutId)!!.sortedExercises.first().sortedSets.map { it.id }
        }
    }

    private fun str(id: Int, vararg args: Any) = compose.activity.getString(id, *args)
    private fun label(text: String) = hasText(text) or hasContentDescription(text)

    private fun waitFor(matcher: SemanticsMatcher, name: String, timeoutMs: Long = 10_000) {
        try {
            compose.waitUntilAtLeastOneExists(matcher, timeoutMs)
        } catch (e: Throwable) {
            screenshot("echec-$name")
            throw e
        }
    }

    private fun waitText(text: String) = waitFor(label(text), text.take(20))
    private fun click(text: String) {
        val node = compose.onAllNodes(label(text) and hasClickAction()).onFirst()
        // Défilement seulement si le bouton est dans une zone défilante (pas le panneau du minuteur).
        try { node.performScrollTo() } catch (_: AssertionError) { }
        node.performClick()
    }
    private fun dialogNode(matcher: SemanticsMatcher): SemanticsNodeInteraction = compose.onNode(matcher and hasAnyAncestor(isDialog()))
    /** Fait défiler la liste verticale de l'exercice affiché jusqu'au nœud voulu (liste paresseuse). */
    private fun scrollExerciseTo(matcher: SemanticsMatcher) {
        compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange) and hasScrollToNodeAction())
            .onFirst().performScrollToNode(matcher)
    }

    private fun workout() = runBlocking { db.workoutDao().getWorkoutFull(workoutId)!! }

    /** Le minuteur et la base évoluent hors du fil de l'interface : on attend la condition. */
    private fun waitUntil(name: String, condition: () -> Boolean) {
        // Le fil principal (Robolectric) est pompé entre deux vérifications : les écritures
        // lancées par les ViewModels peuvent ainsi aboutir.
        repeat(200) {
            compose.waitForIdle()
            if (condition()) return
            Thread.sleep(50)
        }
        screenshot("echec-$name")
        throw AssertionError("Condition non remplie : $name")
    }

    private fun screenshot(name: String) {
        runCatching {
            compose.waitForIdle()
            val bmp = compose.onRoot().captureToImage().asAndroidBitmap()
            val dir = File("build/screenshots").apply { mkdirs() }
            File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    private fun openWorkoutFromHome() {
        waitText(str(R.string.action_resume))
        click(str(R.string.action_resume))
    }

    @Test
    fun seanceComplete() {
        openWorkoutFromHome()
        waitText(str(R.string.workout_exercise_of, 1, 2))
        // Chrono de séance, pause et fin sont visibles en permanence.
        waitText(str(R.string.workout_pause))
        // Performance de la dernière séance, série par série.
        scrollExerciseTo(hasText(str(R.string.workout_previous_set, ""), substring = true))
        waitFor(hasText(str(R.string.workout_previous_set, ""), substring = true), "derniere-fois")
        screenshot("12-seance-chrono-derniere-fois")

        // Échauffement validé → « Ensuite » reprend le libellé de la carte (« Série 1 »).
        click(str(R.string.workout_set_done))
        waitUntil("repos-echauffement") { timer.state.value.running }
        assertEquals(30, timer.state.value.totalSec)
        assertEquals("$EX_A — ${str(R.string.editor_set_label, 1)}", timer.state.value.nextLabel)
        waitText(str(R.string.workout_rest_next, "$EX_A — ${str(R.string.editor_set_label, 1)}"))
        screenshot("13-repos-ensuite")
        click(str(R.string.workout_rest_skip))
        waitUntil("repos-passe") { !timer.state.value.running }

        // Repos de la série 1 adapté en séance : +15 s (le programme n'est pas modifié).
        val increase = str(R.string.action_increase) + " " + str(R.string.workout_rest_after_set)
        waitText(increase)
        compose.onAllNodes(hasContentDescription(increase)).onFirst().performScrollTo().performClick()
        waitUntil("repos-adapte") { runBlocking { db.workoutDao().getSetLog(setIds[1])!!.restOverrideSec } == 75 }
        waitFor(hasText(str(R.string.workout_rest_planned, "1:00")), "prevu")
        screenshot("14-repos-adapte")
        val planned = runBlocking { db.programDao().getSessionExercises(1) }
        assertEquals(60, planned.first().sortedSets[1].restAfterSetSec)

        // Série 1 → le repos utilisé est le repos adapté.
        click(str(R.string.workout_set_done))
        waitUntil("repos-75") { timer.state.value.running && timer.state.value.totalSec == 75 }
        assertEquals("$EX_A — ${str(R.string.editor_set_label, 2)}", timer.state.value.nextLabel)
        click(str(R.string.workout_rest_skip))
        waitUntil("repos-passe-2") { !timer.state.value.running }

        // Dernière série → changement d'exercice : repos = celui de la DERNIÈRE série (120 s), pas 300 s.
        click(str(R.string.workout_set_done))
        waitUntil("repos-120") { timer.state.value.running && timer.state.value.totalSec == 120 }
        assertEquals("$EX_B — ${str(R.string.editor_set_label, 1)}", timer.state.value.nextLabel)
        waitText(str(R.string.workout_exercise_of, 2, 2))
        screenshot("15-changement-exercice")

        // Retour à l'accueil sans pause : le compte à rebours continue.
        compose.onAllNodes(hasContentDescription(str(R.string.action_back))).onFirst().performClick()
        waitFor(hasText(str(R.string.home_in_progress_rest, ""), substring = true), "accueil-repos")
        assertTrue(timer.state.value.running)
        assertFalse(timer.state.value.paused)
        screenshot("16-accueil-repos-continue")

        // Retour dans la séance : on retombe sur l'exercice en cours (2/2).
        openWorkoutFromHome()
        waitText(str(R.string.workout_exercise_of, 2, 2))
        waitFor(hasText(EX_B), "exercice-courant")

        // Pause : chrono et repos figés, contenu masqué.
        click(str(R.string.workout_pause))
        waitText(str(R.string.workout_paused_title))
        waitUntil("pause-minuteur") { timer.state.value.paused }
        assertTrue(workout().workout.isPaused)
        screenshot("17-seance-en-pause")

        // Quitter puis revenir pendant la pause : la pause est conservée, l'accueil l'indique.
        compose.onAllNodes(hasContentDescription(str(R.string.action_back))).onFirst().performClick()
        waitText(str(R.string.home_in_progress_paused))
        openWorkoutFromHome()
        waitText(str(R.string.workout_paused_title))
        compose.onAllNodes(hasText(str(R.string.workout_resume)) and hasClickAction()).onFirst().performClick()
        waitText(str(R.string.workout_exercise_of, 2, 2))
        waitUntil("reprise") { !timer.state.value.paused && timer.state.value.running }
        assertFalse(workout().workout.isPaused)
        assertTrue(workout().workout.pausedTotalMs >= 0)

        // Muet depuis le menu de la séance.
        compose.onNode(hasContentDescription(str(R.string.workout_menu))).performClick()
        compose.onNode(hasText(str(R.string.workout_sound_off))).performClick()
        waitUntil("muet") { runBlocking { !settings.current().timerSound } }
        waitFor(hasContentDescription(str(R.string.workout_sound_on)), "icone-muet")
        screenshot("18-minuteur-muet")

        // Fin du repos (écran de test très petit : le panneau du minuteur masque la page).
        click(str(R.string.workout_rest_skip))
        waitUntil("repos-passe-3") { !timer.state.value.running }

        // Changer l'ordre : l'exercice B passe en premier, l'écran reste sur B.
        click(str(R.string.workout_reorder))
        waitText(str(R.string.workout_reorder_title))
        screenshot("19-ordre")
        dialogNode(hasContentDescription(str(R.string.action_move_up) + " " + EX_B)).performClick()
        dialogNode(hasText(str(R.string.action_save))).performClick()
        waitUntil("ordre") { workout().sortedExercises.first().exerciseLog.exerciseNameSnapshot == EX_B }
        waitText(str(R.string.workout_exercise_of, 1, 2))
        waitFor(hasText(EX_B), "ordre-ecran")

        // Machine prise : remplacer l'exercice B (aucune série validée) par C.
        click(str(R.string.workout_replace_exercise))
        compose.onNode(hasSetTextAction() and hasAnyAncestor(isDialog())).performTextInput("Fentes")
        waitFor(hasText(EX_C) and hasAnyAncestor(isDialog()), "picker")
        dialogNode(hasText(EX_C)).performClick()
        waitUntil("remplacement") { workout().sortedExercises.first().exerciseLog.exerciseNameSnapshot == EX_C }
        waitFor(hasText(EX_C), "remplacement-ecran")
        screenshot("20-remplacement")

        // Fin de séance → récapitulatif avec l'objectif progression / maintien.
        click(str(R.string.workout_finish))
        dialogNode(hasText(str(R.string.workout_finish))).performClick()
        waitText(str(R.string.summary_well_done))
        compose.onNode(hasText(str(R.string.summary_objective_title))).performScrollTo()
        screenshot("21-recap-objectif")
        val done = workout().workout
        assertEquals(WorkoutStatus.COMPLETED, done.status)
        assertNull(done.pausedAt)
        assertFalse(timer.state.value.running)
    }

    /**
     * 1.5.0 : ajout d'un exercice en cours de séance (l'entraînement n'est pas modifié), puis
     * séries et repos ajoutés à la main.
     */
    @Test
    fun ajoutExerciceEnSeance() {
        openWorkoutFromHome()
        waitText(str(R.string.workout_exercise_of, 1, 2))
        click(str(R.string.workout_add_exercise))
        compose.onNode(hasSetTextAction() and hasAnyAncestor(isDialog())).performTextInput("Fentes")
        waitFor(hasText(EX_C) and hasAnyAncestor(isDialog()), "picker-ajout")
        dialogNode(hasText(EX_C)).performClick()
        waitUntil("ajout") { workout().sortedExercises.map { it.exerciseLog.exerciseNameSnapshot } == listOf(EX_A, EX_B, EX_C) }
        // L'écran passe sur l'exercice ajouté, signalé comme tel, avec une série à compléter.
        waitText(str(R.string.workout_exercise_of, 3, 3))
        waitText(str(R.string.workout_added_badge))
        val added = workout().sortedExercises.last()
        assertNull(added.exerciseLog.sessionExerciseId)
        assertEquals(1, added.sets.size)
        screenshot("29-exercice-ajoute")

        // Séries ajoutées à la main, puis une en trop supprimée.
        // Liste paresseuse : on fait défiler jusqu'au bouton avant de cliquer.
        repeat(2) { i ->
            scrollExerciseTo(hasText(str(R.string.workout_add_set)))
            click(str(R.string.workout_add_set))
            waitUntil("serie-${i + 2}") { workout().sortedExercises.last().sets.size == i + 2 }
        }
        scrollExerciseTo(hasText(str(R.string.workout_delete_set)))
        click(str(R.string.workout_delete_set))
        waitUntil("2-series") { workout().sortedExercises.last().sets.size == 2 }

        // Repos de la première série réglé à la main : 60 s → 75 s, utilisé après validation.
        val increase = str(R.string.action_increase) + " " + str(R.string.workout_rest_after_set)
        val firstId = workout().sortedExercises.last().sortedSets.first().id
        increaseRest(increase, firstId, 75, "repos-ajoute")
        screenshot("30-exercice-ajoute-series")
        click(str(R.string.workout_set_done))
        waitUntil("repos-75-ajoute") { timer.state.value.running && timer.state.value.totalSec == 75 }

        // L'entraînement n'a pas changé : toujours deux exercices prévus.
        val plan = runBlocking { db.programDao().getSessionExercises(workout().workout.sessionId!!) }
        assertEquals(listOf(EX_A, EX_B), plan.sortedBy { it.sessionExercise.position }.map { it.exercise.name })

        click(str(R.string.workout_rest_skip))
        waitUntil("repos-passe-ajout") { !timer.state.value.running }
        click(str(R.string.workout_finish))
        dialogNode(hasText(str(R.string.workout_finish))).performClick()
        waitText(str(R.string.summary_well_done))
        assertEquals(WorkoutStatus.COMPLETED, workout().workout.status)
        assertTrue(workout().sortedExercises.last().sets.any { it.completed })
    }

    /**
     * Repos d'une série augmenté de 15 s via son bouton « + ». La liste se recompose pendant les
     * écritures en base : le défilement et le clic sont refaits tant que la valeur n'a pas changé.
     */
    private fun increaseRest(increase: String, setId: Long, expected: Int, name: String) {
        fun rest() = runBlocking { db.workoutDao().getSetLog(setId)!!.effectiveRestSec }
        repeat(3) {
            if (rest() == expected) return
            compose.waitForIdle()
            scrollExerciseTo(hasContentDescription(increase))
            compose.onAllNodes(hasContentDescription(increase)).onFirst().performScrollTo().performClick()
            repeat(40) { if (rest() == expected) return; compose.waitForIdle(); Thread.sleep(50) }
        }
        waitUntil(name) { rest() == expected }
    }

    private fun countPlan(): Int = runBlocking {
        db.openHelper.readableDatabase.query("SELECT (SELECT COUNT(*) FROM programs) + (SELECT COUNT(*) FROM training_sessions) + " +
            "(SELECT COUNT(*) FROM session_exercises) + (SELECT COUNT(*) FROM planned_sets)").use { it.moveToFirst(); it.getInt(0) }
    }

    private fun startFreeFromHome(): Long {
        // « Séance libre » est aussi le titre de la séance, et l'accueil se recompose au retour
        // d'une séance : on attend le bouton de l'accueil et on refait le clic s'il a disparu.
        var id: Long? = null
        for (attempt in 1..5) {
            waitFor(label(str(R.string.home_free_workout)) and hasClickAction(), "bouton-seance-libre", timeoutMs = 20_000)
            try {
                click(str(R.string.home_free_workout))
            } catch (e: AssertionError) {
                if (attempt == 5) { screenshot("echec-clic-seance-libre"); throw e }
                compose.waitForIdle(); continue
            }
            break
        }
        waitUntil("seance-libre-demarree") { id = runBlocking { db.workoutDao().getInProgress()?.id }; id != null }
        workoutId = id!!
        waitText(str(R.string.free_workout_empty_body))
        return workoutId
    }

    private fun pickExercise(search: String, name: String) {
        compose.onNode(hasSetTextAction() and hasAnyAncestor(isDialog())).performTextInput(search)
        waitFor(hasText(name) and hasAnyAncestor(isDialog()), "picker-$search")
        dialogNode(hasText(name)).performClick()
    }

    /** Séance libre (1.6.0) : sans entraînement, exercices, séries et repos choisis en séance. */
    @Test
    fun seanceLibre() {
        // La séance programmée démarrée par setUp est retirée : aucune séance en cours.
        runBlocking { db.workoutDao().deleteWorkout(db.workoutDao().getWorkout(workoutId)!!) }
        val planBefore = countPlan()

        // 1) Séance libre terminée sans exercice : rien n'est enregistré.
        val empty = startFreeFromHome()
        assertTrue(workout().workout.isFree)
        screenshot("31-seance-libre-vide")
        click(str(R.string.workout_finish))
        waitFor(hasText(str(R.string.free_workout_finish_empty_body)) and hasAnyAncestor(isDialog()), "fin-vide")
        dialogNode(hasText(str(R.string.workout_finish))).performClick()
        waitUntil("seance-vide-supprimee") { runBlocking { db.workoutDao().getWorkout(empty) } == null }

        // 2) Séance libre avec deux exercices choisis en séance.
        startFreeFromHome()
        assertEquals(str(R.string.free_workout_name), workout().workout.sessionNameSnapshot)
        click(str(R.string.workout_add_exercise))
        pickExercise("Fentes", EX_C)
        waitUntil("libre-1") { workout().sortedExercises.map { it.exerciseLog.exerciseNameSnapshot } == listOf(EX_C) }
        waitText(str(R.string.workout_exercise_of, 1, 1))
        // Tous les exercices sont « ajoutés » : pas de badge en séance libre.
        assertTrue(compose.onAllNodes(hasText(str(R.string.workout_added_badge))).fetchSemanticsNodes().isEmpty())

        click(str(R.string.workout_add_exercise))
        pickExercise("Tirage", EX_B)
        waitUntil("libre-2") { workout().sortedExercises.map { it.exerciseLog.exerciseNameSnapshot } == listOf(EX_C, EX_B) }
        waitText(str(R.string.workout_exercise_of, 2, 2))

        // Séries ajoutées et repos réglé à la main sur l'exercice affiché.
        scrollExerciseTo(hasText(str(R.string.workout_add_set)))
        click(str(R.string.workout_add_set))
        waitUntil("libre-serie-2") { workout().sortedExercises.last().sets.size == 2 }
        val increase = str(R.string.action_increase) + " " + str(R.string.workout_rest_after_set)
        val firstId = workout().sortedExercises.last().sortedSets.first().id
        val restBefore = runBlocking { db.workoutDao().getSetLog(firstId)!!.effectiveRestSec }
        increaseRest(increase, firstId, restBefore + 15, "libre-repos")
        screenshot("32-seance-libre")
        click(str(R.string.workout_set_done))
        waitUntil("libre-repos-lance") { timer.state.value.running && timer.state.value.totalSec == restBefore + 15 }
        click(str(R.string.workout_rest_skip))
        waitUntil("libre-repos-passe") { !timer.state.value.running }

        click(str(R.string.workout_finish))
        dialogNode(hasText(str(R.string.workout_finish))).performClick()
        waitText(str(R.string.summary_well_done))
        val done = workout()
        assertEquals(WorkoutStatus.COMPLETED, done.workout.status)
        assertTrue(done.workout.isFree)
        assertEquals(1, done.exercises.sumOf { e -> e.sets.count { it.completed } })
        // Aucun entraînement créé ni modifié.
        assertEquals(planBefore, countPlan())
    }
}
