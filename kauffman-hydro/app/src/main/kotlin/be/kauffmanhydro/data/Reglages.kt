package be.kauffmanhydro.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import be.kauffmanhydro.core.EtatNotifications
import be.kauffmanhydro.core.Longueurs
import be.kauffmanhydro.core.Temps
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/** Réglages modifiables par l'utilisateur (valeurs par défaut validées). Longueurs en mm. */
data class Reglages(
    val stationPrincipale: String = "6651",
    val stationAval: String = "6621",
    val largeurFenetreMm: Int = 100,
    val seuilEcartMin: Int = 20,
    val seuilTendanceMmH: Int = 10,
    val seuilSautMm: Int = 200,
    val periodeCollecteMin: Int = 15,
    val relectureJours: Int = 7,
    val retentionAvalJours: Int = 60,
    /** Début du rattrapage d'historique de la station principale (UTC). */
    val debutHistorique: Long = DEBUT_HISTORIQUE_DEFAUT,
    val plageMinMm: Int = 120_000,
    val plageMaxMm: Int = 135_000,
    val notifications: Boolean = true,
    val silenceDebutMin: Int = 22 * 60,
    val silenceFinMin: Int = 7 * 60,
    val rearmementH: Int = 12,
    val seuilRarePct: Double = 1.0,
    val donneeAncienneMin: Int = 60,
    val operateurParDefaut: String = "",
) {
    val seuilEcartMs: Long get() = seuilEcartMin * Temps.MINUTE

    /** Liste lisible pour l'export Excel et l'écran d'information. */
    fun resume(): List<Pair<String, String>> = listOf(
        "Station principale" to stationPrincipale,
        "Station aval" to stationAval,
        "Largeur de fenêtre" to "${Longueurs.texte(largeurFenetreMm)} m",
        "Seuil d'avertissement d'interpolation" to "$seuilEcartMin min",
        "Seuil « stable »" to "< ${Longueurs.texte(seuilTendanceMmH, 3)} m/h",
        "Seuil de saut suspect" to "${Longueurs.texte(seuilSautMm)} m en ≤ 15 min",
        "Fréquence de collecte" to "$periodeCollecteMin min",
        "Relecture des données récentes" to "$relectureJours jours",
        "Conservation des données aval" to "$retentionAvalJours jours (+ autour des mesures)",
        "Début de l'historique station principale" to Temps.date(debutHistorique),
        "Plage de vraisemblance au site" to "${Longueurs.texte(plageMinMm)} – ${Longueurs.texte(plageMaxMm)} m",
        "Notifications" to if (notifications) "activées" else "désactivées",
        "Heures de silence" to "${hm(silenceDebutMin)} – ${hm(silenceFinMin)}",
        "Réarmement d'une tranche" to "$rearmementH h",
        "Tranche rare (hautes eaux)" to "< ${seuilRarePct.toString().replace('.', ',')} % du temps",
    )

    companion object {
        /** 01/01/1974 00:00 heure belge (= 31/12/1973 23:00 UTC) : début de la série « 05-Hauteur.Complet » de 6651 publiée par le SPW. */
        const val DEBUT_HISTORIQUE_DEFAUT = 126_226_800_000L
        fun hm(min: Int) = "%02d:%02d".format(min / 60, min % 60)
    }
}

/** État interne persistant (non modifiable directement par l'utilisateur). */
data class EtatInterne(
    val notifications: EtatNotifications = EtatNotifications(),
    val derniereRelecture: Long = 0,
    val dernierControleZero: Long = 0,
    val derniereAlerteCollecte: Long = 0,
    val rattrapageTermine: Boolean = false,
    val premierLancementFait: Boolean = false,
    /** Rattrapage en cours : prochain instant à demander, par série (« 6651:H » → ms UTC). Série absente = à jour. */
    val curseurs: Map<String, Long> = emptyMap(),
)

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "reglages")

class DepotReglages(private val context: Context) {
    private val ds get() = context.dataStore
    private val json = Json { ignoreUnknownKeys = true }
    private val serCurseurs = MapSerializer(String.serializer(), Long.serializer())

