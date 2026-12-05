package be.kauffmanhydro.data

import androidx.room.withTransaction
import be.kauffmanhydro.core.LienMesure
import be.kauffmanhydro.core.Longueurs
import be.kauffmanhydro.core.ModeMesure
import be.kauffmanhydro.core.Temps
import be.kauffmanhydro.core.Zeros
import be.kauffmanhydro.data.db.BaseHydro
import be.kauffmanhydro.data.db.CorrectionImpactEntite
import be.kauffmanhydro.data.db.RegleZeroEntite
import be.kauffmanhydro.data.db.StationZeroEntite
import be.kauffmanhydro.data.db.StatutZeroStation
import be.kauffmanhydro.data.db.ZeroCorrectionEntite
import kotlinx.coroutines.flow.Flow

/** Cible d'un zéro : la règle du site ou une station. */
sealed interface CibleZero {
    data object Regle : CibleZero
    data class Station(val station: String) : CibleZero

    val code: String get() = when (this) {
        Regle -> CIBLE_REGLE
        is Station -> station
    }

    companion object {
        const val CIBLE_REGLE = "REGLE"
        fun de(code: String): CibleZero = if (code == CIBLE_REGLE) Regle else Station(code)
    }
}

data class PrevisionNouveauZero(val erreur: String?, val conflits: List<Zeros.Conflit>)

/**
 * Gestion des zéros versionnés :
 * - « Nouveau zéro » : nouvelle version valable à partir d'une date ; les mesures antérieures gardent leur version ;
 * - « Correction » : modifie une version erronée après confirmation explicite ; seules les mesures liées
 *   à cette version changent ; historique conservé (valeur d'origine, date, motif, mesures impactées).
 */
