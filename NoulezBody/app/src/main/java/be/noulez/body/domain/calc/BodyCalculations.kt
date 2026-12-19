package be.noulez.body.domain.calc

import java.time.LocalDate
import java.time.Period

/** Catégories d'IMC pour adultes selon la classification de l'OMS. */
enum class BmiCategory { UNDERWEIGHT, NORMAL, OVERWEIGHT, OBESE }

object BmiCalculator {
    /** IMC = poids (kg) / taille (m)², arrondi à 1 décimale. `null` si taille ou poids invalide. */
    fun bmi(weightKg: Double?, heightCm: Double?): Double? {
        if (weightKg == null || heightCm == null || weightKg <= 0.0 || heightCm <= 0.0) return null
        val heightM = heightCm / 100.0
        return (weightKg / (heightM * heightM)).roundTo(1)
    }

    /**
     * Classification OMS adultes : < 18,5 insuffisance pondérale ; 18,5–24,9 corpulence normale ;
     * 25–29,9 surpoids ; ≥ 30 obésité. Appliquée à l'IMC arrondi à 1 décimale.
     */
    fun category(bmi: Double): BmiCategory = when {
        bmi < 18.5 -> BmiCategory.UNDERWEIGHT
        bmi < 25.0 -> BmiCategory.NORMAL
        bmi < 30.0 -> BmiCategory.OVERWEIGHT
        else -> BmiCategory.OBESE
    }

    /** Bornes des bandes OMS utilisées pour le fond du graphique IMC. */
    val bands: List<Pair<BmiCategory, ClosedFloatingPointRange<Double>>> = listOf(
        BmiCategory.UNDERWEIGHT to 0.0..18.5,
        BmiCategory.NORMAL to 18.5..25.0,
        BmiCategory.OVERWEIGHT to 25.0..30.0,
        BmiCategory.OBESE to 30.0..100.0,
    )
}

object AgeCalculator {
    fun age(birthDate: LocalDate?, today: LocalDate): Int? {
        if (birthDate == null || birthDate.isAfter(today)) return null
        return Period.between(birthDate, today).years
    }
}

/** Une mesure de poids datée (modèle de calcul indépendant de Room). */
data class WeightPoint(val date: LocalDate, val weightKg: Double)

/** Écarts de poids et d'IMC calculés à partir de l'historique des pesées. */
data class WeightDeltas(
    val latest: WeightPoint?,
    val previous: WeightPoint?,
    val deltaSincePreviousKg: Double?,
    val deltaSinceFirstKg: Double?,
    val delta30DaysKg: Double?,
    val bmiLatest: Double?,
    val deltaBmiSincePrevious: Double?,
)

object WeightDeltaCalculator {
    /**
     * @param points pesées (ordre quelconque)
     * L'écart « sur 30 jours » compare la dernière mesure à la mesure la plus récente datant d'au
     * moins 30 jours avant elle ; à défaut, à la plus ancienne mesure des 30 derniers jours.
     */
    fun compute(points: List<WeightPoint>, heightCm: Double?): WeightDeltas {
        val sorted = points.sortedBy { it.date }
        val latest = sorted.lastOrNull()
        val previous = if (sorted.size >= 2) sorted[sorted.size - 2] else null
        val first = sorted.firstOrNull()
        val deltaPrev = if (latest != null && previous != null) (latest.weightKg - previous.weightKg).roundTo(1) else null
        val deltaFirst = if (latest != null && first != null && sorted.size >= 2) (latest.weightKg - first.weightKg).roundTo(1) else null
        val delta30 = latest?.let { l ->
            val limit = l.date.minusDays(30)
            val ref = sorted.lastOrNull { !it.date.isAfter(limit) }
                ?: sorted.firstOrNull { !it.date.isBefore(limit) && it != l }
            ref?.let { (l.weightKg - it.weightKg).roundTo(1) }
        }
        val bmiLatest = BmiCalculator.bmi(latest?.weightKg, heightCm)
        val bmiPrev = BmiCalculator.bmi(previous?.weightKg, heightCm)
        val deltaBmi = if (bmiLatest != null && bmiPrev != null) (bmiLatest - bmiPrev).roundTo(1) else null
        return WeightDeltas(latest, previous, deltaPrev, deltaFirst, delta30, bmiLatest, deltaBmi)
    }

    /** Moyenne mobile sur [window] mesures (les premières valeurs utilisent les mesures disponibles). */
    fun movingAverage(values: List<Double>, window: Int = 7): List<Double> =
        values.indices.map { i ->
            val from = maxOf(0, i - window + 1)
            values.subList(from, i + 1).average().roundTo(2)
        }
}
