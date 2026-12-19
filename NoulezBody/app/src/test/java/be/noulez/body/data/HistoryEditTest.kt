package be.noulez.body.data

import be.noulez.body.data.db.NoulezDatabase
import be.noulez.body.data.db.entity.ExerciseEntity
import be.noulez.body.data.repository.WorkoutRepository
import be.noulez.body.domain.model.Equipment
import be.noulez.body.domain.model.MuscleGroup
import be.noulez.body.domain.usecase.AddExerciseToWorkoutUseCase
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Correction d'une séance de l'historique (1.6.0) : séries, exercices, nom, date, durée, suppression. */
@RunWith(RobolectricTestRunner::class)
class HistoryEditTest {
    private lateinit var db: NoulezDatabase
    private lateinit var repo: WorkoutRepository

    @Before fun setUp() {
        db = TestDb.create()
        repo = WorkoutRepository(db, db.workoutDao())
    }

    @After fun tearDown() = db.close()

    @Test fun `serie oubliee ajoutee comme realisee puis corrigee`() = runTest {
        val f = db.seedFixture()
        val log = repo.getWorkout(f.workoutId)!!.exercises.single()
        val newId = repo.addHistorySet(log.exerciseLog.id)!!
        val added = db.workoutDao().getSetLog(newId)!!
        assertTrue(added.completed)
        assertEquals(100.0, added.actualWeightKg!!, 0.0)
        assertEquals(5, added.actualReps)
        assertEquals(1, added.position)
        repo.updateSet(added.copy(actualReps = 4))
        assertEquals(listOf(5, 4), repo.getWorkout(f.workoutId)!!.exercises.single().sortedSets.map { it.actualReps })
    }

    @Test fun `exercice oublie ajoute puis exercice retire`() = runTest {
        val f = db.seedFixture()
        val bench = db.exerciseDao().insert(ExerciseEntity(name = "Développé", muscleGroup = MuscleGroup.CHEST, equipment = Equipment.BARBELL))
        val adder = AddExerciseToWorkoutUseCase(db, db.exerciseDao(), db.workoutDao(), TestDb.settings())
        // Séance terminée : refusé hors historique, accepté depuis l'historique.
        assertNull(adder(f.workoutId, bench))
        val logId = adder(f.workoutId, bench, forHistory = true)
        assertNotNull(logId)
        val w = repo.getWorkout(f.workoutId)!!
        assertEquals(listOf("Squat", "Développé"), w.sortedExercises.map { it.exerciseLog.exerciseNameSnapshot })
        assertTrue(w.sortedExercises.last().sets.single().completed)
        // Retrait du premier exercice : séries supprimées, rangs recalculés.
        val squat = w.sortedExercises.first()
        assertTrue(repo.deleteExerciseFromWorkout(squat.exerciseLog.id))
        val after = repo.getWorkout(f.workoutId)!!
        assertEquals(listOf("Développé"), after.sortedExercises.map { it.exerciseLog.exerciseNameSnapshot })
        assertEquals(0, after.sortedExercises.single().exerciseLog.position)
        assertNull(db.workoutDao().getSetLog(squat.sets.single().id))
        // Le registre et le programme ne sont pas touchés.
        assertNotNull(db.exerciseDao().getById(f.exerciseId))
        assertEquals(1, db.programDao().getSessionExercises(f.sessionId).size)
    }

    @Test fun `nom date heure et duree corriges`() = runTest {
        val f = db.seedFixture()
        val newStart = 10_000_000L
        assertFalse(repo.updateWorkoutInfo(f.workoutId, "  ", newStart, 3_600_000)) // nom vide refusé
        assertTrue(repo.updateWorkoutInfo(f.workoutId, " Jambes ", newStart, 75 * 60_000L))
        val w = repo.getWorkout(f.workoutId)!!
        assertEquals("Jambes", w.workout.sessionNameSnapshot)
        assertEquals(newStart, w.workout.startedAt)
        assertEquals(75 * 60_000L, w.workout.activeDurationMs())
        // Heure de réalisation des séries décalée avec la séance.
        assertEquals(2_000L + (newStart - 1_000L), w.exercises.single().sets.single().completedAt)
    }

    @Test fun `suppression d une seance de l historique`() = runTest {
        val f = db.seedFixture()
        val setId = repo.getWorkout(f.workoutId)!!.exercises.single().sets.single().id
        repo.deleteWorkout(f.workoutId)
        assertNull(repo.getWorkout(f.workoutId))
        assertNull(db.workoutDao().getSetLog(setId))
        assertNotNull(db.programDao().getSession(f.sessionId)) // l'entraînement reste
    }
}
