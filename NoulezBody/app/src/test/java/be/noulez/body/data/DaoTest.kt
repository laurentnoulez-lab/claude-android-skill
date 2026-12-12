package be.noulez.body.data

import android.database.sqlite.SQLiteConstraintException
import be.noulez.body.data.db.NoulezDatabase
import be.noulez.body.data.db.SeedData
import be.noulez.body.data.db.entity.BodyWeightEntity
import be.noulez.body.data.db.entity.ExerciseEntity
import be.noulez.body.data.repository.BodyRepository
import be.noulez.body.data.repository.ExerciseRepository
import be.noulez.body.data.repository.ProgramRepository
import be.noulez.body.data.repository.SaveExerciseResult
import be.noulez.body.data.repository.SaveWeightResult
import be.noulez.body.domain.model.Equipment
import be.noulez.body.domain.model.MuscleGroup
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
class DaoTest {
    private lateinit var db: NoulezDatabase

    @Before fun setUp() { db = TestDb.create() }
    @After fun tearDown() = db.close()

    @Test fun `nom d exercice unique insensible a la casse`() = runTest {
        val repo = ExerciseRepository(db, db.exerciseDao(), db.programDao())
        assertTrue(repo.save(ExerciseEntity(name = "Squat", muscleGroup = MuscleGroup.QUADRICEPS, equipment = Equipment.BARBELL)) is SaveExerciseResult.Saved)
        assertEquals(SaveExerciseResult.DuplicateName, repo.save(ExerciseEntity(name = "  SQUAT ", muscleGroup = MuscleGroup.QUADRICEPS, equipment = Equipment.BARBELL)))
        var thrown = false
        try {
            db.exerciseDao().insert(ExerciseEntity(name = "squat", muscleGroup = MuscleGroup.QUADRICEPS, equipment = Equipment.BARBELL))
        } catch (_: SQLiteConstraintException) { thrown = true }
        assertTrue("L'index unique NOCASE doit refuser le doublon", thrown)
    }

    @Test fun `exercice avec historique non supprimable`() = runTest {
        val f = db.seedFixture()
        val repo = ExerciseRepository(db, db.exerciseDao(), db.programDao())
        assertNull(repo.delete(f.exerciseId))
        var thrown = false
        try { db.exerciseDao().delete(db.exerciseDao().getById(f.exerciseId)!!) } catch (_: SQLiteConstraintException) { thrown = true }
        assertTrue("La contrainte RESTRICT protège l'historique", thrown)
        repo.setArchived(f.exerciseId, true)
        assertTrue(db.exerciseDao().getById(f.exerciseId)!!.archived)
    }

    @Test fun `suppression d exercice sans historique puis annulation`() = runTest {
        val repo = ExerciseRepository(db, db.exerciseDao(), db.programDao())
        val programs = ProgramRepository(db, db.programDao(), db.workoutDao())
        val ex = (repo.save(ExerciseEntity(name = "Curl", muscleGroup = MuscleGroup.BICEPS, equipment = Equipment.DUMBBELL)) as SaveExerciseResult.Saved).id
        val p = programs.createProgram("P", "")
        val s = programs.createSession(p, "S")
        programs.addExercisesToSession(s, listOf(ex to be.noulez.body.domain.model.MeasureType.REPS), 60, 60)
        val deleted = repo.delete(ex)!!
        assertEquals(0, programs.getSessionExercises(s).size)
        repo.restore(deleted)
        val restored = programs.getSessionExercises(s)
        assertEquals(1, restored.size)
        assertEquals(3, restored[0].sets.size)
    }

    @Test fun `historique exact apres renommage et suppression du programme`() = runTest {
        val f = db.seedFixture()
        val programs = ProgramRepository(db, db.programDao(), db.workoutDao())
        programs.updateProgram(db.programDao().getProgram(f.programId)!!.copy(name = "Renommé"))
        db.exerciseDao().update(db.exerciseDao().getById(f.exerciseId)!!.copy(name = "Back squat"))
        val snapshot = programs.deleteProgram(f.programId)!!
        val w = db.workoutDao().getWorkoutFull(f.workoutId)!!
        assertEquals("Force", w.workout.programNameSnapshot)
        assertEquals("Séance A", w.workout.sessionNameSnapshot)
        assertEquals("Squat", w.exercises.single().exerciseLog.exerciseNameSnapshot)
        assertNull(w.workout.programId) // SET_NULL
        assertEquals(1, w.exercises.single().sets.size)
        // Annulation : le programme et le lien historique sont restaurés.
        programs.restoreProgram(snapshot)
        assertEquals(f.programId, db.workoutDao().getWorkout(f.workoutId)!!.programId)
        assertEquals(f.sessionId, db.workoutDao().getWorkout(f.workoutId)!!.sessionId)
        assertEquals(1, programs.getSessionExercises(f.sessionId).single().sets.size)
    }

