package be.kauffmanhydro.data

import be.kauffmanhydro.core.Altitudes
import be.kauffmanhydro.core.ModeMesure
import be.kauffmanhydro.core.ResultatFenetre
import be.kauffmanhydro.core.ResultatTendance
import be.kauffmanhydro.core.StatutAssociation
import be.kauffmanhydro.core.Tendance
import be.kauffmanhydro.data.db.AssociationEntite
import be.kauffmanhydro.data.db.MesureEntite
import be.kauffmanhydro.data.db.RegleZeroEntite
import be.kauffmanhydro.data.db.StationEntite
import be.kauffmanhydro.data.db.StationZeroEntite

/** Mesure de terrain avec ses valeurs recalculées (altitude au site, cotes station). */
data class MesureVue(
    val mesure: MesureEntite,
    val association: AssociationEntite?,
    val versionRegle: RegleZeroEntite?,
    /** Libellé de la version de la règle (v1, v2…). */
    val libelleVersion: String?,
    val zeroStation: StationZeroEntite?,
    val zeroAval: StationZeroEntite?,
) {
    val id: String get() = mesure.id
    val instant: Long get() = mesure.instant
    val exemple: Boolean get() = mesure.exemple
    val mode: ModeMesure = ModeMesure.valueOf(mesure.mode)
    val altitudeSiteMm: Int? = Altitudes.altitudeSite(
        mode, mesure.altitudeSaisieMm, mesure.lectureMm,
        versionRegle?.versionZero(),
    )
    val coteStationMm: Int? = association?.hauteurMm?.let { h -> zeroStation?.let { it.valeurMm + h } }
    val coteAvalMm: Int? = association?.hauteurAvalMm?.let { h -> zeroAval?.let { it.valeurMm + h } }
    val statut: StatutAssociation? = association?.statut?.let { runCatching { StatutAssociation.valueOf(it) }.getOrNull() }
    val tendance: Tendance = association?.tendance?.let { runCatching { Tendance.valueOf(it) }.getOrNull() } ?: Tendance.INDETERMINEE

    /** Point utilisable dans le graphique et la loi de passage. */
    val pointGraphique: Boolean get() = altitudeSiteMm != null && coteStationMm != null
}

data class NiveauStation(val t: Long, val hauteurMm: Int, val coteMm: Int?, val qualite: Int?)

/** Situation actuelle (accueil, widget, notifications). */
data class Situation(
    val maintenant: Long,
    val reglages: Reglages,
    val principale: StationEntite?,
    val aval: StationEntite?,
    val niveau: NiveauStation?,
    val tendance: ResultatTendance?,
    val niveauAval: NiveauStation?,
    val debitAval: Double?,
    val tDebitAval: Long?,
    /** Évaluation de la fenêtre (mesures d'exemple exclues). */
    val fenetre: ResultatFenetre?,
    val mesuresEnAttente: Int,
    val mesureRecenteEnAttente: Boolean,
    val zeroPrincipalAConfirmer: Boolean,
    /** Cotes de la station principale sur 48 h (instant, mm). */
    val courbe: List<Pair<Long, Int>>,
) {
    val ageMs: Long? get() = niveau?.let { maintenant - it.t }
    val donneeAncienne: Boolean get() = ageMs?.let { it > reglages.donneeAncienneMin * 60_000L } ?: true
    val aMesurer: Boolean get() = fenetre != null && !fenetre.mesureDisponible && !mesureRecenteEnAttente
}
