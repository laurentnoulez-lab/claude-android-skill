package be.kauffmanhydro.data

import android.content.Context
import be.kauffmanhydro.core.Associations
import be.kauffmanhydro.core.Couverture
import be.kauffmanhydro.core.Fenetre
import be.kauffmanhydro.core.Longueurs
import be.kauffmanhydro.core.ModeMesure
import be.kauffmanhydro.core.Point
import be.kauffmanhydro.core.StatutAssociation
import be.kauffmanhydro.core.Temps
import be.kauffmanhydro.core.Tendances
import be.kauffmanhydro.core.Tranche
import be.kauffmanhydro.core.Zeros
import be.kauffmanhydro.core.versMm
import be.kauffmanhydro.data.db.AssociationEntite
import be.kauffmanhydro.data.db.BaseHydro
import be.kauffmanhydro.data.db.MesureEntite
import be.kauffmanhydro.data.db.RegleZeroEntite
import be.kauffmanhydro.data.db.Serie
import be.kauffmanhydro.data.db.StationEntite
import be.kauffmanhydro.data.db.StationValeurEntite
import be.kauffmanhydro.data.db.StationZeroEntite
import be.kauffmanhydro.data.db.StatutZeroStation
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import java.io.File
import java.util.UUID

/** Données saisies dans le formulaire de mesure (longueurs en mm, instant UTC). */
data class SaisieMesure(
    val id: String?,
    val instant: Long,
    val mode: ModeMesure,
    val altitudeSaisieMm: Int?,
    val lectureMm: Int?,
    /** Version du zéro de la règle choisie (mode relatif). */
    val zeroVersionId: Long?,
    val precisionMm: Int?,
    val operateur: String,
    val remarque: String,
    val photo: String?,
    val latitude: Double?,
    val longitude: Double?,
    val precisionPositionM: Float?,
    val exemple: Boolean = false,
)

data class ResultatCouverture(val tranches: List<Tranche>, val debut: Long?, val fin: Long?)

