package be.kauffmanhydro

import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.printToString
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import be.kauffmanhydro.core.ModeMesure
import be.kauffmanhydro.core.Temps
import be.kauffmanhydro.data.CibleZero
import be.kauffmanhydro.data.Reglages
import be.kauffmanhydro.data.SaisieMesure
import be.kauffmanhydro.data.TypeCollecte
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File
import kotlin.test.assertTrue

/**
 * Parcours de tous les écrans avec des données FICTIVES (aucun plantage, contenus attendus).
 * Captures d'écran (Roborazzi) seulement en mode graphique natif et si -Pcaptures=<dossier> est fourni.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = HydroAppTest::class, sdk = [36], qualifiers = "fr-rBE-w411dp-h891dp-xxhdpi")
class EcransTest {
    @get:Rule val compose: ComposeTestRule = createEmptyComposeRule()

    private lateinit var c: Conteneur
    private val dossierCaptures: File? = System.getProperty("captures.dossier")
        ?.takeIf { System.getProperty("robolectric.graphicsMode") == "NATIVE" }
        ?.let { File(it).apply { mkdirs() } }
    private var dateMesure = ""

    @Before
    fun preparer() = runBlocking {
        Horloge.maintenant = Horloge.T0
        c = conteneurTest()
        c.reglages.enregistrer(Reglages(debutHistorique = Horloge.T0 - 20 * Temps.JOUR))
        assertTrue(c.stations.collecter(TypeCollecte.MANUELLE, 0, Temps.MINUTE).succes)
        c.zeros.creer(CibleZero.Regle, 124_000, Horloge.T0 - 30 * Temps.JOUR, "Nivellement (fictif)", "")
        val t = Horloge.T0 - 2 * Temps.HEURE
        c.mesures.enregistrer(
            SaisieMesure(
                id = null, instant = t, mode = ModeMesure.RELATIF, altitudeSaisieMm = null, lectureMm = 1_234,
                zeroVersionId = null, precisionMm = 10, operateur = "Opérateur fictif", remarque = "", photo = null,
                latitude = null, longitude = null, precisionPositionM = null,
            ),
        )
        c.mesures.creerExemples(8)
        dateMesure = Temps.dateHeure(t)
    }

    private fun ComposeTestRule.attendreTexte(texte: String, sousChaine: Boolean = false) {
        try {
            waitUntil(10_000) { onAllNodes(hasText(texte, substring = sousChaine)).fetchSemanticsNodes().isNotEmpty() }
        } catch (e: ComposeTimeoutException) {
            throw AssertionError("Texte « $texte » introuvable à l'écran :\n" + onRoot(useUnmergedTree = true).printToString(), e)
        }
    }

    private fun capturer(nom: String) {
        dossierCaptures?.let { compose.onRoot().captureRoboImage(File(it, "$nom.png").path) }
    }

    private fun SemanticsNodeInteraction.cliquer() { performClick(); compose.waitForIdle() }

    private fun ouvrirMenu(libelle: String) {
        compose.onNodeWithContentDescription("Menu").cliquer()
        compose.onNodeWithText(libelle).cliquer()
        compose.attendreTexte(libelle)
    }

    private fun retour() = compose.onNodeWithContentDescription("Retour").cliquer()

    @Test
    fun `parcours de tous les ecrans`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            compose.attendreTexte("Hydro Kauffman")
            compose.attendreTexte("−48 h")
            compose.attendreTexte("mesure", sousChaine = true)
            capturer("01_accueil")

            compose.onAllNodesWithText("Mesures").onFirst().cliquer()
            compose.attendreTexte("1 mesure(s)", sousChaine = true)
            compose.attendreTexte("EXEMPLE")
            capturer("02_mesures")
            compose.onNodeWithText(dateMesure).cliquer()
            compose.attendreTexte("Détail de la mesure")
            compose.attendreTexte("125,23 m")
            compose.attendreTexte("Opérateur fictif")
            capturer("03_detail_mesure")
            retour()

            compose.onNodeWithContentDescription("Nouvelle mesure").cliquer()
            compose.attendreTexte("Opérateur")
            capturer("04_saisie")
            retour()

            compose.onAllNodesWithText("Graphique").onFirst().cliquer()
            compose.attendreTexte("Loi de passage")
            compose.attendreTexte("Régression")
            capturer("05_graphique")

            compose.onAllNodesWithText("Couverture").onFirst().cliquer()
            compose.attendreTexte("Hautes eaux")
            compose.attendreTexte("Données station", sousChaine = true)
            capturer("06_couverture")

            listOf(
                Triple("Zéros (règle et stations)", "Nouveau zéro (nouvelle version)", "07_zeros"),
                Triple("Stations, collectes, anomalies", "Relancer le rattrapage", "08_stations"),
                Triple("Export Excel et sauvegarde", "Sauvegarde complète", "09_export"),
                Triple("Journal", "Mesure encodée", "10_journal"),
                Triple("Réglages", "Largeur", "11_reglages"),
                Triple("Batterie et arrière-plan", "Pourquoi", "12_batterie"),
            ).forEach { (libelle, contenu, capture) ->
                ouvrirMenu(libelle)
                compose.attendreTexte(contenu, sousChaine = true)
                capturer(capture)
                retour()
            }
            compose.attendreTexte("Couverture des niveaux")
        }
    }

    @Test
    fun `raccourci du widget - nouvelle mesure`() {
        val intent = android.content.Intent(androidx.test.core.app.ApplicationProvider.getApplicationContext(), MainActivity::class.java)
            .setAction(MainActivity.ACTION_NOUVELLE_MESURE)
        ActivityScenario.launch<MainActivity>(intent).use {
            compose.attendreTexte("Mesure")
            compose.attendreTexte("Opérateur")
        }
    }
}