    @Test fun `duplication complete d un entrainement`() = runTest {
        val f = db.seedFixture()
        val programs = ProgramRepository(db, db.programDao(), db.workoutDao())
        val copy = programs.duplicateProgram(f.programId, "(copie)")!!
        assertEquals("Force (copie)", programs.getProgram(copy)!!.name)
        val sessions = programs.getSessions(copy)
        assertEquals(1, sessions.size)
        val ses = programs.getSessionExercises(sessions[0].id)
        assertEquals(100.0, ses.single().sets.single().targetWeightKg!!, 1e-9)
        assertTrue(ses.single().sessionExercise.id != f.seId)
    }

    @Test fun `reordonnancement et ajout de series identiques`() = runTest {
        val f = db.seedFixture()
        val programs = ProgramRepository(db, db.programDao(), db.workoutDao())
        programs.addIdenticalSets(f.seId, 3, db.programDao().getPlannedSets(f.seId).first().copy(targetWeightKg = 60.0, targetReps = 10))
        val sets = db.programDao().getPlannedSets(f.seId)
        assertEquals(4, sets.size)
        assertEquals(listOf(0, 1, 2, 3), sets.map { it.position })
        programs.reorderSets(f.seId, sets.map { it.id }.reversed())
        assertEquals(sets.map { it.id }.reversed(), db.programDao().getPlannedSets(f.seId).map { it.id })
        programs.applyToAllSets(f.seId, be.noulez.body.data.repository.SetField.REST, 90.0, includeWarmups = true)
        assertTrue(db.programDao().getPlannedSets(f.seId).all { it.restAfterSetSec == 90 })
        assertTrue(db.programDao().getSessionExercise(f.seId)!!.planUpdatedAt > 0)
    }

    @Test fun `cascade de suppression de seance`() = runTest {
        val f = db.seedFixture()
        db.programDao().deleteSession(db.programDao().getSession(f.sessionId)!!)
        assertNull(db.programDao().getSessionExercise(f.seId))
        assertEquals(0, db.programDao().getPlannedSets(f.seId).size)
        assertNull(db.workoutDao().getWorkout(f.workoutId)!!.sessionId)
    }

    @Test fun `une pesee par jour avec remplacement`() = runTest {
        val repo = BodyRepository(db.bodyDao())
        val d = LocalDate.of(2026, 12, 12)
        assertEquals(SaveWeightResult.Saved, repo.saveWeight(BodyWeightEntity(date = d, weightKg = 80.0)))
        val conflict = repo.saveWeight(BodyWeightEntity(date = d, weightKg = 79.5))
        assertTrue(conflict is SaveWeightResult.Conflict)
        assertEquals(SaveWeightResult.Saved, repo.saveWeight(BodyWeightEntity(date = d, weightKg = 79.5), replace = true))
        val all = db.bodyDao().observeWeights().first()
        assertEquals(1, all.size)
        assertEquals(79.5, all[0].weightKg, 1e-9)
    }

    @Test fun `historique - volume et performances`() = runTest {
        val f = db.seedFixture()
        val history = db.workoutDao().observeHistory().first()
        assertEquals(500.0, history.single().volume, 1e-9)
        assertEquals(1, history.single().setCount)
        val perf = db.workoutDao().getPerformances(f.exerciseId)
        assertEquals(f.sessionId, perf.single().workoutSessionId)
        assertNotNull(db.workoutDao().getPreviousCompletedForSession(f.sessionId, 5_000))
    }

    @Test fun `jeu initial d exercices`() {
        val names = SeedData.exercises.map { it.name.lowercase() }
        assertTrue(SeedData.exercises.size >= 30)
        assertEquals(names.size, names.toSet().size)
    }
}
