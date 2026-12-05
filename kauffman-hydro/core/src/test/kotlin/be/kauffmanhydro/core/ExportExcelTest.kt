package be.kauffmanhydro.core

import be.kauffmanhydro.core.xlsx.ExportMesures
import be.kauffmanhydro.core.xlsx.InfosExport
import be.kauffmanhydro.core.xlsx.LigneCorrectionExport
import be.kauffmanhydro.core.xlsx.LigneMesureExport
import be.kauffmanhydro.core.xlsx.LigneZeroExport
import org.w3c.dom.Document
import org.w3c.dom.Element
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ExportExcelTest {

    private fun ligne(i: Int, tendance: Tendance, cote: Int?, alt: Int?, exemple: Boolean = true) = LigneMesureExport(
        instant = Temps.lireIso("2026-12-0${1 + i % 8}T10:00:00Z") + i * Temps.MINUTE,
        mode = if (i % 2 == 0) "Relatif (règle)" else "Absolu (GPS)",
        lectureMm = if (i % 2 == 0) 500 + i else null,
        versionZero = if (i % 2 == 0) "R1" else null,
        zeroMm = if (i % 2 == 0) 124_000 else null,
        altitudeSiteMm = alt, coteStationMm = cote, hauteurStationMm = cote?.minus(126_268),
        ecartInterpolationMin = 5, avertissementEcart = false, hauteurAvalMm = 862, debitAval = 10.2,
        tendance = tendance, variationMmParHeure = 12.0, precisionMm = 20, operateur = "LN",
        remarque = "Essai <&> \"guillemets\"", statutStation = "Complète", exemple = exemple,
    )

    private fun generer(lignes: List<LigneMesureExport>): ByteArray {
        val out = ByteArrayOutputStream()
        ExportMesures.ecrire(
            mesures = lignes,
            zeros = listOf(LigneZeroExport("Règle", "R1", 0, 124_000, 123_990, "Installation", "GPS", 3)),
            corrections = listOf(LigneCorrectionExport("Règle", "R1", 1000, 123_990, 124_000, "Erreur GPS", "3 mesures")),
            infos = InfosExport(Temps.lireIso("2026-12-05T12:00:00Z"), "6651", "6621", listOf("Largeur de fenêtre" to "0,10 m"), "1.0.0"),
            out = out,
        )
        return out.toByteArray()
    }

    private fun parties(xlsx: ByteArray): Map<String, ByteArray> {
        val res = linkedMapOf<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(xlsx)).use { z ->
            while (true) { val e = z.nextEntry ?: break; res[e.name] = z.readBytes() }
        }
        return res
    }

    private fun xml(b: ByteArray): Document = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        .newDocumentBuilder().parse(ByteArrayInputStream(b))

    @Test
    fun `structure du paquet et XML bien forme`() {
        val lignes = (0 until 6).map { ligne(it, Tendance.entries[it % 4], 126_300 + it * 100, 125_800 + it * 90) }
        val p = parties(generer(lignes))
        for (attendu in listOf(
            "[Content_Types].xml", "_rels/.rels", "xl/workbook.xml", "xl/_rels/workbook.xml.rels", "xl/styles.xml",
            "xl/worksheets/sheet1.xml", "xl/worksheets/sheet2.xml", "xl/worksheets/sheet3.xml", "xl/worksheets/sheet4.xml",
            "xl/worksheets/sheet5.xml", "xl/worksheets/_rels/sheet2.xml.rels", "xl/drawings/drawing1.xml",
            "xl/charts/chart1.xml", "docProps/core.xml",
        )) assertTrue(attendu in p.keys, "partie manquante : $attendu")
        assertEquals("[Content_Types].xml", p.keys.first())
        p.forEach { (nom, contenu) -> if (nom.endsWith(".xml") || nom.endsWith(".rels")) xml(contenu) }
        val wb = String(p.getValue("xl/workbook.xml"))
        listOf("Mesures", "Graphique", "Données graphique", "Zéros", "Infos").forEach { assertTrue(wb.contains("name=\"$it\""), it) }
    }

    @Test
    fun `graphique natif nuage de points avec regression lineaire, equation et R2`() {
        val lignes = (0 until 5).map { ligne(it, if (it < 2) Tendance.MONTEE else Tendance.DESCENTE, 126_300 + it * 100, 125_800 + it * 90) } +
            ligne(9, Tendance.STABLE, null, 125_000) // sans cote station : exclue du graphique
        val p = parties(generer(lignes))
        val doc = xml(p.getValue("xl/charts/chart1.xml"))
        val C = "http://schemas.openxmlformats.org/drawingml/2006/chart"
        assertEquals(1, doc.getElementsByTagNameNS(C, "scatterChart").length)
        val series = doc.getElementsByTagNameNS(C, "ser")
        assertEquals(4, series.length)
        val trend = doc.getElementsByTagNameNS(C, "trendline")
        assertEquals(1, trend.length)
        val t = trend.item(0) as Element
        assertEquals("linear", (t.getElementsByTagNameNS(C, "trendlineType").item(0) as Element).getAttribute("val"))
        assertEquals("1", (t.getElementsByTagNameNS(C, "dispRSqr").item(0) as Element).getAttribute("val"))
        assertEquals("1", (t.getElementsByTagNameNS(C, "dispEq").item(0) as Element).getAttribute("val"))
        val refs = doc.getElementsByTagNameNS(C, "f")
        assertEquals("'Données graphique'!\$A\$2:\$A\$6", refs.item(0).textContent)
        assertEquals("'Données graphique'!\$B\$2:\$B\$6", refs.item(1).textContent)
        // Cache des X : 5 points (la mesure sans cote station est exclue)
        val ptCount = (doc.getElementsByTagNameNS(C, "ptCount").item(0) as Element).getAttribute("val")
        assertEquals("5", ptCount)
        val axes = doc.getElementsByTagNameNS(C, "valAx")
        assertEquals(2, axes.length)
        assertTrue(String(p.getValue("xl/charts/chart1.xml")).contains("Cote absolue station 6651 (m)"))
        assertTrue(String(p.getValue("xl/charts/chart1.xml")).contains("Cote absolue site Kauffman (m)"))
    }

    @Test
    fun `valeurs exactes, mentions obligatoires et echappement`() {
        val lignes = listOf(ligne(0, Tendance.MONTEE, 126_350, 125_855))
        val p = parties(generer(lignes))
        val mesures = String(p.getValue("xl/worksheets/sheet1.xml"))
        assertTrue(mesures.contains("<v>125.855</v>"), "altitude au mm près")
        assertTrue(mesures.contains("<v>126.35</v>"))
        assertTrue(mesures.contains("Essai &lt;&amp;&gt; &quot;guillemets&quot;"))
        assertTrue(mesures.contains("EXEMPLE"))
        val infos = String(p.getValue("xl/worksheets/sheet5.xml"))
        assertTrue(infos.contains(ExportMesures.MENTION_SOURCE))
        assertTrue(infos.contains("mesures fictives"))
        val graph = String(p.getValue("xl/worksheets/sheet2.xml"))
        assertTrue(graph.contains("SLOPE(") && graph.contains("INTERCEPT(") && graph.contains("RSQ("))
    }

    @Test
    fun `export vide valide (aucune mesure)`() {
        val p = parties(generer(emptyList()))
        p.forEach { (nom, contenu) -> if (nom.endsWith(".xml")) xml(contenu) }
        assertTrue(String(p.getValue("xl/charts/chart1.xml")).contains("\$A\$2:\$A\$2"))
    }

    /** Écrit un fichier d'exemple (contrôle visuel / LibreOffice) si la propriété est définie. */
    @Test
    fun `fichier de controle`() {
        val dossier = System.getProperty("export.controle") ?: return
        val lignes = (0 until 24).map { i ->
            val cote = 126_300 + i * 115 + (i % 3) * 7
            ligne(i, listOf(Tendance.MONTEE, Tendance.DESCENTE, Tendance.STABLE)[i % 3], cote, (0.92 * cote + 9_600).toInt())
        }
        File(dossier).mkdirs()
        File(dossier, "controle_export_EXEMPLE.xlsx").writeBytes(generer(lignes))
    }
}
