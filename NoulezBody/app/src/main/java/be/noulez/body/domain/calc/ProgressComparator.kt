package be.noulez.body.domain.calc

import be.noulez.body.data.db.entity.SetLogEntity
/** Sens de l'évolution d'une performance par rapport à la séance précédente. */
enum class Trend { UP, SAME, DOWN }

/**
 * Performance d'une série (valeurs réalisées).
 * [restBeforeSec] : repos pris juste avant la série (null si inconnu, p. ex. première série).
 * [rpe] : effort perçu saisi (échelle 1–10 fondée sur les répétitions en réserve), null si absent.
 */
data class SetPerf(val weightKg: Double?, val reps: Int?, val durationSec: Int?, val restBeforeSec: Int? = null, val rpe: Int? = null)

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
 *
 * Trois leviers de progression (1.6.2) :
 * - **charge** plus lourde (double progression : +charge, répétitions ramenées au bas de la fourchette) ;
 * - **travail** plus grand : tonnage charge × répétitions (ou charge × durée ; répétitions ou durée
 *   seules sans charge) ;
 * - **repos** plus court avant la série (repos réellement pris, à [REST_TOLERANCE_SEC] près).
 *
 * Règle :
 * - repos plus long : « en baisse » si ni la charge ni le travail n'augmentent, sinon « maintenu »
 *   (gain obtenu avec plus de repos) ;
 * - repos égal ou plus court : « progression » si la charge ou le travail augmente, ou si le travail
 *   est égal avec moins de repos ou avec un effort perçu (RPE) plus faible d'au moins 1 point ; « maintenu » si le travail est égal (ou moindre mais avec moins de
 *   repos) ; « en baisse » si le travail diminue sans charge plus lourde ni repos plus court.
 *
 * Ex. 40 kg × 10 après 45 kg × 6 (400 > 270), même repos = progression ;
 * 40 kg × 10 après 40 kg × 10 avec 15 s de repos en moins = progression.
 */
object ProgressComparator {
    /** Écart de repos négligeable (appui sur « Passer », arrondi du minuteur). */
    const val REST_TOLERANCE_SEC = 5

    /** Écart d'effort perçu significatif (1 point = 1 répétition en réserve). */
    const val RPE_MIN_DIFF = 1

    fun compare(current: SetPerf, previous: SetPerf, isDuration: Boolean): Trend {
        val cw = current.weightKg ?: 0.0
        val pw = previous.weightKg ?: 0.0
        val heavier = cw - pw > EPSILON
        // Lest ajouté ou retiré (poids du corps inconnu) : tonnages non comparables, la charge prime.
        val work = if ((cw > EPSILON) != (pw > EPSILON)) (if (heavier) 1 else -1)
        else sign(work(current, isDuration) - work(previous, isDuration))
        val rest = restSign(current.restBeforeSec, previous.restBeforeSec)
        return when {
            rest > 0 -> if (heavier || work > 0) Trend.SAME else Trend.DOWN
            heavier || work > 0 -> Trend.UP
            work == 0 -> if (rest < 0 || easier(current, previous)) Trend.UP else Trend.SAME
            else -> if (rest < 0) Trend.SAME else Trend.DOWN
        }
    }

    /** Travail d'une série : charge × répétitions (ou × durée) ; sans charge, répétitions ou durée. */
    fun work(p: SetPerf, isDuration: Boolean): Double {
        val amount = (if (isDuration) p.durationSec else p.reps)?.toDouble() ?: 0.0
        val w = p.weightKg ?: 0.0
        return if (w > EPSILON) w * amount else amount
    }

    /**
     * Même travail, même repos, mais effort perçu plus faible d'au moins [RPE_MIN_DIFF] point
     * (au moins une répétition de plus en réserve) : progression (1.6.3). L'inverse (RPE plus
     * élevé) n'est pas compté en baisse : l'estimation de l'effort est moins fiable que les
     * charges et répétitions mesurées, et la performance a été reproduite.
     */
    private fun easier(current: SetPerf, previous: SetPerf): Boolean {
        val c = current.rpe ?: return false
        val p = previous.rpe ?: return false
        return p - c >= RPE_MIN_DIFF
    }

    private fun sign(d: Double): Int = when {
        d > EPSILON -> 1
        d < -EPSILON -> -1
        else -> 0
    }

    private fun restSign(current: Int?, previous: Int?): Int {
        if (current == null || previous == null) return 0
        val d = current - previous
        return when {
            d > REST_TOLERANCE_SEC -> 1
            d < -REST_TOLERANCE_SEC -> -1
            else -> 0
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

    /**
     * Séries de travail réalisées d'un exercice, avec le repos pris juste avant chacune : repos
     * mesuré par le minuteur après la série précédente (échauffement compris), sinon repos prévu.
     * Première série de l'exercice : repos inconnu. [sortedSets] : toutes les séries, dans l'ordre.
     */
    fun workingPerfs(sortedSets: List<SetLogEntity>, loadAllowed: Boolean = true): List<Pair<SetLogEntity, SetPerf>> =
        sortedSets.mapIndexedNotNull { i, s ->
            if (!s.completed || s.isWarmup) return@mapIndexedNotNull null
            val before = sortedSets.getOrNull(i - 1)?.takeIf { it.completed }?.let { it.restTakenSec ?: it.effectiveRestSec }
            s to SetPerf(if (loadAllowed) s.actualWeightKg else null, s.actualReps, s.actualDurationSec, before, s.rpe)
        }
}
