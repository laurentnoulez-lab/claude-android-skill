package be.noulez.body.data

import be.noulez.body.data.db.NoulezDatabase
import be.noulez.body.data.db.entity.ExerciseEntity
import be.noulez.body.data.db.entity.PlannedSetEntity
import be.noulez.body.data.db.entity.ProgramEntity
import be.noulez.body.data.db.entity.SessionEntity
import be.noulez.body.data.db.entity.SessionExerciseEntity
import be.noulez.body.data.share.ProgramParseResult
import be.noulez.body.data.share.ProgramShareError
import be.noulez.body.data.share.ProgramShareFile
import be.noulez.body.data.share.ProgramShareManager
import be.noulez.body.domain.model.Equipment
import be.noulez.body.domain.model.MeasureType
import be.noulez.body.domain.model.MuscleGroup
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDateTime

@RunWith(RobolectricTestRunner::class)
class ProgramShareTest {
    private lateinit var sender: NoulezDatabase
    private lateinit var receiver: NoulezDatabase
    private val suffix = "(importé)"
    private val now = LocalDateTime.of(2026, 12, 12, 14, 0)

    @Before fun setUp() { sender = TestDb.create(); receiver = TestDb.create() }
    @After fun tearDown() { sender.close(); receiver.close() }

    /** Entraînement « Force » : séance A (squat 2 séries + gainage en durée), séance B (squat). */
    private suspend fun buildProgram(db: NoulezDatabase): Long {
        val squat = db.exerciseDao().insert(
            ExerciseEntity(
                name = "Squat", muscleGroup = MuscleGroup.QUADRICEPS, equipment = Equipment.BARBELL,
                weightIncrementKg = 2.5, maxWeightKg = 140.0, notes = "Dos droit",
            ),
        )
        val plank = db.exerciseDao().insert(
            ExerciseEntity(name = "Gainage", muscleGroup = MuscleGroup.ABS, equipment = Equipment.BODYWEIGHT, measureType = MeasureType.DURATION, isBodyweight = true),
        )
        val p = db.programDao().insertProgram(ProgramEntity(name = "Force", description = "3 x semaine", createdAt = 1))
        val a = db.programDao().insertSession(SessionEntity(programId = p, name = "Séance A", position = 0, notes = "Lundi"))
        val b = db.programDao().insertSession(SessionEntity(programId = p, name = "Séance B", position = 1))
        val seSquat = db.programDao().insertSessionExercise(
            SessionExerciseEntity(sessionId = a, exerciseId = squat, position = 0, restAfterExerciseSec = 120, repRangeMin = 5, repRangeMax = 8, notes = "Lent"),
        )
        db.programDao().insertPlannedSets(
            listOf(
                PlannedSetEntity(sessionExerciseId = seSquat, position = 0, targetWeightKg = 60.0, targetReps = 10, restAfterSetSec = 60, isWarmup = true),
                PlannedSetEntity(sessionExerciseId = seSquat, position = 1, targetWeightKg = 100.0, targetReps = 5, restAfterSetSec = 150),
            ),
        )
        val sePlank = db.programDao().insertSessionExercise(SessionExerciseEntity(sessionId = a, exerciseId = plank, position = 1))
        db.programDao().insertPlannedSet(PlannedSetEntity(sessionExerciseId = sePlank, targetDurationSec = 45, restAfterSetSec = 30))
        val seB = db.programDao().insertSessionExercise(SessionExerciseEntity(sessionId = b, exerciseId = squat, position = 0))
        db.programDao().insertPlannedSet(PlannedSetEntity(sessionExerciseId = seB, targetWeightKg = 80.0, targetReps = 8))
        return p
    }

    private suspend fun exportJson(includeWeights: Boolean = true): String {
        val manager = ProgramShareManager(sender)
        val file = manager.export(buildProgram(sender), "1.1.0", includeWeights, now)!!
        return manager.encode(file)
    }

    private fun parseValid(manager: ProgramShareManager, json: String): ProgramShareFile =
        (manager.parse(json) as ProgramParseResult.Valid).file

