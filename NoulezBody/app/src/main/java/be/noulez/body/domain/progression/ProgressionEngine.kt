package be.noulez.body.domain.progression

import be.noulez.body.domain.calc.EPSILON
import be.noulez.body.domain.calc.roundTo
import be.noulez.body.domain.model.MeasureType
import kotlin.math.floor

/** Cible d'une série (planifiée, réalisée la dernière fois ou suggérée). */
data class SetTarget(
    val weightKg: Double?,
    val reps: Int?,
    val durationSec: Int?,
    val restSec: Int,
    val isWarmup: Boolean,
)

/** Série telle qu'elle a été réalisée lors d'une séance passée. */
data class PerformedSet(
    val target: SetTarget,
    val actualWeightKg: Double?,
    val actualReps: Int?,
    val actualDurationSec: Int?,
    val completed: Boolean,
)

/** Réalisation passée d'un exercice (séance terminée). */
data class Performance(val dateMillis: Long, val sets: List<PerformedSet>)

/** Paramètres de l'exercice utiles à la progression. */
data class ExerciseParams(
    val measureType: MeasureType,
    val incrementKg: Double,
    val allowsAddedLoad: Boolean,
    val maxWeightKg: Double? = null,
    val repRange: IntRange = 8..12,
    val durationRange: IntRange = 30..60,
)

/** Paramètres de l'algorithme (réglables dans l'application). */
data class ProgressionConfig(
    val restReductionEnabled: Boolean = false,
    val restStepSec: Int = 5,
    val restFloorSec: Int = 30,
    val durationStepSec: Int = 5,
    val durationAddLoadEnabled: Boolean = true,
    val deloadEnabled: Boolean = true,
    val maxDeloadFraction: Double = 0.10,
)

/** Justification structurée de la suggestion (traduite par l'interface). */
sealed interface ProgressionReason {
    /** Aucune réalisation antérieure : cibles planifiées. */
    data object FirstTime : ProgressionReason

    /** Le programme a été modifié depuis la dernière réalisation : cibles planifiées. */
    data object PlanChanged : ProgressionReason

    /** Au moins une série non réussie : cibles inchangées. */
    data class Consolidate(val failedSets: Int) : ProgressionReason

    /** +1 répétition sur la série [setNumber] (numérotation 1..n de la séance). */
    data class AddRep(val setNumber: Int) : ProgressionReason

    /** +[incrementKg] sur toutes les séries de travail, reps ramenées à [reps]. */
    data class AddLoad(val incrementKg: Double, val reps: Int) : ProgressionReason

    /** Charge maximale autorisée atteinte : repos réduit à [restSec]. */
    data class ReduceRest(val restSec: Int) : ProgressionReason

    /** Charge maximale autorisée atteinte, aucune autre variable à faire progresser. */
    data object AtMaximum : ProgressionReason

    /** Deux échecs consécutifs au même niveau : décharge de [amountKg]. */
    data class Deload(val amountKg: Double) : ProgressionReason

    /** +[seconds] s sur la série [setNumber] (exercice en durée). */
    data class AddDuration(val setNumber: Int, val seconds: Int) : ProgressionReason

    /** Durée maximale atteinte partout : ajout de lest, durée ramenée à [durationSec]. */
    data class AddLoadDuration(val incrementKg: Double, val durationSec: Int) : ProgressionReason
}

data class ProgressionResult(
    /** Cibles proposées pour la séance du jour (même structure que les séries planifiées). */
    val targets: List<SetTarget>,
    /** Base de comparaison (cibles de la dernière réalisation alignées sur le plan). */
    val base: List<SetTarget>,
    val reason: ProgressionReason,
    /** Indices (dans [targets]) des séries modifiées par la suggestion. */
    val changedIndices: Set<Int>,
)

/**
 * Moteur de « double progression » très progressive (§ 5.5 du cahier des charges).
 *
 * Règles :
 * 1. une seule variable progresse à la fois (reps OU charge OU repos OU durée) ;
 * 2. toutes les séries de travail réussies → +1 rep sur la première série sous le maximum de la
 *    fourchette ; si toutes sont au maximum → +1 incrément de charge, reps ramenées à ce qui reste
 *    faisable à la nouvelle charge (effort équivalent, formule d'Epley ; au moins le minimum de la
 *    fourchette — 1.6.4 ; avant : toujours le minimum) ; si la charge
 *    maximale autorisée est atteinte (option) → −5 s de repos sans descendre sous le plancher ;
 * 3. une série échouée → cibles inchangées ;
 * 4. échec sur deux séances consécutives au même niveau → décharge de −1 incrément (≤ 10 %) ;
 * 5. exercices en durée : +5 s sur une série à la fois, puis lest si permis ;
 * 6. les séries d'échauffement ne sont jamais prises en compte.
 */
class ProgressionEngine(private val config: ProgressionConfig = ProgressionConfig()) {

