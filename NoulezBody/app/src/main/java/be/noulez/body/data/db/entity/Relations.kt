package be.noulez.body.data.db.entity

import androidx.room.Embedded
import androidx.room.Relation

data class ProgramSummary(
    @Embedded val program: ProgramEntity,
    val sessionCount: Int,
)

data class SessionSummary(
    @Embedded val session: SessionEntity,
    val exerciseCount: Int,
)

data class SessionExerciseWithDetails(
    @Embedded val sessionExercise: SessionExerciseEntity,
    @Relation(parentColumn = "exerciseId", entityColumn = "id")
    val exercise: ExerciseEntity,
    @Relation(parentColumn = "id", entityColumn = "sessionExerciseId")
    val sets: List<PlannedSetEntity>,
) {
    val sortedSets: List<PlannedSetEntity> get() = sets.sortedBy { it.position }
}

data class ExerciseLogWithSets(
    @Embedded val exerciseLog: ExerciseLogEntity,
    @Relation(parentColumn = "id", entityColumn = "exerciseLogId")
    val sets: List<SetLogEntity>,
) {
    val sortedSets: List<SetLogEntity> get() = sets.sortedBy { it.position }
}

data class WorkoutWithExercises(
    @Embedded val workout: WorkoutLogEntity,
    @Relation(entity = ExerciseLogEntity::class, parentColumn = "id", entityColumn = "workoutLogId")
    val exercises: List<ExerciseLogWithSets>,
) {
    val sortedExercises: List<ExerciseLogWithSets> get() = exercises.sortedBy { it.exerciseLog.position }
}

/** Ligne de la liste d'historique : séance + agrégats. */
data class WorkoutSummaryRow(
    @Embedded val workout: WorkoutLogEntity,
    val volume: Double,
    val setCount: Int,
)

/** Réalisation d'un exercice lors d'une séance terminée (avec date et séance d'origine). */
data class ExercisePerformanceRow(
    @Embedded val exerciseLog: ExerciseLogEntity,
    val workoutStartedAt: Long,
    val workoutSessionId: Long?,
    val workoutSessionName: String,
    @Relation(parentColumn = "id", entityColumn = "exerciseLogId")
    val sets: List<SetLogEntity>,
) {
    val sortedSets: List<SetLogEntity> get() = sets.sortedBy { it.position }
}
