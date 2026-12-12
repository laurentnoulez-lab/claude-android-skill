package be.noulez.body.data

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.io.File
import java.util.UUID

object TestDb {
    fun create(): NoulezDatabase = Room.inMemoryDatabaseBuilder(
        ApplicationProvider.getApplicationContext<Context>(), NoulezDatabase::class.java,
    ).allowMainThreadQueries().build()

    fun settings(): SettingsRepository {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val file = File(context.filesDir, "test-${UUID.randomUUID()}.preferences_pb")
        return SettingsRepository(
            PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + SupervisorJob())) { file },
        )
    }
}

/** Petit jeu de données complet : 1 exercice, 1 programme / séance / série, 1 séance réalisée. */
data class Fixture(val exerciseId: Long, val programId: Long, val sessionId: Long, val seId: Long, val workoutId: Long)

suspend fun NoulezDatabase.seedFixture(): Fixture {
    val exId = exerciseDao().insert(ExerciseEntity(name = "Squat", muscleGroup = MuscleGroup.QUADRICEPS, equipment = Equipment.BARBELL))
    val pId = programDao().insertProgram(ProgramEntity(name = "Force", createdAt = 1))
    val sId = programDao().insertSession(SessionEntity(programId = pId, name = "Séance A"))
    val seId = programDao().insertSessionExercise(SessionExerciseEntity(sessionId = sId, exerciseId = exId))
    programDao().insertPlannedSet(PlannedSetEntity(sessionExerciseId = seId, targetWeightKg = 100.0, targetReps = 5))
    val wId = workoutDao().insertWorkout(
        WorkoutLogEntity(
            programId = pId, sessionId = sId, programNameSnapshot = "Force", sessionNameSnapshot = "Séance A",
            startedAt = 1_000, endedAt = 4_000, status = WorkoutStatus.COMPLETED,
        ),
    )
    val elId = workoutDao().insertExerciseLog(ExerciseLogEntity(workoutLogId = wId, exerciseId = exId, exerciseNameSnapshot = "Squat"))
    workoutDao().insertSetLog(
        SetLogEntity(
            exerciseLogId = elId, targetWeightKg = 100.0, targetReps = 5, actualWeightKg = 100.0, actualReps = 5,
            completed = true, completedAt = 2_000, restTakenSec = 90,
        ),
    )
    return Fixture(exId, pId, sId, seId, wId)
}
