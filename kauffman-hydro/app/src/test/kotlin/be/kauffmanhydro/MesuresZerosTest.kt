package be.kauffmanhydro

import androidx.test.ext.junit.runners.AndroidJUnit4
import be.kauffmanhydro.core.ModeMesure
import be.kauffmanhydro.core.StatutAssociation
import be.kauffmanhydro.core.Temps
import be.kauffmanhydro.data.CibleZero
import be.kauffmanhydro.data.ErreurMetier
import be.kauffmanhydro.data.MesureVue
import be.kauffmanhydro.data.Reglages
import be.kauffmanhydro.data.SaisieMesure
import be.kauffmanhydro.data.TypeCollecte
import be.kauffmanhydro.data.TypeJournal
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Encodage des mesures, versions et corrections des zéros, associations (données entièrement fictives). */
@RunWith(AndroidJUnit4::class)
@Config(application = HydroAppTest::class, sdk = [36])
class MesuresZerosTest {
    private lateinit var c: Conteneur
    private lateinit var faux: FauxKiwis
    private val h = Temps.HEURE
    private val j = Temps.JOUR
    private val m = Temps.MINUTE

    @Before
    fun preparer() = runBlocking {
        Horloge.maintenant = Horloge.T0
        c = conteneurTest()
        faux = c.kiwis as FauxKiwis
        c.reglages.enregistrer(Reglages(debutHistorique = Horloge.T0 - 20 * j))
    }

    private suspend fun collecter() = assertTrue(c.stations.collecter(TypeCollecte.MANUELLE, 0, m).succes)

    private fun saisie(instant: Long, mode: ModeMesure, altitude: Int? = null, lecture: Int? = null, exemple: Boolean = false) = SaisieMesure(
        id = null, instant = instant, mode = mode, altitudeSaisieMm = altitude, lectureMm = lecture, zeroVersionId = null,
        precisionMm = null, operateur = "Test", remarque = "", photo = null, latitude = null, longitude = null,
        precisionPositionM = null, exemple = exemple,
    )

    private suspend fun vue(id: String): MesureVue = c.mesures.vuesActuelles().single { it.id == id }

    /** Hauteur fictive de la station principale (mm) à un instant de la grille de 5 min. */
    private fun hauteurMm(t: Long) = (faux.valeur("1001", t) * 1000).roundToInt()

    @Test
    fun `mode relatif sans zero de regle refuse, puis altitude = zero de la version + lecture`() = runBlocking {
        collecter()
        val t = Horloge.T0 - 2 * h
        assertFailsWith<ErreurMetier> { c.mesures.enregistrer(saisie(t, ModeMesure.RELATIF, lecture = 1_234)) }

        c.zeros.creer(CibleZero.Regle, 124_000, Horloge.T0 - 30 * j, "Nivellement initial (fictif)", "")
        val id = c.mesures.enregistrer(saisie(t, ModeMesure.RELATIF, lecture = 1_234))
        val v = vue(id)
        assertEquals(125_234, v.altitudeSiteMm)
        assertEquals("v1", v.libelleVersion)
        assertEquals(1_234, v.mesure.lectureMm, "la lecture brute est conservée")
        // Instant sur la grille : hauteur station exacte, cote = zéro station + hauteur
        assertEquals(StatutAssociation.COMPLETE, v.statut)
        assertEquals(hauteurMm(t), v.association!!.hauteurMm)
        assertEquals(126_000 + hauteurMm(t), v.coteStationMm)
        assertNotNull(v.coteAvalMm); assertNotNull(v.association!!.debitAval)
        assertFalse(v.association!!.avertissementEcart)
    }

