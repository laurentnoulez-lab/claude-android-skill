package be.kauffmanhydro

import androidx.test.ext.junit.runners.AndroidJUnit4
import be.kauffmanhydro.core.ModeMesure
import be.kauffmanhydro.core.SauvegardeInvalide
import be.kauffmanhydro.core.Temps
import be.kauffmanhydro.data.CibleZero
import be.kauffmanhydro.data.Reglages
import be.kauffmanhydro.data.SaisieMesure
import be.kauffmanhydro.data.TypeCollecte
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipInputStream
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** Sauvegarde complète, restauration et export Excel (données entièrement fictives). */
@RunWith(AndroidJUnit4::class)
@Config(application = HydroAppTest::class, sdk = [36])
class SauvegardeTest {
    private lateinit var c: Conteneur
    private val h = Temps.HEURE
    private val j = Temps.JOUR

    @Before
    fun preparer() = runBlocking {
        Horloge.maintenant = Horloge.T0
        c = conteneurTest()
        c.reglages.enregistrer(Reglages(debutHistorique = Horloge.T0 - 20 * j, largeurFenetreMm = 150))
        assertTrue(c.stations.collecter(TypeCollecte.MANUELLE, 0, Temps.MINUTE).succes)
    }

    private fun saisie(instant: Long, mode: ModeMesure, altitude: Int? = null, lecture: Int? = null, photo: String? = null, exemple: Boolean = false) =
        SaisieMesure(
            id = null, instant = instant, mode = mode, altitudeSaisieMm = altitude, lectureMm = lecture, zeroVersionId = null,
            precisionMm = 10, operateur = "Opérateur fictif", remarque = "Remarque ; avec « guillemets »", photo = photo,
            latitude = 50.0, longitude = 5.0, precisionPositionM = 4f, exemple = exemple,
        )

