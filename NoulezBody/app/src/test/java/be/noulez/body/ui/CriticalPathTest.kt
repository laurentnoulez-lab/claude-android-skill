package be.noulez.body.ui

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import be.noulez.body.MainActivity
import be.noulez.body.R
import be.noulez.body.data.db.NoulezDatabase
import be.noulez.body.domain.model.WorkoutStatus
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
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
 * Parcours critique de bout en bout, sur la JVM (Robolectric) :
 * créer un entraînement et une séance, ajouter un exercice, démarrer, valider une série (le
 * minuteur de repos démarre), passer le repos, terminer → récapitulatif ; puis vérification en base.
 * Des captures d'écran sont écrites dans app/build/screenshots pour contrôle visuel.
 */
@OptIn(ExperimentalTestApi::class)
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
// Taille d'écran Robolectric par défaut : à des tailles plus grandes, un AlertDialog Material 3
// contenant un champ texte ne devient jamais « idle » sous Robolectric (vérifié hors application).
@Config(application = HiltTestApplication::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CriticalPathTest {
    @get:Rule(order = 0) val hilt = HiltAndroidRule(this)
    @get:Rule(order = 1) val compose = createAndroidComposeRule<MainActivity>()

    @Inject lateinit var db: NoulezDatabase

    @Before fun setUp() = hilt.inject()

    private fun str(id: Int, vararg args: Any) = compose.activity.getString(id, *args)

    private fun waitText(text: String, timeoutMs: Long = 10_000) {
        try {
            compose.waitUntilAtLeastOneExists(hasText(text), timeoutMs)
        } catch (e: Throwable) {
            screenshot("echec-attente")
            throw e
        }
    }

    /** Attend la fermeture de tout dialogue (animation de sortie comprise). */
    private fun waitNoDialog() = compose.waitUntil(5_000) { compose.onAllNodes(isDialog()).fetchSemanticsNodes().isEmpty() }

    private fun dialogNode(text: String): SemanticsNodeInteraction =
        compose.onNode(hasText(text) and hasAnyAncestor(isDialog()))

    private fun screenshot(name: String) {
        runCatching {
            compose.waitForIdle()
            val bmp = compose.onRoot().captureToImage().asAndroidBitmap()
            val dir = File("build/screenshots").apply { mkdirs() }
            File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    @Test
    fun createProgramStartWorkoutCompleteSetAndFinish() {
        // Accueil vide : invitation à créer un entraînement.
        waitText(str(R.string.home_no_program_title))
        screenshot("01-accueil-vide")
        compose.onNodeWithText(str(R.string.home_create_program)).performClick()

        // Création de l'entraînement.
        waitText(str(R.string.programs_new))
        compose.onAllNodesWithText(str(R.string.programs_new)).onFirst().performClick()
        compose.onNode(hasSetTextAction() and hasAnyAncestor(isDialog()) and hasText(str(R.string.program_name))).performTextInput("Force")
        dialogNode(str(R.string.action_save)).performClick()
        waitText("Force")
        compose.onNodeWithText("Force").performClick()

        // Création de la séance (ouvre directement l'éditeur).
        waitText(str(R.string.sessions_new))
        compose.onAllNodesWithText(str(R.string.sessions_new)).onFirst().performClick()
        compose.onNode(hasSetTextAction() and hasAnyAncestor(isDialog()) and hasText(str(R.string.session_name))).performTextInput("Séance A")
        dialogNode(str(R.string.action_save)).performClick()

        // Ajout d'un exercice du registre.
        waitText(str(R.string.editor_empty_title))
        compose.onAllNodesWithText(str(R.string.editor_add_exercise)).onFirst().performClick()
        // Recherche (liste paresseuse : l'élément peut être hors écran).
        compose.onNode(hasSetTextAction() and hasAnyAncestor(isDialog())).performTextInput("couché")
        waitText("Développé couché")
        compose.onAllNodesWithText("Développé couché").onFirst().performClick()
        compose.onNodeWithText(compose.activity.resources.getQuantityString(R.plurals.exercise_add_selected, 1, 1)).performClick()
        waitText(str(R.string.editor_set_label, 3))
        screenshot("02-editeur-seance")

        // Démarrage.
        // Défilement jusqu'en bas de la liste (marge basse prévue pour dégager le bouton flottant).
        val list = compose.onNode(hasScrollToIndexAction())
        val rows = list.fetchSemanticsNode().config[SemanticsProperties.CollectionInfo].rowCount
        list.performScrollToIndex(rows - 1)
        list.performTouchInput { swipeUp() }
        compose.onNodeWithText(str(R.string.editor_start_session)).performClick()
        waitText(str(R.string.workout_exercise_of, 1, 1))
        screenshot("03-seance-en-cours")

        // Validation de la 1re série → minuteur de repos.
        compose.onAllNodesWithText(str(R.string.workout_set_done)).onFirst().performScrollTo().performClick()
        waitText(str(R.string.workout_rest_skip))
        screenshot("04-repos")
        compose.onNodeWithText(str(R.string.workout_rest_skip)).performClick()

        // Fin de séance.
        compose.onAllNodesWithText(str(R.string.workout_finish)).onFirst().performClick()
        dialogNode(str(R.string.workout_finish)).performClick()
        waitText(str(R.string.summary_well_done))
        screenshot("05-recapitulatif")

        // Vérification en base : séance terminée, une série validée avec ses valeurs, repos enregistré.
        compose.waitUntil(5_000) {
            runBlocking { db.workoutDao().getWorkoutFull(1)?.sortedExercises?.first()?.sortedSets?.first()?.restTakenSec != null }
        }
        val workout = runBlocking { db.workoutDao().getWorkoutFull(1) }!!
        assertEquals(WorkoutStatus.COMPLETED, workout.workout.status)
        val sets = workout.sortedExercises.single().sortedSets
        assertEquals(1, sets.count { it.completed })
        assertEquals(10, sets.first().actualReps)
        assertTrue(sets.first().restTakenSec!! >= 0)
    }

    @Test
    fun weightEntryOnSameDayAsksForReplacement() {
        waitText(str(R.string.home_add_weight))
        repeat(2) { i ->
            compose.onNodeWithText(str(R.string.home_add_weight)).performScrollTo().performClick()
            compose.onNode(hasSetTextAction() and hasAnyAncestor(isDialog()) and hasText(str(R.string.body_weight))).performTextInput(if (i == 0) "80,5" else "79")
            dialogNode(str(R.string.action_save)).performClick()
            if (i == 0) waitNoDialog()
        }
        waitText(str(R.string.body_replace_title))
        dialogNode(str(R.string.action_replace)).performClick()
        waitText("79 kg")
        screenshot("06-accueil-pesee")
        val weights = runBlocking { db.backupDao().weights() }
        assertEquals(1, weights.size)
        assertEquals(79.0, weights.single().weightKg, 0.001)
    }
}