    private object K {
        val stationPrincipale = stringPreferencesKey("stationPrincipale")
        val stationAval = stringPreferencesKey("stationAval")
        val largeur = intPreferencesKey("largeurFenetreMm")
        val seuilEcart = intPreferencesKey("seuilEcartMin")
        val seuilTendance = intPreferencesKey("seuilTendanceMmH")
        val seuilSaut = intPreferencesKey("seuilSautMm")
        val periode = intPreferencesKey("periodeCollecteMin")
        val relecture = intPreferencesKey("relectureJours")
        val retention = intPreferencesKey("retentionAvalJours")
        val debutHistorique = longPreferencesKey("debutHistorique")
        val plageMin = intPreferencesKey("plageMinMm")
        val plageMax = intPreferencesKey("plageMaxMm")
        val notifications = booleanPreferencesKey("notifications")
        val silenceDebut = intPreferencesKey("silenceDebutMin")
        val silenceFin = intPreferencesKey("silenceFinMin")
        val rearmement = intPreferencesKey("rearmementH")
        val seuilRare = doublePreferencesKey("seuilRarePct")
        val ancienne = intPreferencesKey("donneeAncienneMin")
        val operateur = stringPreferencesKey("operateurParDefaut")
        // état interne
        val etatNotif = stringPreferencesKey("etat.notifications")
        val relectureFaite = longPreferencesKey("etat.derniereRelecture")
        val controleZero = longPreferencesKey("etat.dernierControleZero")
        val alerteCollecte = longPreferencesKey("etat.derniereAlerteCollecte")
        val rattrapage = booleanPreferencesKey("etat.rattrapageTermine")
        val premierLancement = booleanPreferencesKey("etat.premierLancementFait")
        val curseurs = stringPreferencesKey("etat.curseurs")
    }

    val reglages: Flow<Reglages> = ds.data.map { p -> lire(p) }
    val etat: Flow<EtatInterne> = ds.data.map { p -> lireEtat(p) }

    suspend fun actuels(): Reglages = reglages.first()
    suspend fun etatActuel(): EtatInterne = etat.first()

    private fun lire(p: Preferences): Reglages {
        val d = Reglages()
        return Reglages(
            stationPrincipale = p[K.stationPrincipale] ?: d.stationPrincipale,
            stationAval = p[K.stationAval] ?: d.stationAval,
            largeurFenetreMm = p[K.largeur] ?: d.largeurFenetreMm,
            seuilEcartMin = p[K.seuilEcart] ?: d.seuilEcartMin,
            seuilTendanceMmH = p[K.seuilTendance] ?: d.seuilTendanceMmH,
            seuilSautMm = p[K.seuilSaut] ?: d.seuilSautMm,
            periodeCollecteMin = p[K.periode] ?: d.periodeCollecteMin,
            relectureJours = p[K.relecture] ?: d.relectureJours,
            retentionAvalJours = p[K.retention] ?: d.retentionAvalJours,
            debutHistorique = p[K.debutHistorique] ?: d.debutHistorique,
            plageMinMm = p[K.plageMin] ?: d.plageMinMm,
            plageMaxMm = p[K.plageMax] ?: d.plageMaxMm,
            notifications = p[K.notifications] ?: d.notifications,
            silenceDebutMin = p[K.silenceDebut] ?: d.silenceDebutMin,
            silenceFinMin = p[K.silenceFin] ?: d.silenceFinMin,
            rearmementH = p[K.rearmement] ?: d.rearmementH,
            seuilRarePct = p[K.seuilRare] ?: d.seuilRarePct,
            donneeAncienneMin = p[K.ancienne] ?: d.donneeAncienneMin,
            operateurParDefaut = p[K.operateur] ?: d.operateurParDefaut,
        )
    }

    private fun lireEtat(p: Preferences) = EtatInterne(
        notifications = p[K.etatNotif]?.let { runCatching { json.decodeFromString(EtatNotifications.serializer(), it) }.getOrNull() } ?: EtatNotifications(),
        derniereRelecture = p[K.relectureFaite] ?: 0,
        dernierControleZero = p[K.controleZero] ?: 0,
        derniereAlerteCollecte = p[K.alerteCollecte] ?: 0,
        rattrapageTermine = p[K.rattrapage] ?: false,
        premierLancementFait = p[K.premierLancement] ?: false,
        curseurs = p[K.curseurs]?.let { runCatching { json.decodeFromString(serCurseurs, it) }.getOrNull() } ?: emptyMap(),
    )

    suspend fun enregistrer(r: Reglages) {
        ds.edit { p -> ecrire(p, r) }
    }

