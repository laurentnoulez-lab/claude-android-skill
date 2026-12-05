package be.kauffmanhydro

import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import be.kauffmanhydro.core.Longueurs
import be.kauffmanhydro.core.Temps
import be.kauffmanhydro.data.TypeCollecte
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Démonstration (étape 4) : service SPW RÉEL (7 derniers jours), mesures d'EXEMPLE fictives,
 * export Excel et captures, puis suppression des exemples.
 * Ne s'exécute qu'avec -PdemoReel -Pcaptures=<dossier> ; les fichiers produits restent hors du dépôt.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = HydroAppTest::class, sdk = [36], qualifiers = "fr-rBE-w411dp-h891dp-xxhdpi")
class DemoTest {
    @get:Rule val compose: ComposeTestRule = createEmptyComposeRule()
    private lateinit var c: Conteneur
    private lateinit var dossier: File
    private val natif = System.getProperty("robolectric.graphicsMode") == "NATIVE"

    @Before
    fun preparer() {
        assumeTrue("Démonstration désactivée (-PdemoReel)", System.getProperty("demo.reel") == "true")
        val d = System.getProperty("captures.dossier")
        assumeTrue("Dossier de sortie requis (-Pcaptures=<dossier>)", d != null)
        dossier = File(d!!).apply { mkdirs() }
        c = conteneurTest()
    }

    private fun attendre(texte: String) =
        compose.waitUntil(30_000) { compose.onAllNodes(hasText(texte, substring = true)).fetchSemanticsNodes().isNotEmpty() }

    private fun capturer(nom: String) {
        if (natif) compose.onRoot().captureRoboImage(File(dossier, "$nom.png").path)
    }

    @Test
    fun `demonstration avec exemples puis suppression`() {
        val rapport = StringBuilder()
        runBlocking {
            val b = c.stations.collecter(TypeCollecte.MANUELLE, maxBlocs = 0, budgetMs = 3 * Temps.MINUTE)
            rapport.appendLine("Collecte : ${b.succes} – ${b.message} (${b.nbValeurs} valeurs)")
            assertTrue(b.succes, b.message)
            for (s in c.base.stations().toutes()) {
                rapport.appendLine("Station ${s.code} ${s.nom} (${s.riviere}) rôle ${s.role} ts H=${s.tsHauteur} Q=${s.tsDebit} zéro publié ${s.zeroPublieMm?.let { Longueurs.texte(it, 3) }}")
            }
            val sit = c.mesures.situationActuelle()
            rapport.appendLine("Niveau 6651 : ${sit.niveau?.let { "H ${Longueurs.texte(it.hauteurMm, 3)} m, cote ${it.coteMm?.let { m -> Longueurs.texte(m, 3) }} m à ${Temps.dateHeure(it.t)}" }}")
            rapport.appendLine("Aval : ${sit.niveauAval?.let { "H ${Longueurs.texte(it.hauteurMm, 3)} m à ${Temps.dateHeure(it.t)}" }}, Q ${sit.debitAval}")
            rapport.appendLine("Fenêtre : ${sit.fenetre?.message}")
            val n = c.mesures.creerExemples(12)
            rapport.appendLine("Exemples créés : $n")
            File(dossier, "demo_export_avec_exemples.xlsx").outputStream().use { c.export.ecrire(it, inclureExemples = true) }
        }

        ActivityScenario.launch(MainActivity::class.java).use {
            attendre("−48 h"); capturer("demo_01_accueil")
            compose.onAllNodesWithText("Mesures").onFirst().performClick(); attendre("exemple(s)"); capturer("demo_02_mesures")
            compose.onAllNodesWithText("Graphique").onFirst().performClick(); attendre("Régression"); capturer("demo_03_graphique")
            compose.onAllNodesWithText("Couverture").onFirst().performClick(); attendre("Hautes eaux"); attendre("Données station"); capturer("demo_04_couverture")
        }

        runBlocking {
            val supprimees = c.mesures.supprimerExemples()
            rapport.appendLine("Exemples supprimés : $supprimees ; mesures restantes : ${c.mesures.vuesActuelles().size}")
            assertEquals(0, c.mesures.vuesActuelles().count { it.exemple })
            rapport.appendLine("Journal :")
            c.base.journal().tout().takeLast(10).forEach { rapport.appendLine("  ${Temps.dateHeure(it.instant)} [${it.type}] ${it.objet} – ${it.detail}") }
        }
        File(dossier, "demo_rapport.txt").writeText(rapport.toString())
    }
}
