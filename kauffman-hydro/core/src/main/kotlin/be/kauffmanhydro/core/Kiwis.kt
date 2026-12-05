package be.kauffmanhydro.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.URLEncoder

/**
 * Accès au service KiWIS public du SPW (https://hydrometrie.wallonie.be/services/KiWIS/KiWIS),
 * utilisé par le portail hydrometrie.wallonie.be lui-même. Toutes les dates sont demandées en UTC.
 * Limite serveur : 250 000 valeurs par requête (checkValueLimit) ; cache serveur de 5 min.
 */
object KiwisUrls {
    const val BASE = "https://hydrometrie.wallonie.be/services/KiWIS/KiWIS"
    private const val COMMUN = "?service=kisters&type=queryServices&datasource=0&format=json"

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    /** Valeurs de séries entre deux instants (UTC). Sans [fromMs] : dernière valeur seulement. */
    fun valeurs(tsIds: List<String>, fromMs: Long?, toMs: Long?): String = buildString {
        append(BASE).append(COMMUN).append("&request=getTimeseriesValues")
        append("&ts_id=").append(enc(tsIds.joinToString(",")))
        if (fromMs != null) append("&from=").append(enc(Temps.isoUtc(fromMs)))
        if (toMs != null) append("&to=").append(enc(Temps.isoUtc(toMs)))
        append("&timezone=UTC")
        append("&returnfields=").append(enc("Timestamp,Value,Absolute Value,Quality Code"))
    }

    /** Liste des séries d'une station (pour retrouver les identifiants des séries « Complet »). */
    fun series(stationNo: String): String = buildString {
        append(BASE).append(COMMUN).append("&request=getTimeseriesList")
        append("&station_no=").append(enc(stationNo))
        append("&ts_name=").append(enc("05-*"))
        append("&returnfields=").append(enc("station_no,station_name,ts_id,ts_name,ts_shortname,parametertype_name,coverage"))
    }

    /** Dernière valeur d'une série avec les métadonnées de la station (zéro d'échelle publié). */
    fun metadonnees(tsId: String): String = buildString {
        append(BASE).append(COMMUN).append("&request=getTimeseriesValues")
        append("&ts_id=").append(enc(tsId))
        append("&timezone=UTC&returnfields=").append(enc("Timestamp,Value"))
        append("&metadata=true&md_returnfields=").append(enc("station_no,station_name,river_name,ca_sta"))
        append("&ca_sta_returnfields=").append(enc("station_gauge_datum,station_gauge_datum_from"))
    }
}

data class PointRecu(val t: Long, val valeur: Double?, val absolue: Double?, val qualite: Int?)
data class SerieRecue(val tsId: String, val points: List<PointRecu>)
data class SerieInfo(
    val stationNo: String,
    val stationNom: String,
    val tsId: String,
    val tsNom: String,
    val parametre: String,
    val depuis: Long?,
    val jusqua: Long?,
)
data class MetadonneesStation(val stationNo: String?, val stationNom: String?, val riviere: String?, val zeroM: Double?, val zeroDepuis: Long?)

class KiwisException(message: String) : Exception(message)

object KiwisParser {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    const val SERIE_HAUTEUR = "05-Hauteur.Complet"
    const val SERIE_DEBIT = "05-Debit.Complet"

    private fun racine(texte: String): JsonElement {
        val e = try { json.parseToJsonElement(texte) } catch (ex: Exception) {
            throw KiwisException("Réponse illisible du service SPW : ${ex.message}")
        }
        if (e is JsonObject && e["type"]?.jsonPrimitive?.content == "error") {
            throw KiwisException("Erreur du service SPW : ${e["message"]?.jsonPrimitive?.content ?: "inconnue"}")
        }
        return e
    }