    /**
     * @param planned séries planifiées dans la séance (structure de référence).
     * @param history réalisations passées, la plus récente en premier (déjà filtrées : même séance
     *   si possible, sinon toutes séances confondues).
     * @param planUpdatedAt date de dernière modification du plan ; si postérieure à la dernière
     *   réalisation, le plan prime (l'utilisateur a volontairement changé ses cibles).
     */
    fun suggest(
        planned: List<SetTarget>,
        history: List<Performance>,
        params: ExerciseParams,
        planUpdatedAt: Long? = null,
    ): ProgressionResult {
        val usable = history.filter { p -> p.sets.any { !it.target.isWarmup } }
        val last = usable.firstOrNull() ?: return unchanged(planned, ProgressionReason.FirstTime)
        if (planUpdatedAt != null && planUpdatedAt > last.dateMillis) {
            return unchanged(planned, ProgressionReason.PlanChanged)
        }
        val workingIdx = planned.indices.filter { !planned[it].isWarmup }
        if (workingIdx.isEmpty()) return unchanged(planned, ProgressionReason.FirstTime)

        val lastWorking = last.sets.filter { !it.target.isWarmup }
        val base = planned.toMutableList()
        workingIdx.forEachIndexed { n, idx ->
            val ref = lastWorking.getOrElse(n) { lastWorking.last() }.target
            base[idx] = ref.copy(isWarmup = false)
        }

        val failed = lastWorking.count { !achieved(it, params.measureType) }
        if (failed > 0) {
            if (config.deloadEnabled && usable.size >= 2) {
                val previous = usable[1]
                val prevWorking = previous.sets.filter { !it.target.isWarmup }
                val prevFailed = prevWorking.any { !achieved(it, params.measureType) }
                if (prevFailed && sameLevel(lastWorking, prevWorking)) {
                    deload(base, workingIdx, params)?.let { return it }
                }
            }
            return ProgressionResult(base, base, ProgressionReason.Consolidate(failed), emptySet())
        }

        return when (params.measureType) {
            MeasureType.REPS -> progressReps(base, workingIdx, params)
            MeasureType.DURATION -> progressDuration(base, workingIdx, params)
        }
    }

    private fun progressReps(base: List<SetTarget>, workingIdx: List<Int>, params: ExerciseParams): ProgressionResult {
        val repMax = params.repRange.last
        val firstBelowMax = workingIdx.firstOrNull { (base[it].reps ?: 0) < repMax }
        if (firstBelowMax != null) {
            val targets = base.toMutableList()
            targets[firstBelowMax] = base[firstBelowMax].copy(reps = (base[firstBelowMax].reps ?: 0) + 1)
            return ProgressionResult(targets, base, ProgressionReason.AddRep(firstBelowMax + 1), setOf(firstBelowMax))
        }
        // Toutes les séries au maximum de la fourchette → charge.
        if (wouldExceedMaxWeight(base, workingIdx, params)) return atMaximum(base, workingIdx)
        val targets = base.toMutableList()
        workingIdx.forEach { i ->
            val w = base[i].weightKg ?: 0.0
            val next = (w + params.incrementKg).roundTo(2)
            targets[i] = base[i].copy(weightKg = next, reps = repsAfterLoadIncrease(w, base[i].reps ?: repMax, next, params.repRange))
        }
        val shownReps = targets[workingIdx.first()].reps ?: params.repRange.first
        return ProgressionResult(targets, base, ProgressionReason.AddLoad(params.incrementKg, shownReps), workingIdx.toSet())
    }

    private fun progressDuration(base: List<SetTarget>, workingIdx: List<Int>, params: ExerciseParams): ProgressionResult {
        val durMax = params.durationRange.last
        val step = config.durationStepSec
        val firstBelowMax = workingIdx.firstOrNull { (base[it].durationSec ?: 0) < durMax }
        if (firstBelowMax != null) {
            val current = base[firstBelowMax].durationSec ?: 0
            val next = minOf(current + step, durMax)
            val targets = base.toMutableList()
            targets[firstBelowMax] = base[firstBelowMax].copy(durationSec = next)
            return ProgressionResult(targets, base, ProgressionReason.AddDuration(firstBelowMax + 1, next - current), setOf(firstBelowMax))
        }
        val canAddLoad = config.durationAddLoadEnabled && params.allowsAddedLoad &&
            !wouldExceedMaxWeight(base, workingIdx, params)
        if (canAddLoad) {
            val durMin = params.durationRange.first
            val targets = base.toMutableList()
            workingIdx.forEach { i ->
                targets[i] = base[i].copy(weightKg = ((base[i].weightKg ?: 0.0) + params.incrementKg).roundTo(2), durationSec = durMin)
            }
            return ProgressionResult(targets, base, ProgressionReason.AddLoadDuration(params.incrementKg, durMin), workingIdx.toSet())
        }
        // Lest impossible ou désactivé : on continue d'allonger la durée, une série à la fois.
        val shortest = workingIdx.minBy { base[it].durationSec ?: 0 }
        val targets = base.toMutableList()
        targets[shortest] = base[shortest].copy(durationSec = (base[shortest].durationSec ?: 0) + step)
        return ProgressionResult(targets, base, ProgressionReason.AddDuration(shortest + 1, step), setOf(shortest))
    }

