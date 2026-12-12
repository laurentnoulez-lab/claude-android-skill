package be.noulez.body.domain.usecase

import be.noulez.body.core.toLocalDate
import be.noulez.body.data.db.entity.WorkoutWithExercises
import be.noulez.body.data.repository.WorkoutRepository
import be.noulez.body.data.repository.toDoneSet
import be.noulez.body.data.repository.toExerciseSession
import be.noulez.body.domain.calc.EPSILON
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
)

/** Récapitulatif de fin de séance : durée, volume, séries, records battus, comparaison. */
class WorkoutSummaryUseCase @Inject constructor(private val workoutRepository: WorkoutRepository) {

    suspend operator fun invoke(workoutId: Long): WorkoutSummary? {
        val workout = workoutRepository.getWorkout(workoutId) ?: return null
        val totals = totals(workout)
        val records = mutableListOf<RecordEvent>()
        val date = workout.workout.startedAt.toLocalDate()
        workout.sortedExercises.filter { !it.exerciseLog.skipped }.forEach { ex ->
            val before = workoutRepository.getPerformances(ex.exerciseLog.exerciseId)
                .filter { it.workoutStartedAt < workout.workout.startedAt }
                .map { it.toExerciseSession() }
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
        return WorkoutSummary(workout, totals, records, previous)
    }

    companion object {
        fun totals(workout: WorkoutWithExercises): WorkoutTotals {
            val sets = workout.exercises.flatMap { e -> e.sets.map { it.toDoneSet() } }
            val end = workout.workout.endedAt ?: System.currentTimeMillis()
            return WorkoutTotals(
                durationMs = (end - workout.workout.startedAt).coerceAtLeast(0),
                volume = VolumeCalculator.volume(sets),
                setCount = VolumeCalculator.workingDone(sets).size,
            )
        }
    }
}