    @Test fun `un entrainement partage est recree a l identique chez le destinataire`() = runTest {
        val json = exportJson()
        val manager = ProgramShareManager(receiver)
        val id = manager.import(parseValid(manager, json), suffix)

        val program = receiver.programDao().getProgram(id)!!
        assertEquals("Force", program.name)
        assertEquals("3 x semaine", program.description)
        val sessions = receiver.programDao().getSessions(id)
        assertEquals(listOf("Séance A", "Séance B"), sessions.map { it.name })
        assertEquals("Lundi", sessions[0].notes)

        val a = receiver.programDao().getSessionExercises(sessions[0].id).sortedBy { it.sessionExercise.position }
        assertEquals(listOf("Squat", "Gainage"), a.map { it.exercise.name })
        val squat = a[0]
        assertEquals(120, squat.sessionExercise.restAfterExerciseSec)
        assertEquals(5, squat.sessionExercise.repRangeMin)
        assertEquals(8, squat.sessionExercise.repRangeMax)
        assertEquals("Lent", squat.sessionExercise.notes)
        val sets = squat.sortedSets
        assertEquals(2, sets.size)
        assertTrue(sets[0].isWarmup)
        assertEquals(60.0, sets[0].targetWeightKg!!, 0.0)
        assertEquals(100.0, sets[1].targetWeightKg!!, 0.0)
        assertEquals(5, sets[1].targetReps)
        assertEquals(150, sets[1].restAfterSetSec)
        assertEquals(45, a[1].sortedSets.single().targetDurationSec)

        // Définition de l'exercice transmise, sans la charge maximale (réglage personnel).
        assertEquals("Dos droit", squat.exercise.notes)
        assertEquals(MuscleGroup.QUADRICEPS, squat.exercise.muscleGroup)
        assertNull(squat.exercise.maxWeightKg)
        assertEquals(MeasureType.DURATION, a[1].exercise.measureType)

        // Le même exercice utilisé dans deux séances n'est créé qu'une fois.
        val b = receiver.programDao().getSessionExercises(sessions[1].id).single()
        assertEquals(squat.exercise.id, b.exercise.id)
        assertEquals(2, receiver.backupDao().exercises().size)
    }

    @Test fun `les exercices existants sont reutilises et un conflit de type de mesure cree un exercice suffixe`() = runTest {
        val existingSquat = receiver.exerciseDao().insert(
            ExerciseEntity(name = "SQUAT", muscleGroup = MuscleGroup.QUADRICEPS, equipment = Equipment.BARBELL, maxWeightKg = 120.0),
        )
        // « Gainage » existe chez le destinataire, mais en répétitions : ce n'est pas le même exercice.
        receiver.exerciseDao().insert(ExerciseEntity(name = "Gainage", muscleGroup = MuscleGroup.ABS, equipment = Equipment.BODYWEIGHT))
        val json = exportJson()
        val manager = ProgramShareManager(receiver)
        val file = parseValid(manager, json)

        val preview = manager.preview(file, suffix)
        assertEquals(listOf("SQUAT"), preview.reusedExercises)
        assertEquals(listOf("Gainage (importé)"), preview.newExercises)
        assertEquals(2, preview.sessionCount)
        assertEquals(4, preview.setCount)

        val id = manager.import(file, suffix)
        val a = receiver.programDao().getSessionExercises(receiver.programDao().getSessions(id)[0].id).sortedBy { it.sessionExercise.position }
        assertEquals(existingSquat, a[0].exercise.id)
        // Le registre existant n'est pas modifié.
        assertEquals(120.0, receiver.exerciseDao().getById(existingSquat)!!.maxWeightKg!!, 0.0)
        assertEquals("Gainage (importé)", a[1].exercise.name)
        assertEquals(MeasureType.DURATION, a[1].exercise.measureType)
    }

    @Test fun `un entrainement du meme nom est conserve et l import est suffixe`() = runTest {
        receiver.programDao().insertProgram(ProgramEntity(name = "force"))
        val manager = ProgramShareManager(receiver)
        val file = parseValid(manager, exportJson())
        assertEquals("Force (importé)", manager.preview(file, suffix).programName)
        val first = manager.import(file, suffix)
        val second = manager.import(file, suffix)
        assertEquals("Force (importé)", receiver.programDao().getProgram(first)!!.name)
        assertEquals("Force (importé) 2", receiver.programDao().getProgram(second)!!.name)
        assertEquals(3, receiver.programDao().getPrograms().size)
    }

    @Test fun `les charges peuvent etre exclues du partage`() = runTest {
        val json = exportJson(includeWeights = false)
        val manager = ProgramShareManager(receiver)
        val file = parseValid(manager, json)
        assertEquals(false, file.includesWeights)
        val id = manager.import(file, suffix)
        val sets = receiver.programDao().getSessions(id).flatMap { s ->
            receiver.programDao().getSessionExercises(s.id).flatMap { it.sets }
        }
        assertEquals(4, sets.size)
        assertTrue(sets.all { it.targetWeightKg == null })
        assertTrue(sets.any { it.targetReps == 5 })
    }

