package be.noulez.body.data

import be.noulez.body.data.db.NoulezDatabase
import be.noulez.body.data.db.entity.ExerciseEntity
import be.noulez.body.data.db.entity.PlannedSetEntity
import be.noulez.body.data.db.entity.ProgramEntity
import be.noulez.body.data.db.entity.SessionEntity
import be.noulez.body.data.db.entity.SessionExerciseEntity
import be.noulez.body.data.db.entity.SetLogEntity
import be.noulez.body.data.repository.WorkoutRepository
import be.noulez.body.domain.model.Equipment
import be.noulez.body.domain.model.MuscleGroup
import be.noulez.body.domain.model.WorkoutStatus
import be.noulez.body.domain.usecase.StartWorkoutResult
import be.noulez.body.domain.usecase.StartWorkoutUseCase
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Vérification demandée (20/12/2026) : les progressions proposées ne portent pas que sur la
 * première série après l'échauffement. Parcours réel : base de données → démarrage de séance →
 * séries réalisées à la cible → séance terminée → séance suivante.
 */
@RunWith(RobolectricTestRunner::class)
class ProgressionAcrossSetsTest {
    private lateinit var db: NoulezDatabase
    private lateinit var repo: WorkoutRepository

    @Before fun setUp() {
        db = TestDb.create()
        repo = WorkoutRepository(db, db.workoutDao())
    }

    @After fun tearDown() = db.close()

    /** Curl : 2 échauffements (20 kg × 20, 30 kg × 15) + 4 séries de 40 kg × 10, fourchette 8–12. */
    private suspend fun plan(): Long {
        val ex = db.exerciseDao().insert(ExerciseEntity(name = "Curl", muscleGroup = MuscleGroup.BICEPS, equipment = Equipment.BARBELL))
        val p = db.programDao()
        val sid = p.insertSession(SessionEntity(programId = p.insertProgram(ProgramEntity(name = "Dos - Biceps")), name = "A"))
        val se = p.insertSessionExercise(SessionExerciseEntity(sessionId = sid, exerciseId = ex, repRangeMin = 8, repRangeMax = 12))
        p.insertPlannedSets(
            listOf(PlannedSetEntity(sessionExerciseId = se, position = 0, targetWeightKg = 20.0, targetReps = 20, isWarmup = true)) +
                PlannedSetEntity(sessionExerciseId = se, position = 1, targetWeightKg = 30.0, targetReps = 15, isWarmup = true) +
                (2..5).map { PlannedSetEntity(sessionExerciseId = se, position = it, targetWeightKg = 40.0, targetReps = 10) },
        )
        return sid
    }

    /** Démarre la séance, valide chaque série à sa cible, termine ; renvoie les séries du jour. */
    private suspend fun session(sessionId: Long, day: Long): List<SetLogEntity> {
        val start = day * 86_400_000L
        val id = (StartWorkoutUseCase(db, db.programDao(), db.workoutDao(), TestDb.settings())(sessionId, start) as StartWorkoutResult.Started).workoutId
        val sets = repo.getWorkout(id)!!.sortedExercises.single().sortedSets
        repo.updateSets(sets.map { it.copy(completed = true, actualWeightKg = it.targetWeightKg, actualReps = it.targetReps, completedAt = start) })
        repo.finish(id, WorkoutStatus.COMPLETED, start + 3_600_000)
        return sets
    }

    private fun List<SetLogEntity>.working() = filter { !it.isWarmup }

    @Test fun `les progressions parcourent toutes les series puis la charge monte sur toutes`() = runTest {
        val sid = plan()
        session(sid, 1) // séance de référence : 4 × 40 kg × 10
        val progressed = mutableSetOf<Int>()
        var loadSession: List<SetLogEntity>? = null
        for (day in 2L..30L) {
            val sets = session(sid, day)
            val w = sets.working()
            // Échauffements jamais modifiés.
            assertEquals(listOf(20.0 to 20, 30.0 to 15), sets.filter { it.isWarmup }.map { it.targetWeightKg to it.targetReps })
            w.forEachIndexed { i, s -> if (s.isProgressed) progressed += i + 1 }
            if (w.any { it.targetWeightKg != 40.0 }) { loadSession = w; break }
        }
        // +1 répétition proposée tour à tour sur les séries 1, 2, 3 et 4 (pas seulement la première).
        assertEquals(setOf(1, 2, 3, 4), progressed)
        // Toutes les séries à 12 → charge +2,5 kg sur les 4 séries de travail ; répétitions à effort
        // équivalent (1.6.4) : 40 × 12 → 42,5 × 9.
        val load = loadSession!!
        assertEquals(List(4) { 42.5 }, load.map { it.targetWeightKg })
        assertEquals(List(4) { 9 }, load.map { it.targetReps })
        assertTrue(load.all { it.isProgressed })
    }
}
