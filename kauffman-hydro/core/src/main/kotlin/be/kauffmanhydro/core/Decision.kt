package be.kauffmanhydro.core

import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Règle « Faut-il aller mesurer maintenant ? » :
 * cote actuelle C à la station ; fenêtre [C − largeur/2 ; C + largeur/2], bornes incluses.
 * Calcul exact en mm entiers : une mesure de cote M est dans la fenêtre si 2·|M − C| ≤ largeur.
 */
data class ResultatFenetre(
    val coteMm: Int,
    val largeurMm: Int,
    val nbMesures: Int,
) {
    val basseMm: Double get() = coteMm - largeurMm / 2.0
    val hauteMm: Double get() = coteMm + largeurMm / 2.0
    val mesureDisponible: Boolean get() = nbMesures > 0
    val message: String
        get() = if (mesureDisponible) "Mesure déjà disponible pour ce niveau" else "Aucune mesure à ce niveau : allez mesurer"
}

object Fenetre {
    fun evaluer(coteMm: Int, largeurMm: Int, cotesMesuresMm: Collection<Int>): ResultatFenetre {
        require(largeurMm > 0) { "Largeur de fenêtre nulle" }
        val n = cotesMesuresMm.count { 2L * abs(it.toLong() - coteMm) <= largeurMm }
        return ResultatFenetre(coteMm, largeurMm, n)
    }

    /** Tranche fixe (alignée sur les multiples de la largeur) contenant la cote. */
    fun tranche(coteMm: Int, largeurMm: Int): Long = Math.floorDiv(coteMm.toLong(), largeurMm.toLong())
}

data class Tranche(
    val index: Long,
    val basseMm: Int,
    val hauteMm: Int,
    val dureeObserveeS: Long,
    val pourcentTemps: Double,
    val nbMesures: Int,
    val rare: Boolean,
)

object Couverture {
    /**
     * Construit le tableau de couverture.
     * @param dureeParTranche durée observée (s) à la station par index de tranche.
     * @param cotesMesuresMm cotes station associées aux mesures de terrain.
     * @param seuilRarePct tranche « rare » (hautes eaux) si moins de ce pourcentage du temps observé.
     * Tranches triées de la plus haute à la plus basse.
     */
    fun construire(
        largeurMm: Int,
        dureeParTranche: Map<Long, Long>,
        cotesMesuresMm: Collection<Int>,
        seuilRarePct: Double,
    ): List<Tranche> {
        val mesuresParTranche = cotesMesuresMm.groupingBy { Fenetre.tranche(it, largeurMm) }.eachCount()
        val indices = dureeParTranche.filterValues { it > 0 }.keys + mesuresParTranche.keys
        if (indices.isEmpty()) return emptyList()
        val total = dureeParTranche.values.sum().coerceAtLeast(1)
        val min = indices.min()
        val max = indices.max()
        return (max downTo min).map { k ->
            val d = dureeParTranche[k] ?: 0L
            val pct = 100.0 * d / total
            Tranche(
                index = k,
                basseMm = (k * largeurMm).toInt(),
                hauteMm = ((k + 1) * largeurMm).toInt(),
                dureeObserveeS = d,
                pourcentTemps = pct,
                nbMesures = mesuresParTranche[k] ?: 0,
                rare = d > 0 && pct < seuilRarePct,
            )
        }
    }
}

/** Régression linéaire y = a·x + b par les moindres carrés. */
data class Regression(val pente: Double, val ordonnee: Double, val r2: Double, val n: Int) {
    fun y(x: Double) = pente * x + ordonnee
}

object Regressions {
    fun calculer(xs: List<Double>, ys: List<Double>): Regression? {
        require(xs.size == ys.size)
        val n = xs.size
        if (n < 2) return null
        val mx = xs.average()
        val my = ys.average()
        var sxx = 0.0; var sxy = 0.0; var syy = 0.0
        for (i in 0 until n) {
            val dx = xs[i] - mx; val dy = ys[i] - my
            sxx += dx * dx; sxy += dx * dy; syy += dy * dy
        }
        if (sxx == 0.0) return null
        val a = sxy / sxx
        val b = my - a * mx
        val r2 = if (syy == 0.0) 1.0 else (sxy * sxy) / (sxx * syy)
        return Regression(a, b, r2, n)
    }
}

