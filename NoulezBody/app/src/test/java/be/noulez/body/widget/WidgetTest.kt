package be.noulez.body.widget

import android.content.Context
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.glance.appwidget.testing.unit.hasStartActivityClickAction
import androidx.glance.appwidget.testing.unit.runGlanceAppWidgetUnitTest
import androidx.glance.testing.unit.hasContentDescription
import androidx.glance.testing.unit.hasText
import androidx.glance.testing.unit.hasTextEqualTo
import androidx.test.core.app.ApplicationProvider
import be.noulez.body.R
import be.noulez.body.data.TestDb
import be.noulez.body.data.db.NoulezDatabase
import be.noulez.body.data.db.entity.BodyWeightEntity
import be.noulez.body.data.db.entity.ExerciseEntity
import be.noulez.body.data.db.entity.ProgramEntity
import be.noulez.body.data.db.entity.SessionEntity
import be.noulez.body.data.db.entity.SessionExerciseEntity
import be.noulez.body.data.db.entity.WorkoutLogEntity
import be.noulez.body.data.repository.BodyRepository
import be.noulez.body.data.repository.ProgramRepository
import be.noulez.body.data.repository.WorkoutRepository
import be.noulez.body.domain.model.Equipment
import be.noulez.body.domain.model.MuscleGroup
import be.noulez.body.domain.model.WorkoutStatus
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate
import java.time.ZoneId

/** Widgets d'écran d'accueil (1.6.0) : données, contenu affiché et actions au toucher. */
@RunWith(RobolectricTestRunner::class)
class WidgetTest {
    private lateinit var db: NoulezDatabase
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Before fun setUp() { db = TestDb.create() }
    @After fun tearDown() = db.close()

    private fun loader() = WidgetDataLoader(
        ProgramRepository(db, db.programDao(), db.workoutDao()), WorkoutRepository(db, db.workoutDao()),
        BodyRepository(db.bodyDao()), TestDb.settings(),
    )

