package be.noulez.body.domain.calc

/** Sens de l'évolution d'une performance par rapport à la séance précédente. */
enum class Trend { UP, SAME, DOWN }

/** Performance d'une série (valeurs réalisées). */
data class SetPerf(val weightKg: Double?, val reps: Int?, val durationSec: Int?)

/** Bilan d'un exercice par rapport à la dernière réalisation. */
data class ExerciseTrend(val up: Int, val same: Int, val down: Int, val missing: Int) {
    /** Objectif de la méthode : progresser ou au moins maintenir (aucune série en baisse ni manquante). */
    val objectiveMet: Boolean get() = down == 0 && missing == 0
    val overall: Trend get() = when {
        !objectiveMet -> Trend.DOWN
        up > 0 -> Trend.UP
        else -> Trend.SAME
    }
}

/**
 * Comparaison série par série avec la séance précédente (séries de travail réalisées, dans l'ordre).
 * Règle (identique à la logique de progression) : la charge prime, puis les répétitions ou la durée.
 * Ex. 42,5 kg × 8 après 40 kg × 12 = progression (charge augmentée).
 */
object ProgressComparator {
    fun compare(current: SetPerf, previous: SetPerf, isDuration: Boolean): Trend {
        val w = (current.weightKg ?: 0.0) - (previous.weightKg ?: 0.0)
        if (w > EPSILON) return Trend.UP
        if (w < -EPSILON) return Trend.DOWN
        val d = if (isDuration) (current.durationSec ?: 0) - (previous.durationSec ?: 0)
        else (current.reps ?: 0) - (previous.reps ?: 0)
        return when {
            d > 0 -> Trend.UP
            d < 0 -> Trend.DOWN
            else -> Trend.SAME
        }
    }

    /** Bilan d'un exercice ; [previous] vide → null (première réalisation, rien à comparer). */
    fun exercise(current: List<SetPerf>, previous: List<SetPerf>, isDuration: Boolean): ExerciseTrend? {
        if (previous.isEmpty()) return null
        val trends = current.zip(previous) { c, p -> compare(c, p, isDuration) }
        return ExerciseTrend(
            up = trends.count { it == Trend.UP },
            same = trends.count { it == Trend.SAME },
            down = trends.count { it == Trend.DOWN },
            missing = (previous.size - current.size).coerceAtLeast(0),
        )
    }
}
