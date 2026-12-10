package be.kauffmanhydro.data

import be.kauffmanhydro.core.AnomalieDetectee
import be.kauffmanhydro.core.Anomalies
import be.kauffmanhydro.core.Decoupage
import be.kauffmanhydro.core.KiwisException
import be.kauffmanhydro.core.KiwisParser
import be.kauffmanhydro.core.Longueurs
import be.kauffmanhydro.core.MetadonneesStation
import be.kauffmanhydro.core.Point
import be.kauffmanhydro.core.PointRecu
import be.kauffmanhydro.core.Temps
import be.kauffmanhydro.core.TypeAnomalie
import be.kauffmanhydro.core.Zeros
import be.kauffmanhydro.data.db.AnomalieEntite
import be.kauffmanhydro.data.db.BaseHydro
import be.kauffmanhydro.data.db.CollecteEntite
import be.kauffmanhydro.data.db.RoleStation
import be.kauffmanhydro.data.db.Serie
import be.kauffmanhydro.data.db.StationEntite
import be.kauffmanhydro.data.db.StationValeurEntite
import be.kauffmanhydro.data.db.StationZeroEntite
import be.kauffmanhydro.data.db.StatutAnomalie
import be.kauffmanhydro.data.db.StatutZeroStation
import be.kauffmanhydro.data.reseau.SourceKiwis
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

enum class TypeCollecte(val libelle: String) {
    PERIODIQUE("Automatique"),
    MANUELLE("Manuelle"),
    RATTRAPAGE("Rattrapage d'historique"),
    RELECTURE("Relecture forcée"),
}

/** Série suivie : « 6651:H » ↔ identifiant de série KiWIS. */
data class SerieSuivie(val serie: String, val tsId: String, val station: String, val role: String) {
    val estHauteur: Boolean get() = Serie.estHauteur(serie)
}

data class BilanCollecte(
    val succes: Boolean,
    val nbValeurs: Int,
    val message: String,
    val relectureFaite: Boolean,
    val rattrapageRestant: Boolean,
)

/**
 * Stations SPW : configuration, collecte régulière, rattrapage de l'historique, relecture, anomalies.
 * Les valeurs publiées par le SPW ne sont jamais corrigées : les anomalies sont seulement signalées.
 */