    @Test
    fun `nouveau zero de regle sans effet sur les mesures anterieures, correction limitee aux mesures liees`() = runBlocking<Unit> {
        collecter()
        val v1 = c.zeros.creer(CibleZero.Regle, 124_000, Horloge.T0 - 30 * j, "Nivellement initial (fictif)", "")
        val avant = c.mesures.enregistrer(saisie(Horloge.T0 - 2 * h, ModeMesure.RELATIF, lecture = 1_234))
        val v2 = c.zeros.creer(CibleZero.Regle, 124_100, Horloge.T0 - h, "Règle remplacée (fictif)", "")
        val apres = c.mesures.enregistrer(saisie(Horloge.T0 - 30 * m, ModeMesure.RELATIF, lecture = 1_000))
        val absolue = c.mesures.enregistrer(saisie(Horloge.T0 - 3 * h, ModeMesure.ABSOLU, altitude = 125_500))

        assertEquals(v1, vue(avant).mesure.zeroVersionId)
        assertEquals(125_234, vue(avant).altitudeSiteMm, "version figée à l'encodage")
        assertEquals(v2, vue(apres).mesure.zeroVersionId)
        assertEquals(125_100, vue(apres).altitudeSiteMm)

        // Date de validité déjà prise : refusée
        assertNotNull(c.zeros.preparerNouveau(CibleZero.Regle, Horloge.T0 - h).erreur)

        // Correction de v1 : seule la mesure liée à v1 est recalculée
        val plan = c.zeros.planCorrection(CibleZero.Regle, v1, 124_010)
        assertEquals(listOf(avant), plan.impacts.map { it.mesureId })
        assertEquals(125_234, plan.impacts.single().avantMm)
        assertEquals(125_244, plan.impacts.single().apresMm)
        assertFailsWith<ErreurMetier> { c.zeros.corriger(CibleZero.Regle, plan, " ") }
        c.zeros.corriger(CibleZero.Regle, plan, "Erreur de transcription du nivellement (fictif)")

        assertEquals(125_244, vue(avant).altitudeSiteMm)
        assertEquals(125_100, vue(apres).altitudeSiteMm)
        assertEquals(125_500, vue(absolue).altitudeSiteMm)
        val z1 = c.mesures.zerosRegleActuels().single { it.id == v1 }
        assertEquals(124_010, z1.valeurMm); assertEquals(124_000, z1.valeurOrigineMm)
        val corr = c.base.sauvegarde().corrections().single()
        assertEquals(124_000, corr.ancienneMm); assertEquals(124_010, corr.nouvelleMm)
        assertEquals(1, c.base.sauvegarde().impacts().size)
        assertTrue(c.base.journal().tout().any { it.type == TypeJournal.CORRECTION && it.detail.contains("1 mesure(s)") })

        // Plan périmé (la version a changé depuis la prévisualisation) : refusé
        assertFailsWith<ErreurMetier> { c.zeros.corriger(CibleZero.Regle, plan, "Deuxième tentative") }
        // Version liée à des mesures : suppression refusée
        assertFailsWith<ErreurMetier> { c.zeros.supprimerVersionRegle(v1) }
    }

    @Test
    fun `nouveau zero de station recalcule seulement les associations posterieures, correction de station`() = runBlocking {
        collecter()
        val ancienne = c.mesures.enregistrer(saisie(Horloge.T0 - j, ModeMesure.ABSOLU, altitude = 125_000))
        val recente = c.mesures.enregistrer(saisie(Horloge.T0 - 2 * h, ModeMesure.ABSOLU, altitude = 125_200))
        val z0 = c.base.stations().zeros("6651").single()

        val z1 = c.zeros.creer(CibleZero.Station("6651"), 126_050, Horloge.T0 - 3 * h, "Nouveau zéro publié (fictif)", "")
        assertEquals(z0.id, vue(ancienne).association!!.zeroStationId)
        assertEquals(126_000 + hauteurMm(Horloge.T0 - j), vue(ancienne).coteStationMm)
        assertEquals(z1, vue(recente).association!!.zeroStationId)
        assertEquals(126_050 + hauteurMm(Horloge.T0 - 2 * h), vue(recente).coteStationMm)

        val plan = c.zeros.planCorrection(CibleZero.Station("6651"), z1, 126_040)
        assertEquals(listOf(recente), plan.impacts.map { it.mesureId })
        c.zeros.corriger(CibleZero.Station("6651"), plan, "Coquille dans la valeur (fictif)")
        assertEquals(126_040 + hauteurMm(Horloge.T0 - 2 * h), vue(recente).coteStationMm)
        assertEquals(126_000 + hauteurMm(Horloge.T0 - j), vue(ancienne).coteStationMm)
    }