class DepotMesures(
    context: Context,
    private val base: BaseHydro,
    private val reglages: DepotReglages,
    private val journal: Journal,
    private val horloge: () -> Long = System::currentTimeMillis,
) {
    private val mesureDao = base.mesures()
    private val stationDao = base.stations()
    private val valeurDao = base.valeurs()
    val dossierPhotos: File = File(context.filesDir, "photos").apply { mkdirs() }

    val vues: Flow<List<MesureVue>> = combine(
        mesureDao.observer(), mesureDao.observerAssociations(), mesureDao.observerZeros(), stationDao.observerZeros(),
    ) { ms, assoc, rz, sz -> construireVues(ms, assoc, rz, sz) }

    val zerosRegle: Flow<List<RegleZeroEntite>> = mesureDao.observerZeros()

    suspend fun vuesActuelles(): List<MesureVue> =
        construireVues(mesureDao.toutes(), mesureDao.associations(), mesureDao.zeros(), stationDao.tousZeros())

    suspend fun mesure(id: String): MesureEntite? = mesureDao.parId(id)
    suspend fun zerosRegleActuels(): List<RegleZeroEntite> = mesureDao.zeros()

    private fun construireVues(
        ms: List<MesureEntite>,
        assoc: List<AssociationEntite>,
        rz: List<RegleZeroEntite>,
        sz: List<StationZeroEntite>,
    ): List<MesureVue> {
        val parMesure = assoc.associateBy { it.mesureId }
        val regle = rz.associateBy { it.id }
        val libelles = libellesVersions(rz.map { it.id to it.valideDepuis })
        val zs = sz.associateBy { it.id }
        return ms.sortedByDescending { it.instant }.map { m ->
            val a = parMesure[m.id]
            MesureVue(
                mesure = m,
                association = a,
                versionRegle = m.zeroVersionId?.let { regle[it] },
                libelleVersion = m.zeroVersionId?.let { libelles[it] },
                zeroStation = a?.zeroStationId?.let { zs[it] },
                zeroAval = a?.zeroAvalId?.let { zs[it] },
            )
        }
    }

    // ------------------------------------------------------------------ encodage

    suspend fun enregistrer(s: SaisieMesure): String {
        val now = horloge()
        val existante = s.id?.let { mesureDao.parId(it) }
        val zeros = mesureDao.zeros()
        val versionId = when (s.mode) {
            ModeMesure.ABSOLU -> null
            ModeMesure.RELATIF -> {
                val choisie = s.zeroVersionId ?: Zeros.versionValideA(zeros.map { it.versionZero() }, s.instant)?.id
                choisie?.takeIf { id -> zeros.any { it.id == id } }
                    ?: throw ErreurMetier("Aucun zéro de règle valable le ${Temps.dateHeure(s.instant)}. Créez d'abord un zéro de règle (menu Zéros).")
            }
        }
        if (s.mode == ModeMesure.RELATIF && s.lectureMm == null) throw ErreurMetier("Lecture de la règle manquante.")
        if (s.mode == ModeMesure.ABSOLU && s.altitudeSaisieMm == null) throw ErreurMetier("Altitude manquante.")
        if (existante?.photo != null && existante.photo != s.photo) File(dossierPhotos, existante.photo).delete()
        val m = MesureEntite(
            id = existante?.id ?: UUID.randomUUID().toString(),
            instant = s.instant,
            encodeeLe = existante?.encodeeLe ?: now,
            modifieeLe = now,
            mode = s.mode.name,
            altitudeSaisieMm = if (s.mode == ModeMesure.ABSOLU) s.altitudeSaisieMm else null,
            lectureMm = if (s.mode == ModeMesure.RELATIF) s.lectureMm else null,
            zeroVersionId = versionId,
            precisionMm = s.precisionMm,
            operateur = s.operateur.trim(),
            remarque = s.remarque.trim(),
            photo = s.photo,
            latitude = s.latitude,
            longitude = s.longitude,
            precisionPositionM = s.precisionPositionM,
            exemple = s.exemple,
        )
        mesureDao.enregistrer(m)
        val libelles = libellesVersions(zeros.map { it.id to it.valideDepuis })
        journal.ecrire(
            TypeJournal.MESURE, Temps.dateHeure(m.instant),
            if (existante == null) "Mesure encodée : ${resume(m, zeros, libelles)}"
            else "Mesure modifiée : ${resume(existante, zeros, libelles)} → ${resume(m, zeros, libelles)}",
        )
        recalculer(m, reglages.actuels())
        return m.id
    }

    suspend fun supprimer(id: String) {
        val m = mesureDao.parId(id) ?: return
        val zeros = mesureDao.zeros()
        mesureDao.supprimer(id)
        mesureDao.supprimerAssociation(id)
        m.photo?.let { File(dossierPhotos, it).delete() }
        journal.ecrire(TypeJournal.MESURE, Temps.dateHeure(m.instant), "Mesure supprimée : ${resume(m, zeros, libellesVersions(zeros.map { it.id to it.valideDepuis }))}")
    }

    /** Supprime toutes les mesures d'exemple (démonstration). */
    suspend fun supprimerExemples(): Int {
        val ex = mesureDao.exemples()
        ex.forEach { m ->
            mesureDao.supprimer(m.id)
            mesureDao.supprimerAssociation(m.id)
            m.photo?.let { File(dossierPhotos, it).delete() }
        }
        if (ex.isNotEmpty()) journal.ecrire(TypeJournal.MESURE, "Exemples", "${ex.size} mesure(s) d'exemple supprimée(s).")
        return ex.size
    }

    /**
     * Démonstration : crée des mesures FICTIVES marquées « exemple » (mode absolu), placées à des instants
     * où la station principale a des données, avec une loi fictive y = 0,92·x + 9,603 (+ bruit).
     * Elles sont exclues de l'aide à la décision, des notifications et de la couverture.
     */
    suspend fun creerExemples(n: Int = 12): Int {
        val r = reglages.actuels()
        val now = horloge()
        val pts = valeurDao.entre(Serie.hauteur(r.stationPrincipale), now - 30 * Temps.JOUR, now).filter { it.valeur != null }
        if (pts.size < n) throw ErreurMetier("Pas assez de données de station pour placer des exemples : lancez d'abord une collecte.")
        val zeros = stationDao.zeros(r.stationPrincipale).map { it.versionZero() }
        val tries = pts.sortedBy { it.valeur }
        val choisis = (0 until n).map { i -> tries[(i * (tries.size - 1)) / (n - 1)] }.distinctBy { it.t }
        val alea = java.util.Random(42)
        var nb = 0
        for (p in choisis) {
            val z = Zeros.versionValideA(zeros, p.t) ?: continue
            val cote = z.valeurMm + (p.valeur!! * 1000.0).versMm()
            val site = 0.92 * cote + 9_603 + alea.nextGaussian() * 15
            enregistrer(
                SaisieMesure(
                    id = null, instant = p.t + 2 * Temps.MINUTE, mode = ModeMesure.ABSOLU,
                    altitudeSaisieMm = (Math.round(site / 10.0) * 10).toInt(), lectureMm = null, zeroVersionId = null,
                    precisionMm = 20, operateur = "EXEMPLE", remarque = "Mesure FICTIVE de démonstration – à supprimer",
                    photo = null, latitude = null, longitude = null, precisionPositionM = null, exemple = true,
                ),
            )
            nb++
        }
        return nb
    }

    /** Rattache une mesure à une autre version du zéro de la règle (résolution d'un conflit). */
    suspend fun rattacher(mesureId: String, versionId: Long) {
        val m = mesureDao.parId(mesureId) ?: return
        val zeros = mesureDao.zeros()
        val ancienne = zeros.firstOrNull { it.id == m.zeroVersionId }
        val nouvelle = zeros.firstOrNull { it.id == versionId } ?: return
        mesureDao.enregistrer(m.copy(zeroVersionId = versionId, modifieeLe = horloge()))
        val l = libellesVersions(zeros.map { it.id to it.valideDepuis })
        journal.ecrire(
            TypeJournal.ZERO_REGLE, Temps.dateHeure(m.instant),
            "Mesure rattachée de ${ancienne?.let { "${l[it.id]} (${Longueurs.texte(it.valeurMm, 3)} m)" } ?: "—"} " +
                "à ${l[nouvelle.id]} (${Longueurs.texte(nouvelle.valeurMm, 3)} m)",
        )
    }

    private fun resume(m: MesureEntite, zeros: List<RegleZeroEntite>, libelles: Map<Long, String>): String = buildString {
        append(Temps.dateHeure(m.instant))
        if (m.mode == ModeMesure.ABSOLU.name) {
            append(", absolu ${Longueurs.texteM(m.altitudeSaisieMm, 3)}")
        } else {
            val z = zeros.firstOrNull { it.id == m.zeroVersionId }
            append(", lecture ${Longueurs.texteM(m.lectureMm, 3)}")
            if (z != null) append(" (zéro ${libelles[z.id]} = ${Longueurs.texte(z.valeurMm, 3)} m → ${Longueurs.texte(z.valeurMm + (m.lectureMm ?: 0), 3)} m)")
        }
        if (m.exemple) append(" [EXEMPLE]")
    }

    // ------------------------------------------------------------------ associations

    /** Associe une mesure aux stations (interpolation, tendance, aval) et enregistre le résultat. */
    suspend fun recalculer(m: MesureEntite, r: Reglages): AssociationEntite {
        val t = m.instant
        val hP = pointsAutour(Serie.hauteur(r.stationPrincipale), t, hauteur = true)
        val hA = pointsAutour(Serie.hauteur(r.stationAval), t, hauteur = true)
        val qA = pointsAutour(Serie.debit(r.stationAval), t, hauteur = false)
        val c = Associations.calculer(
            t, hP, stationDao.zeros(r.stationPrincipale).map { it.versionZero() },
            hA, stationDao.zeros(r.stationAval).map { it.versionZero() }, qA,
            r.seuilEcartMs, r.seuilTendanceMmH,
        )
        val a = AssociationEntite(
            mesureId = m.id, statut = c.statut.name, hauteurMm = c.hauteurPrincipaleMm, zeroStationId = c.zeroPrincipalId,
            tAvant = c.tAvant, tApres = c.tApres, ecartMs = c.ecartMs, avertissementEcart = c.avertissementEcart,
            tendance = c.tendance.name, variationMmH = c.variationMmParHeure, hauteurAvalMm = c.hauteurAvalMm,
            zeroAvalId = c.zeroAvalId, debitAval = c.debitAval, valide = c.donneesValidees, calculeeLe = horloge(),
        )
        mesureDao.enregistrerAssociation(a)
        return a
    }

    /**
     * Complète les associations en attente ou provisoires (mesure enregistrée hors ligne, données SPW non encore
     * publiées ou validées). Si [depuis] est donné (relecture), recalcule aussi les mesures postérieures.
     * @return nombre d'associations modifiées.
     */
    suspend fun completerAssociations(depuis: Long? = null): Int {
        val r = reglages.actuels()
        val now = horloge()
        val assoc = mesureDao.associations().associateBy { it.mesureId }
        var n = 0
        for (m in mesureDao.toutes()) {
            val a = assoc[m.id]
            val aRefaire = a == null ||
                a.statut != StatutAssociation.COMPLETE.name ||
                (depuis != null && m.instant >= depuis) ||
                (a.hauteurAvalMm == null && m.instant > now - r.retentionAvalJours * Temps.JOUR)
            if (!aRefaire) continue
            val nv = recalculer(m, r)
            if (a == null || nv.copy(calculeeLe = 0) != a.copy(calculeeLe = 0)) {
                n++
                if (a != null && a.hauteurMm != null && nv.hauteurMm != null && a.hauteurMm != nv.hauteurMm) {
                    journal.ecrire(
                        TypeJournal.RELECTURE, Temps.dateHeure(m.instant),
                        "Hauteur station associée recalculée : ${Longueurs.texte(a.hauteurMm, 3)} m → ${Longueurs.texte(nv.hauteurMm, 3)} m (données SPW mises à jour)",
                    )
                }
            }
        }
        return n
    }

    /** Recalcule les associations des mesures postérieures à [depuis] (nouvelle version d'un zéro de station). */
    suspend fun recalculerDepuis(depuis: Long): Int {
        val r = reglages.actuels()
        val ms = mesureDao.toutes().filter { it.instant >= depuis }
        ms.forEach { recalculer(it, r) }
        return ms.size
    }

    private suspend fun pointsAutour(serie: String, t: Long, hauteur: Boolean): List<Point> {
        val l = valeurDao.entre(serie, t - FENETRE_ASSOCIATION, t + FENETRE_ASSOCIATION).filter { it.valeur != null }.toMutableList()
        if (l.none { it.t <= t - Temps.HEURE }) valeurDao.avantValide(serie, t - Temps.HEURE)?.let { l.add(0, it) }
        if (l.none { it.t <= t }) valeurDao.avantValide(serie, t)?.let { l.add(0, it) }
        if (l.none { it.t >= t }) valeurDao.apresValide(serie, t)?.let { l.add(it) }
        return l.distinctBy { it.t }.sortedBy { it.t }.points(hauteur)
    }

    // ------------------------------------------------------------------ situation et aide à la décision

    @OptIn(ExperimentalCoroutinesApi::class)
    fun situation(): Flow<Situation> = reglages.reglages.flatMapLatest { r ->
        val debut = horloge() - FENETRE_COURBE
        combine(
            stationDao.observer(),
            stationDao.observerZeros(),
            valeurDao.observerDepuis(Serie.hauteur(r.stationPrincipale), debut),
            combine(valeurDao.observerDerniere(Serie.hauteur(r.stationAval)), valeurDao.observerDerniere(Serie.debit(r.stationAval))) { h, q -> h to q },
            vues,
        ) { st, zs, pts, aval, vs -> calculerSituation(r, st, zs, pts, aval.first, aval.second, vs) }
    }

    suspend fun situationActuelle(): Situation {
        val r = reglages.actuels()
        val now = horloge()
        return calculerSituation(
            r, stationDao.toutes(), stationDao.tousZeros(),
            valeurDao.entre(Serie.hauteur(r.stationPrincipale), now - FENETRE_COURBE, now + Temps.JOUR).filter { it.valeur != null },
            valeurDao.derniere(Serie.hauteur(r.stationAval)), valeurDao.derniere(Serie.debit(r.stationAval)),
            vuesActuelles(),
        )
    }

    private fun calculerSituation(
        r: Reglages,
        stations: List<StationEntite>,
        zeros: List<StationZeroEntite>,
        pts: List<StationValeurEntite>,
        hAval: StationValeurEntite?,
        qAval: StationValeurEntite?,
        vues: List<MesureVue>,
    ): Situation {
        val now = horloge()
        val zP = zeros.filter { it.station == r.stationPrincipale }.map { it.versionZero() }
        val zA = zeros.filter { it.station == r.stationAval }.map { it.versionZero() }
        val points = pts.points(hauteur = true)
        val dernier = pts.lastOrNull()
        val niveau = dernier?.valeur?.let { v ->
            val h = (v * 1000.0).versMm()
            NiveauStation(dernier.t, h, Zeros.versionValideA(zP, dernier.t)?.let { it.valeurMm + h }, dernier.qualite)
        }
        val niveauAval = hAval?.valeur?.let { v ->
            val h = (v * 1000.0).versMm()
            NiveauStation(hAval.t, h, Zeros.versionValideA(zA, hAval.t)?.let { it.valeurMm + h }, hAval.qualite)
        }
        val reelles = vues.filter { !it.exemple }
        val fenetre = niveau?.coteMm?.let { c -> Fenetre.evaluer(c, r.largeurFenetreMm, reelles.mapNotNull { it.coteStationMm }) }
        val enAttente = reelles.filter { it.statut == null || it.statut == StatutAssociation.EN_ATTENTE }
        val courbe = points.filter { it.t >= now - FENETRE_COURBE }.mapNotNull { p ->
            Zeros.versionValideA(zP, p.t)?.let { p.t to (it.valeurMm + p.v.versMm()) }
        }
        val zeroActuel = zeros.filter { it.station == r.stationPrincipale }.maxByOrNull { it.valideDepuis }
        return Situation(
            maintenant = now,
            reglages = r,
            principale = stations.firstOrNull { it.code == r.stationPrincipale },
            aval = stations.firstOrNull { it.code == r.stationAval },
            niveau = niveau,
            tendance = niveau?.let { Tendances.calculer(points, it.t, r.seuilTendanceMmH, r.seuilEcartMs) },
            niveauAval = niveauAval,
            debitAval = qAval?.valeur,
            tDebitAval = qAval?.t,
            fenetre = fenetre,
            mesuresEnAttente = enAttente.size,
            mesureRecenteEnAttente = enAttente.any { now - it.instant < 2 * Temps.HEURE },
            zeroPrincipalAConfirmer = zeroActuel?.statut == StatutZeroStation.A_CONFIRMER,
            courbe = courbe,
        )
    }

    /**
     * Temps passé par tranche de cote à la station principale sur tout l'historique collecté,
     * et nombre de mesures par tranche (mesures d'exemple exclues).
     */
    suspend fun couverture(): ResultatCouverture {
        val r = reglages.actuels()
        val serie = Serie.hauteur(r.stationPrincipale)
        val zeros = stationDao.zeros(r.stationPrincipale).sortedBy { it.valideDepuis }
        val duree = mutableMapOf<Long, Long>()
        zeros.forEachIndexed { i, z ->
            val fin = zeros.getOrNull(i + 1)?.valideDepuis ?: Long.MAX_VALUE
            valeurDao.dureeParTranche(serie, z.valeurMm, r.largeurFenetreMm, z.valideDepuis, fin)
                .forEach { duree.merge(it.k, it.duree, Long::plus) }
        }
        val cotes = vuesActuelles().filter { !it.exemple }.mapNotNull { it.coteStationMm }
        val tranches = Couverture.construire(r.largeurFenetreMm, duree, cotes, r.seuilRarePct)
        return ResultatCouverture(tranches, valeurDao.premierInstant(serie), valeurDao.dernierInstant(serie))
    }

    companion object {
        const val FENETRE_ASSOCIATION = 3 * Temps.HEURE
        const val FENETRE_COURBE = 48 * Temps.HEURE

        /** v1, v2… par ordre de date de validité. */
        fun libellesVersions(versions: List<Pair<Long, Long>>): Map<Long, String> =
            versions.sortedBy { it.second }.mapIndexed { i, (id, _) -> id to "v${i + 1}" }.toMap()
    }
}
