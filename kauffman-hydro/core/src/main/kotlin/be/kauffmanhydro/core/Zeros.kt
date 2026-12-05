package be.kauffmanhydro.core

/**
 * Version d'un zéro (zéro de la règle de terrain ou zéro d'échelle d'une station).
 * Une version est valable à partir de [valideDepuis] (UTC, ms) jusqu'à la version suivante.
 * [valeurMm] est la valeur **actuelle** de la version (éventuellement corrigée).
 */
data class VersionZero(
    val id: Long,
    val valeurMm: Int,
    val valideDepuis: Long,
    val libelle: String = "",
)

enum class ModeMesure(val libelle: String) {
    ABSOLU("Absolu (GPS)"),
    RELATIF("Relatif (règle)"),
}

/** Lien entre une mesure relative et la version du zéro utilisée (figée à l'encodage). */
data class LienMesure(
    val mesureId: String,
    val instant: Long,
    val versionId: Long,
    val lectureMm: Int,
)

object Zeros {

    /** Version valide à l'instant [t] : celle dont la date de début est la plus récente sans dépasser [t]. */
    fun versionValideA(versions: Collection<VersionZero>, t: Long): VersionZero? =
        versions.filter { it.valideDepuis <= t }.maxByOrNull { it.valideDepuis }

    /** Contrôle avant création d'une nouvelle version. Retourne un message d'erreur ou null. */
    fun controlerNouvelleVersion(versions: Collection<VersionZero>, valideDepuis: Long): String? =
        if (versions.any { it.valideDepuis == valideDepuis }) {
            "Une version commence déjà à cette date et heure. Pour modifier sa valeur, utilisez « Corriger »."
        } else null

    /**
     * Mesures dont la version liée n'est plus celle qui serait valide à leur date
     * (cas d'une nouvelle version antidatée, ou d'une mesure dont la date a été modifiée).
     * Ces mesures ne sont jamais rattachées automatiquement : l'utilisateur décide.
     */
    data class Conflit(val mesureId: String, val instant: Long, val versionLiee: Long, val versionValide: Long?)

    fun conflits(versions: Collection<VersionZero>, liens: Collection<LienMesure>): List<Conflit> =
        liens.mapNotNull { l ->
            val valide = versionValideA(versions, l.instant)
            if (valide?.id != l.versionId) Conflit(l.mesureId, l.instant, l.versionId, valide?.id) else null
        }.sortedBy { it.instant }

    /**
     * Mesures qui deviendraient en conflit si une nouvelle version commençant à [valideDepuis]
     * était créée (mesures postérieures liées à une version antérieure).
     */
    fun conflitsSiNouvelleVersion(versions: Collection<VersionZero>, valideDepuis: Long, liens: Collection<LienMesure>): List<Conflit> {
        val simulees = versions + VersionZero(id = Long.MIN_VALUE, valeurMm = 0, valideDepuis = valideDepuis)
        return conflits(simulees, liens)
    }

    data class Impact(val mesureId: String, val instant: Long, val avantMm: Int, val apresMm: Int)

    data class PlanCorrection(
        val versionId: Long,
        val ancienneValeurMm: Int,
        val nouvelleValeurMm: Int,
        val impacts: List<Impact>,
    ) {
        val ecartMm: Int get() = nouvelleValeurMm - ancienneValeurMm
    }

    /**
     * Prépare la correction d'une version erronée : seules les mesures **liées à cette version**
     * sont impactées ; leur altitude passe de (ancienne valeur + lecture) à (nouvelle valeur + lecture).
     * Le plan est présenté à l'utilisateur pour confirmation explicite avant application.
     */
    fun planCorrection(version: VersionZero, nouvelleValeurMm: Int, liens: Collection<LienMesure>): PlanCorrection {
        val impacts = liens.filter { it.versionId == version.id }
            .sortedBy { it.instant }
            .map { Impact(it.mesureId, it.instant, version.valeurMm + it.lectureMm, nouvelleValeurMm + it.lectureMm) }
        return PlanCorrection(version.id, version.valeurMm, nouvelleValeurMm, impacts)
    }
}

object Altitudes {
    /**
     * Altitude absolue au site (mm) :
     * - mode absolu : altitude saisie (GPS de géomètre) ;
     * - mode relatif : altitude du zéro de la version liée + lecture de la règle (positive vers le haut).
     * Retourne null si une donnée manque (aucune exception : l'appelant signale l'incohérence).
     */
    fun altitudeSite(mode: ModeMesure, altitudeSaisieMm: Int?, lectureMm: Int?, version: VersionZero?): Int? =
        when (mode) {
            ModeMesure.ABSOLU -> altitudeSaisieMm
            ModeMesure.RELATIF -> if (lectureMm != null && version != null) version.valeurMm + lectureMm else null
        }
}