class DepotStations(
    private val base: BaseHydro,
    private val kiwis: SourceKiwis,
    private val reglages: DepotReglages,
    private val journal: Journal,
    private val horloge: () -> Long = System::currentTimeMillis,
) {
    private val stationDao = base.stations()
    private val valeurDao = base.valeurs()
    private val anomalieDao = base.anomalies()
    private val collecteDao = base.collectes()
    private val verrou = Mutex()

    val stations: Flow<List<StationEntite>> = stationDao.observer()
    val zeros: Flow<List<StationZeroEntite>> = stationDao.observerZeros()
    val derniereCollecteReussie: Flow<Long?> = collecteDao.observerDerniereReussie()
    val collectesRecentes = collecteDao.observerRecentes(100)
    val anomaliesRecentes = anomalieDao.observerRecentes(300)
    val nombreAnomaliesOuvertes: Flow<Int> = anomalieDao.observerNombreOuvertes()

    fun observerDepuis(serie: String, de: Long): Flow<List<StationValeurEntite>> = valeurDao.observerDepuis(serie, de)
    fun observerDerniere(serie: String): Flow<StationValeurEntite?> = valeurDao.observerDerniere(serie)

    suspend fun acquitter(id: Long) = anomalieDao.acquitter(id)
    suspend fun toutAcquitter() = anomalieDao.toutAcquitter()

    suspend fun seriesSuivies(r: Reglages): List<SerieSuivie> {
        val p = stationDao.parCode(r.stationPrincipale)
        val a = stationDao.parCode(r.stationAval)
        return buildList {
            p?.tsHauteur?.let { add(SerieSuivie(Serie.hauteur(p.code), it, p.code, RoleStation.PRINCIPALE)) }
            a?.tsHauteur?.let { add(SerieSuivie(Serie.hauteur(a.code), it, a.code, RoleStation.AVAL)) }
            a?.tsDebit?.let { add(SerieSuivie(Serie.debit(a.code), it, a.code, RoleStation.AVAL)) }
        }
    }

    // ------------------------------------------------------------------ configuration des stations

    /**
     * Crée ou complète les stations définies dans les réglages (identifiants de séries, zéro publié,
     * début de la série). Ne contacte le SPW que pour une station pas encore configurée (ou si [forcer]).
     */
    suspend fun configurer(r: Reglages, forcer: Boolean = false) {
        val voulues = listOf(r.stationPrincipale to RoleStation.PRINCIPALE, r.stationAval to RoleStation.AVAL)
        for ((code, role) in voulues) {
            val existante = stationDao.parCode(code)
            if (existante?.tsHauteur != null && !forcer) {
                if (existante.role != role) stationDao.enregistrer(existante.copy(role = role))
                continue
            }
            val infos = kiwis.series(code)
            if (infos.isEmpty()) throw KiwisException("Station $code inconnue du service SPW")
            val h = infos.firstOrNull { it.tsNom == KiwisParser.SERIE_HAUTEUR }
                ?: throw KiwisException("Série « ${KiwisParser.SERIE_HAUTEUR} » introuvable pour la station $code")
            val q = infos.firstOrNull { it.tsNom == KiwisParser.SERIE_DEBIT }
            val meta = runCatching { kiwis.metadonnees(h.tsId) }.getOrNull()
            val s = StationEntite(
                code = code,
                nom = h.stationNom.ifBlank { meta?.stationNom ?: code },
                riviere = meta?.riviere ?: existante?.riviere ?: "",
                role = role,
                tsHauteur = h.tsId,
                tsDebit = q?.tsId,
                zeroPublieMm = meta?.zeroM?.let { Longueurs.metresEnMm(it) },
                zeroPublieDepuis = meta?.zeroDepuis,
                debutHauteur = h.depuis,
                majLe = horloge(),
            )
            stationDao.enregistrer(s)
            journal.ecrire(
                TypeJournal.STATION, code,
                "Station configurée : ${s.nom}${if (s.riviere.isNotBlank()) " (${s.riviere})" else ""} – série hauteur ${h.tsId}" +
                    (q?.let { ", série débit ${it.tsId}" } ?: "") +
                    (s.zeroPublieMm?.let { ", zéro publié ${Longueurs.texte(it, 3)} m" } ?: ""),
            )
            if (stationDao.zeros(code).isEmpty()) semerZero(s, meta)
        }
        val codes = voulues.map { it.first }.toSet()
        stationDao.toutes().filter { it.code !in codes && it.role != RoleStation.INACTIVE }
            .forEach { stationDao.enregistrer(it.copy(role = RoleStation.INACTIVE)) }
    }

    /** Première version du zéro d'une station : zéro publié par le SPW, à confirmer par l'utilisateur. */
    private suspend fun semerZero(s: StationEntite, meta: MetadonneesStation?) {
        val connu = ZEROS_CONNUS[s.code]
        val (mm, depuis, source) = when {
            s.zeroPublieMm != null -> Triple(
                s.zeroPublieMm, s.zeroPublieDepuis ?: DEBUT_ZERO_DEFAUT,
                "Zéro d'échelle publié par le SPW (KiWIS, station_gauge_datum), lu le ${Temps.date(horloge())}",
            )
            connu != null -> connu
            else -> {
                consigner(
                    Serie.hauteur(s.code),
                    AnomalieDetectee(TypeAnomalie.ZERO_DIFFERENT, horloge(), horloge(), "Aucun zéro d'échelle publié pour la station ${s.code} : saisissez-le dans « Zéros ».", ),
                    archivee = false,
                )
                return
            }
        }
        stationDao.insererZero(
            StationZeroEntite(
                station = s.code, valeurMm = mm, valeurOrigineMm = mm, valideDepuis = depuis, source = source,
                statut = StatutZeroStation.A_CONFIRMER,
                remarque = "Rattachement au DNG à confirmer auprès du gestionnaire de la station (SPW).",
                creeLe = horloge(),
            ),
        )
        journal.ecrire(TypeJournal.ZERO_STATION, s.code, "Zéro initial ${Longueurs.texte(mm, 3)} m valable depuis le ${Temps.date(depuis)} (à confirmer) – $source")
        if (meta == null) journal.ecrire(TypeJournal.STATION, s.code, "Métadonnées SPW indisponibles : zéro de référence interne utilisé.")
    }

    // ------------------------------------------------------------------ collecte

    /**
     * Une collecte complète : données récentes (une demande groupée, recouvrement 1 h), relecture quotidienne,
     * contrôle quotidien du zéro publié, puis rattrapage d'historique par blocs (au plus [maxBlocs] demandes,
     * et pas au-delà de [budgetMs]).
     */
    suspend fun collecter(type: TypeCollecte, maxBlocs: Int, budgetMs: Long): BilanCollecte = verrou.withLock {
        val debut = horloge()
        val precedente = collecteDao.derniereReussie()
        var nb = 0
        try {
            val r = reglages.actuels()
            configurer(r)
            val series = seriesSuivies(r)
            if (series.isEmpty()) throw KiwisException("Aucune série configurée")
            signalerRetard(precedente, debut, r)
            val etat = reglages.etatActuel()
            val relecture = type == TypeCollecte.RELECTURE || debut - etat.derniereRelecture >= Temps.JOUR
            val (n, modifs) = collecteRecente(series, r, relecture)
            nb += n
            if (relecture) {
                if (etat.derniereRelecture > 0 || type == TypeCollecte.RELECTURE) {
                    journal.ecrire(
                        TypeJournal.RELECTURE, "SPW",
                        "Relecture des ${r.relectureJours} derniers jours : " +
                            if (modifs == 0) "aucune valeur modifiée." else "$modifs valeur(s) modifiée(s) par le SPW (validation ou correction).",
                    )
                }
                reglages.majEtat { it.copy(derniereRelecture = debut) }
                purger(r)
            }
            if (debut - etat.dernierControleZero >= Temps.JOUR) controlerZerosPublies(r)
            val rattrapage = rattraper(series, r, maxBlocs, debut + budgetMs)
            nb += rattrapage.first
            val message = buildString {
                append("$nb valeur(s) reçue(s)")
                if (rattrapage.second) append(" – rattrapage d'historique en cours")
            }
            collecteDao.inserer(CollecteEntite(debut = debut, fin = horloge(), type = type.name, succes = true, nbValeurs = nb, message = message))
            BilanCollecte(true, nb, message, relecture, rattrapage.second)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val msg = e.message ?: e.javaClass.simpleName
            collecteDao.inserer(CollecteEntite(debut = debut, fin = horloge(), type = type.name, succes = false, nbValeurs = nb, message = msg))
            val r = reglages.actuels()
            if (precedente == null || horloge() - precedente > r.donneeAncienneMin * Temps.MINUTE) {
                consigner(null, AnomalieDetectee(TypeAnomalie.ECHEC_COLLECTE, precedente ?: debut, horloge(), "Échec de collecte : $msg"), false, marge = 2 * Temps.HEURE)
            }
            BilanCollecte(false, nb, msg, relectureFaite = false, rattrapageRestant = reglages.etatActuel().curseurs.isNotEmpty())
        }
    }

    private suspend fun collecteRecente(series: List<SerieSuivie>, r: Reglages, relecture: Boolean): Pair<Int, Int> {
        val now = horloge()
        val limite = now - r.relectureJours * Temps.JOUR
        val etat = reglages.etatActuel()
        val nouveaux = mutableMapOf<String, Long>()
        val froms = series.map { s ->
            val dernier = valeurDao.dernierInstant(s.serie)
            when {
                dernier == null -> {
                    if (s.serie !in etat.curseurs) nouveaux[s.serie] = debutRattrapage(s, r, now)
                    limite
                }
                dernier < limite -> {
                    // Longue interruption : le trou au-delà de la fenêtre de relecture est rattrapé par blocs.
                    if (s.serie !in etat.curseurs) nouveaux[s.serie] = dernier - Temps.HEURE
                    limite
                }
                relecture -> limite
                else -> dernier - Temps.HEURE
            }
        }
        val suivies = series.map { it.serie }.toSet()
        if (nouveaux.isNotEmpty() || etat.curseurs.keys.any { it !in suivies }) {
            reglages.majEtat { e -> e.copy(curseurs = e.curseurs.filterKeys { it in suivies } + nouveaux, rattrapageTermine = false) }
        }
        val recues = kiwis.valeurs(series.map { it.tsId }, froms.min(), now)
        var nb = 0
        var modifs = 0
        for (s in series) {
            val pts = recues.firstOrNull { it.tsId == s.tsId }?.points.orEmpty()
            val (n, m) = enregistrerSerie(s, pts, r, historique = false, compter = true)
            nb += n
            modifs += m
            if (s.estHauteur) controlerZeroSurValeurs(s, pts)
        }
        return nb to modifs
    }

    private suspend fun debutRattrapage(s: SerieSuivie, r: Reglages, now: Long): Long =
        if (s.role == RoleStation.PRINCIPALE) {
            maxOf(r.debutHistorique, stationDao.parCode(s.station)?.debutHauteur ?: r.debutHistorique)
        } else {
            now - r.retentionAvalJours * Temps.JOUR
        }

    /** Relance le rattrapage de l'historique de la station principale (après modification du début d'historique). */
    suspend fun relancerHistorique() {
        val r = reglages.actuels()
        val s = seriesSuivies(r).firstOrNull { it.role == RoleStation.PRINCIPALE } ?: return
        val premier = valeurDao.premierInstant(s.serie)
        val debut = debutRattrapage(s, r, horloge())
        if (premier == null || debut < premier - Temps.HEURE) {
            reglages.majEtat { it.copy(curseurs = it.curseurs + (s.serie to debut), rattrapageTermine = false) }
        }
    }

    /**
     * Enregistre un lot de valeurs (sans les modifier) et signale les anomalies.
     * @return nombre de valeurs reçues, nombre de valeurs déjà connues dont la valeur ou le code qualité a changé.
     */
    private suspend fun enregistrerSerie(s: SerieSuivie, pts: List<PointRecu>, r: Reglages, historique: Boolean, compter: Boolean): Pair<Int, Int> {
        if (pts.isEmpty()) return 0 to 0
        val precedente = valeurDao.avant(s.serie, pts.first().t)
        var tPrec = precedente?.t
        val entites = ArrayList<StationValeurEntite>(pts.size)
        for (p in pts) {
            val pas = tPrec?.let { ((p.t - it) / 1000L).coerceIn(0, PAS_MAX_S.toLong()).toInt() } ?: 0
            tPrec = p.t
            entites += StationValeurEntite(s.serie, p.t, p.valeur, p.qualite, pas)
        }
        var modifs = 0
        if (compter) {
            val existantes = valeurDao.entre(s.serie, pts.first().t, pts.last().t).associateBy { it.t }
            modifs = entites.count { e -> existantes[e.t]?.let { it.valeur != e.valeur || it.qualite != e.qualite } ?: false }
        }
        entites.chunked(5_000).forEach { valeurDao.enregistrer(it) }

        val h = s.estHauteur
        val points = pts.mapNotNull { p -> p.valeur?.let { Point(p.t, if (h) it * 1000.0 else it, p.qualite) } }
        val prec = precedente?.valeur?.let { Point(precedente.t, if (h) it * 1000.0 else it, precedente.qualite) }
        val detectees = if (h) {
            Anomalies.detecter(prec, points, r.seuilSautMm.toDouble(), "m") { Longueurs.texte(it, 3) }
        } else {
            Anomalies.detecter(prec, points, null, "m³/s") { "%.2f".format(it) }
        }
        detectees.forEach { consigner(s.serie, it, archivee = historique) }
        return entites.size to modifs
    }

    /** Compare la cote publiée (« Absolute Value ») à la cote calculée avec le zéro paramétré. */
    private suspend fun controlerZeroSurValeurs(s: SerieSuivie, pts: List<PointRecu>) {
        val p = pts.lastOrNull { it.valeur != null && it.absolue != null } ?: return
        val zero = Zeros.versionValideA(stationDao.zeros(s.station).map { it.versionZero() }, p.t)
        val a = Anomalies.controleZero(p.t, Longueurs.metresEnMm(p.valeur!!), Longueurs.metresEnMm(p.absolue!!), zero) ?: return
        consigner(s.serie, a, archivee = false, marge = 2 * Temps.JOUR)
    }

    /** Contrôle quotidien du zéro d'échelle publié dans les métadonnées SPW. */
    private suspend fun controlerZerosPublies(r: Reglages) {
        val now = horloge()
        for (code in listOf(r.stationPrincipale, r.stationAval)) {
            val s = stationDao.parCode(code) ?: continue
            val ts = s.tsHauteur ?: continue
            val meta = runCatching { kiwis.metadonnees(ts) }.getOrNull() ?: continue
            val mm = meta.zeroM?.let { Longueurs.metresEnMm(it) } ?: continue
            if (mm != s.zeroPublieMm || meta.zeroDepuis != s.zeroPublieDepuis) {
                stationDao.enregistrer(s.copy(zeroPublieMm = mm, zeroPublieDepuis = meta.zeroDepuis, majLe = now))
                if (s.zeroPublieMm != null) {
                    journal.ecrire(
                        TypeJournal.STATION, code,
                        "Zéro publié par le SPW modifié : ${Longueurs.texte(s.zeroPublieMm, 3)} m → ${Longueurs.texte(mm, 3)} m" +
                            (meta.zeroDepuis?.let { " (depuis le ${Temps.date(it)})" } ?: ""),
                    )
                }
            }
            val actuel = Zeros.versionValideA(stationDao.zeros(code).map { it.versionZero() }, now)
            if (actuel != null && actuel.valeurMm != mm) {
                consigner(
                    Serie.hauteur(code),
                    AnomalieDetectee(
                        TypeAnomalie.ZERO_DIFFERENT, now, now,
                        "Zéro publié par le SPW ${Longueurs.texte(mm, 3)} m ≠ zéro paramétré ${Longueurs.texte(actuel.valeurMm, 3)} m. " +
                            "Vérifiez et, si le zéro a changé, créez une nouvelle version (Zéros).",
                    ),
                    archivee = false, marge = 2 * Temps.JOUR,
                )
            }
        }
        reglages.majEtat { it.copy(dernierControleZero = now) }
    }

    /** Rattrapage par blocs adaptatifs (≈ 40 000 valeurs par demande). Stations aval d'abord (courtes). */
    private suspend fun rattraper(series: List<SerieSuivie>, r: Reglages, maxBlocs: Int, echeance: Long): Pair<Int, Boolean> {
        var blocs = 0
        var nb = 0
        for (s in series.sortedBy { if (it.role == RoleStation.AVAL) 0 else 1 }) {
            var curseur = reglages.etatActuel().curseurs[s.serie] ?: continue
            val depart = curseur
            var duree = Decoupage.prochaineDuree(null)
            while (blocs < maxBlocs && horloge() < echeance) {
                val now = horloge()
                val fin = minOf(curseur + duree, now)
                val pts = kiwis.valeurs(listOf(s.tsId), curseur, fin).firstOrNull { it.tsId == s.tsId }?.points.orEmpty()
                blocs++
                nb += enregistrerSerie(s, pts, r, historique = fin < now - r.relectureJours * Temps.JOUR, compter = false).first
                val pas = Decoupage.pasMedian(pts.map { it.t })
                duree = if (pas != null) Decoupage.prochaineDuree(pas) else minOf(duree * 2, Decoupage.DUREE_MAX)
                // Réponse possiblement tronquée par la limite du service : reprendre au dernier instant reçu.
                curseur = if (pts.size >= LIMITE_REPONSE) pts.last().t else fin
                if (curseur >= now - Temps.HEURE) {
                    reglages.majEtat { it.copy(curseurs = it.curseurs - s.serie) }
                    journal.ecrire(TypeJournal.RATTRAPAGE, s.serie, "Rattrapage terminé (depuis le ${Temps.date(depart)}).")
                    break
                }
                val c = curseur
                reglages.majEtat { it.copy(curseurs = it.curseurs + (s.serie to c)) }
                delay(PAUSE_ENTRE_DEMANDES_MS)
            }
            if (blocs >= maxBlocs || horloge() >= echeance) break
        }
        val restant = reglages.etatActuel().curseurs.isNotEmpty()
        if (!restant) reglages.majEtat { if (it.rattrapageTermine) it else it.copy(rattrapageTermine = true) }
        return nb to restant
    }

    private suspend fun signalerRetard(precedente: Long?, debut: Long, r: Reglages) {
        if (precedente == null) return
        val ecart = debut - precedente
        if (ecart > 2 * r.periodeCollecteMin * Temps.MINUTE + 5 * Temps.MINUTE) {
            consigner(
                null,
                AnomalieDetectee(
                    TypeAnomalie.COLLECTE_RETARDEE, precedente, debut,
                    "Aucune collecte réussie pendant ${Temps.duree(ecart)} (téléphone hors ligne, en veille prolongée ou en économie d'énergie). " +
                        "Les données manquées sont rattrapées automatiquement.",
                ),
                archivee = false, marge = 0,
            )
        }
    }

    /** Données aval : conservation glissante, sauf autour des mesures. Journal des collectes : 90 jours. */
    private suspend fun purger(r: Reglages) {
        val now = horloge()
        val avant = now - r.retentionAvalJours * Temps.JOUR
        listOf(Serie.hauteur(r.stationAval), Serie.debit(r.stationAval)).forEach { valeurDao.purger(it, avant, MARGE_AUTOUR_MESURES) }
        collecteDao.purger(now - 90 * Temps.JOUR)
    }

    /** Enregistre une anomalie, ou prolonge une anomalie identique qui la chevauche (pas de doublons). */
    private suspend fun consigner(serie: String?, a: AnomalieDetectee, archivee: Boolean, marge: Long = 15 * Temps.MINUTE) {
        val existante = anomalieDao.chevauchante(serie, a.type.name, a.debut, a.fin, marge)
        if (existante == null) {
            anomalieDao.inserer(
                AnomalieEntite(
                    serie = serie, type = a.type.name, debut = a.debut, fin = a.fin, detail = a.detail, detecteeLe = horloge(),
                    statut = if (archivee) StatutAnomalie.ACQUITTEE else StatutAnomalie.OUVERTE,
                ),
            )
        } else if (a.debut < existante.debut || a.fin > existante.fin) {
            anomalieDao.maj(
                existante.copy(
                    debut = minOf(existante.debut, a.debut), fin = maxOf(existante.fin, a.fin), detail = a.detail,
                    statut = if (archivee) existante.statut else StatutAnomalie.OUVERTE,
                ),
            )
        }
    }

    companion object {
        const val PAS_MAX_S = 3600
        const val LIMITE_REPONSE = 240_000
        const val PAUSE_ENTRE_DEMANDES_MS = 1_000L
        /** Les valeurs aval sont conservées ± 3 h autour de chaque mesure (interpolation et tendance). */
        const val MARGE_AUTOUR_MESURES = 3 * Temps.HEURE
        /** Validité par défaut d'un zéro sans date publiée. */
        val DEBUT_ZERO_DEFAUT = Temps.lireIso("1900-01-01T00:00:00Z")

        /**
         * Zéro de référence interne si les métadonnées SPW sont indisponibles au premier lancement :
         * 6651 REMOUCHAMPS, 126,268 m (fiche station SPW, repère du 04/04/1967) – à confirmer.
         */
        val ZEROS_CONNUS: Map<String, Triple<Int, Long, String>> = mapOf(
            "6651" to Triple(126_268, Temps.lireIso("1967-04-04T00:00:00Z"), "Fiche station SPW 6651 : zéro 126,268 m (repère du 04/04/1967)"),
        )
    }
}
