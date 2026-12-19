package be.noulez.body.data.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import be.noulez.body.data.backup.LocalDateSerializer
import be.noulez.body.domain.model.Equipment
import be.noulez.body.domain.model.MeasureType
import be.noulez.body.domain.model.MuscleGroup
import be.noulez.body.domain.model.Sex
import be.noulez.body.domain.model.WorkoutStatus
import kotlinx.serialization.Serializable
import java.time.LocalDate

// ---------------------------------------------------------------------------------------------
// Registre des exercices
// ---------------------------------------------------------------------------------------------

/** Exercice défini une seule fois et réutilisable. Nom unique, insensible à la casse. */
@Serializable
@Entity(tableName = "exercises", indices = [Index(value = ["name"], unique = true)])
data class ExerciseEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(collate = ColumnInfo.NOCASE) val name: String,
    val muscleGroup: MuscleGroup,
    val equipment: Equipment,
    val measureType: MeasureType = MeasureType.REPS,
    val weightIncrementKg: Double = 2.5,
    val isBodyweight: Boolean = false,
    /** Charge maximale que l'utilisateur s'autorise (optionnelle). */
    val maxWeightKg: Double? = null,
    val notes: String = "",
    val archived: Boolean = false,
    val createdAt: Long = 0,
    /** Fiche d'exercice associée (identifiant dans `assets/guides/exercices.json`), 1.3.0+. */
    val guideId: String? = null,
)

// ---------------------------------------------------------------------------------------------
// Planification : Entraînement > Séance > Exercice de séance > Série
// ---------------------------------------------------------------------------------------------

@Serializable
@Entity(tableName = "programs", indices = [Index("position")])
data class ProgramEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val description: String = "",
    val createdAt: Long = 0,
    val archived: Boolean = false,
    val position: Int = 0,
)