    private fun entrees(zip: ByteArray): Map<String, ByteArray> {
        val m = linkedMapOf<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(zip)).use { z ->
            while (true) { val e = z.nextEntry ?: break; m[e.name] = z.readBytes() }
        }
        return m
    }

    @Test
    fun `aller-retour complet - mesures, zeros, corrections, valeurs, photos et reglages`() = runBlocking {
        val v1 = c.zeros.creer(CibleZero.Regle, 124_000, Horloge.T0 - 30 * j, "Nivellement (fictif)", "")
        val photo = File(c.mesures.dossierPhotos, "photo_test.jpg").apply { writeBytes(byteArrayOf(1, 2, 3, 4, 5)) }
        c.mesures.enregistrer(saisie(Horloge.T0 - 2 * h, ModeMesure.RELATIF, lecture = 1_234, photo = photo.name))
        c.mesures.enregistrer(saisie(Horloge.T0 - j, ModeMesure.ABSOLU, altitude = 125_010))
        c.zeros.corriger(CibleZero.Regle, c.zeros.planCorrection(CibleZero.Regle, v1, 124_005), "Correction (fictive)")

        val avantVues = c.mesures.vuesActuelles().map { Triple(it.id, it.altitudeSiteMm, it.coteStationMm) }.sortedBy { it.first }
        val avantValeurs = c.base.valeurs().nombre("6651:H")
        val out = ByteArrayOutputStream()
        val resume = c.sauvegarde.ecrire(out, inclureValeurs = true)
        assertEquals(2, resume["mesures"]); assertEquals(1, resume["photos"]); assertEquals(1, resume["corrections"])
        val zip = out.toByteArray()
        assertTrue(entrees(zip).keys.containsAll(listOf("donnees.json", "valeurs_stations.csv", "photos/photo_test.jpg")))

        // L'état change après la sauvegarde…
        c.mesures.enregistrer(saisie(Horloge.T0 - 3 * h, ModeMesure.ABSOLU, altitude = 125_999))
        c.mesures.vuesActuelles().first { it.mesure.photo != null }.let { c.mesures.supprimer(it.id) }
        c.reglages.enregistrer(c.reglages.actuels().copy(largeurFenetreMm = 80))
        c.base.sauvegarde().viderValeurs()

        // … puis restauration
        val apercu = c.sauvegarde.verifier(ByteArrayInputStream(zip))
        val securite = c.sauvegarde.restaurer(apercu)
        assertTrue(securite.exists() && securite.length() > 0, "sauvegarde de sécurité de l'état précédent")

        val apresVues = c.mesures.vuesActuelles().map { Triple(it.id, it.altitudeSiteMm, it.coteStationMm) }.sortedBy { it.first }
        assertEquals(avantVues, apresVues)
        assertEquals(avantValeurs, c.base.valeurs().nombre("6651:H"))
        assertEquals(124_005, c.mesures.zerosRegleActuels().single().valeurMm)
        assertEquals(124_000, c.mesures.zerosRegleActuels().single().valeurOrigineMm)
        assertEquals(1, c.base.sauvegarde().corrections().size)
        assertEquals(150, c.reglages.actuels().largeurFenetreMm)
        assertContentEquals(byteArrayOf(1, 2, 3, 4, 5), File(c.mesures.dossierPhotos, "photo_test.jpg").readBytes())
        val m = c.mesures.vuesActuelles().first { it.mesure.photo != null }.mesure
        assertEquals("Remarque ; avec « guillemets »", m.remarque)
        assertEquals(50.0, m.latitude)
    }

    @Test
    fun `sauvegarde alteree refusee sans rien modifier`() = runBlocking {
        c.mesures.enregistrer(saisie(Horloge.T0 - j, ModeMesure.ABSOLU, altitude = 125_010))
        val out = ByteArrayOutputStream()
        c.sauvegarde.ecrire(out, inclureValeurs = false)
        val e = entrees(out.toByteArray()).toMutableMap()
        e["donnees.json"] = e.getValue("donnees.json").copyOf().also { it[it.size / 2] = (it[it.size / 2] + 1).toByte() }
        val altere = ByteArrayOutputStream().also { bo ->
            java.util.zip.ZipOutputStream(bo).use { z -> e.forEach { (n, b) -> z.putNextEntry(java.util.zip.ZipEntry(n)); z.write(b); z.closeEntry() } }
        }.toByteArray()
        assertFailsWith<SauvegardeInvalide> { c.sauvegarde.verifier(ByteArrayInputStream(altere)) }
        assertEquals(1, c.mesures.vuesActuelles().size)
    }

    @Test
    fun `export Excel - feuilles, nuage de points avec tendance lineaire, exemples exclus sur demande`() = runBlocking {
        c.mesures.enregistrer(saisie(Horloge.T0 - 2 * h, ModeMesure.ABSOLU, altitude = 125_100))
        c.mesures.enregistrer(saisie(Horloge.T0 - j, ModeMesure.ABSOLU, altitude = 125_010))
        c.mesures.enregistrer(saisie(Horloge.T0 - 2 * j, ModeMesure.ABSOLU, altitude = 124_950))
        c.mesures.creerExemples(5)

        val sans = ByteArrayOutputStream()
        assertEquals(3, c.export.ecrire(sans, inclureExemples = false))
        val e = entrees(sans.toByteArray())
        val classeur = e.getValue("xl/workbook.xml").decodeToString()
        assertTrue("Mesures" in classeur && "Zéros" in classeur, classeur)
        val graphique = e.entries.single { it.key.startsWith("xl/charts/") }.value.decodeToString()
        assertTrue("<c:scatterChart>" in graphique)
        assertTrue("<c:trendlineType val=\"linear\"/>" in graphique && "<c:dispRSqr val=\"1\"/>" in graphique && "<c:dispEq val=\"1\"/>" in graphique)
        val feuilles = e.filterKeys { it.startsWith("xl/worksheets/sheet") }.values.joinToString { it.decodeToString() }
        assertTrue("Opérateur fictif" in feuilles)
        assertTrue("EXEMPLE" !in feuilles, "aucune mesure d'exemple exportée")

        val avec = ByteArrayOutputStream()
        assertTrue(c.export.ecrire(avec, inclureExemples = true) > 3)
    }
}