class DepotZeros(
    private val base: BaseHydro,
    private val mesures: DepotMesures,
    private val journal: Journal,
    private val horloge: () -> Long = System::currentTimeMillis,
) {
    private val mesureDao = base.mesures()
    private val stationDao = base.stations()

    val regle: Flow<List<RegleZeroEntite>> = mesureDao.observerZeros()
    val stations: Flow<List<StationZeroEntite>> = stationDao.observerZeros()
    val corrections: Flow<List<ZeroCorrectionEntite>> = mesureDao.observerCorrections()

    private suspend fun versions(cible: CibleZero) = when (cible) {
        CibleZero.Regle -> mesureDao.zeros().map { it.versionZero() }
        is CibleZero.Station -> stationDao.zeros(cible.station).map { it.versionZero() }
    }

    /** Liens mesure ↔ version : lecture de règle (règle) ou hauteur associée (station principale ou aval). */
    private suspend fun liens(cible: CibleZero): List<LienMesure> = when (cible) {
        CibleZero.Regle -> mesureDao.toutes().filter { it.mode == ModeMesure.RELATIF.name && it.zeroVersionId != null && it.lectureMm != null }
            .map { LienMesure(it.id, it.instant, it.zeroVersionId!!, it.lectureMm!!) }
        is CibleZero.Station -> {
            val ids = stationDao.zeros(cible.station).map { it.id }.toSet()
            val instants = mesureDao.toutes().associate { it.id to it.instant }
            mesureDao.associations().flatMap { a ->
                val t = instants[a.mesureId] ?: return@flatMap emptyList()
                listOfNotNull(
                    a.zeroStationId?.takeIf { it in ids }?.let { z -> a.hauteurMm?.let { LienMesure(a.mesureId, t, z, it) } },
                    a.zeroAvalId?.takeIf { it in ids }?.let { z -> a.hauteurAvalMm?.let { LienMesure(a.mesureId, t, z, it) } },
                )
            }
        }
    }

    suspend fun nbMesuresParVersion(cible: CibleZero): Map<Long, Int> = liens(cible).groupingBy { it.versionId }.eachCount()

    /** Conflits actuels de la règle : mesures liées à une version qui n'est pas celle valable à leur date. */
    suspend fun conflitsRegle(): List<Zeros.Conflit> = Zeros.conflits(versions(CibleZero.Regle), liens(CibleZero.Regle))

    suspend fun preparerNouveau(cible: CibleZero, valideDepuis: Long): PrevisionNouveauZero {
        val v = versions(cible)
        return PrevisionNouveauZero(
            Zeros.controlerNouvelleVersion(v, valideDepuis),
            if (cible == CibleZero.Regle) Zeros.conflitsSiNouvelleVersion(v, valideDepuis, liens(cible)) else emptyList(),
        )
    }

    /**
     * Crée une nouvelle version. Pour la règle, les mesures postérieures déjà liées à une version antérieure
     * ne sont rattachées à la nouvelle version que si [rattacherConflits] (choix explicite de l'utilisateur).
     * Pour une station, les associations des mesures postérieures sont recalculées.
     */
    suspend fun creer(
        cible: CibleZero,
        valeurMm: Int,
        valideDepuis: Long,
        motif: String,
        remarque: String,
        rattacherConflits: Boolean = false,
        confirme: Boolean = false,
    ): Long {
        val prevision = preparerNouveau(cible, valideDepuis)
        prevision.erreur?.let { throw ErreurMetier(it) }
        if (motif.isBlank()) throw ErreurMetier("Indiquez le motif ou la source de cette version.")
        val now = horloge()
        return when (cible) {
            CibleZero.Regle -> {
                val id = mesureDao.insererZero(
                    RegleZeroEntite(valeurMm = valeurMm, valeurOrigineMm = valeurMm, valideDepuis = valideDepuis, motif = motif.trim(), remarque = remarque.trim(), creeLe = now),
                )
                journal.ecrire(
                    TypeJournal.ZERO_REGLE, "Règle",
                    "Nouvelle version du zéro de la règle : ${Longueurs.texte(valeurMm, 3)} m, valable depuis le ${Temps.dateHeure(valideDepuis)}. Motif : ${motif.trim()}",
                )
                if (rattacherConflits) prevision.conflits.forEach { mesures.rattacher(it.mesureId, id) }
                id
            }
            is CibleZero.Station -> {
                val id = stationDao.insererZero(
                    StationZeroEntite(
                        station = cible.station, valeurMm = valeurMm, valeurOrigineMm = valeurMm, valideDepuis = valideDepuis,
                        source = motif.trim(), statut = if (confirme) StatutZeroStation.CONFIRME else StatutZeroStation.A_CONFIRMER,
                        remarque = remarque.trim(), creeLe = now,
                    ),
                )
                val n = mesures.recalculerDepuis(valideDepuis)
                journal.ecrire(
                    TypeJournal.ZERO_STATION, cible.code,
                    "Nouvelle version du zéro de la station ${cible.code} : ${Longueurs.texte(valeurMm, 3)} m, valable depuis le ${Temps.dateHeure(valideDepuis)}. " +
                        "Source : ${motif.trim()}. $n association(s) recalculée(s).",
                )
                id
            }
        }
    }

    suspend fun planCorrection(cible: CibleZero, versionId: Long, nouvelleValeurMm: Int): Zeros.PlanCorrection {
        val v = versions(cible).firstOrNull { it.id == versionId } ?: throw ErreurMetier("Version introuvable.")
        if (v.valeurMm == nouvelleValeurMm) throw ErreurMetier("La nouvelle valeur est identique à la valeur actuelle.")
        return Zeros.planCorrection(v, nouvelleValeurMm, liens(cible))
    }

    /** Applique une correction confirmée par l'utilisateur. Refusée si la version a changé depuis la prévisualisation. */
    suspend fun corriger(cible: CibleZero, plan: Zeros.PlanCorrection, motif: String) {
        if (motif.isBlank()) throw ErreurMetier("Le motif de la correction est obligatoire.")
        val now = horloge()
        val libelle = base.withTransaction {
            val libelle: String
            when (cible) {
                CibleZero.Regle -> {
                    val v = mesureDao.zero(plan.versionId) ?: throw ErreurMetier("Version introuvable.")
                    if (v.valeurMm != plan.ancienneValeurMm) throw ErreurMetier("La version a été modifiée entre-temps : recommencez.")
                    mesureDao.majZero(v.copy(valeurMm = plan.nouvelleValeurMm))
                    libelle = MesureVersions.libelle(mesureDao.zeros().map { it.id to it.valideDepuis }, v.id)
                }
                is CibleZero.Station -> {
                    val v = stationDao.zero(plan.versionId) ?: throw ErreurMetier("Version introuvable.")
                    if (v.valeurMm != plan.ancienneValeurMm) throw ErreurMetier("La version a été modifiée entre-temps : recommencez.")
                    stationDao.majZero(v.copy(valeurMm = plan.nouvelleValeurMm))
                    libelle = MesureVersions.libelle(stationDao.zeros(cible.station).map { it.id to it.valideDepuis }, v.id)
                }
            }
            val cid = mesureDao.insererCorrection(
                ZeroCorrectionEntite(
                    cible = cible.code, versionId = plan.versionId, ancienneMm = plan.ancienneValeurMm,
                    nouvelleMm = plan.nouvelleValeurMm, motif = motif.trim(), corrigeeLe = now,
                ),
            )
            mesureDao.insererImpacts(plan.impacts.map { CorrectionImpactEntite(cid, it.mesureId, it.avantMm, it.apresMm) })
            libelle
        }
        journal.ecrire(
            TypeJournal.CORRECTION, if (cible == CibleZero.Regle) "Règle $libelle" else "Station ${cible.code} $libelle",
            "Zéro corrigé : ${Longueurs.texte(plan.ancienneValeurMm, 3)} m → ${Longueurs.texte(plan.nouvelleValeurMm, 3)} m " +
                "(écart ${Longueurs.texte(plan.ecartMm, 3, signe = true)} m). Motif : ${motif.trim()}. " +
                "${plan.impacts.size} mesure(s) liée(s) recalculée(s), les autres sont inchangées.",
        )
    }

    suspend fun confirmerZeroStation(id: Long, remarque: String) {
        val z = stationDao.zero(id) ?: return
        stationDao.majZero(z.copy(statut = StatutZeroStation.CONFIRME, remarque = remarque.trim().ifBlank { z.remarque }))
        journal.ecrire(TypeJournal.ZERO_STATION, z.station, "Zéro ${Longueurs.texte(z.valeurMm, 3)} m confirmé. ${remarque.trim()}")
    }

    /** Supprime une version de la règle créée par erreur (seulement si aucune mesure n'y est liée). */
    suspend fun supprimerVersionRegle(id: Long) {
        if (liens(CibleZero.Regle).any { it.versionId == id }) throw ErreurMetier("Des mesures sont liées à cette version : utilisez « Corriger ».")
        val z = mesureDao.zero(id) ?: return
        mesureDao.supprimerZero(id)
        journal.ecrire(TypeJournal.ZERO_REGLE, "Règle", "Version supprimée (aucune mesure liée) : ${Longueurs.texte(z.valeurMm, 3)} m depuis le ${Temps.dateHeure(z.valideDepuis)}")
    }
}

object MesureVersions {
    fun libelle(versions: List<Pair<Long, Long>>, id: Long): String = DepotMesures.libellesVersions(versions)[id] ?: "?"
}
