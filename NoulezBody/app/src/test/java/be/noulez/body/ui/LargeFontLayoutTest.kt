package be.noulez.body.ui

import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.hasSetTextAction
import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import be.noulez.body.MainActivity
import be.noulez.body.R
import be.noulez.body.data.db.NoulezDatabase
import be.noulez.body.data.db.entity.BodyWeightEntity
import be.noulez.body.data.db.entity.UserProfileEntity
import be.noulez.body.domain.model.Sex
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import be.noulez.body.data.db.entity.ExerciseEntity
import be.noulez.body.data.db.entity.PlannedSetEntity
import be.noulez.body.data.db.entity.ProgramEntity
import be.noulez.body.data.db.entity.SessionEntity
import be.noulez.body.data.db.entity.SessionExerciseEntity
import be.noulez.body.domain.model.Equipment
import be.noulez.body.domain.model.MuscleGroup
import be.noulez.body.domain.usecase.StartWorkoutUseCase
import be.noulez.body.timer.RestTimerManager
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.performScrollToNode
import java.io.File
import java.time.LocalDate
import javax.inject.Inject

/**
 * Mise en page avec une grande police système (×1,3) sur un écran étroit (320 dp) : les libellés ne
 * doivent pas être écrasés (défaut constaté sur téléphone réel : « Date de naissance » affiché une
 * lettre par ligne dans la carte Profil). Captures dans app/build/screenshots/police-*.png.
 */