    @Test
    fun `interpolation entre deux valeurs et avertissement si l ecart depasse le seuil`() = runBlocking {
        val tTrou = Horloge.T0 - 10 * h
        faux.trous = listOf((tTrou - 20 * m)..(tTrou + 20 * m))
        collecter()
        val t = Horloge.T0 - 5 * h + 150_000 // à mi-chemin entre deux valeurs au pas de 5 min
        val id = c.mesures.enregistrer(saisie(t, ModeMesure.ABSOLU, altitude = 125_000))
        val a = vue(id).association!!
        val attendu = (hauteurMm(t - 150_000) + hauteurMm(t + 150_000)) / 2.0
        assertTrue(abs(a.hauteurMm!! - attendu) <= 1.0, "interpolée ${a.hauteurMm}, attendue $attendu")
        assertEquals(5 * m, a.ecartMs); assertFalse(a.avertissementEcart)

        val idTrou = c.mesures.enregistrer(saisie(tTrou, ModeMesure.ABSOLU, altitude = 125_000))
        val b = vue(idTrou).association!!
        assertTrue(b.ecartMs!! > 20 * m)
        assertTrue(b.avertissementEcart, "écart de ${b.ecartMs!! / m} min entre valeurs encadrantes")
    }

    @Test
    fun `mesure posterieure aux donnees en attente, completee a la collecte suivante`() = runBlocking {
        collecter()
        val t = Horloge.T0 + 10 * m
        val id = c.mesures.enregistrer(saisie(t, ModeMesure.ABSOLU, altitude = 125_300))
        assertEquals(StatutAssociation.EN_ATTENTE, vue(id).statut)
        assertNull(vue(id).coteStationMm)
        assertEquals(1, c.mesures.situationActuelle().mesuresEnAttente)

        Horloge.maintenant += 30 * m
        assertTrue(c.stations.collecter(TypeCollecte.PERIODIQUE, 0, m).succes)
        assertTrue(c.mesures.completerAssociations() >= 1)
        assertEquals(StatutAssociation.COMPLETE, vue(id).statut)
        assertEquals(126_000 + hauteurMm(t), vue(id).coteStationMm)
        assertEquals(0, c.mesures.situationActuelle().mesuresEnAttente)
    }

    @Test
    fun `mesures d exemple exclues de la fenetre de decision, puis supprimees`() = runBlocking {
        collecter()
        val s0 = c.mesures.situationActuelle()
        val f0 = assertNotNull(s0.fenetre)
        assertEquals(0, f0.nbMesures)
        assertTrue(s0.aMesurer)

        assertTrue(c.mesures.creerExemples(12) > 0)
        assertTrue(c.mesures.vuesActuelles().all { it.exemple && it.mesure.operateur == "EXEMPLE" })
        assertEquals(0, c.mesures.situationActuelle().fenetre!!.nbMesures, "les exemples ne comptent pas")

        // Une mesure réelle au niveau actuel rend la tranche « disponible »
        c.mesures.enregistrer(saisie(Horloge.T0, ModeMesure.ABSOLU, altitude = 125_000))
        val s1 = c.mesures.situationActuelle()
        assertEquals(1, s1.fenetre!!.nbMesures)
        assertFalse(s1.aMesurer)

        assertTrue(c.mesures.supprimerExemples() > 0)
        assertEquals(1, c.mesures.vuesActuelles().size)
    }
}
