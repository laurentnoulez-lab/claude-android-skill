package be.kauffmanhydro.core

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.StringReader
import java.io.StringWriter
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DiversTest {

    // Réponses KiWIS FICTIVES reproduisant le format du service (aucune donnée SPW réelle).
    private val reponseValeurs = """
        [{"ts_id": "111","rows": "3","columns":"Timestamp,Value,Absolute Value,Quality Code", "data": [
          ["2026-12-05T10:35:00.000Z",0.500,126.768,200],
          ["2026-12-05T10:40:00.000Z",null,null,255],
          ["2026-12-05T10:45:00.000+01:00",0.502,126.770,40]]},
         {"ts_id": "222","rows": "0","columns":"Timestamp,Value,Absolute Value,Quality Code", "data": []}]
    """.trimIndent()

    @Test
    fun `lecture des valeurs KiWIS`() {
        val s = KiwisParser.valeurs(reponseValeurs)
        assertEquals(2, s.size)
        val p = s[0].points
        assertEquals(3, p.size)
        // tri chronologique (09:45Z vient avant 10:35Z)
        assertEquals(Temps.lireIso("2026-12-05T09:45:00Z"), p[0].t)
        assertEquals(0.502, p[0].valeur)
        assertEquals(40, p[0].qualite)
        assertNull(p[2].valeur)
        assertEquals(126.768, p[1].absolue)
        assertTrue(s[1].points.isEmpty())
    }

    @Test
    fun `erreur du service KiWIS remontee clairement`() {
        val e = assertFailsWith<KiwisException> { KiwisParser.valeurs("""{"type": "error", "code": "X", "message": "Invalid input"}""") }
        assertTrue(e.message!!.contains("Invalid input"))
        assertFailsWith<KiwisException> { KiwisParser.valeurs("<html>maintenance</html>") }
    }

    @Test
    fun `lecture liste des series et metadonnees`() {
        val l = KiwisParser.series("""[["station_no","station_name","ts_id","ts_name","ts_shortname","parametertype_name","from","to"],
            ["9999","STATION FICTIVE","1","05-Debit.Complet","Cmd.RunOff.Comp","Q","1968-01-01T00:00:00.000+01:00","2026-12-05T12:55:00.000+01:00"],
            ["9999","STATION FICTIVE","2","05-Hauteur.Complet","Cmd.Rel.Abs.Comp","H","",""]]""")
        assertEquals(2, l.size)
        assertEquals("05-Debit.Complet", l[0].tsNom)
        assertEquals(Temps.lireIso("1967-12-31T23:00:00Z"), l[0].depuis)
        assertNull(l[1].depuis)
        val m = KiwisParser.metadonnees("""[{"station_no":"9999","station_name":"FICTIVE","river_name":"Rivière","station_gauge_datum":"100.123","station_gauge_datum_from":"-86659200000","rows":"1","columns":"Timestamp,Value","data":[]}]""")
        assertEquals(100.123, m.zeroM)
        assertEquals(-86_659_200_000L, m.zeroDepuis)
        assertEquals(Temps.lireIso("1967-04-04T00:00:00Z"), m.zeroDepuis)
    }

    @Test
    fun `url KiWIS en UTC avec plage`() {
        val u = KiwisUrls.valeurs(listOf("1", "2"), Temps.lireIso("2026-12-01T00:00:00Z"), null)
        assertTrue(u.startsWith("https://hydrometrie.wallonie.be/services/KiWIS/KiWIS?"))
        assertTrue(u.contains("ts_id=1%2C2"))
        assertTrue(u.contains("from=2026-12-01T00%3A00%3A00Z"))
        assertTrue(u.contains("timezone=UTC"))
    }

    @Test
    fun `decoupage adaptatif des demandes d'historique`() {
        assertEquals(30 * Temps.JOUR, Decoupage.prochaineDuree(null))
        // 5 min -> 40 000 valeurs = ~139 jours
        assertEquals(5 * Temps.MINUTE * 40_000, Decoupage.prochaineDuree(5 * Temps.MINUTE))
        // 1 h -> 40 000 h (~4,6 ans) ; au-delà plafonné à 5 ans
        assertEquals(Temps.HEURE * 40_000, Decoupage.prochaineDuree(Temps.HEURE))
        assertEquals(Decoupage.DUREE_MAX, Decoupage.prochaineDuree(2 * Temps.HEURE))
        assertEquals(5 * Temps.MINUTE, Decoupage.pasMedian(listOf(0L, 300_000L, 600_000L, 1_200_000L)))
    }

    // ------------------------------------------------------------------ anomalies

    @Test
    fun `anomalies - trou, saut, codes douteux, jamais de correction`() {
        val m = Temps.MINUTE
        val v = listOf(
            Point(0, 500.0, 40), Point(5 * m, 502.0, 40), Point(10 * m, 503.0, 205), Point(15 * m, 504.0, 210),
            Point(20 * m, 505.0, 40), Point(70 * m, 506.0, 40), Point(75 * m, 900.0, 40),
        )
        val a = Anomalies.detecter(null, v, seuilSaut = 200.0, unite = "m") { Longueurs.texte(it, 3) }
        val types = a.map { it.type }
        assertTrue(TypeAnomalie.VALEUR_DOUTEUSE_SPW in types)
        assertTrue(TypeAnomalie.TROU_SERVEUR in types)
        assertTrue(TypeAnomalie.SAUT_SUSPECT in types)
        val douteux = a.first { it.type == TypeAnomalie.VALEUR_DOUTEUSE_SPW }
        assertEquals(10 * m, douteux.debut); assertEquals(15 * m, douteux.fin)
        val trou = a.first { it.type == TypeAnomalie.TROU_SERVEUR }
        assertEquals(20 * m, trou.debut); assertEquals(70 * m, trou.fin)
        // Historique horaire : 60 min d'écart n'est pas un trou
        val horaire = (0 until 5).map { Point(it * Temps.HEURE, 500.0, 40) }
        assertTrue(Anomalies.detecter(null, horaire, 200.0, "m") { it.toString() }.isEmpty())
    }

    @Test
    fun `controle du zero publie par le SPW`() {
        val z = VersionZero(1, 126_268, 0)
        assertNull(Anomalies.controleZero(0, 557, 126_825, z))
        assertNotNull(Anomalies.controleZero(0, 557, 126_835, z))
    }

    // ------------------------------------------------------------------ notifications

    @Test
    fun `une seule notification par tranche, rearmement apres 12 h hors de la tranche`() {
        val h = Temps.HEURE
        val rearm = 12 * h
        var e = EtatNotifications()
        var r = DecisionNotification.evaluer(e, 0, tranche = 1261, aMesurer = true, enSilence = false, rearmementMs = rearm)
        assertTrue(r.notifier); e = r.etat
        r = DecisionNotification.evaluer(e, 1 * h, 1261, true, false, rearm)
        assertFalse(r.notifier, "pas de répétition pour la même tranche"); e = r.etat
        r = DecisionNotification.evaluer(e, 2 * h, 1262, true, false, rearm)
        assertTrue(r.notifier, "nouvelle tranche"); e = r.etat
        r = DecisionNotification.evaluer(e, 5 * h, 1261, true, false, rearm)
        assertFalse(r.notifier, "retour après 3 h seulement"); e = r.etat
        r = DecisionNotification.evaluer(e, 6 * h, 1263, true, false, rearm)
        assertTrue(r.notifier); e = r.etat
        r = DecisionNotification.evaluer(e, 19 * h, 1261, true, false, rearm)
        assertTrue(r.notifier, "retour après plus de 12 h : réarmée")
    }

    @Test
    fun `silence - rien n'est envoye, notification a la fin du silence si la situation dure`() {
        val h = Temps.HEURE
        var e = EtatNotifications()
        var r = DecisionNotification.evaluer(e, 0, 1261, aMesurer = true, enSilence = true, rearmementMs = 12 * h)
        assertFalse(r.notifier); e = r.etat
        r = DecisionNotification.evaluer(e, 1 * h, 1261, aMesurer = true, enSilence = false, rearmementMs = 12 * h)
        assertTrue(r.notifier)
        // pas de notification si une mesure existe
        assertFalse(DecisionNotification.evaluer(EtatNotifications(), 0, 1, aMesurer = false, enSilence = false, rearmementMs = 1).notifier)
    }

    @Test
    fun `heures de silence a cheval sur minuit`() {
        assertTrue(Silence.actif(23 * 60, 22 * 60, 7 * 60))
        assertTrue(Silence.actif(6 * 60 + 59, 22 * 60, 7 * 60))
        assertFalse(Silence.actif(7 * 60, 22 * 60, 7 * 60))
        assertTrue(Silence.actif(13 * 60, 12 * 60, 14 * 60))
        assertFalse(Silence.actif(13 * 60, 0, 0))
    }

    @Test
    fun `graduations rondes`() {
        assertEquals(listOf(125.5, 126.0, 126.5, 127.0, 127.5, 128.0, 128.5), Graduations.calculer(125.9, 128.1, 5))
        assertEquals(listOf(126.0, 126.5, 127.0, 127.5, 128.0), Graduations.calculer(126.0, 128.0, 5))
    }

    @Test
    fun `graduations encadrent toujours les donnees (aucun point coupe aux bords du graphique)`() {
        val cas = listOf(125.184 to 126.47, 126.35 to 127.04, 0.0 to 0.001, -0.37 to 0.42, 120.0 to 135.0, 126.268 to 126.268)
        for ((lo, hi) in cas) {
            val g = Graduations.calculer(lo, hi, 5)
            assertTrue(g.first() <= lo + 1e-9 && g.last() >= hi - 1e-9, "$lo..$hi → $g")
            assertTrue(g.size in 2..12, "$lo..$hi → ${g.size} graduations")
        }
    }

    // ------------------------------------------------------------------ sauvegarde

    @Test
    fun `archive de sauvegarde - aller-retour verifie`() {
        val out = ByteArrayOutputStream()
        ArchiveSauvegarde.ecrire(out, "1.0.0", 123L, mapOf("mesures" to 2)) {
            fichier("donnees.json") { it.write("""{"a":1}""".toByteArray()) }
            fichier("photos/p1.jpg") { it.write(ByteArray(100_000) { i -> (i % 251).toByte() }) }
        }
        val dossier = Files.createTempDirectory("svg").toFile()
        val m = ArchiveSauvegarde.lireEtVerifier(ByteArrayInputStream(out.toByteArray()), dossier)
        assertEquals(2, m.fichiers.size)
        assertEquals(2, m.resume["mesures"])
        assertEquals(100_000L, dossier.resolve("photos/p1.jpg").length())
        dossier.deleteRecursively()
    }

    @Test
    fun `archive alteree refusee`() {
        val out = ByteArrayOutputStream()
        ArchiveSauvegarde.ecrire(out, "1.0.0", 1L, emptyMap()) { fichier("donnees.json") { it.write("original".toByteArray()) } }
        // Reconstruit l'archive en modifiant le contenu du fichier sans mettre à jour le manifeste
        val alteree = ByteArrayOutputStream()
        ZipOutputStream(alteree).use { zo ->
            ZipInputStream(ByteArrayInputStream(out.toByteArray())).use { zi ->
                while (true) {
                    val e = zi.nextEntry ?: break
                    val b = zi.readBytes()
                    zo.putNextEntry(ZipEntry(e.name))
                    zo.write(if (e.name == "donnees.json") "modifie!".toByteArray() else b)
                    zo.closeEntry()
                }
            }
        }
        val dossier = Files.createTempDirectory("svg").toFile()
        val ex = assertFailsWith<SauvegardeInvalide> { ArchiveSauvegarde.lireEtVerifier(ByteArrayInputStream(alteree.toByteArray()), dossier) }
        assertTrue(ex.message!!.contains("altéré"))
        dossier.deleteRecursively()
    }

    @Test
    fun `csv des valeurs de station - aller-retour`() {
        val w = StringWriter()
        val n = CsvValeurs.ecrire(w, sequenceOf(LigneValeur("6651:H", 1L, 0.557, 200, 300), LigneValeur("6621:Q", 2L, null, null, 0)))
        assertEquals(2, n)
        val lues = mutableListOf<LigneValeur>()
        CsvValeurs.lire(StringReader(w.toString()).buffered()) { lues += it }
        assertEquals(LigneValeur("6651:H", 1L, 0.557, 200, 300), lues[0])
        assertNull(lues[1].valeur)
    }
}
