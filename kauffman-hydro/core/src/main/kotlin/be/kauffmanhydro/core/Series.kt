package be.kauffmanhydro.core

import kotlin.math.abs
import kotlin.math.roundToInt

/** Valeur d'une série temporelle (unité native de la série : mm pour une hauteur, m³/s pour un débit). */
data class Point(val t: Long, val v: Double, val qualite: Int? = null)

sealed interface Interpolation {
    /**
     * [ecartMs] : intervalle entre les deux valeurs encadrantes (0 si une valeur tombe exactement à l'instant).
     * [avertissement] : l'intervalle dépasse le seuil paramétré.
     * [qualiteMax] : code qualité SPW le plus élevé (= le moins bon) des valeurs utilisées.
     */
    data class Ok(
        val valeur: Double,
        val tAvant: Long,
        val tApres: Long,
        val ecartMs: Long,
        val exacte: Boolean,
        val avertissement: Boolean,
        val qualiteMax: Int?,
    ) : Interpolation

    /** Aucune valeur antérieure ou égale à l'instant. */
    data object AucuneValeurAvant : Interpolation

    /** Aucune valeur postérieure : la donnée n'est pas encore publiée (complétée plus tard). */
    data object EnAttente : Interpolation
}

object Interpolations {

    /**
     * Interpolation linéaire à l'instant [t] entre les deux valeurs encadrantes de [points]
     * (triés par instant croissant, sans doublon d'instant).
     */
    fun interpoler(points: List<Point>, t: Long, seuilEcartMs: Long): Interpolation {
        if (points.isEmpty()) return Interpolation.AucuneValeurAvant
        // Recherche dichotomique du premier point d'instant >= t
        var lo = 0
        var hi = points.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (points[mid].t < t) lo = mid + 1 else hi = mid
        }
        if (lo < points.size && points[lo].t == t) {
            val p = points[lo]
            return Interpolation.Ok(p.v, p.t, p.t, 0, exacte = true, avertissement = false, qualiteMax = p.qualite)
        }
        if (lo == 0) return Interpolation.AucuneValeurAvant
        if (lo == points.size) return Interpolation.EnAttente
        val a = points[lo - 1]
        val b = points[lo]
        val f = (t - a.t).toDouble() / (b.t - a.t).toDouble()
        val v = a.v + f * (b.v - a.v)
        val ecart = b.t - a.t
        val q = listOfNotNull(a.qualite, b.qualite).maxOrNull()
        return Interpolation.Ok(v, a.t, b.t, ecart, exacte = false, avertissement = ecart > seuilEcartMs, qualiteMax = q)
    }
}

enum class Tendance(val libelle: String, val symbole: String) {
    MONTEE("Montée", "↗"),
    DESCENTE("Descente", "↘"),
    STABLE("Stable", "→"),
    INDETERMINEE("Indéterminée", "?"),
}

data class ResultatTendance(val tendance: Tendance, val variationMmParHeure: Double?)

object Tendances {
    /**
     * Tendance à l'instant [t] calculée sur la durée précédente [dureeMs] (1 h par défaut) :
     * Δ = H(t) − H(t − durée), ramené à l'heure. Stable si |Δ| < [seuilMmParHeure].
     * [points] en mm.
     */
    fun calculer(
        points: List<Point>,
        t: Long,
        seuilMmParHeure: Int,
        seuilEcartMs: Long,
        dureeMs: Long = Temps.HEURE,
    ): ResultatTendance {
        val fin = Interpolations.interpoler(points, t, seuilEcartMs)
        val debut = Interpolations.interpoler(points, t - dureeMs, seuilEcartMs)
        if (fin !is Interpolation.Ok || debut !is Interpolation.Ok) return ResultatTendance(Tendance.INDETERMINEE, null)
        val delta = (fin.valeur - debut.valeur) * (Temps.HEURE.toDouble() / dureeMs)
        val tendance = when {
            abs(delta) < seuilMmParHeure -> Tendance.STABLE
            delta > 0 -> Tendance.MONTEE
            else -> Tendance.DESCENTE
        }
        return ResultatTendance(tendance, delta)
    }
}

/** Arrondi au millimètre d'une valeur interpolée en mm. */
fun Double.versMm(): Int = this.roundToInt()