/** Heures de silence des notifications (heure belge), éventuellement à cheval sur minuit. */
object Silence {
    fun actif(minutesActuelles: Int, debutMin: Int, finMin: Int): Boolean = when {
        debutMin == finMin -> false
        debutMin < finMin -> minutesActuelles in debutMin until finMin
        else -> minutesActuelles >= debutMin || minutesActuelles < finMin
    }
}

/**
 * Anti-répétition des notifications « à mesurer » : une seule notification par tranche fixe ;
 * la tranche n'est réarmée que si le niveau l'a quittée depuis au moins [rearmementMs].
 * Pendant les heures de silence rien n'est envoyé ni mémorisé : la notification part
 * à la fin du silence si la situation dure.
 */
@Serializable
data class SuiviTranche(val notifieeA: Long, val quitteeA: Long? = null)

@Serializable
data class EtatNotifications(
    val tranches: Map<Long, SuiviTranche> = emptyMap(),
    val trancheCourante: Long? = null,
)

object DecisionNotification {
    data class Resultat(val notifier: Boolean, val etat: EtatNotifications)

    fun evaluer(
        etat: EtatNotifications,
        maintenant: Long,
        tranche: Long,
        aMesurer: Boolean,
        enSilence: Boolean,
        rearmementMs: Long,
    ): Resultat {
        val suivis = etat.tranches.toMutableMap()
        val precedente = etat.trancheCourante
        if (precedente != null && precedente != tranche) {
            suivis[precedente]?.let { if (it.quitteeA == null) suivis[precedente] = it.copy(quitteeA = maintenant) }
        }
        suivis[tranche]?.let { s ->
            if (s.quitteeA != null) {
                if (maintenant - s.quitteeA >= rearmementMs) suivis.remove(tranche) else suivis[tranche] = s.copy(quitteeA = null)
            }
        }
        val notifier = aMesurer && !enSilence && suivis[tranche] == null
        if (notifier) suivis[tranche] = SuiviTranche(notifieeA = maintenant)
        // Nettoyage : les tranches quittées depuis longtemps sont réarmées de toute façon
        suivis.entries.removeAll { (k, s) -> k != tranche && s.quitteeA != null && maintenant - s.quitteeA >= rearmementMs }
        return Resultat(notifier, EtatNotifications(suivis, tranche))
    }
}

/**
 * Graduations « rondes » pour les axes des graphiques. Elles **encadrent** l'intervalle demandé
 * (première ≤ min, dernière ≥ max) : utilisées comme bornes d'axe, aucun point n'est coupé.
 */
object Graduations {
    fun calculer(min: Double, max: Double, nbVise: Int = 5): List<Double> {
        if (!min.isFinite() || !max.isFinite()) return emptyList()
        var lo = minOf(min, max); var hi = maxOf(min, max)
        if (hi - lo < 1e-9) { lo -= 0.05; hi += 0.05 }
        val brut = (hi - lo) / nbVise.coerceAtLeast(1)
        val p = Math.pow(10.0, Math.floor(Math.log10(brut)))
        val f = brut / p
        val pas = when { f < 1.5 -> 1.0; f < 3.0 -> 2.0; f < 7.0 -> 5.0; else -> 10.0 } * p
        val premier = Math.floor(lo / pas + 1e-9).toLong()
        val dernier = Math.ceil(hi / pas - 1e-9).toLong()
        return (premier..dernier).map { it * pas }
    }
}

/** Écart-type (utilitaire statistique). */
fun ecartType(v: List<Double>): Double {
    if (v.size < 2) return 0.0
    val m = v.average()
    return sqrt(v.sumOf { (it - m) * (it - m) } / (v.size - 1))
}
