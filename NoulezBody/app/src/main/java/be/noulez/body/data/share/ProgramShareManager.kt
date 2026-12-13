package be.noulez.body.data.share

import androidx.room.withTransaction
import be.noulez.body.data.db.GuideSeedData
import be.noulez.body.data.db.NoulezDatabase
import be.noulez.body.data.db.entity.ExerciseEntity
import be.noulez.body.data.db.entity.PlannedSetEntity
import be.noulez.body.data.db.entity.ProgramEntity
import be.noulez.body.data.db.entity.SessionEntity
import be.noulez.body.data.db.entity.SessionExerciseEntity
import kotlinx.serialization.SerializationException
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

enum class ProgramShareError { NOT_JSON, WRONG_FORMAT, NEWER_FORMAT, INVALID_CONTENT, TOO_LARGE, READ_FAILED }

sealed interface ProgramParseResult {
    data class Valid(val file: ProgramShareFile) : ProgramParseResult
    data class Invalid(val error: ProgramShareError) : ProgramParseResult
}

/** Ce que l'import va faire, présenté avant confirmation. */
data class ProgramImportPreview(
    val file: ProgramShareFile,
    /** Nom final de l'entraînement (suffixé si un entraînement du même nom existe déjà). */
    val programName: String,
    val sessionCount: Int,
    val setCount: Int,
    /** Exercices déjà présents dans le registre (même nom, même type de mesure) : réutilisés. */
    val reusedExercises: List<String>,
    /** Exercices ajoutés au registre (nom final). */
    val newExercises: List<String>,
)

/**
 * Export et import d'un entraînement seul (plan) au format [ProgramShareFile].
 *
 * Rapprochement des exercices à l'import : un exercice du registre portant le même nom (casse
 * ignorée) ET le même type de mesure est réutilisé ; sinon l'exercice est créé, avec le suffixe
 * fourni si le nom est déjà pris par un exercice d'un autre type de mesure. Le registre existant
 * n'est jamais modifié.
 */
@Singleton
class ProgramShareManager @Inject constructor(private val db: NoulezDatabase) {
    private val programDao get() = db.programDao()
    private val exerciseDao get() = db.exerciseDao()

    // ================================ Export ===================================================

    suspend fun export(
        programId: Long,
        appVersion: String,
        includeWeights: Boolean,
        now: LocalDateTime = LocalDateTime.now(),
    ): ProgramShareFile? = db.withTransaction {
        val program = programDao.getProgram(programId) ?: return@withTransaction null
        val exercises = linkedMapOf<Long, ExerciseEntity>()
        val sessions = programDao.getSessions(programId).map { session ->
            SharedSession(
                name = session.name,
                notes = session.notes,
                exercises = programDao.getSessionExercises(session.id)
                    .sortedBy { it.sessionExercise.position }
                    .map { se ->
                        exercises[se.exercise.id] = se.exercise
                        val e = se.sessionExercise
                        SharedSessionExercise(
                            exercise = se.exercise.name,
                            restAfterExerciseSec = e.restAfterExerciseSec,
                            repRangeMin = e.repRangeMin, repRangeMax = e.repRangeMax,
                            durationRangeMinSec = e.durationRangeMinSec, durationRangeMaxSec = e.durationRangeMaxSec,
                            notes = e.notes,
                            sets = se.sortedSets.map { s ->
                                SharedSet(
                                    targetWeightKg = if (includeWeights) s.targetWeightKg else null,
                                    targetReps = s.targetReps,
                                    targetDurationSec = s.targetDurationSec,
                                    restAfterSetSec = s.restAfterSetSec,
                                    isWarmup = s.isWarmup,
                                )
                            },
                        )
                    },
            )
        }
        ProgramShareFile(
            appVersion = appVersion,
            exportedAt = now.format(DateTimeFormatter.ISO_LOCAL_DATE_TIME),
            includesWeights = includeWeights,
            // Charge maximale et archivage : réglages personnels, non transmis.
            exercises = exercises.values.map {
                SharedExercise(
                    name = it.name, muscleGroup = it.muscleGroup, equipment = it.equipment, measureType = it.measureType,
                    weightIncrementKg = it.weightIncrementKg, isBodyweight = it.isBodyweight, notes = it.notes,
                    guideId = it.guideId,
                )
            },
            program = SharedProgram(name = program.name, description = program.description, sessions = sessions),
        )
    }

    fun encode(file: ProgramShareFile): String = ShareJson.encodeToString(ProgramShareFile.serializer(), file)