    private fun wouldExceedMaxWeight(base: List<SetTarget>, workingIdx: List<Int>, params: ExerciseParams): Boolean {
        val max = params.maxWeightKg ?: return false
        val heaviest = workingIdx.maxOf { base[it].weightKg ?: 0.0 }
        return heaviest + params.incrementKg > max + EPSILON
    }

    private fun atMaximum(base: List<SetTarget>, workingIdx: List<Int>): ProgressionResult {
        if (config.restReductionEnabled) {
            val floorSec = config.restFloorSec
            val reducible = workingIdx.filter { base[it].restSec > floorSec }
            if (reducible.isNotEmpty()) {
                val targets = base.toMutableList()
                reducible.forEach { i ->
                    targets[i] = base[i].copy(restSec = maxOf(floorSec, base[i].restSec - config.restStepSec))
                }
                return ProgressionResult(
                    targets, base, ProgressionReason.ReduceRest(targets[reducible.first()].restSec), reducible.toSet(),
                )
            }
        }
        return ProgressionResult(base, base, ProgressionReason.AtMaximum, emptySet())
    }

    /** −1 incrément, jamais plus de 10 % de la charge (arrondi au 0,25 kg inférieur). */
    private fun deload(base: List<SetTarget>, workingIdx: List<Int>, params: ExerciseParams): ProgressionResult? {
        val heaviest = workingIdx.maxOf { base[it].weightKg ?: 0.0 }
        if (heaviest <= 0.0) return null
        val amount = deloadAmount(heaviest, params.incrementKg, config.maxDeloadFraction)
        if (amount <= 0.0) return null
        val targets = base.toMutableList()
        workingIdx.forEach { i ->
            val w = base[i].weightKg ?: 0.0
            targets[i] = base[i].copy(weightKg = maxOf(0.0, w - amount).roundTo(2))
        }
        return ProgressionResult(targets, base, ProgressionReason.Deload(amount), workingIdx.toSet())
    }

    private fun achieved(set: PerformedSet, measureType: MeasureType): Boolean {
        if (!set.completed) return false
        val t = set.target
        val weightOk = (set.actualWeightKg ?: 0.0) + EPSILON >= (t.weightKg ?: 0.0)
        return when (measureType) {
            MeasureType.REPS -> weightOk && (set.actualReps ?: 0) >= (t.reps ?: 0)
            MeasureType.DURATION -> weightOk && (set.actualDurationSec ?: 0) >= (t.durationSec ?: 0)
        }
    }

    private fun sameLevel(a: List<PerformedSet>, b: List<PerformedSet>): Boolean {
        if (a.size != b.size) return false
        return a.zip(b).all { (x, y) ->
            sameWeight(x.target.weightKg, y.target.weightKg) &&
                x.target.reps == y.target.reps && x.target.durationSec == y.target.durationSec
        }
    }

    private fun sameWeight(a: Double?, b: Double?) = kotlin.math.abs((a ?: 0.0) - (b ?: 0.0)) < EPSILON

    private fun unchanged(planned: List<SetTarget>, reason: ProgressionReason) =
        ProgressionResult(planned, planned, reason, emptySet())

    companion object {
        /**
         * Répétitions cibles après une hausse de charge (1.6.4) : celles qui demandent le même effort
         * qu'avant, d'après le 1RM estimé (Epley : 1RM = charge × (1 + reps / 30)), arrondies à
         * l'inférieur et bornées à la fourchette. Ex. 120 kg × 15 → 122,5 kg × 14 (et non × 8).
         * Sans charge de départ (poids du corps → premier lest) : minimum de la fourchette.
         */
        fun repsAfterLoadIncrease(weightKg: Double, reps: Int, newWeightKg: Double, range: IntRange): Int {
            if (weightKg <= EPSILON || newWeightKg <= weightKg) return range.first
            val oneRm = weightKg * (1 + reps / 30.0)
            val estimate = floor(30.0 * (oneRm / newWeightKg - 1) + EPSILON).toInt()
            return estimate.coerceIn(range.first, maxOf(range.first, minOf(range.last, reps - 1)))
        }

        /** Montant de décharge : min(incrément, 10 % de la charge), arrondi au 0,25 kg inférieur. */
        fun deloadAmount(heaviestKg: Double, incrementKg: Double, maxFraction: Double): Double {
            val raw = minOf(incrementKg, heaviestKg * maxFraction)
            return floor(raw * 4.0 + EPSILON) / 4.0
        }
    }
}
