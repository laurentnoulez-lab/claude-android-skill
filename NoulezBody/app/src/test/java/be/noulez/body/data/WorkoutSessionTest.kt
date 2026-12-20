package be.noulez.body.data

import android.content.Context
import android.os.SystemClock
import androidx.test.core.app.ApplicationProvider
import be.noulez.body.data.db.NoulezDatabase
import be.noulez.body.data.db.entity.ExerciseEntity
import be.noulez.body.data.db.entity.PlannedSetEntity
import be.noulez.body.data.db.entity.ProgramEntity
import be.noulez.body.data.db.entity.SessionEntity
import be.noulez.body.data.db.entity.SessionExerciseEntity
import be.noulez.body.data.repository.WorkoutRepository
import be.noulez.body.data.db.entity.SetLogEntity
import be.noulez.body.domain.calc.ProgressComparator
import be.noulez.body.domain.calc.SetPerf
import be.noulez.body.domain.calc.Trend
import be.noulez.body.domain.model.Equipment
import be.noulez.body.domain.model.MuscleGroup
import be.noulez.body.domain.model.WorkoutStatus
import be.noulez.body.domain.usecase.AddExerciseToWorkoutUseCase
import be.noulez.body.domain.usecase.ReplaceExerciseUseCase
import be.noulez.body.domain.usecase.StartWorkoutResult
import be.noulez.body.domain.usecase.StartWorkoutUseCase
import be.noulez.body.timer.RestTimerManager
import be.noulez.body.ui.workout.isAddedDuringWorkout
import be.noulez.body.ui.workout.nextExerciseToDo
import be.noulez.body.ui.workout.resumeExerciseId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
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
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration

/** Séance en cours : pause, ordre libre, exercice courant, remplacement, minuteur, progression. */
@RunWith(RobolectricTestRunner::class)
class WorkoutSessionTest {
    private lateinit var db: NoulezDatabase
    private lateinit var repo: WorkoutRepository

    @Before fun setUp() {
        db = TestDb.create()
        repo = WorkoutRepository(db, db.workoutDao())
    }

    @After fun tearDown() = db.close()

    private data class Plan(val sessionId: Long, val squat: Long, val bench: Long, val row: Long)

    /** Squat : échauffement (45 s) + 2 séries (60 s puis 120 s) ; Développé : 2 séries (90 s). */
    private suspend fun plan(): Plan {
        val ex = db.exerciseDao()
        val squat = ex.insert(ExerciseEntity(name = "Squat", muscleGroup = MuscleGroup.QUADRICEPS, equipment = Equipment.BARBELL))
        val bench = ex.insert(ExerciseEntity(name = "Développé couché", muscleGroup = MuscleGroup.CHEST, equipment = Equipment.BARBELL))
        val row = ex.insert(ExerciseEntity(name = "Rowing", muscleGroup = MuscleGroup.BACK, equipment = Equipment.BARBELL))
        val p = db.programDao()
        val pid = p.insertProgram(ProgramEntity(name = "Force"))
        val sid = p.insertSession(SessionEntity(programId = pid, name = "A"))
        val se1 = p.insertSessionExercise(SessionExerciseEntity(sessionId = sid, exerciseId = squat, position = 0, restAfterExerciseSec = 300))
        p.insertPlannedSets(
            listOf(
                PlannedSetEntity(sessionExerciseId = se1, position = 0, targetWeightKg = 40.0, targetReps = 10, restAfterSetSec = 45, isWarmup = true),
                PlannedSetEntity(sessionExerciseId = se1, position = 1, targetWeightKg = 80.0, targetReps = 8, restAfterSetSec = 60),
                PlannedSetEntity(sessionExerciseId = se1, position = 2, targetWeightKg = 80.0, targetReps = 8, restAfterSetSec = 120),
            ),
        )
        val se2 = p.insertSessionExercise(SessionExerciseEntity(sessionId = sid, exerciseId = bench, position = 1))
        p.insertPlannedSets(
            listOf(
                PlannedSetEntity(sessionExerciseId = se2, position = 0, targetWeightKg = 60.0, targetReps = 8, restAfterSetSec = 90),
                PlannedSetEntity(sessionExerciseId = se2, position = 1, targetWeightKg = 60.0, targetReps = 8, restAfterSetSec = 90),
            ),
        )
        return Plan(sid, squat, bench, row)
    }

