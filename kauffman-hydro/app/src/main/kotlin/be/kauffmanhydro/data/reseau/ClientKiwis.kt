package be.kauffmanhydro.data.reseau

import be.kauffmanhydro.core.KiwisException
import be.kauffmanhydro.core.KiwisParser
import be.kauffmanhydro.core.KiwisUrls
import be.kauffmanhydro.core.MetadonneesStation
import be.kauffmanhydro.core.SerieInfo
import be.kauffmanhydro.core.SerieRecue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Accès au service KiWIS du SPW (abstraction pour les tests). */
interface SourceKiwis {
    suspend fun valeurs(tsIds: List<String>, fromMs: Long?, toMs: Long?): List<SerieRecue>
    suspend fun series(stationNo: String): List<SerieInfo>
    suspend fun metadonnees(tsId: String): MetadonneesStation
}

/**
 * Client HTTP du service KiWIS (hydrometrie.wallonie.be).
 * User-Agent générique, sans aucune donnée personnelle. Réponses compressées (gzip) gérées par OkHttp.
 */
class ClientKiwis(private val http: OkHttpClient = creerClient()) : SourceKiwis {

    override suspend fun valeurs(tsIds: List<String>, fromMs: Long?, toMs: Long?): List<SerieRecue> {
        val texte = lire(KiwisUrls.valeurs(tsIds, fromMs, toMs))
        return withContext(Dispatchers.Default) { KiwisParser.valeurs(texte) }
    }

    override suspend fun series(stationNo: String): List<SerieInfo> = KiwisParser.series(lire(KiwisUrls.series(stationNo)))

    override suspend fun metadonnees(tsId: String): MetadonneesStation = KiwisParser.metadonnees(lire(KiwisUrls.metadonnees(tsId)))

    private suspend fun lire(url: String): String = withContext(Dispatchers.IO) {
        val requete = Request.Builder().url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/json")
            .build()
        val call = http.newCall(requete)
        val reponse = call.attendre()
        reponse.use { r ->
            if (!r.isSuccessful) throw KiwisException("Service SPW indisponible (HTTP ${r.code})")
            r.body.string()
        }
    }

    private suspend fun Call.attendre(): Response = suspendCancellableCoroutine { cont ->
        cont.invokeOnCancellation { runCatching { cancel() } }
        enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (!cont.isCancelled) cont.resumeWithException(KiwisException("Réseau indisponible ou service SPW injoignable (${e.message ?: e.javaClass.simpleName})"))
            }

            override fun onResponse(call: Call, response: Response) {
                cont.resume(response)
            }
        })
    }

    companion object {
        const val USER_AGENT = "KauffmanHydro/1.0 (Android)"

        fun creerClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(180, TimeUnit.SECONDS)
            .callTimeout(5, TimeUnit.MINUTES)
            .retryOnConnectionFailure(true)
            .build()
    }
}
