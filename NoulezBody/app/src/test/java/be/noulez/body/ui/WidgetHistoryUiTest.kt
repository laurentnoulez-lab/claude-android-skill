package be.noulez.body.ui

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextClearance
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
import be.noulez.body.domain.model.Equipment
import be.noulez.body.domain.model.MuscleGroup
import be.noulez.body.domain.model.WorkoutStatus
import be.noulez.body.widget.WidgetIntents
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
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
 * 1.6.0 : actions des widgets reçues par l'application (démarrer une séance, séance libre,
 * statistiques) ; modification et suppression d'une séance de l'historique.
 */
@OptIn(ExperimentalTestApi::class)
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WidgetHistoryUiTest {
    private companion object {
        const val EX_W = "Soulevé de terre W"
        const val EX_X = "Rowing barre X"
    }

    @get:Rule(order = 0) val hilt = HiltAndroidRule(this)
    @get:Rule(order = 1) val compose = createAndroidComposeRule<MainActivity>()

    @Inject lateinit var db: NoulezDatabase

    private var sessionId = 0L
    private var historyId = 0L

    @Before fun setUp() {
        hilt.inject()
        runBlocking {
            val ex = db.exerciseDao()
            val w = ex.insert(ExerciseEntity(name = EX_W, muscleGroup = MuscleGroup.BACK, equipment = Equipment.BARBELL))
            ex.insert(ExerciseEntity(name = EX_X, muscleGroup = MuscleGroup.BACK, equipment = Equipment.BARBELL))
            val p = db.programDao()
            val pid = p.insertProgram(ProgramEntity(name = "Force W"))
            sessionId = p.insertSession(SessionEntity(programId = pid, name = "Séance W"))
            val se = p.insertSessionExercise(SessionExerciseEntity(sessionId = sessionId, exerciseId = w))
            p.insertPlannedSets(listOf(PlannedSetEntity(sessionExerciseId = se, position = 0, targetWeightKg = 100.0, targetReps = 5, restAfterSetSec = 120)))
            // Séance terminée dans l'historique : 60 kg × 8.
            val wd = db.workoutDao()
            historyId = wd.insertWorkout(
                WorkoutLogEntity(
                    programId = null, sessionId = null, programNameSnapshot = "", sessionNameSnapshot = "Séance H",
                    startedAt = System.currentTimeMillis() - 86_400_000L, endedAt = System.currentTimeMillis() - 86_400_000L + 3_600_000,
                    status = WorkoutStatus.COMPLETED,
                ),
            )
            val log = wd.insertExerciseLog(ExerciseLogEntity(workoutLogId = historyId, exerciseId = w, exerciseNameSnapshot = EX_W))
            wd.insertSetLog(
                SetLogEntity(
                    exerciseLogId = log, position = 0, targetWeightKg = 60.0, targetReps = 8, actualWeightKg = 60.0, actualReps = 8,
                    completed = true, completedAt = System.currentTimeMillis() - 86_000_000L,
                ),
            )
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
        try { node.performScrollTo() } catch (_: AssertionError) { }
        node.performClick()
    }

    private fun waitUntil(name: String, condition: () -> Boolean) {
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

    /** Ce que fait un appui sur le widget : l'intention est remise à l'application. */
    private fun fromWidget(intent: (MainActivity) -> android.content.Intent) {
        compose.activityRule.scenario.onActivity { it.handleIncoming(intent(it)) }
    }

    private fun inProgress() = runBlocking { db.workoutDao().getInProgress() }
    private fun history() = runBlocking { db.workoutDao().getWorkoutFull(historyId) }

    @Test
    fun actionsDesWidgets() {
        waitText(str(R.string.home_free_workout))
        // Appui sur une séance du widget Entraînement : la séance démarre et s'affiche.
        fromWidget { WidgetIntents.startSession(it, sessionId) }
        waitUntil("seance-widget") { inProgress()?.sessionId == sessionId }
        waitText(str(R.string.workout_exercise_of, 1, 1))
        waitText(EX_W)
        val started = inProgress()!!.id

        // « Séance libre » alors qu'une séance est en cours : c'est elle qui est reprise.
        fromWidget { WidgetIntents.startFree(it) }
        waitText(EX_W)
        compose.waitForIdle()
        assertEquals(started, inProgress()!!.id)
        // Aucune séance supplémentaire créée (historique + séance en cours).
        assertEquals(2, db.openHelper.readableDatabase.query("SELECT COUNT(*) FROM workout_logs").use { it.moveToFirst(); it.getInt(0) })

        // Widget Statistiques : ouverture de l'onglet.
        fromWidget { WidgetIntents.openStats(it) }
        waitText(str(R.string.stats_per_week))

        // Séance terminée : « Séance libre » du widget démarre une séance libre.
        runBlocking { db.workoutDao().deleteWorkout(db.workoutDao().getWorkout(started)!!) }
        fromWidget { WidgetIntents.startFree(it) }
        waitUntil("libre-widget") { inProgress()?.isFree == true }
        waitText(str(R.string.free_workout_empty_body))
    }

    @Test
    fun modifierEtSupprimerUneSeanceDeLHistorique() {
        // Accueil → « Dernière séance » → détail.
        waitFor(label("Séance H") and hasClickAction(), "accueil-derniere")
        click("Séance H")
        waitText(str(R.string.history_edit_hint))

        // 1) Corriger une série : 8 → 10 répétitions.
        click(str(R.string.editor_set_label, 1))
        waitFor(hasSetTextAction() and hasAnyAncestor(isDialog()), "dialogue-serie")
        val reps = compose.onAllNodes(hasSetTextAction() and hasAnyAncestor(isDialog()))[1]
        reps.performTextClearance()
        reps.performTextInput("10")
        compose.onNode(hasText(str(R.string.action_save)) and hasAnyAncestor(isDialog())).performClick()
        waitUntil("reps-10") { history()!!.exercises.single().sets.single().actualReps == 10 }

        // 2) Ajouter une série oubliée (réalisée, copie de la précédente).
        click(str(R.string.workout_add_set))
        waitUntil("serie-ajoutee") { history()!!.exercises.single().sets.count { it.completed } == 2 }

        // 3) Ajouter un exercice oublié, puis le retirer.
        compose.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(hasText(str(R.string.workout_add_exercise)))
        click(str(R.string.workout_add_exercise))
        compose.onNode(hasSetTextAction() and hasAnyAncestor(isDialog())).performTextInput("Rowing barre")
        waitFor(hasText(EX_X) and hasAnyAncestor(isDialog()), "picker-x")
        compose.onNode(hasText(EX_X) and hasAnyAncestor(isDialog())).performClick()
        waitUntil("exercice-ajoute") { history()!!.sortedExercises.map { it.exerciseLog.exerciseNameSnapshot } == listOf(EX_W, EX_X) }
        waitText(EX_X)
        // Le message de confirmation (bas de l'écran) disparaît seul ; on attend avant de toucher.
        compose.waitUntil(20_000) { compose.onAllNodes(hasText(str(R.string.history_exercise_added))).fetchSemanticsNodes().isEmpty() }
        compose.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(hasText(EX_X))
        compose.onAllNodes(hasText(str(R.string.history_delete_exercise)) and hasClickAction()).onLast().performScrollTo().performClick()
        waitFor(hasText(str(R.string.history_delete_exercise_title)), "confirm-retrait")
        compose.onNode(hasText(str(R.string.action_delete)) and hasAnyAncestor(isDialog())).performClick()
        waitUntil("exercice-retire") { history()!!.sortedExercises.map { it.exerciseLog.exerciseNameSnapshot } == listOf(EX_W) }
        compose.waitUntil(20_000) { compose.onAllNodes(hasText(str(R.string.history_exercise_deleted))).fetchSemanticsNodes().isEmpty() }

        // 4) Modifier nom et durée.
        click(str(R.string.history_edit_info))
        waitFor(hasSetTextAction() and hasAnyAncestor(isDialog()), "dialogue-info")
        val fields = compose.onAllNodes(hasSetTextAction() and hasAnyAncestor(isDialog()))
        fields.onFirst().performTextClearance()
        fields.onFirst().performTextInput("Dos lourd")
        fields.onLast().performTextClearance()
        fields.onLast().performTextInput("75")
        screenshot("34-historique-modifier")
        compose.onNode(hasText(str(R.string.action_save)) and hasAnyAncestor(isDialog())).performClick()
        waitUntil("infos") {
            history()!!.workout.let { it.sessionNameSnapshot == "Dos lourd" && it.activeDurationMs() == 75 * 60_000L }
        }
        waitText("Dos lourd")
        screenshot("35-historique-detail")

        // 5) Supprimer la séance (avec confirmation).
        click(str(R.string.action_delete))
        waitFor(hasText(str(R.string.history_delete_title)), "confirm-suppression")
        compose.onNode(hasText(str(R.string.action_delete)) and hasAnyAncestor(isDialog())).performClick()
        waitUntil("seance-supprimee") { history() == null }
        assertNull(history())
        assertTrue(runBlocking { db.programDao().getSession(sessionId) } != null)
    }
}