    private suspend fun start(sessionId: Long, now: Long = 1_000_000L): Long =
        (StartWorkoutUseCase(db, db.programDao(), db.workoutDao(), TestDb.settings())(sessionId, now) as StartWorkoutResult.Started).workoutId

    @Test fun `pause et reprise excluent le temps de pause de la duree de seance`() = runTest {
        val id = start(plan().sessionId, now = 0)
        repo.pause(id, now = 10 * 60_000L)
        assertTrue(db.workoutDao().getWorkout(id)!!.isPaused)
        // Pendant la pause, le chrono est figé.
        assertEquals(10 * 60_000L, db.workoutDao().getWorkout(id)!!.activeDurationMs(now = 25 * 60_000L))
        repo.pause(id, now = 12 * 60_000L) // deuxième appui : sans effet
        repo.resume(id, now = 25 * 60_000L)
        val w = db.workoutDao().getWorkout(id)!!
        assertFalse(w.isPaused)
        assertEquals(15 * 60_000L, w.pausedTotalMs)
        assertEquals(20 * 60_000L, w.activeDurationMs(now = 35 * 60_000L))
        // Terminer pendant une pause : la pause est clôturée et exclue de la durée enregistrée.
        repo.pause(id, now = 40 * 60_000L)
        repo.finish(id, WorkoutStatus.COMPLETED, endedAt = 50 * 60_000L)
        val done = db.workoutDao().getWorkout(id)!!
        assertNull(done.pausedAt)
        assertEquals(25 * 60_000L, done.activeDurationMs())
    }

    @Test fun `ordre libre et exercice courant memorise pour rouvrir la seance`() = runTest {
        val p = plan()
        val id = start(p.sessionId)
        val w = repo.getWorkout(id)!!
        val (squat, bench) = w.sortedExercises.map { it.exerciseLog.id }
        // Par défaut : premier exercice restant.
        assertEquals(squat, resumeExerciseId(w))
        repo.setCurrentExercise(id, bench)
        assertEquals(bench, resumeExerciseId(repo.getWorkout(id)!!))
        // Changement d'ordre pour cette séance seulement.
        repo.reorderExercises(id, listOf(bench, squat))
        assertEquals(listOf(bench, squat), repo.getWorkout(id)!!.sortedExercises.map { it.exerciseLog.id })
        // Le programme n'est pas modifié.
        assertEquals(listOf("Squat", "Développé couché"), db.programDao().getSessionExercises(p.sessionId).sortedBy { it.sessionExercise.position }.map { it.exercise.name })
    }

    @Test fun `exercice suivant avec reprise au debut et exercices sautes ignores`() = runTest {
        val id = start(plan().sessionId)
        var w = repo.getWorkout(id)!!
        val (squat, bench) = w.sortedExercises
        // Depuis le dernier exercice, on revient au premier qui reste à faire.
        assertEquals(squat.exerciseLog.id, nextExerciseToDo(w.sortedExercises, 1)?.exerciseLog?.id)
        repo.updateExerciseLog(squat.exerciseLog.copy(skipped = true))
        w = repo.getWorkout(id)!!
        assertNull(nextExerciseToDo(w.sortedExercises, 1))
        assertEquals(bench.exerciseLog.id, nextExerciseToDo(w.sortedExercises, 0)?.exerciseLog?.id)
    }

    @Test fun `remplacement de la suite d un exercice deja commence`() = runTest {
        val p = plan()
        val id = start(p.sessionId)
        val squat = repo.getWorkout(id)!!.sortedExercises.first()
        val (warmup, s1, s2) = squat.sortedSets
        repo.updateSet(warmup.copy(completed = true, completedAt = 1))
        repo.updateSet(s1.copy(completed = true, completedAt = 2))
        repo.updateSet(s2.copy(restOverrideSec = 150))
        val replace = ReplaceExerciseUseCase(db, db.exerciseDao(), db.workoutDao(), TestDb.settings())
        assertTrue(replace(squat.exerciseLog.id, p.row))

        val ordered = repo.getWorkout(id)!!.sortedExercises
        assertEquals(listOf("Squat", "Rowing", "Développé couché"), ordered.map { it.exerciseLog.exerciseNameSnapshot })
        assertEquals(listOf(0, 1, 2), ordered.map { it.exerciseLog.position })
        // Les séries validées restent au squat ; la série restante passe au rowing, repos adapté conservé.
        assertEquals(2, ordered[0].sets.size)
        assertTrue(ordered[0].sets.all { it.completed })
        assertEquals(1, ordered[1].sets.size)
        assertEquals(150, ordered[1].sets.single().effectiveRestSec)
        // Exercice entièrement validé : rien à remplacer.
        assertFalse(replace(ordered[0].exerciseLog.id, p.bench))
    }

