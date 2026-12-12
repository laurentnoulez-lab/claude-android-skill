package be.noulez.body.ui

import android.content.Intent
import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onRoot
import android.net.Uri
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.core.content.IntentCompat
import be.noulez.body.MainActivity
import be.noulez.body.R
import be.noulez.body.data.db.NoulezDatabase
import be.noulez.body.data.db.entity.PlannedSetEntity
import be.noulez.body.data.db.entity.ProgramEntity
import be.noulez.body.data.db.entity.SessionEntity
import be.noulez.body.data.db.entity.SessionExerciseEntity
import be.noulez.body.data.share.IncomingShare
import be.noulez.body.data.share.ProgramParseResult
import be.noulez.body.data.share.ProgramShareFile
import be.noulez.body.data.share.ProgramShareManager
import be.noulez.body.data.share.SharedExercise
import be.noulez.body.data.share.SharedProgram
import be.noulez.body.data.share.SharedSession
import be.noulez.body.data.share.SharedSessionExercise
import be.noulez.body.data.share.SharedSet
import be.noulez.body.domain.model.Equipment
import be.noulez.body.domain.model.MuscleGroup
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import javax.inject.Inject

/** Partage d'un entraînement (feuille de partage Android) et import d'un fichier reçu. */
@OptIn(ExperimentalTestApi::class)
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ProgramShareUiTest {
    @get:Rule(order = 0) val hilt = HiltAndroidRule(this)
    @get:Rule(order = 1) val compose = createAndroidComposeRule<MainActivity>()

    @Inject lateinit var db: NoulezDatabase
    @Inject lateinit var incomingShare: IncomingShare
    @Inject lateinit var shareManager: ProgramShareManager

    @Before fun setUp() = hilt.inject()

    private fun str(id: Int, vararg args: Any) = compose.activity.getString(id, *args)
    private fun waitText(text: String) = compose.waitUntilAtLeastOneExists(hasText(text) or hasContentDescription(text), 10_000)
    private fun screenshot(name: String) {
        runCatching {
            compose.waitForIdle()
            val bmp = compose.onRoot().captureToImage().asAndroidBitmap()
            val dir = File("build/screenshots").apply { mkdirs() }
            File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    private fun dialogNode(text: String) = compose.onNode(hasText(text) and hasAnyAncestor(isDialog()))

    @Test
    fun shareSendsTheProgramFileThroughTheAndroidShareSheet() {
        runBlocking {
            val squat = db.exerciseDao().findByName("Squat")!!.id
            val p = db.programDao().insertProgram(ProgramEntity(name = "Force"))
            val s = db.programDao().insertSession(SessionEntity(programId = p, name = "Séance A"))
            val se = db.programDao().insertSessionExercise(SessionExerciseEntity(sessionId = s, exerciseId = squat))
            db.programDao().insertPlannedSet(PlannedSetEntity(sessionExerciseId = se, targetWeightKg = 100.0, targetReps = 5))
        }
        compose.onNodeWithText(str(R.string.nav_programs)).performClick()
        waitText("Force")
        compose.onAllNodes(hasContentDescription(str(R.string.action_more))).onFirst().performClick()
        compose.onNodeWithText(str(R.string.action_share)).performClick()
        waitText(str(R.string.program_share_title, "Force"))
        screenshot("10-partage")
        // Charges exclues : la case est cochée par défaut.
        dialogNode(str(R.string.program_share_include_weights)).performClick()
        dialogNode(str(R.string.program_share_send)).performClick()

        // Écriture du fichier en arrière-plan puis événement sur le fil principal : on laisse
        // avancer le fil principal (Robolectric) jusqu'au lancement de la feuille de partage.
        val shadow = shadowOf(compose.activity)
        repeat(50) {
            if (shadow.peekNextStartedActivity() == null) {
                Thread.sleep(100)
                compose.waitForIdle()
            }
        }
        val chooser = shadow.nextStartedActivity
        assertEquals(Intent.ACTION_CHOOSER, chooser.action)
        val send = IntentCompat.getParcelableExtra(chooser, Intent.EXTRA_INTENT, Intent::class.java)!!
        assertEquals(Intent.ACTION_SEND, send.action)
        assertEquals("application/json", send.type)
        assertTrue(send.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        val uri = IntentCompat.getParcelableExtra(send, Intent.EXTRA_STREAM, Uri::class.java)!!
        assertEquals("content", uri.scheme)
        assertTrue(uri.authority!!.endsWith(".fileprovider"))

        // Le fichier transmis est un entraînement valide, sans les charges.
        val file = File(File(compose.activity.cacheDir, "shared"), "NoulezBody-Force.json")
        val parsed = shareManager.parse(file.readText()) as ProgramParseResult.Valid
        assertEquals("Force", parsed.file.program.name)
        assertEquals(false, parsed.file.includesWeights)
        assertEquals(5, parsed.file.program.sessions.single().exercises.single().sets.single().targetReps)
    }

    @Test
    fun receivedFileIsPreviewedThenImportedAndOpened() {
        val shared = ProgramShareFile(
            appVersion = "1.1.0", exportedAt = "2026-12-12T14:00:00",
            exercises = listOf(
                SharedExercise("Squat", MuscleGroup.QUADRICEPS, Equipment.BARBELL),
                SharedExercise("Fentes sautées", MuscleGroup.QUADRICEPS, Equipment.BODYWEIGHT, isBodyweight = true),
            ),
            program = SharedProgram(
                name = "Jambes de Julie",
                sessions = listOf(
                    SharedSession(
                        "Séance jambes",
                        exercises = listOf(
                            SharedSessionExercise("Squat", sets = listOf(SharedSet(targetWeightKg = 60.0, targetReps = 8))),
                            SharedSessionExercise("Fentes sautées", sets = listOf(SharedSet(targetReps = 12), SharedSet(targetReps = 12))),
                        ),
                    ),
                ),
            ),
        )
        val file = File(compose.activity.cacheDir, "recu.json").apply { writeText(shareManager.encode(shared)) }
        incomingShare.offer(Uri.fromFile(file))

        waitText(str(R.string.program_import_title))
        screenshot("11-import")
        dialogNode("Jambes de Julie").assertExists()
        // « Squat » fait partie des exercices fournis : réutilisé ; l'autre est créé.
        dialogNode(str(R.string.program_import_reused, "Squat")).assertExists()
        dialogNode(str(R.string.program_import_new, "Fentes sautées")).assertExists()
        dialogNode(str(R.string.program_import_confirm)).performClick()

        // L'entraînement importé s'ouvre directement.
        waitText("Séance jambes")
        val programs = runBlocking { db.programDao().getPrograms() }
        assertEquals(listOf("Jambes de Julie"), programs.map { it.name })
        val exercises = runBlocking { db.programDao().getSessionExercises(db.programDao().getSessions(programs.single().id).single().id) }
        assertEquals(listOf("Squat", "Fentes sautées"), exercises.sortedBy { it.sessionExercise.position }.map { it.exercise.name })
        assertEquals(null, incomingShare.uri.value)
    }
}