    @Test fun `le fichier ne contient ni historique ni donnees personnelles`() = runTest {
        // Entraînement avec une séance réalisée (historique) et une charge maximale personnelle.
        val fixture = sender.seedFixture()
        sender.exerciseDao().update(sender.exerciseDao().getById(fixture.exerciseId)!!.copy(maxWeightKg = 140.0))
        val manager = ProgramShareManager(sender)
        val json = manager.encode(manager.export(fixture.programId, "1.1.0", includeWeights = true, now)!!)
        assertTrue(json.contains("\"Squat\""))
        listOf("workout", "\"weights\"", "profile", "birthDate", "actualReps", "restTakenSec", "completed", "maxWeightKg", "\"id\"", "140").forEach {
            assertTrue("« $it » ne doit pas figurer dans le fichier", !json.contains(it))
        }
    }

    @Test fun `les fichiers invalides sont refuses sans rien ecrire`() = runTest {
        val manager = ProgramShareManager(receiver)
        val valid = exportJson()
        fun error(json: String) = (manager.parse(json) as ProgramParseResult.Invalid).error

        assertEquals(ProgramShareError.NOT_JSON, error("pas du json"))
        assertEquals(ProgramShareError.WRONG_FORMAT, error("""{"format":"noulezbody-backup","formatVersion":1}"""))
        assertEquals(ProgramShareError.WRONG_FORMAT, error("""{"a":1}"""))
        assertEquals(ProgramShareError.NEWER_FORMAT, error(valid.replace("\"formatVersion\": 1", "\"formatVersion\": 2")))
        // Exercice référencé mais non décrit.
        assertEquals(ProgramShareError.INVALID_CONTENT, error(valid.replace("\"exercise\": \"Gainage\"", "\"exercise\": \"Inconnu\"")))
        // Valeur hors bornes.
        assertEquals(ProgramShareError.INVALID_CONTENT, error(valid.replace("\"targetReps\": 5", "\"targetReps\": -5")))
        // Champ obligatoire manquant.
        assertEquals(ProgramShareError.INVALID_CONTENT, error(valid.replace("\"name\": \"Force\",", "")))
        assertEquals(ProgramShareError.TOO_LARGE, error(" ".repeat(ProgramShareManager.MAX_FILE_CHARS + 1)))
        assertEquals(0, receiver.programDao().getPrograms().size)

        // BOM UTF-8 en tête (fichier retouché sous Windows) : accepté.
        assertTrue(manager.parse("\uFEFF" + valid) is ProgramParseResult.Valid)
    }

    @Test fun `nom de fichier propose sans caracteres speciaux`() {
        assertEquals("NoulezBody-Force-Haut-du-corps.json", ProgramShareManager.fileName("Force / Haut du corps"))
        assertEquals("NoulezBody-Séance-é.json", ProgramShareManager.fileName("Séance : é"))
        assertEquals("NoulezBody-entrainement.json", ProgramShareManager.fileName("***"))
    }

    /** 1.3.0 : la fiche suit l'exercice ; un fichier sans fiche (1.2.0) reçoit celle du même nom. */
    @Test fun `la fiche d exercice est transmise ou retrouvee par le nom`() = runTest {
        val manager = ProgramShareManager(sender)
        val programId = buildProgram(sender)
        val file = manager.export(programId, "1.3.0", true, now)!!
        val squat = sender.exerciseDao().findByName("Squat")!!
        sender.exerciseDao().update(squat.copy(guideId = "15-squat-barre-devant"))
        val withGuide = manager.export(programId, "1.3.0", true, now)!!
        assertEquals("15-squat-barre-devant", withGuide.exercises.single { it.name == "Squat" }.guideId)

        // Fichier 1.2.0 (sans fiche) : « Squat » est l'exercice du jeu initial associé au squat classique.
        val receiverManager = ProgramShareManager(receiver)
        val legacy = parseValid(receiverManager, manager.encode(file).replace(Regex(",\\s*\"guideId\":\\s*null"), ""))
        receiverManager.import(legacy, suffix)
        assertEquals("14-squat-classique", receiver.exerciseDao().findByName("Squat")!!.guideId)
        assertNull(receiver.exerciseDao().findByName("Gainage")!!.guideId)

        // Fiche transmise : elle prime sur le nom ; une fiche inconnue est ignorée.
        val other = TestDb.create()
        val otherManager = ProgramShareManager(other)
        val tampered = withGuide.copy(exercises = withGuide.exercises.map { if (it.name == "Gainage") it.copy(guideId = "99-inconnu") else it })
        otherManager.import(parseValid(otherManager, manager.encode(tampered)), suffix)
        assertEquals("15-squat-barre-devant", other.exerciseDao().findByName("Squat")!!.guideId)
        assertNull(other.exerciseDao().findByName("Gainage")!!.guideId)
        other.close()
    }
}
