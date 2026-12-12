package be.noulez.body.data.backup

import be.noulez.body.data.db.entity.BodyWeightEntity
import be.noulez.body.data.db.entity.ExerciseEntity
import be.noulez.body.data.db.entity.ExerciseLogEntity
import be.noulez.body.data.db.entity.PlannedSetEntity
import be.noulez.body.data.db.entity.ProgramEntity
import be.noulez.body.data.db.entity.SessionEntity
import be.noulez.body.data.db.entity.SessionExerciseEntity
import be.noulez.body.data.db.entity.SetLogEntity
import be.noulez.body.data.db.entity.UserProfileEntity
import be.noulez.body.data.db.entity.WorkoutLogEntity
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import java.time.LocalDate

/** Dates au format ISO 8601 (aaaa-mm-jj) dans le fichier de sauvegarde. */
object LocalDateSerializer : KSerializer<LocalDate> {
    override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("LocalDate", PrimitiveKind.STRING)
    override fun serialize(encoder: Encoder, value: LocalDate) = encoder.encodeString(value.toString())
    override fun deserialize(decoder: Decoder): LocalDate = LocalDate.parse(decoder.decodeString())
}

/** Fichier de sauvegarde complet (profil, registre, entraînements, historique, pesées). */
@Serializable
data class BackupFile(
    val format: String = FORMAT_ID,
    val formatVersion: Int = FORMAT_VERSION,
    val databaseVersion: Int,
    val appVersion: String,
    val exportedAt: String,
    val activeProgramId: Long? = null,
    val profiles: List<UserProfileEntity> = emptyList(),
    val exercises: List<ExerciseEntity> = emptyList(),
    val programs: List<ProgramEntity> = emptyList(),
    val sessions: List<SessionEntity> = emptyList(),
    val sessionExercises: List<SessionExerciseEntity> = emptyList(),
    val plannedSets: List<PlannedSetEntity> = emptyList(),
    val workouts: List<WorkoutLogEntity> = emptyList(),
    val exerciseLogs: List<ExerciseLogEntity> = emptyList(),
    val setLogs: List<SetLogEntity> = emptyList(),
    val weights: List<BodyWeightEntity> = emptyList(),
) {
    companion object {
        const val FORMAT_ID = "noulezbody-backup"
        const val FORMAT_VERSION = 1
    }
}

/** Contenu résumé d'une sauvegarde (affiché avant confirmation de l'import). */
data class BackupSummary(
    val exportedAt: String,
    val appVersion: String,
    val exercises: Int,
    val programs: Int,
    val workouts: Int,
    val weights: Int,
)

fun BackupFile.summary() = BackupSummary(exportedAt, appVersion, exercises.size, programs.size, workouts.size, weights.size)

val BackupJson = Json {
    prettyPrint = true
    ignoreUnknownKeys = true
    encodeDefaults = true
}
