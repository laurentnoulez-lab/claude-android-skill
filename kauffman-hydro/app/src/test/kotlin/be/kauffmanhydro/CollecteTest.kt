package be.kauffmanhydro

import androidx.test.ext.junit.runners.AndroidJUnit4
import be.kauffmanhydro.core.KiwisException
import be.kauffmanhydro.core.Temps
import be.kauffmanhydro.core.TypeAnomalie
import be.kauffmanhydro.data.Reglages
import be.kauffmanhydro.data.TypeCollecte
import be.kauffmanhydro.data.db.StatutZeroStation
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@RunWith(AndroidJUnit4::class)
@Config(application = HydroAppTest::class, sdk = [36])
class CollecteTest {
    private lateinit var c: Conteneur
    private lateinit var faux: FauxKiwis
    private val j = Temps.JOUR
    private val m = Temps.MINUTE

    @Before
    fun preparer() = runBlocking {
        Horloge.maintenant = Horloge.T0
        c = conteneurTest()
        faux = c.kiwis as FauxKiwis
        c.reglages.enregistrer(Reglages(debutHistorique = Horloge.T0 - 20 * j))
    }

    @Test
    fun `premiere collecte, rattrapage par blocs puis collecte reguliere avec recouvrement`() = runBlocking {
        val b = c.stations.collecter(TypeCollecte.MANUELLE, maxBlocs = 0, budgetMs = m)
        assertTrue(b.succes, b.message)
        // Stations configurées et zéro initial « à confirmer »
        val s = c.base.stations().parCode("6651")!!
        assertEquals("1001", s.tsHauteur); assertEquals("1002", s.tsDebit); assertEquals(126_000, s.zeroPublieMm)
        val z = c.base.stations().zeros("6651").single()
        assertEquals(126_000, z.valeurMm); assertEquals(StatutZeroStation.A_CONFIRMER, z.statut)
        // 7 jours récents au pas de 5 min (bornes incluses)
        assertEquals(7 * 288 + 1, c.base.valeurs().nombre("6651:H"))
        val etat = c.reglages.etatActuel()
        assertEquals(Horloge.T0 - 20 * j, etat.curseurs["6651:H"])
        assertEquals(Horloge.T0 - 60 * j, etat.curseurs["6621:H"])
        assertTrue(b.rattrapageRestant)
        // Une seule demande groupée pour les trois séries
        assertEquals(listOf("1001", "2001", "2002"), faux.demandes.single().first)

        val r = c.stations.collecter(TypeCollecte.RATTRAPAGE, maxBlocs = 20, budgetMs = 10 * m)
        assertTrue(r.succes, r.message)
        assertFalse(r.rattrapageRestant)
        assertTrue(c.reglages.etatActuel().rattrapageTermine)
        assertEquals(20 * 288 + 1, c.base.valeurs().nombre("6651:H"))
        assertEquals(60 * 288 + 1, c.base.valeurs().nombre("6621:Q"))
        val trous = c.base.anomalies().toutes().filter { it.type == TypeAnomalie.TROU_SERVEUR.name }
        assertTrue(trous.isEmpty(), "aucun trou dans des données continues")

        // 15 min plus tard : une demande groupée depuis la dernière valeur − 1 h
        val avant = c.base.valeurs().dernierInstant("6651:H")!!
        Horloge.maintenant += 15 * m
        faux.demandes.clear()
        val p = c.stations.collecter(TypeCollecte.PERIODIQUE, maxBlocs = 4, budgetMs = m)
        assertTrue(p.succes)
        assertEquals(avant - Temps.HEURE, faux.demandes.single().second)
        assertEquals(20 * 288 + 1 + 3, c.base.valeurs().nombre("6651:H"))
        assertEquals(Horloge.maintenant, c.base.collectes().derniereReussie())
    }

    @Test
    fun `trou signale une seule fois, valeurs jamais modifiees`() = runBlocking {
        faux.trous = listOf((Horloge.T0 - 5 * Temps.HEURE)..(Horloge.T0 - 3 * Temps.HEURE))
        c.stations.collecter(TypeCollecte.MANUELLE, 0, m)
        c.stations.collecter(TypeCollecte.RELECTURE, 0, m)
        val trous = c.base.anomalies().toutes().filter { it.type == TypeAnomalie.TROU_SERVEUR.name }
        assertEquals(3, trous.size, "un trou par série, sans doublon après relecture")
        val v = c.base.valeurs().entre("6651:H", Horloge.T0 - 6 * Temps.HEURE, Horloge.T0)
        v.forEach { assertEquals(faux.valeur("1001", it.t), it.valeur) }
    }

    @Test
    fun `echec de collecte consigne, collecte retardee signalee ensuite`() = runBlocking {
        faux.echec = KiwisException("Service SPW indisponible (HTTP 503)")
        val b = c.stations.collecter(TypeCollecte.MANUELLE, 0, m)
        assertFalse(b.succes)
        assertTrue(c.base.collectes().toutes().single().message.contains("503"))
        assertTrue(c.base.anomalies().toutes().any { it.type == TypeAnomalie.ECHEC_COLLECTE.name })
        faux.echec = null
        assertTrue(c.stations.collecter(TypeCollecte.MANUELLE, 0, m).succes)
        Horloge.maintenant += 3 * Temps.HEURE
        assertTrue(c.stations.collecter(TypeCollecte.PERIODIQUE, 0, m).succes)
        assertTrue(c.base.anomalies().toutes().any { it.type == TypeAnomalie.COLLECTE_RETARDEE.name })
        // Les 3 h manquées sont rattrapées grâce au recouvrement
        val v = c.base.valeurs().entre("6651:H", Horloge.maintenant - 3 * Temps.HEURE, Horloge.maintenant)
        assertEquals(37, v.size)
    }
}
