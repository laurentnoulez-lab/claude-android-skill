package be.noulez.body.domain.calc

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.TemporalAdjusters

/** Série réalisée (modèle de calcul). */
data class DoneSet(
    val weightKg: Double?,
    val reps: Int?,
    val durationSec: Int?,
    val completed: Boolean,
    val isWarmup: Boolean,
    val restTakenSec: Int? = null,
)

object OneRepMax {
    const val MAX_REPS = 12

    /** 1RM estimé (Epley) : poids × (1 + reps / 30), uniquement pour 1 ≤ reps ≤ 12 et poids > 0. */
    fun epley(weightKg: Double?, reps: Int?): Double? {
        if (weightKg == null || reps == null || weightKg <= 0.0 || reps < 1 || reps > MAX_REPS) return null
        return (weightKg * (1.0 + reps / 30.0)).roundTo(1)
    }
}

object VolumeCalculator {
    /** Séries prises en compte : réalisées et hors échauffement. */
    fun workingDone(sets: List<DoneSet>) = sets.filter { it.completed && !it.isWarmup }

    /** Volume = Σ poids × reps des séries de travail réalisées. */
    fun volume(sets: List<DoneSet>): Double =
        workingDone(sets).sumOf { (it.weightKg ?: 0.0) * (it.reps ?: 0) }.roundTo(1)

    fun maxWeight(sets: List<DoneSet>): Double? = workingDone(sets).mapNotNull { it.weightKg }.maxOrNull()

    fun bestEstimated1Rm(sets: List<DoneSet>): Double? =
        workingDone(sets).mapNotNull { OneRepMax.epley(it.weightKg, it.reps) }.maxOrNull()

    /** Meilleure série = plus grand produit poids × reps. */
    fun bestSetVolume(sets: List<DoneSet>): Double? =
        workingDone(sets).map { (it.weightKg ?: 0.0) * (it.reps ?: 0) }.filter { it > 0 }.maxOrNull()?.roundTo(1)

    fun bestDuration(sets: List<DoneSet>): Int? = workingDone(sets).mapNotNull { it.durationSec }.maxOrNull()

    fun averageRest(sets: List<DoneSet>): Double? =
        sets.mapNotNull { it.restTakenSec }.takeIf { it.isNotEmpty() }?.average()?.roundTo(0)
}

/** Records personnels d'un exercice. */
data class PersonalRecords(
    val maxWeightKg: Double? = null,
    val best1RmKg: Double? = null,
    val bestSetVolume: Double? = null,
    val bestSessionVolume: Double? = null,
    val bestDurationSec: Int? = null,
)

enum class RecordType { MAX_WEIGHT, ESTIMATED_1RM, SET_VOLUME, DURATION }

data class RecordEvent(
    val date: LocalDate,
    val exerciseId: Long,
    val exerciseName: String,
    val type: RecordType,
    val value: Double,
    val workoutId: Long,
)

/** Une réalisation d'exercice lors d'une séance terminée. */
data class ExerciseSession(
    val workoutId: Long,
    val date: LocalDate,
    val exerciseId: Long,
    val exerciseName: String,
    val sets: List<DoneSet>,
)

object RecordsCalculator {
    fun records(sessions: List<ExerciseSession>): PersonalRecords {
        val all = sessions.flatMap { it.sets }
        return PersonalRecords(
            maxWeightKg = VolumeCalculator.maxWeight(all),
            best1RmKg = VolumeCalculator.bestEstimated1Rm(all),
            bestSetVolume = VolumeCalculator.bestSetVolume(all),
            bestSessionVolume = sessions.map { VolumeCalculator.volume(it.sets) }.filter { it > 0 }.maxOrNull(),
            bestDurationSec = VolumeCalculator.bestDuration(all),
        )
    }

    /**
     * Détecte chronologiquement les records battus. La toute première réalisation d'un exercice
     * n'est pas comptée comme un record (rien à battre).
     */
    fun recordEvents(sessions: List<ExerciseSession>): List<RecordEvent> {
        val events = mutableListOf<RecordEvent>()
        sessions.groupBy { it.exerciseId }.forEach { (_, list) ->
            var best = PersonalRecords()
            var first = true
            list.sortedWith(compareBy({ it.date }, { it.workoutId })).forEach { s ->
                val current = records(listOf(s))
                if (!first) {
                    fun check(type: RecordType, new: Double?, old: Double?) {
                        if (new != null && (old == null || new > old + EPSILON)) {
                            events += RecordEvent(s.date, s.exerciseId, s.exerciseName, type, new, s.workoutId)
                        }
                    }
                    check(RecordType.MAX_WEIGHT, current.maxWeightKg, best.maxWeightKg)
                    check(RecordType.ESTIMATED_1RM, current.best1RmKg, best.best1RmKg)
                    check(RecordType.DURATION, current.bestDurationSec?.toDouble(), best.bestDurationSec?.toDouble())
                }
                best = PersonalRecords(
                    maxWeightKg = maxOfNullable(best.maxWeightKg, current.maxWeightKg),
                    best1RmKg = maxOfNullable(best.best1RmKg, current.best1RmKg),
                    bestSetVolume = maxOfNullable(best.bestSetVolume, current.bestSetVolume),
                    bestDurationSec = maxOfNullable(best.bestDurationSec?.toDouble(), current.bestDurationSec?.toDouble())?.toInt(),
                )
                if (current.maxWeightKg != null || current.bestDurationSec != null) first = false
            }
        }
        return events.sortedByDescending { it.date }
    }

    private fun maxOfNullable(a: Double?, b: Double?): Double? = when {
        a == null -> b
        b == null -> a
        else -> maxOf(a, b)
    }
}

object TrainingStats {
    fun countPerMonth(dates: List<LocalDate>): Map<YearMonth, Int> =
        dates.groupingBy { YearMonth.from(it) }.eachCount().toSortedMap()

    fun weekStart(date: LocalDate): LocalDate = date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

    /** Nombre de séances par semaine (semaine commençant le lundi). */
    fun countPerWeek(dates: List<LocalDate>): Map<LocalDate, Int> =
        dates.groupingBy { weekStart(it) }.eachCount().toSortedMap()

    /**
     * Série de semaines consécutives avec au moins un entraînement, jusqu'à la semaine courante.
     * Si la semaine courante est encore vide, la série reste « vivante » et se compte depuis la
     * semaine précédente.
     */
    fun weekStreak(dates: List<LocalDate>, today: LocalDate): Int {
        val weeks = dates.map { weekStart(it) }.toSet()
        var cursor = weekStart(today)
        if (cursor !in weeks) cursor = cursor.minusWeeks(1)
        var streak = 0
        while (cursor in weeks) {
            streak++
            cursor = cursor.minusWeeks(1)
        }
        return streak
    }

    fun countInMonth(dates: List<LocalDate>, month: YearMonth): Int = dates.count { YearMonth.from(it) == month }
}
