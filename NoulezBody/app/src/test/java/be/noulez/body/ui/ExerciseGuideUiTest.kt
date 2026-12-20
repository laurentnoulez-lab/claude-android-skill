package be.noulez.body.ui

import android.content.Intent
import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import be.noulez.body.MainActivity
import be.noulez.body.R
import be.noulez.body.data.db.NoulezDatabase
import be.noulez.body.data.db.entity.PlannedSetEntity
import be.noulez.body.data.db.entity.ProgramEntity
import be.noulez.body.data.db.entity.SessionEntity
import be.noulez.body.data.db.entity.SessionExerciseEntity
import be.noulez.body.domain.usecase.StartWorkoutUseCase
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import be.noulez.body.data.db.entity.ExerciseEntity
import be.noulez.body.domain.model.MuscleGroup
import be.noulez.body.domain.model.Equipment
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import javax.inject.Inject

/**
 * Fiches d'exercices (1.3.0) : fiche d'un exercice du jeu initial, fiche complète, association
 * d'une fiche à un exercice qui n'en a pas, fiche ouverte depuis la séance en cours ;
 * vidéo de démonstration ouverte dans YouTube (1.4.0).
 */
@OptIn(ExperimentalTestApi::class)
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ExerciseGuideUiTest {
    @get:Rule(order = 0) val hilt = HiltAndroidRule(this)
    @get:Rule(order = 1) val compose = createAndroidComposeRule<MainActivity>()

    @Inject lateinit var db: NoulezDatabase
    @Inject lateinit var startWorkout: StartWorkoutUseCase

    @Before fun setUp() { hilt.inject() }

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

    /** Ouvre un exercice du registre par la recherche (accents ignorés). */
    private fun openExercise(search: String, name: String) {
        compose.onAllNodes(hasText(str(R.string.nav_exercises)) and hasClickAction()).onFirst().performClick()
        waitFor(hasSetTextAction(), "recherche")
        compose.onAllNodes(hasSetTextAction()).onFirst().performTextInput(search)
        waitText(name)
        compose.onAllNodes(hasText(name) and hasClickAction() and !hasSetTextAction()).onFirst().performClick()
        waitText(str(R.string.guide_section))
    }

    @Test
    fun ficheDepuisLeRegistreEtAssociation() {
        // Liste complétée : un exercice des fiches absent du jeu initial est présent.
        waitUntil("liste-completee") { runBlocking { db.exerciseDao().findByName("Footing") } != null }
        openExercise("developpe couche", "Développé couché")
        waitText(str(R.string.guide_open))
        screenshot("22-detail-exercice-fiche")

        click(str(R.string.guide_open))
        waitFor(hasText(str(R.string.guide_start)) and hasAnyAncestor(isDialog()), "fiche")
        waitFor(hasText("Pectoraux", substring = true) and hasAnyAncestor(isDialog()), "fiche-muscles")
        waitFor(hasContentDescription(str(R.string.guide_schema_description, "Pectoraux", "Triceps, Deltoïdes antérieurs")), "schema")
        screenshot("23-fiche-complete")
        compose.onNode(hasText(str(R.string.guide_key_points)) and hasAnyAncestor(isDialog())).performScrollTo()
        screenshot("24-fiche-points-cles")

        // Vidéo de démonstration (1.4.0) : le bouton ouvre le lien YouTube hors de l'application.
        val video = compose.onNode(hasText(str(R.string.guide_video_open)) and hasClickAction() and hasAnyAncestor(isDialog()))
        video.performScrollTo()
        waitFor(hasText("Développé couché à la barre", substring = true) and hasAnyAncestor(isDialog()), "video-titre")
        screenshot("28-fiche-video")
        video.performClick()
        val intent = shadowOf(compose.activity).nextStartedActivity
        assertEquals(Intent.ACTION_VIEW, intent.action)
        assertEquals("https://www.youtube.com/watch?v=3SYtuwH_eqQ", intent.dataString)
        compose.onAllNodes(hasContentDescription(str(R.string.action_close)) and hasAnyAncestor(isDialog())).onLast().performClick()

        // 1.7.0 : « Hip thrust » (jeu initial) a désormais sa fiche.
        compose.onAllNodes(hasContentDescription(str(R.string.action_back))).onFirst().performClick()
        openExerciseAgain("Hip thrust")
        waitText(str(R.string.guide_open))
        assertEquals("79-hip-thrust", runBlocking { db.exerciseDao().findByName("Hip thrust")!!.guideId })

        // Exercice personnel sans fiche : rien n'est associé, l'utilisateur peut choisir.
        runBlocking { db.exerciseDao().insert(ExerciseEntity(name = "Pont perso", muscleGroup = MuscleGroup.GLUTES, equipment = Equipment.BODYWEIGHT)) }
        compose.onAllNodes(hasContentDescription(str(R.string.action_back))).onFirst().performClick()
        openExerciseAgain("Pont perso")
        waitText(str(R.string.guide_none))
        assertNull(runBlocking { db.exerciseDao().findByName("Pont perso")!!.guideId })
        click(str(R.string.guide_link))
        waitText(str(R.string.guide_pick_title))
        compose.onNode(hasSetTextAction() and hasAnyAncestor(isDialog())).performTextInput("bassin")
        waitFor(hasText("Relevé de bassin") and hasAnyAncestor(isDialog()), "choix")
        screenshot("25-choix-fiche")
        compose.onAllNodes(hasText("Relevé de bassin") and hasClickAction() and hasAnyAncestor(isDialog())).onFirst().performClick()
        waitUntil("association") { runBlocking { db.exerciseDao().findByName("Pont perso")!!.guideId } == "71-releve-de-bassin" }
        waitText(str(R.string.guide_open))

        // Retirer la fiche : « Aucune fiche ».
        click(str(R.string.guide_change))
        waitText(str(R.string.guide_pick_none))
        compose.onAllNodes(hasText(str(R.string.guide_pick_none)) and hasClickAction() and hasAnyAncestor(isDialog())).onFirst().performClick()
        waitUntil("retrait") { runBlocking { db.exerciseDao().findByName("Pont perso")!!.guideId } == null }
    }

    /** Recherche remise à zéro puis ouverture d'un exercice par son nom exact. */
    private fun openExerciseAgain(name: String) {
        waitFor(hasSetTextAction(), "recherche-2")
        val field = compose.onAllNodes(hasSetTextAction()).onFirst()
        field.performTextClearance()
        field.performTextInput(name)
        waitText(name)
        compose.onAllNodes(hasText(name) and hasClickAction() and !hasSetTextAction()).onFirst().performClick()
        waitText(str(R.string.guide_section))
    }

    @Test
    fun ficheDepuisLaSeanceEnCours() {
        runBlocking {
            val squat = db.exerciseDao().findByName("Squat")!!
            assertEquals("14-squat-classique", squat.guideId)
            val p = db.programDao()
            val pid = p.insertProgram(ProgramEntity(name = "Force"))
            val sid = p.insertSession(SessionEntity(programId = pid, name = "Jambes"))
            val se = p.insertSessionExercise(SessionExerciseEntity(sessionId = sid, exerciseId = squat.id))
            p.insertPlannedSet(PlannedSetEntity(sessionExerciseId = se, targetWeightKg = 80.0, targetReps = 8))
            startWorkout(sid)
        }
        waitText(str(R.string.action_resume))
        click(str(R.string.action_resume))
        waitText(str(R.string.guide_chip))
        screenshot("26-seance-bouton-fiche")
        click(str(R.string.guide_chip))
        waitFor(hasText("Squat classique") and hasAnyAncestor(isDialog()), "fiche-seance")
        waitFor(hasText(str(R.string.guide_execution)) and hasAnyAncestor(isDialog()), "fiche-seance-execution")
        screenshot("27-seance-fiche")
        compose.onAllNodes(hasContentDescription(str(R.string.action_close)) and hasAnyAncestor(isDialog())).onLast().performClick()
        waitText(str(R.string.guide_chip))
    }
}