    @Test fun `repos adapte en seance sans modifier le repos prevu`() = runTest {
        val p = plan()
        val id = start(p.sessionId)
        val set = repo.getWorkout(id)!!.sortedExercises.first().sortedSets[1]
        repo.updateSet(set.copy(restOverrideSec = 75))
        val reread = repo.getSet(set.id)!!
        assertEquals(75, reread.effectiveRestSec)
        assertEquals(60, reread.restAfterSetSec)
        // Le plan n'est pas touché.
        val planned = db.programDao().getSessionExercises(p.sessionId).first().sortedSets[1]
        assertEquals(60, planned.restAfterSetSec)
    }

    @Test fun `minuteur fige pendant la pause et repos pris hors pause`() {
        val p = runBlocking { plan() }
        val id = runBlocking { start(p.sessionId) }
        val set = runBlocking { repo.getWorkout(id)!!.sortedExercises.first().sortedSets.first() }
        val timer = RestTimerManager(ApplicationProvider.getApplicationContext<Context>(), repo, CoroutineScope(Dispatchers.Unconfined))
        timer.start(60, set.id, id, "Squat — Série 1")
        ShadowSystemClock.advanceBy(Duration.ofSeconds(20))
        assertEquals(40, timer.state.value.remainingSec())
        timer.pause()
        ShadowSystemClock.advanceBy(Duration.ofMinutes(5))
        assertTrue(timer.state.value.paused)
        assertEquals("Décompte figé pendant la pause", 40, timer.state.value.remainingSec())
        timer.resume()
        ShadowSystemClock.advanceBy(Duration.ofSeconds(10))
        assertEquals(30, timer.state.value.remainingSec(SystemClock.elapsedRealtime()))
        timer.skip()
        // Repos réellement pris : 20 s + 10 s (les 5 min de pause sont exclues).
        var taken: Int? = null
        repeat(50) { if (taken == null) { Thread.sleep(20); taken = runBlocking { repo.getSet(set.id)!!.restTakenSec } } }
        assertEquals(30, taken)
    }

    @Test fun `comparaison avec la derniere seance`() {
        fun r(w: Double?, reps: Int) = SetPerf(w, reps, null)
        assertEquals(Trend.UP, ProgressComparator.compare(r(80.0, 8), r(80.0, 7), false))
        assertEquals(Trend.UP, ProgressComparator.compare(r(82.5, 6), r(80.0, 12), false)) // charge prioritaire
        assertEquals(Trend.SAME, ProgressComparator.compare(r(80.0, 8), r(80.0, 8), false))
        assertEquals(Trend.DOWN, ProgressComparator.compare(r(77.5, 8), r(80.0, 8), false))
        // 1.6.2 : le tonnage compte. 77,5 × 12 = 930 > 80 × 8 = 640 → progression.
        assertEquals(Trend.UP, ProgressComparator.compare(r(77.5, 12), r(80.0, 8), false))
        assertEquals(Trend.UP, ProgressComparator.compare(SetPerf(null, null, 50), SetPerf(null, null, 45), true))
        val t = ProgressComparator.exercise(listOf(r(80.0, 9), r(80.0, 8)), listOf(r(80.0, 8), r(80.0, 8), r(80.0, 8)), false)!!
        assertEquals(1, t.up); assertEquals(1, t.same); assertEquals(1, t.missing)
        assertFalse("Série manquante : objectif non atteint", t.objectiveMet)
        assertTrue(ProgressComparator.exercise(listOf(r(80.0, 8)), listOf(r(80.0, 8)), false)!!.objectiveMet)
        assertNull(ProgressComparator.exercise(listOf(r(80.0, 8)), emptyList(), false))
    }