@Serializable
@Entity(
    tableName = "training_sessions",
    foreignKeys = [
        ForeignKey(
            entity = ProgramEntity::class, parentColumns = ["id"], childColumns = ["programId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("programId")],
)
data class SessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val programId: Long,
    val name: String,
    val position: Int = 0,
    val notes: String = "",
)

@Serializable
@Entity(
    tableName = "session_exercises",
    foreignKeys = [
        ForeignKey(
            entity = SessionEntity::class, parentColumns = ["id"], childColumns = ["sessionId"],
            onDelete = ForeignKey.CASCADE,
        ),
        // Supprimer un exercice du registre (sans historique) le retire des séances planifiées.
        ForeignKey(
            entity = ExerciseEntity::class, parentColumns = ["id"], childColumns = ["exerciseId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("sessionId"), Index("exerciseId")],
)
data class SessionExerciseEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionId: Long,
    val exerciseId: Long,
    val position: Int = 0,
    val restAfterExerciseSec: Int = 60,
    val repRangeMin: Int = 8,
    val repRangeMax: Int = 12,
    val durationRangeMinSec: Int = 30,
    val durationRangeMaxSec: Int = 60,
    val notes: String = "",
    /** Dernière modification des cibles planifiées (le plan prime s'il est plus récent que l'historique). */
    val planUpdatedAt: Long = 0,
)

@Serializable
@Entity(
    tableName = "planned_sets",
    foreignKeys = [
        ForeignKey(
            entity = SessionExerciseEntity::class, parentColumns = ["id"], childColumns = ["sessionExerciseId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("sessionExerciseId")],
)
data class PlannedSetEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionExerciseId: Long,
    val position: Int = 0,
    val targetWeightKg: Double? = null,
    val targetReps: Int? = null,
    val targetDurationSec: Int? = null,
    val restAfterSetSec: Int = 60,
    val isWarmup: Boolean = false,
)

// ---------------------------------------------------------------------------------------------
// Réalisation (historique) — les « snapshots » garantissent un historique exact.
// ---------------------------------------------------------------------------------------------

@Serializable
@Entity(
    tableName = "workout_logs",
    foreignKeys = [
        ForeignKey(
            entity = ProgramEntity::class, parentColumns = ["id"], childColumns = ["programId"],
            onDelete = ForeignKey.SET_NULL,
        ),
        ForeignKey(
            entity = SessionEntity::class, parentColumns = ["id"], childColumns = ["sessionId"],
            onDelete = ForeignKey.SET_NULL,
        ),
    ],
    indices = [Index("programId"), Index("sessionId"), Index("startedAt"), Index("status")],
)
data class WorkoutLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val programId: Long?,
    val sessionId: Long?,
    val programNameSnapshot: String,
    val sessionNameSnapshot: String,
    val startedAt: Long,
    val endedAt: Long? = null,
    val status: WorkoutStatus = WorkoutStatus.IN_PROGRESS,
    val notes: String = "",
    /** Début de la pause en cours (horloge murale), null si la séance n'est pas en pause. (v2) */
    val pausedAt: Long? = null,
    /** Cumul des pauses terminées, exclu de la durée de la séance. (v2) */
    @ColumnInfo(defaultValue = "0") val pausedTotalMs: Long = 0,
    /** Exercice affiché en dernier : la séance rouvre sur cet exercice. (v2) */
    val currentExerciseLogId: Long? = null,
) {
    /** Séance en pause ? */
    val isPaused: Boolean get() = pausedAt != null

    /**
     * Séance non rattachée à un entraînement : séance libre (1.6.0), ou séance dont l'entraînement
     * a été supprimé depuis (liens remis à null par la base).
     */
    val isFree: Boolean get() = programId == null && sessionId == null

    /** Durée d'entraînement effective (pauses exclues). */
    fun activeDurationMs(now: Long = System.currentTimeMillis()): Long {
        val end = endedAt ?: now
        val runningPause = pausedAt?.let { (end - it).coerceAtLeast(0) } ?: 0
        return (end - startedAt - pausedTotalMs - runningPause).coerceAtLeast(0)
    }
}

@Serializable
@Entity(
    tableName = "exercise_logs",
    foreignKeys = [
        ForeignKey(
            entity = WorkoutLogEntity::class, parentColumns = ["id"], childColumns = ["workoutLogId"],
            onDelete = ForeignKey.CASCADE,
        ),
        // RESTRICT : impossible de supprimer un exercice présent dans l'historique (archivage).
        ForeignKey(
            entity = ExerciseEntity::class, parentColumns = ["id"], childColumns = ["exerciseId"],
            onDelete = ForeignKey.RESTRICT,
        ),
    ],
    indices = [Index("workoutLogId"), Index("exerciseId")],
)
data class ExerciseLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val workoutLogId: Long,
    val exerciseId: Long,
    val exerciseNameSnapshot: String,
    val measureTypeSnapshot: MeasureType = MeasureType.REPS,
    val position: Int = 0,
    val skipped: Boolean = false,
    val notes: String = "",
    /** Exercice de séance d'origine (informatif, pas de clé étrangère : le plan peut disparaître). */
    val sessionExerciseId: Long? = null,
    val restAfterExerciseSec: Int = 60,
    val repRangeMin: Int = 8,
    val repRangeMax: Int = 12,
    val durationRangeMinSec: Int = 30,
    val durationRangeMaxSec: Int = 60,
    /** Justification de la suggestion de progression (code + paramètres). */
    val suggestionCode: String? = null,
    val suggestionSetNumber: Int? = null,
    val suggestionValue: Double? = null,
)

@Serializable
@Entity(
    tableName = "set_logs",
    foreignKeys = [
        ForeignKey(
            entity = ExerciseLogEntity::class, parentColumns = ["id"], childColumns = ["exerciseLogId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("exerciseLogId"), Index("completedAt")],
)
data class SetLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val exerciseLogId: Long,
    val position: Int = 0,
    val targetWeightKg: Double? = null,
    val targetReps: Int? = null,
    val targetDurationSec: Int? = null,
    val actualWeightKg: Double? = null,
    val actualReps: Int? = null,
    val actualDurationSec: Int? = null,
    /** Repos prévu après la série (snapshot). */
    val restAfterSetSec: Int = 60,
    /** Repos réellement observé, mesuré par le minuteur. */
    val restTakenSec: Int? = null,
    val completed: Boolean = false,
    val isWarmup: Boolean = false,
    val rpe: Int? = null,
    val completedAt: Long? = null,
    /** Valeurs proposées par le moteur de progression. */
    val suggestedWeightKg: Double? = null,
    val suggestedReps: Int? = null,
    val suggestedDurationSec: Int? = null,
    val suggestedRestSec: Int? = null,
    /** Vrai si la suggestion modifie cette série (badge « ↑ proposé »). */
    val isProgressed: Boolean = false,
    /**
     * Repos adapté pendant la séance (prime sur [restAfterSetSec]). Distinct du repos prévu pour que
     * l'adaptation ponctuelle ne soit pas reprise par le moteur de progression. (v2)
     */
    val restOverrideSec: Int? = null,
) {
    /** Repos à appliquer après cette série. */
    val effectiveRestSec: Int get() = restOverrideSec ?: restAfterSetSec
}

// ---------------------------------------------------------------------------------------------
// Suivi corporel
// ---------------------------------------------------------------------------------------------

@Serializable
@Entity(tableName = "user_profile")
data class UserProfileEntity(
    @PrimaryKey val id: Int = SINGLE_ID,
    @Serializable(with = LocalDateSerializer::class) val birthDate: LocalDate? = null,
    val sex: Sex? = null,
    val heightCm: Double? = null,
) {
    companion object {
        const val SINGLE_ID = 1
    }
}

/** Une mesure de poids par jour maximum (index unique sur la date). */
@Serializable
@Entity(tableName = "body_weights", indices = [Index(value = ["date"], unique = true)])
data class BodyWeightEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @Serializable(with = LocalDateSerializer::class) val date: LocalDate,
    val weightKg: Double,
    val note: String = "",
)
