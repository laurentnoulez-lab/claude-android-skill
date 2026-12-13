package be.noulez.body.domain.usecase

import be.noulez.body.core.toLocalDate
import be.noulez.body.data.db.entity.WorkoutWithExercises
import be.noulez.body.data.repository.WorkoutRepository
import be.noulez.body.data.repository.toDoneSet
import be.noulez.body.data.repository.toExerciseSession
import be.noulez.body.data.db.entity.SetLogEntity
import be.noulez.body.domain.calc.EPSILON
import be.noulez.body.domain.calc.ExerciseTrend
import be.noulez.body.domain.calc.ProgressComparator
import be.noulez.body.domain.calc.SetPerf
import be.noulez.body.domain.model.MeasureType
import be.noulez.body.domain.calc.RecordEvent
import be.noulez.body.domain.calc.RecordType
import be.noulez.body.domain.calc.RecordsCalculator
import be.noulez.body.domain.calc.VolumeCalculator
import javax.inject.Inject

data class WorkoutTotals(val durationMs: Long, val volume: Double, val setCount: Int)

data class WorkoutSummary(
    val workout: WorkoutWithExercises,
    val totals: WorkoutTotals,
    val records: List<RecordEvent>,
    /** Séance précédente identique (même séance du programme), si elle existe. */
    val previousTotals: WorkoutTotals?,
    /** Progression de chaque exercice par rapport à sa dernière réalisation (clé : exercice de séance). */
    val trends: Map<Long, ExerciseTrend> = emptyMap(),
)

/** Récapitulatif de fin de séance : durée, volume, séries, records battus, comparaison. */
class WorkoutSummaryUseCase @Inject constructor(private val workoutRepository: WorkoutRepository) {

    suspend operator fun invoke(workoutId: Long): WorkoutSummary? {
        val workout = workoutRepository.getWorkout(workoutId) ?: return null
        val totals = totals(workout)
        val records = mutableListOf<RecordEvent>()
        val trends = mutableMapOf<Long, ExerciseTrend>()
        val date = workout.workout.startedAt.toLocalDate()
        workout.sortedExercises.filter { !it.exerciseLog.skipped }.forEach { ex ->
            val beforeRows = workoutRepository.getPerformances(ex.exerciseLog.exerciseId)
                .filter { it.workoutStartedAt < workout.workout.startedAt }
            beforeRows.maxByOrNull { it.workoutStartedAt }?.let { last ->
                fun perf(s: SetLogEntity) = SetPerf(s.actualWeightKg, s.actualReps, s.actualDurationSec)
                ProgressComparator.exercise(
                    ex.sortedSets.filter { it.completed && !it.isWarmup }.map(::perf),
                    last.sortedSets.filter { it.completed && !it.isWarmup }.map(::perf),
                    ex.exerciseLog.measureTypeSnapshot == MeasureType.DURATION,
                )?.let { trends[ex.exerciseLog.id] = it }
            }
            val before = beforeRows.map { it.toExerciseSession() }
            if (before.isEmpty()) return@forEach
            val old = RecordsCalculator.records(before)
            val sets = ex.sortedSets.map { it.toDoneSet() }
            fun check(type: RecordType, new: Double?, prev: Double?) {
                if (new != null && (prev == null || new > prev + EPSILON)) {
                    records += RecordEvent(date, ex.exerciseLog.exerciseId, ex.exerciseLog.exerciseNameSnapshot, type, new, workoutId)
                }
            }
            check(RecordType.MAX_WEIGHT, VolumeCalculator.maxWeight(sets), old.maxWeightKg)
            check(RecordType.ESTIMATED_1RM, VolumeCalculator.bestEstimated1Rm(sets), old.best1RmKg)
            check(RecordType.SET_VOLUME, VolumeCalculator.bestSetVolume(sets), old.bestSetVolume)
            check(RecordType.DURATION, VolumeCalculator.bestDuration(sets)?.toDouble(), old.bestDurationSec?.toDouble())
        }
        val previous = workout.workout.sessionId?.let { sid ->
            workoutRepository.getPreviousCompletedForSession(sid, workout.workout.startedAt)
        }?.let { workoutRepository.getWorkout(it.id) }?.let { totals(it) }
        return WorkoutSummary(workout, totals, records, previous, trends)
    }

    companion object {
        fun totals(workout: WorkoutWithExercises): WorkoutTotals {
            val sets = workout.exercises.flatMap { e -> e.sets.map { it.toDoneSet() } }
            return WorkoutTotals(
                durationMs = workout.workout.activeDurationMs(),
                volume = VolumeCalculator.volume(sets),
                setCount = VolumeCalculator.workingDone(sets).size,
            )
        }
    }
}