    @Test fun `comparaison tonnage et repos`() {
        fun r(w: Double?, reps: Int, rest: Int? = 75) = SetPerf(w, reps, null, rest)
        fun c(a: SetPerf, b: SetPerf) = ProgressComparator.compare(a, b, false)
        // Cas signalé : 40 × 10 (400) après 45 × 6 (270) ou 45 × 8 (360), même repos → progression.
        assertEquals(Trend.UP, c(r(40.0, 10), r(45.0, 6)))
        assertEquals(Trend.UP, c(r(40.0, 10), r(45.0, 8)))
        // Même tonnage : maintenu à repos égal (40 × 9 = 360 = 45 × 8), progression avec moins de repos.
        assertEquals(Trend.SAME, c(r(40.0, 9), r(45.0, 8)))
        assertEquals(Trend.UP, c(r(40.0, 10, 60), r(40.0, 10, 75)))
        assertEquals(Trend.SAME, c(r(40.0, 10, 72), r(40.0, 10, 75))) // 3 s : écart négligeable
        // Même travail avec plus de repos → en baisse ; plus de travail avec plus de repos → maintenu.
        assertEquals(Trend.DOWN, c(r(40.0, 10, 90), r(40.0, 10, 75)))
        assertEquals(Trend.SAME, c(r(40.0, 11, 90), r(40.0, 10, 75)))
        // Moins de travail avec moins de repos → maintenu ; moins de travail, même repos → en baisse.
        assertEquals(Trend.SAME, c(r(40.0, 9, 60), r(40.0, 10, 75)))
        assertEquals(Trend.DOWN, c(r(40.0, 9), r(40.0, 10)))
        // Double progression du moteur (+charge, reps au bas de la fourchette) → progression.
        assertEquals(Trend.UP, c(r(82.5, 8), r(80.0, 12)))
        // Repos inconnu (première série) : tonnage seul.
        assertEquals(Trend.UP, c(r(40.0, 10, null), r(45.0, 6, 75)))
        // Lest ajouté / retiré (poids du corps inconnu) : la charge prime.
        assertEquals(Trend.UP, c(r(5.0, 8), r(null, 12)))
        assertEquals(Trend.DOWN, c(r(null, 15), r(5.0, 10)))
        // Sans charge : répétitions ; en durée : durée (× charge si lest).
        assertEquals(Trend.UP, c(r(null, 13), r(null, 12)))
        assertEquals(Trend.UP, ProgressComparator.compare(SetPerf(10.0, null, 40, 60), SetPerf(15.0, null, 25, 60), true))
    }

    @Test fun `effort percu a performance egale`() {
        fun r(reps: Int, rpe: Int?, rest: Int = 75) = SetPerf(40.0, reps, null, rest, rpe)
        fun c(a: SetPerf, b: SetPerf) = ProgressComparator.compare(a, b, false)
        assertEquals(Trend.UP, c(r(10, 8), r(10, 9)))      // 1 répétition de plus en réserve
        assertEquals(Trend.SAME, c(r(10, 10), r(10, 9)))   // plus dur : pas compté en baisse
        assertEquals(Trend.SAME, c(r(10, 8), r(10, null))) // RPE manquant : non comparé
        assertEquals(Trend.DOWN, c(r(9, 7), r(10, 9)))     // le travail mesuré prime
    }

    @Test fun `repos avant chaque serie`() {
        fun s(id: Long, pos: Int, warm: Boolean, taken: Int?, done: Boolean = true) = SetLogEntity(
            id = id, exerciseLogId = 1, position = pos, isWarmup = warm, completed = done, actualWeightKg = 40.0, actualReps = 10,
            restAfterSetSec = 60, restTakenSec = taken,
        )
        val perfs = ProgressComparator.workingPerfs(
            listOf(s(1, 0, true, 75), s(2, 1, false, null), s(3, 2, false, 80), s(4, 3, false, null, done = false)),
        )
        // Échauffement exclu ; repos avant = repos mesuré après la série précédente, sinon repos prévu.
        assertEquals(listOf(2L, 3L), perfs.map { it.first.id })
        assertEquals(listOf(75, 60), perfs.map { it.second.restBeforeSec })
        assertNull(ProgressComparator.workingPerfs(listOf(s(5, 0, false, 70))).single().second.restBeforeSec)
    }

