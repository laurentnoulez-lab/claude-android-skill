package be.kauffmanhydro.core

enum class StatutAssociation(val libelle: String) {
    /** Données de la station principale pas encore disponibles après l'instant de mesure. */
    EN_ATTENTE("En attente des données station"),
    /** Calculée avec au moins une valeur brute non validée par le SPW (code qualité ≥ 200). */
    PROVISOIRE("Provisoire (données SPW non validées)"),
    /** Calculée avec des valeurs validées. */
    COMPLETE("Complète"),
    /** Aucune donnée station avant l'instant de mesure (hors historique collecté). */
    HORS_HISTORIQUE("Hors historique collecté"),
}

/**
 * Association calculée entre une mesure de terrain et les stations au même instant.
 * Les **hauteurs** sont stockées (interpolées, en mm) avec la version du zéro station utilisée :
 * la cote absolue (zéro + hauteur) reste toujours recalculable.
 */
data class AssociationCalculee(
    val statut: StatutAssociation,
    val hauteurPrincipaleMm: Int?,
    val zeroPrincipalId: Long?,
    val coteStationMm: Int?,
    val tAvant: Long?,
    val tApres: Long?,
    val ecartMs: Long?,
    val avertissementEcart: Boolean,
    val tendance: Tendance,
    val variationMmParHeure: Double?,
    val hauteurAvalMm: Int?,
    val zeroAvalId: Long?,
    val debitAval: Double?,
    val donneesValidees: Boolean,
)

object Associations {
    /** Code qualité SPW à partir duquel une donnée est considérée comme non validée. */
    const val QUALITE_NON_VALIDEE = 200

    /**
     * @param hPrincipale hauteurs de la station principale (mm), triées.
     * @param hAval hauteurs de la station aval (mm), triées (peut être vide).
     * @param qAval débits de la station aval (m³/s), triés (peut être vide).
     */
    fun calculer(
        instant: Long,
        hPrincipale: List<Point>,
        zerosPrincipale: Collection<VersionZero>,
        hAval: List<Point>,
        zerosAval: Collection<VersionZero>,
        qAval: List<Point>,
        seuilEcartMs: Long,
        seuilTendanceMmParHeure: Int,
    ): AssociationCalculee {
        val ip = Interpolations.interpoler(hPrincipale, instant, seuilEcartMs)
        val ia = Interpolations.interpoler(hAval, instant, seuilEcartMs)
        val iq = Interpolations.interpoler(qAval, instant, seuilEcartMs)
        val hAvalMm = (ia as? Interpolation.Ok)?.valeur?.versMm()
        val zeroAval = Zeros.versionValideA(zerosAval, instant)
        val debit = (iq as? Interpolation.Ok)?.valeur
        val tend = Tendances.calculer(hPrincipale, instant, seuilTendanceMmParHeure, seuilEcartMs)

        return when (ip) {
            is Interpolation.Ok -> {
                val h = ip.valeur.versMm()
                val zero = Zeros.versionValideA(zerosPrincipale, instant)
                val valide = (ip.qualiteMax ?: QUALITE_NON_VALIDEE) < QUALITE_NON_VALIDEE
                AssociationCalculee(
                    statut = if (valide) StatutAssociation.COMPLETE else StatutAssociation.PROVISOIRE,
                    hauteurPrincipaleMm = h,
                    zeroPrincipalId = zero?.id,
                    coteStationMm = zero?.let { it.valeurMm + h },
                    tAvant = ip.tAvant,
                    tApres = ip.tApres,
                    ecartMs = ip.ecartMs,
                    avertissementEcart = ip.avertissement,
                    tendance = tend.tendance,
                    variationMmParHeure = tend.variationMmParHeure,
                    hauteurAvalMm = hAvalMm,
                    zeroAvalId = if (hAvalMm != null) zeroAval?.id else null,
                    debitAval = debit,
                    donneesValidees = valide,
                )
            }
            else -> AssociationCalculee(
                statut = if (ip is Interpolation.EnAttente) StatutAssociation.EN_ATTENTE else StatutAssociation.HORS_HISTORIQUE,
                hauteurPrincipaleMm = null, zeroPrincipalId = null, coteStationMm = null,
                tAvant = null, tApres = null, ecartMs = null, avertissementEcart = false,
                tendance = Tendance.INDETERMINEE, variationMmParHeure = null,
                hauteurAvalMm = hAvalMm, zeroAvalId = if (hAvalMm != null) zeroAval?.id else null,
                debitAval = debit, donneesValidees = false,
            )
        }
    }
}
