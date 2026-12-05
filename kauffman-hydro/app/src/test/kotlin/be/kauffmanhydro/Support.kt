package be.kauffmanhydro

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.testing.WorkManagerTestInitHelper
import be.kauffmanhydro.core.KiwisException
import be.kauffmanhydro.core.MetadonneesStation
import be.kauffmanhydro.core.PointRecu
import be.kauffmanhydro.core.SerieInfo
import be.kauffmanhydro.core.SerieRecue
import be.kauffmanhydro.core.Temps
import be.kauffmanhydro.data.db.BaseHydro
import be.kauffmanhydro.data.reseau.ClientKiwis
import be.kauffmanhydro.data.reseau.SourceKiwis
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.io.File
import kotlin.math.PI
import kotlin.math.sin

/** Horloge des tests (fixe, avancée explicitement). */
object Horloge {
    val T0: Long = Temps.lireIso("2026-12-05T11:00:00Z")
    @Volatile var maintenant: Long = T0
}

/**
 * Service KiWIS SIMULÉ : séries entièrement fictives (sinusoïdes au pas de 5 min),
 * stations « FICTIVE A » (principale) et « FICTIVE B » (aval). Aucune donnée réelle du SPW.
 */
class FauxKiwis(private val horloge: () -> Long) : SourceKiwis {
    var debutDonnees: Long = Horloge.T0 - 90 * Temps.JOUR
    var pas: Long = 5 * Temps.MINUTE
    var qualite: Int = 40
    var trous: List<LongRange> = emptyList()
    var echec: Exception? = null
    val demandes = mutableListOf<Triple<List<String>, Long?, Long?>>()

    private fun onde(t: Long, periode: Long, dephasage: Long = 0) = sin(2 * PI * (t - dephasage) / periode)

    fun valeur(ts: String, t: Long): Double = when (ts) {
        "1001" -> 0.700 + 0.350 * onde(t, 3 * Temps.JOUR) + 0.080 * onde(t, 17 * Temps.HEURE)
        "2001" -> 1.200 + 0.400 * onde(t, 3 * Temps.JOUR, 2 * Temps.HEURE)
        "2002" -> 18.0 + 9.0 * onde(t, 3 * Temps.JOUR, 2 * Temps.HEURE)
        else -> 0.0
    }.let { Math.round(it * 1000) / 1000.0 }

    private val zeros = mapOf("1001" to 126.000, "2001" to 110.000)

    override suspend fun valeurs(tsIds: List<String>, fromMs: Long?, toMs: Long?): List<SerieRecue> {
        echec?.let { throw it }
        demandes += Triple(tsIds, fromMs, toMs)
        val now = horloge()
        val de = maxOf(fromMs ?: (now - Temps.JOUR), debutDonnees)
        val a = minOf(toMs ?: now, now)
        val premier = ((de + pas - 1) / pas) * pas
        return tsIds.map { ts ->
            val pts = generateSequence(premier) { it + pas }.takeWhile { it <= a }
                .filter { t -> trous.none { t in it } }
                .map { t -> val v = valeur(ts, t); PointRecu(t, v, zeros[ts]?.let { z -> Math.round((z + v) * 1000) / 1000.0 }, qualite) }
                .toList()
            SerieRecue(ts, pts)
        }
    }

    override suspend fun series(stationNo: String): List<SerieInfo> = when (stationNo) {
        "6651" -> listOf(
            SerieInfo("6651", "FICTIVE A", "1001", "05-Hauteur.Complet", "H", debutDonnees, null),
            SerieInfo("6651", "FICTIVE A", "1002", "05-Debit.Complet", "Q", debutDonnees, null),
        )
        "6621" -> listOf(
            SerieInfo("6621", "FICTIVE B", "2001", "05-Hauteur.Complet", "H", debutDonnees, null),
            SerieInfo("6621", "FICTIVE B", "2002", "05-Debit.Complet", "Q", debutDonnees, null),
        )
        else -> throw KiwisException("Station inconnue")
    }

    override suspend fun metadonnees(tsId: String): MetadonneesStation = when (tsId) {
        "1001" -> MetadonneesStation("6651", "FICTIVE A", "Rivière fictive", zeros["1001"], Temps.lireIso("1967-01-01T00:00:00Z"))
        "2001" -> MetadonneesStation("6621", "FICTIVE B", "Rivière fictive", zeros["2001"], Temps.lireIso("1968-01-01T00:00:00Z"))
        else -> MetadonneesStation(null, null, null, null, null)
    }
}

/**
 * Application de test : base Room en mémoire, réglages dans un fichier propre au test, WorkManager de test,
 * source KiWIS simulée (ou le vrai service SPW si -Ddemo.reel=true, pour la démonstration uniquement).
 */
class HydroAppTest : HydroApp() {
    override fun creerConteneur(): Conteneur {
        WorkManagerTestInitHelper.initializeTestWorkManager(this)
        val base = Room.inMemoryDatabaseBuilder(this, BaseHydro::class.java).build()
        val ds = PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + SupervisorJob())) {
            File(filesDir, "reglages-test-${System.nanoTime()}.preferences_pb")
        }
        val reel = System.getProperty("demo.reel") == "true"
        val source: SourceKiwis = if (reel) ClientKiwis() else FauxKiwis { Horloge.maintenant }
        return Conteneur(this, source, base, ds, horloge = if (reel) System::currentTimeMillis else ({ Horloge.maintenant }))
    }

    override fun demarrer() {}
}

fun conteneurTest(): Conteneur = ApplicationProvider.getApplicationContext<HydroAppTest>().conteneur
