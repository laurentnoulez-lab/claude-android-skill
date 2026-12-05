package be.kauffmanhydro.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AltitudeEtZerosTest {

    private val j = Temps.JOUR
    private val v1 = VersionZero(id = 1, valeurMm = 124_350, valideDepuis = 1_000 * j)
    private val v2 = VersionZero(id = 2, valeurMm = 124_910, valideDepuis = 1_100 * j)

    // ------------------------------------------------------------------ mode relatif

    @Test
    fun `mode relatif - altitude = zero + lecture positive`() {
        assertEquals(124_350 + 1_235, Altitudes.altitudeSite(ModeMesure.RELATIF, null, 1_235, v1))
    }

    @Test
    fun `mode relatif - lecture negative sous le zero`() {
        assertEquals(124_350 - 420, Altitudes.altitudeSite(ModeMesure.RELATIF, null, -420, v1))
    }

    @Test
    fun `mode relatif sans version ou sans lecture - pas d'altitude`() {
        assertNull(Altitudes.altitudeSite(ModeMesure.RELATIF, null, 100, null))
        assertNull(Altitudes.altitudeSite(ModeMesure.RELATIF, null, null, v1))
    }

    @Test
    fun `mode absolu - altitude saisie inchangee, version ignoree`() {
        assertEquals(125_432, Altitudes.altitudeSite(ModeMesure.ABSOLU, 125_432, 999, v1))
    }

    @Test
    fun `lecture de saisie virgule ou point vers mm`() {
        assertEquals(Longueurs.Saisie.Ok(126_150), Longueurs.lireMetres("126,15"))
        assertEquals(Longueurs.Saisie.Ok(126_150), Longueurs.lireMetres("126.15"))
        assertEquals(Longueurs.Saisie.Ok(-305), Longueurs.lireMetres("-0,305"))
        assertEquals(Longueurs.Saisie.Ok(250), Longueurs.lireMetres("+.25"))
        assertEquals(Longueurs.Saisie.Ok(1_234_500), Longueurs.lireMetres(" 1 234,5 "))
        assertTrue(Longueurs.lireMetres("12,3456") is Longueurs.Saisie.Erreur)
        assertTrue(Longueurs.lireMetres("1,2,3") is Longueurs.Saisie.Erreur)
        assertTrue(Longueurs.lireMetres("abc") is Longueurs.Saisie.Erreur)
        assertTrue(Longueurs.lireMetres("") is Longueurs.Saisie.Erreur)
    }

    @Test
    fun `formatage francais au centimetre`() {
        assertEquals("126,27", Longueurs.texte(126_265))
        assertEquals("126,268", Longueurs.texte(126_268, 3))
        assertEquals("-0,31", Longueurs.texte(-305))
        assertEquals("+0,05", Longueurs.texte(50, 2, signe = true))
        assertEquals(126_268, Longueurs.metresEnMm(126.268))
    }

    // ------------------------------------------------------------------ versions

    @Test
    fun `version valide a une date`() {
        val vs = listOf(v1, v2)
        assertNull(Zeros.versionValideA(vs, 999 * j))
        assertEquals(1L, Zeros.versionValideA(vs, 1_000 * j)?.id) // borne incluse
        assertEquals(1L, Zeros.versionValideA(vs, 1_099 * j)?.id)
        assertEquals(2L, Zeros.versionValideA(vs, 1_100 * j)?.id)
        assertEquals(2L, Zeros.versionValideA(vs, 5_000 * j)?.id)
    }

    @Test
    fun `nouveau zero - les mesures anterieures gardent leur version et leur altitude`() {
        // Mesure encodée avec v1 (seule version existante à l'époque)
        val lien = LienMesure("m1", 1_050 * j, versionId = 1, lectureMm = 800)
        val avant = Altitudes.altitudeSite(ModeMesure.RELATIF, null, lien.lectureMm, v1)
        // Création de v2 à partir du jour 1100 (règle déplacée) : la mesure du jour 1050 n'est pas concernée
        assertTrue(Zeros.conflitsSiNouvelleVersion(listOf(v1), v2.valideDepuis, listOf(lien)).isEmpty())
        val versions = listOf(v1, v2)
        val versionLiee = versions.first { it.id == lien.versionId }
        assertEquals(avant, Altitudes.altitudeSite(ModeMesure.RELATIF, null, lien.lectureMm, versionLiee))
        assertTrue(Zeros.conflits(versions, listOf(lien)).isEmpty())
    }

    @Test
    fun `nouveau zero antidate - conflit signale, jamais de rattachement automatique`() {
        val lien = LienMesure("m2", 1_150 * j, versionId = 1, lectureMm = 100)
        val conflits = Zeros.conflitsSiNouvelleVersion(listOf(v1), 1_100 * j, listOf(lien))
        assertEquals(1, conflits.size)
        assertEquals("m2", conflits[0].mesureId)
        assertEquals(1L, conflits[0].versionLiee)
        // la mesure reste liée à v1 : altitude inchangée tant que l'utilisateur ne décide pas
        assertEquals(124_450, Altitudes.altitudeSite(ModeMesure.RELATIF, null, 100, v1))
    }

    @Test
    fun `deux versions ne peuvent pas commencer au meme instant`() {
        assertNotNull(Zeros.controlerNouvelleVersion(listOf(v1), v1.valideDepuis))
        assertNull(Zeros.controlerNouvelleVersion(listOf(v1), v1.valideDepuis + 1))
    }

    // ------------------------------------------------------------------ corrections

    @Test
    fun `correction d'un zero errone - seules les mesures liees sont recalculees`() {
        val liens = listOf(
            LienMesure("a", 1_010 * j, 1, 500),
            LienMesure("b", 1_020 * j, 1, -200),
            LienMesure("c", 1_110 * j, 2, 300), // liée à v2 : non impactée
        )
        val plan = Zeros.planCorrection(v1, nouvelleValeurMm = 124_380, liens = liens)
        assertEquals(30, plan.ecartMm)
        assertEquals(listOf("a", "b"), plan.impacts.map { it.mesureId })
        assertEquals(124_850, plan.impacts[0].avantMm)
        assertEquals(124_880, plan.impacts[0].apresMm)
        assertEquals(124_150, plan.impacts[1].avantMm)
        assertEquals(124_180, plan.impacts[1].apresMm)
        // Après application (valeur de la version modifiée), l'altitude recalculée correspond au plan
        val v1Corrigee = v1.copy(valeurMm = plan.nouvelleValeurMm)
        assertEquals(plan.impacts[0].apresMm, Altitudes.altitudeSite(ModeMesure.RELATIF, null, 500, v1Corrigee))
        // La mesure liée à v2 garde son altitude
        assertEquals(124_910 + 300, Altitudes.altitudeSite(ModeMesure.RELATIF, null, 300, v2))
    }

    @Test
    fun `correction sans mesure liee - plan vide`() {
        val plan = Zeros.planCorrection(v2, 125_000, listOf(LienMesure("a", 1_010 * j, 1, 500)))
        assertTrue(plan.impacts.isEmpty())
        assertEquals(124_910, plan.ancienneValeurMm)
    }
}