    private fun millis(date: LocalDate) = date.atTime(18, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    @Test fun `donnees du widget entrainement et statistiques`() = runTest {
        val loader = loader()
        // Sans entraînement : rien à afficher, la séance libre reste possible.
        assertNull(loader.training().programName)

        val ex = db.exerciseDao().insert(ExerciseEntity(name = "Squat", muscleGroup = MuscleGroup.QUADRICEPS, equipment = Equipment.BARBELL))
        val pid = db.programDao().insertProgram(ProgramEntity(name = "Force"))
        val a = db.programDao().insertSession(SessionEntity(programId = pid, name = "Séance A", position = 0))
        val b = db.programDao().insertSession(SessionEntity(programId = pid, name = "Séance B", position = 1))
        db.programDao().insertSessionExercise(SessionExerciseEntity(sessionId = a, exerciseId = ex))
        val today = LocalDate.of(2026, 12, 19)
        db.workoutDao().insertWorkout(
            WorkoutLogEntity(
                programId = pid, sessionId = a, programNameSnapshot = "Force", sessionNameSnapshot = "Séance A",
                startedAt = millis(today.minusDays(1)), endedAt = millis(today.minusDays(1)) + 3_600_000, status = WorkoutStatus.COMPLETED,
            ),
        )
        db.workoutDao().insertWorkout(
            WorkoutLogEntity(
                programId = null, sessionId = null, programNameSnapshot = "", sessionNameSnapshot = "Séance libre",
                startedAt = millis(today.minusDays(30)), endedAt = millis(today.minusDays(30)) + 3_600_000, status = WorkoutStatus.COMPLETED,
            ),
        )
        db.bodyDao().insertWeight(BodyWeightEntity(date = today.minusDays(2), weightKg = 78.4))
        db.bodyDao().insertWeight(BodyWeightEntity(date = today.minusDays(9), weightKg = 79.0))

        val t = loader.training()
        assertEquals("Force", t.programName)
        assertEquals(listOf(WidgetSession(a, "Séance A", 1, false), WidgetSession(b, "Séance B", 0, true)), t.sessions)
        assertNull(t.inProgressId)

        val s = loader.statsFlow { today }.first()
        assertEquals(1, s.monthCount) // la séance libre du 19/11 est le mois précédent
        assertEquals(2, s.totalCount)
        assertEquals("Séance A", s.lastWorkoutName)
        assertEquals(today.minusDays(1), s.lastWorkoutDate)
        assertEquals(78.4, s.lastWeightKg!!, 0.0)
    }

    @Test fun `widget entrainement seances cliquables et seance libre`() = runGlanceAppWidgetUnitTest {
        setAppWidgetSize(DpSize(250.dp, 250.dp))
        setContext(context)
        val data = TrainingWidgetData(
            programName = "Force",
            sessions = listOf(WidgetSession(11, "Séance A", 3, false), WidgetSession(12, "Séance B", 1, true)),
        )
        provideComposable { TrainingWidgetContent(data) }
        onNode(hasText("Force")).assertExists()
        onNode(hasText("Séance A")).assertExists()
        onNode(hasText(context.getString(R.string.widget_suggested, "1 exercice"))).assertExists()
        onNode(hasContentDescription(context.getString(R.string.widget_start_session, "Séance B")))
            .assert(hasStartActivityClickAction(WidgetIntents.startSession(context, 12)))
        onNode(hasTextEqualTo(context.getString(R.string.home_free_workout)))
            .assert(hasStartActivityClickAction(WidgetIntents.startFree(context)))
    }

    @Test fun `widget entrainement sans entrainement et seance en cours`() = runGlanceAppWidgetUnitTest {
        setContext(context)
        provideComposable { TrainingWidgetContent(TrainingWidgetData(inProgressId = 5, inProgressName = "Séance libre")) }
        onNode(hasText(context.getString(R.string.widget_no_program))).assertExists()
        onNode(hasText(context.getString(R.string.widget_resume, "Séance libre")))
            .assert(hasStartActivityClickAction(WidgetIntents.openWorkout(context, 5)))
        onNode(hasTextEqualTo(context.getString(R.string.home_free_workout)))
            .assert(hasStartActivityClickAction(WidgetIntents.startFree(context)))
    }

    @Test fun `widget statistiques`() = runGlanceAppWidgetUnitTest {
        setContext(context)
        val data = StatsWidgetData(
            monthCount = 6, weekStreak = 3, totalCount = 42, lastWorkoutName = "Séance A",
            lastWorkoutDate = LocalDate.of(2026, 12, 18), lastWeightKg = 78.4,
        )
        provideComposable { StatsWidgetContent(data) }
        onNode(hasText("6")).assertExists()
        onNode(hasText("42")).assertExists()
        onNode(hasText("78,4 kg")).assertExists()
        onNode(hasText(context.getString(R.string.widget_last_workout, "Séance A", "18/12"))).assertExists()
        onNode(hasText(context.getString(R.string.stats_title))).assertExists()
        // Un appui n'importe où sur le widget ouvre l'onglet Statistiques.
        onNode(hasStartActivityClickAction(WidgetIntents.openStats(context))).assertExists()
    }

    /** Rendu des widgets en image (contrôle visuel, documentation). */
    @OptIn(androidx.glance.appwidget.ExperimentalGlanceRemoteViewsApi::class)
    @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    @Test fun `rendu des widgets`() = runTest {
        val training = TrainingWidgetData(
            programName = "Force 3 jours",
            sessions = listOf(
                WidgetSession(1, "Séance A — Jambes", 5, false),
                WidgetSession(2, "Séance B — Dos", 4, true),
                WidgetSession(3, "Séance C — Pectoraux", 5, false),
            ),
        )
        val stats = StatsWidgetData(6, 3, 42, "Séance A — Jambes", LocalDate.of(2026, 12, 18), 78.4)
        render("36-widget-entrainement", DpSize(260.dp, 300.dp)) { TrainingWidgetContent(training) }
        // La liste défilante (collection Android) n'est pas remplie hors appareil : ses lignes
        // sont rendues à part pour le contrôle visuel.
        render("36b-widget-seances", DpSize(236.dp, 170.dp)) {
            androidx.glance.layout.Column { training.sessions.forEach { SessionRow(it) } }
        }
        render("37-widget-statistiques", DpSize(260.dp, 200.dp)) { StatsWidgetContent(stats) }
    }

    @OptIn(androidx.glance.appwidget.ExperimentalGlanceRemoteViewsApi::class)
    private suspend fun render(name: String, size: DpSize, content: @androidx.compose.runtime.Composable () -> Unit) {
        val result = androidx.glance.appwidget.GlanceRemoteViews().compose(context, size) {
            androidx.glance.GlanceTheme { content() }
        }
        val density = context.resources.displayMetrics.density
        val w = (size.width.value * density).toInt()
        val h = (size.height.value * density).toInt()
        val parent = android.widget.FrameLayout(context)
        val view = result.remoteViews.apply(context, parent)
        parent.addView(view, android.widget.FrameLayout.LayoutParams(w, h))
        parent.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(w, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(h, android.view.View.MeasureSpec.EXACTLY),
        )
        parent.layout(0, 0, w, h)
        // Listes (séances) : l'adaptateur crée ses lignes lors d'une passe de mise en page ultérieure.
        org.robolectric.shadows.ShadowLooper.idleMainLooper()
        repeat(2) {
            parent.measure(
                android.view.View.MeasureSpec.makeMeasureSpec(w, android.view.View.MeasureSpec.EXACTLY),
                android.view.View.MeasureSpec.makeMeasureSpec(h, android.view.View.MeasureSpec.EXACTLY),
            )
            parent.layout(0, 0, w, h)
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
        }
        val bmp = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bmp)
        canvas.drawColor(android.graphics.Color.rgb(90, 110, 140)) // fond d'écran d'accueil
        parent.draw(canvas)
        val dir = java.io.File("build/screenshots").apply { mkdirs() }
        java.io.File(dir, "$name.png").outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }
}