    // --- 1.5.0 : exercice ajouté pendant la séance ---------------------------------------------

    private fun adder() = AddExerciseToWorkoutUseCase(db, db.exerciseDao(), db.workoutDao(), TestDb.settings())

    @Test fun `ajout d'un exercice en seance sans modifier l'entrainement`() = runTest {
        val p = plan()
        val plannedBefore = db.programDao().getSessionExercises(p.sessionId).map { it.sessionExercise to it.sortedSets }
        val id = start(p.sessionId)
        val logId = adder()(id, p.row)
        assertNotNull(logId)
        val w = repo.getWorkout(id)!!
        // À la fin de la séance, marqué comme ajouté, une seule série à compléter.
        assertEquals(listOf("Squat", "Développé couché", "Rowing"), w.sortedExercises.map { it.exerciseLog.exerciseNameSnapshot })
        val added = w.sortedExercises.last()
        assertEquals(logId, added.exerciseLog.id)
        assertTrue(added.isAddedDuringWorkout)
        assertFalse(w.sortedExercises.first().isAddedDuringWorkout)
        val first = added.sortedSets.single()
        assertNull(first.actualWeightKg) // jamais réalisé : charge à saisir
        assertEquals(AddExerciseToWorkoutUseCase.DEFAULT_REPS, first.actualReps)
        assertEquals(60, first.effectiveRestSec)
        assertFalse(first.isProgressed || first.completed)
        // L'entraînement est strictement inchangé.
        assertEquals(plannedBefore, db.programDao().getSessionExercises(p.sessionId).map { it.sessionExercise to it.sortedSets })

        // Séries et repos ajoutés à la main.
        repo.updateSet(first.copy(actualWeightKg = 50.0, actualReps = 12, restOverrideSec = 90))
        repo.addExtraSet(logId!!)
        repo.addExtraSet(logId)
        val sets = repo.getWorkout(id)!!.exercises.first { it.exerciseLog.id == logId }.sortedSets
        assertEquals(3, sets.size)
        assertTrue(sets.all { it.actualWeightKg == 50.0 && it.actualReps == 12 && it.effectiveRestSec == 90 })
        // Une série en trop se supprime ; la dernière restante, jamais.
        assertTrue(repo.deletePendingSet(sets[2].id))
        assertTrue(repo.deletePendingSet(sets[1].id))
        assertFalse(repo.deletePendingSet(sets[0].id))
        // L'exercice ajouté fait partie de la suite de la séance.
        val ordered = repo.getWorkout(id)!!.sortedExercises
        assertEquals(logId, nextExerciseToDo(ordered, 1)?.exerciseLog?.id)

        // Séance terminée : la séance suivante du même entraînement ne contient pas l'exercice ajouté.
        repo.updateSet(repo.getSet(sets[0].id)!!.copy(completed = true, completedAt = 2_000_000L))
        repo.finish(id, WorkoutStatus.COMPLETED, endedAt = 3_000_000L)
        val next = start(p.sessionId, now = 10_000_000L)
        assertEquals(listOf("Squat", "Développé couché"), repo.getWorkout(next)!!.sortedExercises.map { it.exerciseLog.exerciseNameSnapshot })

        // Ajouté à nouveau : départ sur la dernière série réalisée (50 kg × 12).
        val again = adder()(next, p.row)!!
        val prefilled = repo.getWorkout(next)!!.exercises.first { it.exerciseLog.id == again }.sortedSets.single()
        assertEquals(50.0, prefilled.actualWeightKg!!, 0.0)
        assertEquals(12, prefilled.actualReps)
    }