@OptIn(ExperimentalTestApi::class)
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LargeFontLayoutTest {
    @get:Rule(order = 0) val hilt = HiltAndroidRule(this)

    /** Police agrandie avant le lancement de l'activité. */
    @get:Rule(order = 1) val fontScale = object : ExternalResource() {
        override fun before() = RuntimeEnvironment.setFontScale(1.3f)
        override fun after() = RuntimeEnvironment.setFontScale(1.0f)
    }

    @get:Rule(order = 2) val compose = createAndroidComposeRule<MainActivity>()

    @Inject lateinit var db: NoulezDatabase

    @Before fun setUp() {
        hilt.inject()
        runBlocking {
            db.bodyDao().upsertProfile(UserProfileEntity(birthDate = LocalDate.of(1989, 10, 28), sex = Sex.MALE, heightCm = 181.0))
            db.bodyDao().insertWeight(BodyWeightEntity(date = LocalDate.now().minusDays(20), weightKg = 87.4))
            db.bodyDao().insertWeight(BodyWeightEntity(date = LocalDate.now(), weightKg = 86.0))
        }
    }

    private fun str(id: Int) = compose.activity.getString(id)

    /** Onglet de la barre inférieure (un titre de section peut porter le même texte). */
    private fun tab(id: Int) = compose.onNode(hasText(str(id)) and hasClickAction()).performClick()

    private fun screenshot(name: String) {
        runCatching {
            compose.waitForIdle()
            val bmp = compose.onRoot().captureToImage().asAndroidBitmap()
            val dir = File("build/screenshots").apply { mkdirs() }
            File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    private fun lineCount(text: String): Int {
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(text, useUnmergedTree = true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        return layouts.first().lineCount
    }

    @Test
    fun profileLabelsStayReadableWithLargeFont() {
        assertEquals(1.3f, compose.activity.resources.configuration.fontScale)
        screenshot("police-accueil")
        tab(R.string.nav_body)
        compose.waitUntilAtLeastOneExists(hasText(str(R.string.body_birth_date)), 10_000)
        screenshot("police-corps")
        listOf(R.string.body_birth_date, R.string.body_sex, R.string.body_height).forEach {
            // Avant correction : une lettre par ligne (≈ 17 lignes). Deux lignes au plus sont admises.
            val lines = lineCount(str(it))
            assertTrue("« ${str(it)} » écrasé : $lines lignes", lines <= 2)
        }

        // Graphique du poids, titré, sur l'écran Corps.
        compose.onNode(hasScrollToIndexAction()).performScrollToKey("chart")
        compose.onNode(hasText(str(R.string.stats_weight)) and hasAnyAncestor(hasScrollToIndexAction())).assertExists()
        screenshot("police-corps-graphique")

        tab(R.string.nav_stats)
        // Titre visible des graphiques (défaut corrigé : seul TalkBack le connaissait).
        compose.waitUntilAtLeastOneExists(hasText(str(R.string.stats_weight)), 10_000)
        compose.waitUntilAtLeastOneExists(hasText(str(R.string.stats_bmi)), 10_000)
        screenshot("police-statistiques")
        tab(R.string.nav_programs)
        screenshot("police-entrainements")
        tab(R.string.nav_exercises)
        screenshot("police-exercices")
    }

    @Inject lateinit var startWorkout: StartWorkoutUseCase
    @Inject lateinit var timer: RestTimerManager

    /** Attente en pompant le fil principal (les ViewModels écrivent via des coroutines). */
    private fun pumpUntil(condition: () -> Boolean) {
        repeat(200) {
            compose.waitForIdle()
            if (condition()) return
            Thread.sleep(50)
        }
        throw AssertionError("Condition non remplie")
    }

    /** Séance en cours en grande police : chrono, boutons et minuteur restent sur une ligne. */
    @Test
    fun workoutScreenStaysReadableWithLargeFont() {
        runBlocking {
            val ex = db.exerciseDao().insert(ExerciseEntity(name = "Développé militaire T", muscleGroup = MuscleGroup.SHOULDERS, equipment = Equipment.BARBELL))
            val pid = db.programDao().insertProgram(ProgramEntity(name = "Force"))
            val sid = db.programDao().insertSession(SessionEntity(programId = pid, name = "Séance A"))
            val se = db.programDao().insertSessionExercise(SessionExerciseEntity(sessionId = sid, exerciseId = ex))
            db.programDao().insertPlannedSets(
                (0..2).map { PlannedSetEntity(sessionExerciseId = se, position = it, targetWeightKg = 40.0, targetReps = 10, restAfterSetSec = 90) },
            )
            startWorkout(sid)
        }
        compose.waitUntilAtLeastOneExists(hasText(str(R.string.action_resume)) and hasClickAction(), 10_000)
        compose.onNode(hasText(str(R.string.action_resume)) and hasClickAction()).performScrollTo().performClick()
        compose.waitUntilAtLeastOneExists(hasText(str(R.string.workout_pause)), 10_000)
        listOf(R.string.workout_pause, R.string.workout_finish).forEach {
            assertEquals("« ${str(it)} » sur une ligne", 1, lineCount(str(it)))
        }
        screenshot("police-seance")
        // Liste paresseuse : la carte de série est hors écran en grande police.
        compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange) and hasScrollToNodeAction())
            .onFirst().performScrollToNode(hasText(str(R.string.workout_set_done)) and hasClickAction())
        compose.onAllNodes(hasText(str(R.string.workout_set_done)) and hasClickAction()).onFirst().performClick()
        pumpUntil { timer.state.value.running }
        compose.waitUntilAtLeastOneExists(hasText(str(R.string.workout_rest_skip)), 10_000)
        // « 1:30 » : minuteur et repos de la série ; chacun sur une seule ligne.
        val nodes = compose.onAllNodes(hasText("1:30"), useUnmergedTree = true)
        val count = nodes.fetchSemanticsNodes().size
        assertTrue(count >= 1)
        repeat(count) { i ->
            val layouts = mutableListOf<TextLayoutResult>()
            nodes[i].performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            assertEquals("Minuteur sur une ligne", 1, layouts.first().lineCount)
        }
        screenshot("police-seance-repos")
        compose.onNode(hasText(str(R.string.workout_pause)) and hasClickAction()).performClick()
        compose.waitUntilAtLeastOneExists(hasText(str(R.string.workout_paused_title)), 10_000)
        screenshot("police-seance-pause")
        compose.onAllNodes(hasText(str(R.string.workout_resume)) and hasClickAction()).onFirst().performClick()
        pumpUntil { !timer.state.value.paused }
        timer.stop(recordRest = false)
    }

    /** Fiche d'exercice en grande police : carte du détail et fiche complète lisibles. */
    @Test
    fun exerciseGuideWithLargeFont() {
        tab(R.string.nav_exercises)
        compose.waitUntilAtLeastOneExists(hasSetTextAction(), 10_000)
        compose.onAllNodes(hasSetTextAction()).onFirst().performTextInput("Tractions")
        compose.waitUntilAtLeastOneExists(hasText("Tractions") and hasClickAction() and !hasSetTextAction(), 10_000)
        compose.onAllNodes(hasText("Tractions") and hasClickAction() and !hasSetTextAction()).onFirst().performClick()
        compose.waitUntilAtLeastOneExists(hasText(str(R.string.guide_open)), 10_000)
        assertEquals("« ${str(R.string.guide_open)} » sur une ligne", 1, lineCount(str(R.string.guide_open)))
        screenshot("police-exercice-fiche")
        compose.onNode(hasText(str(R.string.guide_open)) and hasClickAction(), useUnmergedTree = false).performClick()
        compose.waitUntilAtLeastOneExists(hasText("Traction à la barre fixe") and hasAnyAncestor(isDialog()), 10_000)
        screenshot("police-fiche")
        compose.onNode(hasText(str(R.string.guide_key_points)) and hasAnyAncestor(isDialog())).performScrollTo()
        screenshot("police-fiche-points-cles")
    }

    /** Réglages : la section sauvegarde est en tête et lisible. */
    @Test
    fun settingsBackupSectionWithLargeFont() {
        compose.onNode(hasContentDescription(str(R.string.action_settings))).performClick()
        compose.waitUntilAtLeastOneExists(hasText(str(R.string.settings_section_backup)), 10_000)
        compose.onNode(hasText(str(R.string.settings_backup_never))).assertExists()
        screenshot("police-reglages-sauvegarde")
    }
}