    private fun ecrire(p: MutablePreferences, r: Reglages) {
        p[K.stationPrincipale] = r.stationPrincipale
        p[K.stationAval] = r.stationAval
        p[K.largeur] = r.largeurFenetreMm
        p[K.seuilEcart] = r.seuilEcartMin
        p[K.seuilTendance] = r.seuilTendanceMmH
        p[K.seuilSaut] = r.seuilSautMm
        p[K.periode] = r.periodeCollecteMin
        p[K.relecture] = r.relectureJours
        p[K.retention] = r.retentionAvalJours
        p[K.debutHistorique] = r.debutHistorique
        p[K.plageMin] = r.plageMinMm
        p[K.plageMax] = r.plageMaxMm
        p[K.notifications] = r.notifications
        p[K.silenceDebut] = r.silenceDebutMin
        p[K.silenceFin] = r.silenceFinMin
        p[K.rearmement] = r.rearmementH
        p[K.seuilRare] = r.seuilRarePct
        p[K.ancienne] = r.donneeAncienneMin
        p[K.operateur] = r.operateurParDefaut
    }

    suspend fun majEtat(bloc: (EtatInterne) -> EtatInterne) {
        ds.edit { p ->
            val n = bloc(lireEtat(p))
            p[K.etatNotif] = json.encodeToString(EtatNotifications.serializer(), n.notifications)
            p[K.relectureFaite] = n.derniereRelecture
            p[K.controleZero] = n.dernierControleZero
            p[K.alerteCollecte] = n.derniereAlerteCollecte
            p[K.rattrapage] = n.rattrapageTermine
            p[K.premierLancement] = n.premierLancementFait
            p[K.curseurs] = json.encodeToString(serCurseurs, n.curseurs)
        }
    }

    /** Pour la sauvegarde : réglages utilisateur uniquement (l'état interne est recalculé). */
    suspend fun exporter(): Map<String, String> {
        val r = actuels()
        return mapOf(
            "stationPrincipale" to r.stationPrincipale, "stationAval" to r.stationAval,
            "largeurFenetreMm" to "${r.largeurFenetreMm}", "seuilEcartMin" to "${r.seuilEcartMin}",
            "seuilTendanceMmH" to "${r.seuilTendanceMmH}", "seuilSautMm" to "${r.seuilSautMm}",
            "periodeCollecteMin" to "${r.periodeCollecteMin}", "relectureJours" to "${r.relectureJours}",
            "retentionAvalJours" to "${r.retentionAvalJours}", "debutHistorique" to "${r.debutHistorique}",
            "plageMinMm" to "${r.plageMinMm}", "plageMaxMm" to "${r.plageMaxMm}",
            "notifications" to "${r.notifications}", "silenceDebutMin" to "${r.silenceDebutMin}",
            "silenceFinMin" to "${r.silenceFinMin}", "rearmementH" to "${r.rearmementH}",
            "seuilRarePct" to "${r.seuilRarePct}", "donneeAncienneMin" to "${r.donneeAncienneMin}",
            "operateurParDefaut" to r.operateurParDefaut,
        )
    }

    suspend fun importer(m: Map<String, String>) {
        val d = Reglages()
        fun i(k: String, def: Int) = m[k]?.toIntOrNull() ?: def
        val r = Reglages(
            stationPrincipale = m["stationPrincipale"] ?: d.stationPrincipale,
            stationAval = m["stationAval"] ?: d.stationAval,
            largeurFenetreMm = i("largeurFenetreMm", d.largeurFenetreMm),
            seuilEcartMin = i("seuilEcartMin", d.seuilEcartMin),
            seuilTendanceMmH = i("seuilTendanceMmH", d.seuilTendanceMmH),
            seuilSautMm = i("seuilSautMm", d.seuilSautMm),
            periodeCollecteMin = i("periodeCollecteMin", d.periodeCollecteMin),
            relectureJours = i("relectureJours", d.relectureJours),
            retentionAvalJours = i("retentionAvalJours", d.retentionAvalJours),
            debutHistorique = m["debutHistorique"]?.toLongOrNull() ?: d.debutHistorique,
            plageMinMm = i("plageMinMm", d.plageMinMm),
            plageMaxMm = i("plageMaxMm", d.plageMaxMm),
            notifications = m["notifications"]?.toBooleanStrictOrNull() ?: d.notifications,
            silenceDebutMin = i("silenceDebutMin", d.silenceDebutMin),
            silenceFinMin = i("silenceFinMin", d.silenceFinMin),
            rearmementH = i("rearmementH", d.rearmementH),
            seuilRarePct = m["seuilRarePct"]?.toDoubleOrNull() ?: d.seuilRarePct,
            donneeAncienneMin = i("donneeAncienneMin", d.donneeAncienneMin),
            operateurParDefaut = m["operateurParDefaut"] ?: d.operateurParDefaut,
        )
        ds.edit { p -> ecrire(p, r) }
        majEtat { EtatInterne(premierLancementFait = true) }
    }
}