    // ================================ Lecture ==================================================

    fun parse(json: String): ProgramParseResult {
        if (json.length > MAX_FILE_CHARS) return ProgramParseResult.Invalid(ProgramShareError.TOO_LARGE)
        val text = json.removePrefix("\uFEFF")
        val header = try {
            ShareJson.decodeFromString(ShareHeader.serializer(), text)
        } catch (_: SerializationException) {
            return ProgramParseResult.Invalid(if (text.trimStart().startsWith("{")) ProgramShareError.WRONG_FORMAT else ProgramShareError.NOT_JSON)
        } catch (_: IllegalArgumentException) {
            return ProgramParseResult.Invalid(ProgramShareError.NOT_JSON)
        }
        if (header.format != ProgramShareFile.FORMAT_ID) return ProgramParseResult.Invalid(ProgramShareError.WRONG_FORMAT)
        if (header.formatVersion > ProgramShareFile.FORMAT_VERSION) return ProgramParseResult.Invalid(ProgramShareError.NEWER_FORMAT)
        val file = try {
            ShareJson.decodeFromString(ProgramShareFile.serializer(), text)
        } catch (_: SerializationException) {
            return ProgramParseResult.Invalid(ProgramShareError.INVALID_CONTENT)
        } catch (_: IllegalArgumentException) {
            return ProgramParseResult.Invalid(ProgramShareError.INVALID_CONTENT)
        }
        return if (isValid(file)) ProgramParseResult.Valid(file) else ProgramParseResult.Invalid(ProgramShareError.INVALID_CONTENT)
    }

    /** Contrôle des références et des bornes avant toute écriture. */
    internal fun isValid(f: ProgramShareFile): Boolean {
        val p = f.program
        if (p.name.isBlank() || p.name.length > MAX_NAME) return false
        if (f.exercises.size > MAX_ITEMS || p.sessions.size > MAX_ITEMS) return false
        val names = f.exercises.map { key(it.name) }
        if (names.any { it.isEmpty() } || f.exercises.any { it.name.length > MAX_NAME }) return false
        if (names.toSet().size != names.size) return false
        if (f.exercises.any { it.weightIncrementKg !in 0.01..MAX_WEIGHT }) return false
        val known = names.toSet()
        return p.sessions.all { s ->
            s.name.isNotBlank() && s.name.length <= MAX_NAME && s.exercises.size <= MAX_ITEMS &&
                s.exercises.all { e ->
                    key(e.exercise) in known &&
                        e.restAfterExerciseSec in 0..MAX_REST_SEC &&
                        e.repRangeMin in 1..MAX_REPS && e.repRangeMax in e.repRangeMin..MAX_REPS &&
                        e.durationRangeMinSec in 1..MAX_DURATION_SEC && e.durationRangeMaxSec in e.durationRangeMinSec..MAX_DURATION_SEC &&
                        e.sets.size <= MAX_ITEMS &&
                        e.sets.all { set ->
                            (set.targetWeightKg == null || set.targetWeightKg in 0.0..MAX_WEIGHT) &&
                                (set.targetReps == null || set.targetReps in 0..MAX_REPS) &&
                                (set.targetDurationSec == null || set.targetDurationSec in 0..MAX_DURATION_SEC) &&
                                set.restAfterSetSec in 0..MAX_REST_SEC
                        }
                }
        }
    }

    // ================================ Import ===================================================

    private data class Plan(
        val programName: String,
        val reuse: Map<String, Long>,
        val create: Map<String, ExerciseEntity>,
        val reusedNames: List<String>,
    )