    private fun JsonElement?.texte(): String? = (this as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content
    private fun JsonElement?.nombre(): Double? = (this as? JsonPrimitive)?.takeIf { it !is JsonNull }?.let { it.doubleOrNull ?: it.content.replace(',', '.').toDoubleOrNull() }

    fun valeurs(texte: String): List<SerieRecue> {
        val r = racine(texte)
        val liste = r as? JsonArray ?: throw KiwisException("Format inattendu (liste attendue)")
        return liste.map { el ->
            val o = el.jsonObject
            val tsId = o["ts_id"].texte() ?: throw KiwisException("ts_id manquant")
            val colonnes = (o["columns"].texte() ?: "").split(',').map { it.trim() }
            val iT = colonnes.indexOf("Timestamp")
            val iV = colonnes.indexOf("Value")
            val iA = colonnes.indexOf("Absolute Value")
            val iQ = colonnes.indexOf("Quality Code")
            if (iT < 0) throw KiwisException("Colonne Timestamp absente")
            val data = (o["data"] as? JsonArray) ?: JsonArray(emptyList())
            val points = data.mapNotNull { ligne ->
                val a = ligne.jsonArray
                val ts = a.getOrNull(iT).texte() ?: return@mapNotNull null
                PointRecu(
                    t = Temps.lireIso(ts),
                    valeur = if (iV >= 0) a.getOrNull(iV).nombre() else null,
                    absolue = if (iA >= 0) a.getOrNull(iA).nombre() else null,
                    qualite = if (iQ >= 0) (a.getOrNull(iQ) as? JsonPrimitive)?.intOrNull else null,
                )
            }.sortedBy { it.t }
            SerieRecue(tsId, points)
        }
    }

    fun series(texte: String): List<SerieInfo> {
        val r = racine(texte)
        val lignes = r as? JsonArray ?: throw KiwisException("Format inattendu (tableau attendu)")
        if (lignes.isEmpty()) return emptyList()
        val entete = lignes[0].jsonArray.map { it.texte() ?: "" }
        fun idx(n: String) = entete.indexOf(n)
        return lignes.drop(1).map { l ->
            val a = l.jsonArray
            fun champ(n: String) = idx(n).takeIf { it >= 0 }?.let { a.getOrNull(it).texte() }
            SerieInfo(
                stationNo = champ("station_no") ?: "",
                stationNom = champ("station_name") ?: "",
                tsId = champ("ts_id") ?: "",
                tsNom = champ("ts_name") ?: "",
                parametre = champ("parametertype_name") ?: "",
                depuis = champ("from")?.takeIf { it.isNotBlank() }?.let { runCatching { Temps.lireIso(it) }.getOrNull() },
                jusqua = champ("to")?.takeIf { it.isNotBlank() }?.let { runCatching { Temps.lireIso(it) }.getOrNull() },
            )
        }
    }

    fun metadonnees(texte: String): MetadonneesStation {
        val r = racine(texte)
        val o = (r as? JsonArray)?.firstOrNull()?.jsonObject ?: throw KiwisException("Métadonnées absentes")
        val depuis = o["station_gauge_datum_from"].texte()?.toLongOrNull()
        return MetadonneesStation(
            stationNo = o["station_no"].texte(),
            stationNom = o["station_name"].texte(),
            riviere = o["river_name"].texte(),
            zeroM = o["station_gauge_datum"].nombre(),
            zeroDepuis = depuis,
        )
    }
}

/** Découpage des demandes d'historique pour rester très en dessous de la limite de 250 000 valeurs. */
object Decoupage {
    const val VALEURS_VISEES = 40_000L
    val DUREE_MIN = Temps.JOUR
    val DUREE_MAX = 5 * 365 * Temps.JOUR

    /**
     * Durée de la prochaine demande, d'après le pas de temps observé dans la réponse précédente
     * (5 min récemment, 1 h dans l'historique ancien). Sans estimation : 30 jours.
     */
    fun prochaineDuree(pasObserveMs: Long?): Long {
        if (pasObserveMs == null || pasObserveMs <= 0) return 30 * Temps.JOUR
        return (pasObserveMs * VALEURS_VISEES).coerceIn(DUREE_MIN, DUREE_MAX)
    }

    /** Pas de temps médian d'une liste d'instants triés. */
    fun pasMedian(instants: List<Long>): Long? {
        if (instants.size < 2) return null
        val d = instants.zipWithNext { a, b -> b - a }.filter { it > 0 }.sorted()
        return if (d.isEmpty()) null else d[d.size / 2]
    }
}
