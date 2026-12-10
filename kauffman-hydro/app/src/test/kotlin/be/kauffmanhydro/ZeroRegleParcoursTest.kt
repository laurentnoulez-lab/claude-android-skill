package be.kauffmanhydro

import android.content.Intent
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.printToString
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import be.kauffmanhydro.core.ModeMesure
import be.kauffmanhydro.core.Temps
import be.kauffmanhydro.data.Reglages
import be.kauffmanhydro.data.TypeCollecte
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Parcours réel signalé par l'utilisateur : première mesure en mode relatif alors qu'aucun zéro de règle
 * n'existe encore. Création du zéro depuis le formulaire, retour au formulaire, enregistrement.
 * Données entièrement fictives.
 *
 * Largeur d'écran laissée par défaut (320 dp) : sous Robolectric, une AlertDialog contenant un champ
 * de texte ne devient jamais « idle » avec le qualificatif w411dp, même réduite à un seul
 * OutlinedTextField sans code de l'application (constaté le 10/12/2026). Artefact de l'environnement
 * de test ; les autres tests d'écran gardent w411dp.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = HydroAppTest::class, sdk = [36], qualifiers = "fr-rBE-h891dp-xxhdpi")
class ZeroRegleParcoursTest {
    @get:Rule val compose: ComposeTestRule = createEmptyComposeRule()
    private lateinit var c: Conteneur
    private val dossierCaptures: File? = System.getProperty("captures.dossier")
        ?.takeIf { System.getProperty("robolectric.graphicsMode") == "NATIVE" }
        ?.let { File(it).apply { mkdirs() } }

    @Before
    fun preparer() = runBlocking {
        Horloge.maintenant = Horloge.T0
        c = conteneurTest()
        c.reglages.enregistrer(Reglages(debutHistorique = Horloge.T0 - 20 * Temps.JOUR))
        assertTrue(c.stations.collecter(TypeCollecte.MANUELLE, 0, Temps.MINUTE).succes)
    }

    private fun existe(m: SemanticsMatcher) = compose.onAllNodes(m).fetchSemanticsNodes().isNotEmpty()

    private fun attendre(m: SemanticsMatcher, quoi: String, delaiMs: Long = 10_000) {
        try {
            compose.waitUntil(delaiMs) { existe(m) }
        } catch (e: ComposeTimeoutException) {
            throw AssertionError("Introuvable à l'écran : $quoi\n" + compose.onRoot(useUnmergedTree = true).printToString(), e)
        }
    }

    private fun attendreTexte(t: String) = attendre(hasText(t, substring = true), "« $t »")

    private fun capturer(nom: String) {
        dossierCaptures?.let { compose.onRoot().captureRoboImage(File(it, "$nom.png").path) }
    }

    private fun champ(libelle: String) = compose.onNode(hasSetTextAction() and hasText(libelle, substring = true))

    @Test
    fun `premiere mesure relative - creation du zero de regle depuis le formulaire`() {
        val intent = Intent(ApplicationProvider.getApplicationContext(), MainActivity::class.java).setAction(MainActivity.ACTION_NOUVELLE_MESURE)
        ActivityScenario.launch<MainActivity>(intent).use {
            attendreTexte("Date et heure de la mesure")
            compose.onNodeWithText("Relatif (règle)").performClick()
            attendreTexte("Aucun zéro de règle défini.")
            capturer("regle_01_formulaire_sans_zero")
            compose.onNodeWithText("Créer le zéro de la règle").performScrollTo().performClick()

            // L'utilisateur prend quelques minutes pour retrouver l'altitude du zéro
            Horloge.maintenant += 3 * Temps.MINUTE

            val dialogue = hasText("Nouveau zéro de la règle") and hasAnyAncestor(isDialog())
            attendre(dialogue, "fenêtre « Nouveau zéro de la règle »")
            champ("Altitude du zéro (DNG)").performTextInput("124,000")
            compose.onNodeWithText("Créer").performClick()
            compose.waitForIdle()

            // Motif manquant : l'erreur doit apparaître DANS la fenêtre, qui reste ouverte
            attendre(hasText("obligatoire", substring = true) and hasAnyAncestor(isDialog()), "erreur « motif obligatoire » dans la fenêtre")
            capturer("regle_02_motif_manquant")
            champ("Motif").performTextInput("Nivellement GPS de la règle (fictif)")
            compose.onNodeWithText("Créer").performClick()
            compose.waitForIdle()

            // Retour automatique au formulaire, avec la nouvelle version utilisée
            attendreTexte("v1 = 124,000 m")
            capturer("regle_03_formulaire_avec_zero")
            champ("Lecture de la règle").performTextInput("1,23")
            compose.onNodeWithText("Enregistrer la mesure").performScrollTo().performClick()
            attendreTexte("Détail de la mesure")
            attendreTexte("125,23 m")
        }
        runBlocking {
            val m = c.mesures.vuesActuelles().single()
            assertEquals(ModeMesure.RELATIF, m.mode)
            assertEquals(Horloge.T0, m.instant, "heure de la mesure = ouverture du formulaire")
            assertEquals(125_230, m.altitudeSiteMm)
            val v1 = c.mesures.zerosRegleActuels().single()
            assertEquals(v1.id, m.mesure.zeroVersionId)
            assertTrue(v1.valideDepuis <= m.instant, "le zéro doit être valable à l'heure de la mesure")
            assertTrue(c.zeros.conflitsRegle().isEmpty())
        }
    }

    @Test
    fun `nouveau zero depuis l ecran Zeros - motif obligatoire signale dans la fenetre`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            attendreTexte("Hydro Kauffman")
            compose.onNodeWithContentDescription("Menu").performClick()
            compose.onNodeWithText("Zéros (règle et stations)").performClick()
            attendreTexte("Créer le zéro de la règle")
            compose.onNodeWithText("Créer le zéro de la règle").performClick()
            attendre(hasText("Nouveau zéro de la règle") and hasAnyAncestor(isDialog()), "fenêtre de création")
            champ("Altitude du zéro (DNG)").performTextInput("124,5")
            compose.onNodeWithText("Créer").performClick()
            compose.waitForIdle()
            attendre(hasText("obligatoire", substring = true) and hasAnyAncestor(isDialog()), "erreur dans la fenêtre")
            champ("Motif").performTextInput("Pose de la règle (fictif)")
            compose.onNodeWithText("Créer").performClick()
            attendreTexte("v1 · 124,500 m")
        }
    }
}