    private suspend fun plan(file: ProgramShareFile, importedSuffix: String): Plan {
        val reuse = linkedMapOf<String, Long>()
        val create = linkedMapOf<String, ExerciseEntity>()
        val reusedNames = mutableListOf<String>()
        val takenNames = mutableSetOf<String>()
        for (e in file.exercises) {
            val local = exerciseDao.findByName(e.name.trim())
            if (local != null && local.measureType == e.measureType) {
                reuse[key(e.name)] = local.id
                reusedNames += local.name
                continue
            }
            var name = e.name.trim()
            if (local != null) {
                // Nom pris par un exercice d'un autre type de mesure : nom suffixé, unique.
                var n = 1
                do {
                    name = if (n == 1) "${e.name.trim()} $importedSuffix" else "${e.name.trim()} $importedSuffix $n"
                    n++
                } while (exerciseDao.findByName(name) != null || key(name) in takenNames)
            }
            takenNames += key(name)
            create[key(e.name)] = ExerciseEntity(
                name = name, muscleGroup = e.muscleGroup, equipment = e.equipment, measureType = e.measureType,
                weightIncrementKg = e.weightIncrementKg, isBodyweight = e.isBodyweight, notes = e.notes.trim(),
                createdAt = System.currentTimeMillis(),
                // Fiche transmise si connue ; sinon (fichier 1.2.0) fiche du même nom, s'il y en a une.
                guideId = e.guideId?.takeIf { GuideSeedData.isKnown(it) } ?: GuideSeedData.guideIdForName(e.name),
            )
        }
        val baseName = file.program.name.trim()
        val existing = programDao.getPrograms().map { key(it.name) }.toSet()
        var programName = baseName
        var n = 1
        while (key(programName) in existing) {
            programName = if (n == 1) "$baseName $importedSuffix" else "$baseName $importedSuffix $n"
            n++
        }
        return Plan(programName, reuse, create, reusedNames)
    }

    suspend fun preview(file: ProgramShareFile, importedSuffix: String): ProgramImportPreview {
        val plan = plan(file, importedSuffix)
        return ProgramImportPreview(
            file = file,
            programName = plan.programName,
            sessionCount = file.program.sessions.size,
            setCount = file.program.sessions.sumOf { s -> s.exercises.sumOf { it.sets.size } },
            reusedExercises = plan.reusedNames,
            newExercises = plan.create.values.map { it.name },
        )
    }

    /** Crée l'entraînement (et les exercices manquants) en une transaction ; renvoie son id. */
    suspend fun import(file: ProgramShareFile, importedSuffix: String): Long = db.withTransaction {
        val plan = plan(file, importedSuffix)
        val ids = HashMap(plan.reuse)
        plan.create.forEach { (k, entity) -> ids[k] = exerciseDao.insert(entity) }
        val now = System.currentTimeMillis()
        val programId = programDao.insertProgram(
            ProgramEntity(
                name = plan.programName, description = file.program.description.trim(), createdAt = now,
                position = programDao.maxProgramPosition() + 1,
            ),
        )
        file.program.sessions.forEachIndexed { si, s ->
            val sessionId = programDao.insertSession(
                SessionEntity(programId = programId, name = s.name.trim(), position = si, notes = s.notes.trim()),
            )
            s.exercises.forEachIndexed { ei, e ->
                val seId = programDao.insertSessionExercise(
                    SessionExerciseEntity(
                        sessionId = sessionId, exerciseId = ids.getValue(key(e.exercise)), position = ei,
                        restAfterExerciseSec = e.restAfterExerciseSec,
                        repRangeMin = e.repRangeMin, repRangeMax = e.repRangeMax,
                        durationRangeMinSec = e.durationRangeMinSec, durationRangeMaxSec = e.durationRangeMaxSec,
                        notes = e.notes.trim(),
                        // Plan plus récent que tout historique : il prime pour les suggestions.
                        planUpdatedAt = now,
                    ),
                )
                programDao.insertPlannedSets(
                    e.sets.mapIndexed { i, set ->
                        PlannedSetEntity(
                            sessionExerciseId = seId, position = i,
                            targetWeightKg = set.targetWeightKg, targetReps = set.targetReps,
                            targetDurationSec = set.targetDurationSec, restAfterSetSec = set.restAfterSetSec,
                            isWarmup = set.isWarmup,
                        )
                    },
                )
            }
        }
        programId
    }

    companion object {
        /** ~1 Mo de texte : un entraînement réel pèse quelques dizaines de Ko. */
        const val MAX_FILE_CHARS = 1_000_000
        private const val MAX_NAME = 200
        private const val MAX_ITEMS = 200
        private const val MAX_REPS = 1_000
        private const val MAX_WEIGHT = 1_000.0
        private const val MAX_REST_SEC = 3_600
        private const val MAX_DURATION_SEC = 36_000

        private fun key(name: String) = name.trim().lowercase(Locale.ROOT)

        /** Nom de fichier proposé : « NoulezBody-<entraînement>.json » (caractères sûrs uniquement). */
        fun fileName(programName: String): String {
            val safe = programName.trim().map { if (it.isLetterOrDigit()) it else '-' }.joinToString("")
                .replace(Regex("-+"), "-").trim('-').take(60).ifEmpty { "entrainement" }
            return "NoulezBody-$safe.json"
        }
    }
}
