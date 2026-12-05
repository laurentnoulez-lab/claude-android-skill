package be.kauffmanhydro.core

import kotlin.math.abs

enum class TypeAnomalie(val libelle: String) {
    TROU_SERVEUR("Trou dans les données publiées"),
    COLLECTE_RETARDEE("Collecte retardée (téléphone hors ligne ou mis en veille)"),
    VALEUR_DOUTEUSE_SPW("Valeur signalée douteuse par le SPW"),
    SAUT_SUSPECT("Variation brusque suspecte"),
    ZERO_DIFFERENT("Zéro d'échelle publié différent du zéro paramétré"),
    ECHEC_COLLECTE("Échec de collecte"),
}

data class AnomalieDetectee(
    val type: TypeAnomalie,
    val debut: Long,
    val fin: Long,
    val detail: String,
)

/**
 * Détection des anomalies sur un lot de valeurs nouvellement reçues.
 * Les valeurs ne sont **jamais** modifiées : elles sont seulement signalées.
 */
object Anomalies {
    /** Codes qualité SPW : 205/210 « douteux », 253 « valeurs fantômes ». */
    val CODES_DOUTEUX = setOf(205, 210, 253)

    /**
     * @param precedente dernière valeur déjà connue avant le lot (contexte), ou null.
     * @param valeurs lot trié par instant croissant.
     * @param seuilSaut variation (unité de la série) au-delà de laquelle un saut entre deux valeurs
     *        rapprochées (≤ 15 min) est suspect ; null pour ne pas tester (débits).
     * @param unite texte de l'unité pour les messages.
     */
    fun detecter(precedente: Point?, valeurs: List<Point>, seuilSaut: Double?, unite: String, formater: (Double) -> String): List<AnomalieDetectee> {
        val res = mutableListOf<AnomalieDetectee>()
        var prev = precedente
        var pasPrec: Long? = null
        var debutDouteux: Long? = null
        var finDouteux: Long? = null
        var nbDouteux = 0
        fun cloreDouteux() {
            if (debutDouteux != null) {
                res += AnomalieDetectee(TypeAnomalie.VALEUR_DOUTEUSE_SPW, debutDouteux!!, finDouteux!!, "$nbDouteux valeur(s) avec un code qualité douteux")
                debutDouteux = null; finDouteux = null; nbDouteux = 0
            }
        }
        for (p in valeurs) {
            if (p.qualite != null && p.qualite in CODES_DOUTEUX) {
                if (debutDouteux == null) debutDouteux = p.t
                finDouteux = p.t; nbDouteux++
            } else cloreDouteux()
            val pr = prev
            if (pr != null) {
                val dt = p.t - pr.t
                // Pas attendu : 5 min en haute résolution, 1 h pour l'historique ancien.
                val attendu = (pasPrec ?: dt).coerceAtMost(Temps.HEURE)
                val seuilTrou = if (attendu <= 10 * Temps.MINUTE) 30 * Temps.MINUTE else 3 * Temps.HEURE
                if (dt > seuilTrou) {
                    res += AnomalieDetectee(TypeAnomalie.TROU_SERVEUR, pr.t, p.t, "Aucune valeur publiée pendant ${Temps.duree(dt)}")
                } else {
                    pasPrec = dt
                }
                if (seuilSaut != null && dt <= 15 * Temps.MINUTE && abs(p.v - pr.v) > seuilSaut) {
                    res += AnomalieDetectee(
                        TypeAnomalie.SAUT_SUSPECT, pr.t, p.t,
                        "Variation de ${formater(p.v - pr.v)} $unite en ${Temps.duree(dt)}",
                    )
                }
            }
            prev = p
        }
        cloreDouteux()
        return res
    }

    /**
     * Contrôle de la cote publiée par le SPW (« Absolute Value ») par rapport à la cote calculée
     * avec le zéro paramétré (version valide à l'instant). Tolérance 1 mm.
     */
    fun controleZero(t: Long, hauteurMm: Int, cotePublieeMm: Int, zero: VersionZero?): AnomalieDetectee? {
        if (zero == null) return null
        val calc = zero.valeurMm + hauteurMm
        return if (abs(calc - cotePublieeMm) > 1) {
            AnomalieDetectee(
                TypeAnomalie.ZERO_DIFFERENT, t, t,
                "Cote publiée ${Longueurs.texte(cotePublieeMm, 3)} m ≠ cote calculée ${Longueurs.texte(calc, 3)} m " +
                    "(zéro paramétré ${Longueurs.texte(zero.valeurMm, 3)} m, écart ${Longueurs.texte(cotePublieeMm - calc, 3, signe = true)} m)",
            )
        } else null
    }
}