    @Test fun `seul un exercice ajoute et non commence peut etre retire`() = runTest {
        val p = plan()
        val id = start(p.sessionId)
        val planned = repo.getWorkout(id)!!.sortedExercises.first()
        assertFalse(repo.removeAddedExercise(planned.exerciseLog.id)) // exercice du plan : jamais retiré
        val logId = adder()(id, p.row)!!
        repo.setCurrentExercise(id, logId)
        val set = repo.getWorkout(id)!!.exercises.first { it.exerciseLog.id == logId }.sortedSets.single()
        repo.updateSet(set.copy(completed = true, completedAt = 1L))
        assertFalse(repo.removeAddedExercise(logId)) // série validée : conservé
        repo.updateSet(set.copy(completed = false, completedAt = null))
        assertTrue(repo.removeAddedExercise(logId))
        val w = repo.getWorkout(id)!!
        assertEquals(listOf(0, 1), w.sortedExercises.map { it.exerciseLog.position })
        assertNull(w.workout.currentExerciseLogId)
        assertNull(db.workoutDao().getSetLog(set.id)) // séries supprimées avec l'exercice

        // Séance terminée : plus d'ajout possible.
        repo.finish(id, WorkoutStatus.COMPLETED)
        assertNull(adder()(id, p.row))
    }

    private fun count(table: String): Int =
        db.openHelper.readableDatabase.query("SELECT COUNT(*) FROM $table").use { it.moveToFirst(); it.getInt(0) }

    private val planTables = listOf("programs", "training_sessions", "session_exercises", "planned_sets")

    @Test fun `seance libre sans entrainement avec exercices series et repos ajoutes en seance`() = runTest {
        val p = plan()
        val before = planTables.associateWith(::count)
        val starter = StartWorkoutUseCase(db, db.programDao(), db.workoutDao(), TestDb.settings())
        val id = (starter.startFree("Séance libre", now = 1_000_000L) as StartWorkoutResult.Started).workoutId
        val w = repo.getWorkout(id)!!
        assertTrue(w.workout.isFree)
        assertNull(w.workout.programId)
        assertEquals("Séance libre", w.workout.sessionNameSnapshot)
        assertEquals(WorkoutStatus.IN_PROGRESS, w.workout.status)
        assertTrue(w.exercises.isEmpty())
        // Une seule séance en cours à la fois : la séance libre est reprise.
        assertEquals(StartWorkoutResult.AlreadyInProgress(id), starter.startFree("Séance libre"))
        assertEquals(StartWorkoutResult.AlreadyInProgress(id), StartWorkoutUseCase(db, db.programDao(), db.workoutDao(), TestDb.settings())(p.sessionId))

        // Exercices choisis en séance, séries et repos réglés à la main.
        val squat = adder()(id, p.squat)!!
        val row = adder()(id, p.row)!!
        val first = repo.getWorkout(id)!!.exercises.first { it.exerciseLog.id == squat }.sortedSets.single()
        repo.updateSet(first.copy(actualWeightKg = 70.0, actualReps = 10, restOverrideSec = 150))
        repo.addExtraSet(squat)
        val squatSets = repo.getWorkout(id)!!.exercises.first { it.exerciseLog.id == squat }.sortedSets
        assertEquals(2, squatSets.size)
        assertTrue(squatSets.all { it.actualWeightKg == 70.0 && it.effectiveRestSec == 150 })
        assertEquals(listOf("Squat", "Rowing"), repo.getWorkout(id)!!.sortedExercises.map { it.exerciseLog.exerciseNameSnapshot })
        // Un exercice pas encore commencé se retire.
        assertTrue(repo.removeAddedExercise(row))
        squatSets.forEach { repo.updateSet(it.copy(completed = true, completedAt = 2_000_000L)) }
        repo.finish(id, WorkoutStatus.COMPLETED, endedAt = 3_000_000L)

        val done = repo.getWorkout(id)!!
        assertEquals(WorkoutStatus.COMPLETED, done.workout.status)
        assertEquals(2, done.exercises.single().sets.count { it.completed })
        // Aucun entraînement créé ni modifié.
        assertEquals(before, planTables.associateWith(::count))
        // La séance libre compte dans l'historique de l'exercice (valeurs de départ suivantes).
        val next = start(p.sessionId, now = 10_000_000L)
        val again = adder()(next, p.squat)
        assertNotNull(again)
        val prefill = repo.getWorkout(next)!!.exercises.first { it.exerciseLog.id == again }.sortedSets.single()
        assertEquals(70.0, prefill.actualWeightKg!!, 0.0)
    }
}
