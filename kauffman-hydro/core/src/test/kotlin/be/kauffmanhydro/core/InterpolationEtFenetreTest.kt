package be.kauffmanhydro.core

import java.time.LocalDate
import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class InterpolationEtFenetreTest {

    private val m = Temps.MINUTE
    private val seuil20 = 20 * m
    private fun pts(vararg p: Pair<Long, Double>) = p.map { Point(it.first, it.second, 40) }

    // ------------------------------------------------------------------ interpolation

    @Test
    fun `interpolation lineaire au milieu`() {
        val r = Interpolations.interpoler(pts(0L to 1000.0, 5 * m to 1010.0), 2 * m + 30_000, seuil20)
        assertIs<Interpolation.Ok>(r)
        assertEquals(1005.0, r.valeur, 1e-9)
        assertEquals(5 * m, r.ecartMs)
        assertFalse(r.avertissement)
        assertFalse(r.exacte)
    }

    @Test
    fun `valeur exacte a l'instant`() {
        val r = Interpolations.interpoler(pts(0L to 1000.0, 5 * m to 1010.0, 10 * m to 990.0), 5 * m, seuil20)
        assertIs<Interpolation.Ok>(r)
        assertTrue(r.exacte)
        assertEquals(1010.0, r.valeur)
        assertEquals(0L, r.ecartMs)
    }

    @Test
    fun `avertissement si l'ecart entre valeurs encadrantes depasse le seuil`() {
        val r = Interpolations.interpoler(pts(0L to 1000.0, 25 * m to 1050.0), 10 * m, seuil20)
        assertIs<Interpolation.Ok>(r)
        assertTrue(r.avertissement)
        assertEquals(1020.0, r.valeur, 1e-9)
        // Égal au seuil : pas d'avertissement
        val r2 = Interpolations.interpoler(pts(0L to 1000.0, 20 * m to 1050.0), 10 * m, seuil20)
        assertFalse((r2 as Interpolation.Ok).avertissement)
    }

    @Test
    fun `en attente si aucune valeur apres l'instant, hors historique si aucune avant`() {
        assertIs<Interpolation.EnAttente>(Interpolations.interpoler(pts(0L to 1.0, 5 * m to 2.0), 6 * m, seuil20))
        assertIs<Interpolation.AucuneValeurAvant>(Interpolations.interpoler(pts(5 * m to 1.0), 1 * m, seuil20))
        assertIs<Interpolation.AucuneValeurAvant>(Interpolations.interpoler(emptyList(), 1 * m, seuil20))
    }

    @Test
    fun `interpolation a cheval sur le passage a l'heure d'hiver (UTC continu)`() {
        // 25/10/2026 : 03:00 CEST -> 02:00 CET. Valeurs à 00:55Z et 01:00Z, mesure encodée 02:57 heure d'hiver (= 01:57Z)
        val t1 = Temps.lireIso("2026-10-25T00:55:00Z")
        val t2 = Temps.lireIso("2026-10-25T01:00:00Z")
        val t3 = Temps.lireIso("2026-10-25T02:00:00Z")
        val mesure = Temps.versUtc(LocalDate.of(2026, 10, 25), LocalTime.of(2, 57))
        assertTrue(mesure.ambigu) // 02:57 existe deux fois
        // Par défaut : première occurrence (heure d'été, UTC+2) = 00:57Z
        assertEquals(Temps.lireIso("2026-10-25T00:57:00Z"), mesure.ms)
        assertEquals(Temps.lireIso("2026-10-25T01:57:00Z"), mesure.alternativeMs)
        val r = Interpolations.interpoler(pts(t1 to 521.0, t2 to 526.0, t3 to 586.0), mesure.ms, seuil20)
        assertEquals(523.0, (r as Interpolation.Ok).valeur, 1e-9)
        val r2 = Interpolations.interpoler(pts(t1 to 521.0, t2 to 526.0, t3 to 586.0), mesure.alternativeMs!!, 2 * Temps.HEURE)
        assertEquals(583.0, (r2 as Interpolation.Ok).valeur, 1e-9)
    }

    @Test
    fun `heure inexistante au passage a l'heure d'ete`() {
        val c = Temps.versUtc(LocalDate.of(2026, 3, 29), LocalTime.of(2, 30))
        assertTrue(c.inexistant)
        assertEquals(Temps.lireIso("2026-03-29T01:30:00Z"), c.ms) // décalée à 03:30 CEST
    }

    @Test
    fun `affichage en heure belge ete et hiver`() {
        assertEquals("01/07/2026 12:00", Temps.dateHeure(Temps.lireIso("2026-07-01T10:00:00Z")))
        assertEquals("05/12/2026 12:25", Temps.dateHeure(Temps.lireIso("2026-12-05T11:25:00Z")))
    }

    // ------------------------------------------------------------------ tendance

    @Test
    fun `tendance sur l'heure precedente`() {
        val base = pts(0L to 1000.0, 30 * m to 1010.0, 60 * m to 1030.0, 90 * m to 1030.0, 120 * m to 1000.0)
        assertEquals(Tendance.MONTEE, Tendances.calculer(base, 60 * m, 10, seuil20 * 3).tendance)
        assertEquals(30.0, Tendances.calculer(base, 60 * m, 10, seuil20 * 3).variationMmParHeure!!, 1e-9)
        assertEquals(Tendance.DESCENTE, Tendances.calculer(base, 120 * m, 10, seuil20 * 3).tendance)
        // |Δ| = 5 mm/h < 10 mm/h -> stable
        val calme = pts(0L to 1000.0, 60 * m to 1005.0)
        assertEquals(Tendance.STABLE, Tendances.calculer(calme, 60 * m, 10, 2 * Temps.HEURE).tendance)
        // pas de donnée une heure avant -> indéterminée
        assertEquals(Tendance.INDETERMINEE, Tendances.calculer(calme, 30 * m, 10, 2 * Temps.HEURE).tendance)
    }

    // ------------------------------------------------------------------ fenêtre

    @Test
    fun `exemple du cahier des charges - 126,10 fenetre 0,10 de 126,05 a 126,15 bornes incluses`() {
        val c = 126_100
        val w = 100
        assertTrue(Fenetre.evaluer(c, w, listOf(126_050)).mesureDisponible) // borne basse incluse
        assertTrue(Fenetre.evaluer(c, w, listOf(126_150)).mesureDisponible) // borne haute incluse
        assertFalse(Fenetre.evaluer(c, w, listOf(126_049)).mesureDisponible)
        assertFalse(Fenetre.evaluer(c, w, listOf(126_151)).mesureDisponible)
        assertFalse(Fenetre.evaluer(c, w, emptyList()).mesureDisponible)
        val r = Fenetre.evaluer(c, w, listOf(126_120, 126_080, 127_000))
        assertEquals(2, r.nbMesures)
        assertEquals(126_050.0, r.basseMm)
        assertEquals(126_150.0, r.hauteMm)
        assertEquals("Mesure déjà disponible pour ce niveau", r.message)
        assertEquals("Aucune mesure à ce niveau : allez mesurer", Fenetre.evaluer(c, w, listOf(125_000)).message)
    }

    @Test
    fun `tranches fixes alignees sur la largeur`() {
        assertEquals(1261L, Fenetre.tranche(126_100, 100))
        assertEquals(1260L, Fenetre.tranche(126_099, 100))
        assertEquals(1261L, Fenetre.tranche(126_199, 100))
    }

    // ------------------------------------------------------------------ couverture

    @Test
    fun `couverture - tranches triees du haut vers le bas, rares signalees`() {
        val duree = mapOf(1260L to 900_000L, 1261L to 90_000L, 1265L to 3_000L)
        val t = Couverture.construire(100, duree, listOf(126_020, 126_090, 126_510), seuilRarePct = 1.0)
        assertEquals(listOf(1265L, 1264L, 1263L, 1262L, 1261L, 1260L), t.map { it.index })
        val haute = t.first()
        assertEquals(126_500, haute.basseMm)
        assertEquals(126_600, haute.hauteMm)
        assertTrue(haute.rare)
        assertEquals(1, haute.nbMesures)
        assertFalse(t.last().rare)
        assertEquals(2, t.last().nbMesures)
        assertFalse(t.first { it.index == 1263L }.rare) // jamais observée : pas « rare »
    }

    @Test
    fun `regression lineaire exacte`() {
        val xs = listOf(126.0, 127.0, 128.0)
        val ys = listOf(125.5, 126.4, 127.3)
        val r = Regressions.calculer(xs, ys)!!
        assertEquals(0.9, r.pente, 1e-9)
        assertEquals(1.0, r.r2, 1e-12)
        assertEquals(125.5, r.y(126.0), 1e-9)
    }

    // ------------------------------------------------------------------ association

    @Test
    fun `association - cote station = zero de la version + hauteur interpolee`() {
        val t0 = 10_000 * m
        val h = listOf(Point(t0, 550.0, 40), Point(t0 + 5 * m, 560.0, 40), Point(t0 - 60 * m, 520.0, 40))
            .sortedBy { it.t }
        val zero = VersionZero(7, 126_268, 0)
        val a = Associations.calculer(
            instant = t0 + 2 * m, hPrincipale = h, zerosPrincipale = listOf(zero),
            hAval = listOf(Point(t0, 862.0), Point(t0 + 5 * m, 863.0)), zerosAval = listOf(VersionZero(9, 110_004, 0)),
            qAval = listOf(Point(t0, 10.211), Point(t0 + 5 * m, 10.273)),
            seuilEcartMs = seuil20, seuilTendanceMmParHeure = 10,
        )
        assertEquals(StatutAssociation.COMPLETE, a.statut)
        assertEquals(554, a.hauteurPrincipaleMm)
        assertEquals(126_268 + 554, a.coteStationMm)
        assertEquals(7L, a.zeroPrincipalId)
        assertEquals(862, a.hauteurAvalMm)
        assertEquals(10.2358, a.debitAval!!, 1e-4)
        assertEquals(Tendance.MONTEE, a.tendance)
    }

    @Test
    fun `association provisoire si donnees non validees, en attente si pas encore publiees`() {
        val h = listOf(Point(0, 550.0, 200), Point(5 * m, 551.0, 200))
        val a = Associations.calculer(2 * m, h, listOf(VersionZero(1, 126_268, 0)), emptyList(), emptyList(), emptyList(), seuil20, 10)
        assertEquals(StatutAssociation.PROVISOIRE, a.statut)
        val b = Associations.calculer(6 * m, h, listOf(VersionZero(1, 126_268, 0)), emptyList(), emptyList(), emptyList(), seuil20, 10)
        assertEquals(StatutAssociation.EN_ATTENTE, b.statut)
    }
}
