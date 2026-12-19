package be.noulez.body.data.share

import be.noulez.body.domain.model.Equipment
import be.noulez.body.domain.model.MeasureType
import be.noulez.body.domain.model.MuscleGroup
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Fichier de partage d'UN entraînement (plan uniquement) entre deux utilisateurs de l'application.
 *
 * Contrairement à la sauvegarde complète, il ne contient ni identifiants de base, ni historique, ni
 * données personnelles (profil, pesées, charge maximale, notes de séance réalisée). Les exercices
 * sont référencés par leur NOM et décrits dans [exercises] : à l'import, chacun est rapproché du
 * registre du destinataire (même nom, même type de mesure) ou créé.
 */
@Serializable
data class ProgramShareFile(
    val format: String = FORMAT_ID,
    val formatVersion: Int = FORMAT_VERSION,
    val appVersion: String,
    val exportedAt: String,
    /** Faux si l'expéditeur a choisi de ne pas transmettre ses charges cibles. */
    val includesWeights: Boolean = true,
    val exercises: List<SharedExercise>,
    val program: SharedProgram,
) {
    companion object {
        const val FORMAT_ID = "noulezbody-program"
        const val FORMAT_VERSION = 1
    }
}

@Serializable
data class SharedExercise(
    val name: String,
    val muscleGroup: MuscleGroup,
    val equipment: Equipment,
    val measureType: MeasureType = MeasureType.REPS,
    val weightIncrementKg: Double = 2.5,
    val isBodyweight: Boolean = false,
    val notes: String = "",
    /** Fiche d'exercice (1.3.0+, ignorée par les versions antérieures). */
    val guideId: String? = null,
)

@Serializable
data class SharedProgram(
    val name: String,
    val description: String = "",
    val sessions: List<SharedSession> = emptyList(),
)

@Serializable
data class SharedSession(
    val name: String,
    val notes: String = "",
    val exercises: List<SharedSessionExercise> = emptyList(),
)

@Serializable
data class SharedSessionExercise(
    /** Nom de l'exercice, présent dans [ProgramShareFile.exercises]. */
    val exercise: String,
    val restAfterExerciseSec: Int = 60,
    val repRangeMin: Int = 8,
    val repRangeMax: Int = 12,
    val durationRangeMinSec: Int = 30,
    val durationRangeMaxSec: Int = 60,
    val notes: String = "",
    val sets: List<SharedSet> = emptyList(),
)

@Serializable
data class SharedSet(
    val targetWeightKg: Double? = null,
    val targetReps: Int? = null,
    val targetDurationSec: Int? = null,
    val restAfterSetSec: Int = 60,
    val isWarmup: Boolean = false,
)

/** En-tête lu en premier : permet de signaler un format plus récent même si le contenu est inconnu. */
@Serializable
internal data class ShareHeader(val format: String? = null, val formatVersion: Int = 0)

val ShareJson = Json {
    prettyPrint = true
    ignoreUnknownKeys = true
    encodeDefaults = true
}
