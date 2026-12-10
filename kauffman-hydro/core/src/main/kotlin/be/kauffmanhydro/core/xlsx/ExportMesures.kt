package be.kauffmanhydro.core.xlsx

import be.kauffmanhydro.core.Regressions
import be.kauffmanhydro.core.Temps
import be.kauffmanhydro.core.Tendance
import java.io.OutputStream

/** Une ligne de la feuille « Mesures » (longueurs en mm, null = inconnu). */
data class LigneMesureExport(
    val instant: Long,
    val mode: String,
    val lectureMm: Int?,
    val versionZero: String?,
    val zeroMm: Int?,
    val altitudeSiteMm: Int?,
    val coteStationMm: Int?,
    val hauteurStationMm: Int?,
    val ecartInterpolationMin: Int?,
    val avertissementEcart: Boolean,
    val hauteurAvalMm: Int?,
    val debitAval: Double?,
    val tendance: Tendance,
    val variationMmParHeure: Double?,
    val precisionMm: Int?,
    val operateur: String,
    val remarque: String,
    val statutStation: String,
    val exemple: Boolean,
)

data class LigneZeroExport(
    val objet: String,
    val version: String,
    val valideDepuis: Long,
    val valeurMm: Int,
    val valeurOrigineMm: Int,
    val motif: String,
    val source: String,
    val nbMesures: Int,
)

data class LigneCorrectionExport(
    val objet: String,
    val version: String,
    val date: Long,
    val ancienneMm: Int,
    val nouvelleMm: Int,
    val motif: String,
    val mesuresImpactees: String,
)

data class InfosExport(
    val dateExport: Long,
    val stationPrincipale: String,
    val stationAval: String,
    val reglages: List<Pair<String, String>>,
    val versionApp: String,
)

/**
 * Classeur d'export : Mesures, Graphique (nuage de points natif + régression), Données graphique,
 * Zéros, Infos (dont la mention de source exigée par les conditions d'utilisation du SPW).
 */
object ExportMesures {
    const val MENTION_SOURCE = "Sources des données : SPW – hydrometrie.wallonie.be"

    private const val F_MESURES = "Mesures"
    private const val F_GRAPHIQUE = "Graphique"
    private const val F_DONNEES = "Données graphique"
    private const val F_ZEROS = "Zéros"
    private const val F_INFOS = "Infos"

    private fun m(mm: Int?) = mm?.let { it / 1000.0 }

    fun ecrire(
        mesures: List<LigneMesureExport>,
        zeros: List<LigneZeroExport>,
        corrections: List<LigneCorrectionExport>,
        infos: InfosExport,
        out: OutputStream,
    ) {
        val triees = mesures.sortedBy { it.instant }
        val avecExemples = triees.any { it.exemple }
        val pointsGraphique = triees.filter { it.coteStationMm != null && it.altitudeSiteMm != null }
        val xs = pointsGraphique.map { it.coteStationMm!! / 1000.0 }
        val ys = pointsGraphique.map { it.altitudeSiteMm!! / 1000.0 }
        val reg = Regressions.calculer(xs, ys)
        val st = infos.stationPrincipale

        val classeur = Classeur().apply {
            titre = "Loi de passage station $st → site Kauffman"
            auteur = "Hydro Kauffman"
        }

        // ------------------------------------------------------------------ Mesures
        classeur.feuille(F_MESURES) {
            figerPremiereLigne = true
            filtreAuto = true
            val entetes = listOf(
                "Date", "Heure", "Mode", "Lecture règle (m)", "Version du zéro", "Altitude du zéro (m)",
                "Altitude au site (m)", "Cote station $st (m)", "Hauteur station $st (m)", "Écart interpolation (min)",
                "Hauteur aval ${infos.stationAval} (m)", "Débit aval ${infos.stationAval} (m³/s)", "Tendance",
                "Variation sur 1 h (m/h)", "Précision estimée (m)", "Opérateur", "Remarque", "Données station", "Exemple",
            )
            ligne(*entetes.map { Cellule.Texte(it, Style.ENTETE) }.toTypedArray())
            listOf(11.0, 7.0, 15.0, 11.0, 18.0, 11.0, 11.0, 12.0, 12.0, 12.0, 12.0, 12.0, 12.0, 11.0, 11.0, 14.0, 30.0, 24.0, 9.0)
                .forEachIndexed { i, w -> largeur(i, w) }
            for (l in triees) {
                val serie = Temps.serieExcel(l.instant)
                ligne(
                    Cellule.Nombre(Math.floor(serie), Style.DATE),
                    Cellule.Nombre(serie - Math.floor(serie), Style.HEURE),
                    Cellule.Texte(l.mode),
                    num(m(l.lectureMm), Style.DEC3),
                    txt(l.versionZero),
                    num(m(l.zeroMm), Style.DEC3),
                    num(m(l.altitudeSiteMm), Style.DEC3),
                    num(m(l.coteStationMm), Style.DEC3),
                    num(m(l.hauteurStationMm), Style.DEC3),
                    l.ecartInterpolationMin?.let { Cellule.Nombre(it.toDouble(), Style.ENTIER) },
                    num(m(l.hauteurAvalMm), Style.DEC3),
                    num(l.debitAval, Style.DEC2),
                    Cellule.Texte(l.tendance.libelle),
                    num(l.variationMmParHeure?.let { it / 1000.0 }, Style.DEC3),
                    num(m(l.precisionMm), Style.DEC3),
                    txt(l.operateur),
                    txt(l.remarque),
                    Cellule.Texte(l.statutStation + if (l.avertissementEcart) " – écart d'interpolation élevé" else ""),
                    Cellule.Texte(if (l.exemple) "EXEMPLE" else ""),
                )
            }
        }

        // ------------------------------------------------------------------ Graphique
        val n = pointsGraphique.size
        val derniere = (n + 1).coerceAtLeast(2)
        val refD = Classeur.refFeuille(F_DONNEES)
        fun plage(col: String) = "$refD!\$$col\$2:\$$col\$$derniere"
        fun cacheParTendance(t: Tendance?) = pointsGraphique.map { p ->
            if (t == null || p.tendance == t || (t == Tendance.STABLE && p.tendance == Tendance.INDETERMINEE)) p.altitudeSiteMm!! / 1000.0 else null
        }
        val titreGraphique = "Loi de passage : station $st → site Kauffman" + if (avecExemples) " (contient des EXEMPLES)" else ""
        classeur.feuille(F_GRAPHIQUE) {
            largeur(0, 34.0); largeur(1, 16.0)
            ligne(Cellule.Texte(titreGraphique, Style.TEXTE_GRAS))
            ligne(Cellule.Texte(MENTION_SOURCE))
            ligneVide()
            ligne(Cellule.Texte("Régression linéaire : altitude site = pente × cote station + ordonnée", Style.TEXTE_GRAS))
            val xR = plage("A"); val yR = plage("B")
            ligne(Cellule.Texte("Pente"), Cellule.Formule("IF(COUNT($yR)>=2,SLOPE($yR,$xR),NA())", reg?.pente, Style.DEC4))
            ligne(Cellule.Texte("Ordonnée à l'origine (m)"), Cellule.Formule("IF(COUNT($yR)>=2,INTERCEPT($yR,$xR),NA())", reg?.ordonnee, Style.DEC3))
            ligne(Cellule.Texte("Coefficient de détermination R²"), Cellule.Formule("IF(COUNT($yR)>=2,RSQ($yR,$xR),NA())", reg?.r2, Style.DEC4))
            ligne(Cellule.Texte("Nombre de points"), Cellule.Formule("COUNT($yR)", n.toDouble(), Style.ENTIER))
            ligneVide()
            ligne(Cellule.Texte("Le graphique ci-dessous est un graphique Excel natif ; la courbe de tendance (équation et R²) est calculée par Excel."))
            graphique = GraphiqueNuage(
                titre = titreGraphique,
                titreX = "Cote absolue station $st (m)",
                titreY = "Cote absolue site Kauffman (m)",
                ancre = Ancre(0, 11, 10, 42),
                formatAxes = "0.00",
                series = listOf(
                    SerieNuage("Toutes les mesures", plage("A"), plage("B"), xs, cacheParTendance(null), "000000",
                        marqueurs = false, tendanceLineaire = true, masquerDansLegende = true),
                    SerieNuage("Montée", plage("A"), plage("C"), xs, cacheParTendance(Tendance.MONTEE), "C0392B"),
                    SerieNuage("Descente", plage("A"), plage("D"), xs, cacheParTendance(Tendance.DESCENTE), "2471A3"),
                    SerieNuage("Stable / indéterminée", plage("A"), plage("E"), xs, cacheParTendance(Tendance.STABLE), "7F8C8D"),
                ),
            )
        }

        // ------------------------------------------------------------------ Données graphique
        classeur.feuille(F_DONNEES) {
            figerPremiereLigne = true
            listOf(16.0, 16.0, 14.0, 14.0, 18.0, 18.0, 12.0).forEachIndexed { i, w -> largeur(i, w) }
            ligne(
                Cellule.Texte("Cote station $st (m)", Style.ENTETE), Cellule.Texte("Altitude site (m)", Style.ENTETE),
                Cellule.Texte("Montée", Style.ENTETE), Cellule.Texte("Descente", Style.ENTETE),
                Cellule.Texte("Stable / indéterminée", Style.ENTETE), Cellule.Texte("Date et heure", Style.ENTETE),
                Cellule.Texte("Tendance", Style.ENTETE),
            )
            pointsGraphique.forEachIndexed { i, p ->
                val r = i + 2
                val y = p.altitudeSiteMm!! / 1000.0
                fun f(nom: String, vrai: Boolean, autre: String? = null): Cellule {
                    val cond = if (autre == null) "G$r=\"$nom\"" else "OR(G$r=\"$nom\",G$r=\"$autre\")"
                    return Cellule.Formule("IF($cond,B$r,NA())", if (vrai) y else null, Style.DEC3)
                }
                ligne(
                    Cellule.Nombre(p.coteStationMm!! / 1000.0, Style.DEC3),
                    Cellule.Nombre(y, Style.DEC3),
                    f(Tendance.MONTEE.libelle, p.tendance == Tendance.MONTEE),
                    f(Tendance.DESCENTE.libelle, p.tendance == Tendance.DESCENTE),
                    f(Tendance.STABLE.libelle, p.tendance == Tendance.STABLE || p.tendance == Tendance.INDETERMINEE, Tendance.INDETERMINEE.libelle),
                    Cellule.Nombre(Temps.serieExcel(p.instant), Style.DATE_HEURE),
                    Cellule.Texte(p.tendance.libelle),
                )
            }
        }

        // ------------------------------------------------------------------ Zéros
        classeur.feuille(F_ZEROS) {
            listOf(22.0, 16.0, 18.0, 14.0, 16.0, 30.0, 34.0, 12.0).forEachIndexed { i, w -> largeur(i, w) }
            ligne(Cellule.Texte("Versions des zéros", Style.TEXTE_GRAS))
            ligne(*listOf("Objet", "Version", "Valable depuis", "Valeur actuelle (m)", "Valeur d'origine (m)", "Motif", "Source", "Mesures liées")
                .map { Cellule.Texte(it, Style.ENTETE) }.toTypedArray())
            zeros.forEach { z ->
                ligne(
                    Cellule.Texte(z.objet), Cellule.Texte(z.version),
                    Cellule.Nombre(Temps.serieExcel(z.valideDepuis), Style.DATE_HEURE),
                    Cellule.Nombre(z.valeurMm / 1000.0, Style.DEC3), Cellule.Nombre(z.valeurOrigineMm / 1000.0, Style.DEC3),
                    Cellule.Texte(z.motif), Cellule.Texte(z.source), Cellule.Nombre(z.nbMesures.toDouble(), Style.ENTIER),
                )
            }
            ligneVide()
            ligne(Cellule.Texte("Historique des corrections", Style.TEXTE_GRAS))
            ligne(*listOf("Objet", "Version", "Date de correction", "Ancienne valeur (m)", "Nouvelle valeur (m)", "Motif", "Mesures impactées")
                .map { Cellule.Texte(it, Style.ENTETE) }.toTypedArray())
            if (corrections.isEmpty()) ligne(Cellule.Texte("Aucune correction"))
            corrections.forEach { c ->
                ligne(
                    Cellule.Texte(c.objet), Cellule.Texte(c.version),
                    Cellule.Nombre(Temps.serieExcel(c.date), Style.DATE_HEURE),
                    Cellule.Nombre(c.ancienneMm / 1000.0, Style.DEC3), Cellule.Nombre(c.nouvelleMm / 1000.0, Style.DEC3),
                    Cellule.Texte(c.motif), Cellule.Texte(c.mesuresImpactees),
                )
            }
        }

        // ------------------------------------------------------------------ Infos
        classeur.feuille(F_INFOS) {
            largeur(0, 40.0); largeur(1, 70.0)
            ligne(Cellule.Texte("Export Hydro Kauffman", Style.TEXTE_GRAS))
            ligne(Cellule.Texte(MENTION_SOURCE, Style.TEXTE_GRAS))
            ligne(Cellule.Texte("Date de l'export (heure belge)"), Cellule.Texte(Temps.dateHeure(infos.dateExport)))
            ligne(Cellule.Texte("Version de l'application"), Cellule.Texte(infos.versionApp))
            ligne(Cellule.Texte("Station principale"), Cellule.Texte(infos.stationPrincipale))
            ligne(Cellule.Texte("Station aval"), Cellule.Texte(infos.stationAval))
            ligne(Cellule.Texte("Nombre de mesures"), Cellule.Nombre(triees.size.toDouble(), Style.ENTIER))
            if (avecExemples) ligne(Cellule.Texte("ATTENTION", Style.TEXTE_GRAS), Cellule.Texte("Ce fichier contient des mesures fictives marquées EXEMPLE."))
            ligneVide()
            ligne(Cellule.Texte("Remarques", Style.TEXTE_GRAS))
            ligne(Cellule.Texte("Heures"), Cellule.Texte("Heure belge (changements d'heure compris) ; stockage interne en UTC."))
            ligne(Cellule.Texte("Cotes station"), Cellule.Texte("Zéro d'échelle (version paramétrée) + hauteur interpolée linéairement à l'instant de la mesure."))
            ligne(Cellule.Texte("Données SPW"), Cellule.Texte("Données brutes non validées (code qualité ≥ 200) signalées « provisoire » ; les données SPW n'ont pas de valeur légale."))
            ligne(Cellule.Texte("Diffusion"), Cellule.Texte("Conditions SPW : transmission des données à un tiers soumise à l'accord écrit préalable du SPW."))
            ligneVide()
            ligne(Cellule.Texte("Réglages au moment de l'export", Style.TEXTE_GRAS))
            infos.reglages.forEach { (k, v) -> ligne(Cellule.Texte(k), Cellule.Texte(v)) }
        }

        classeur.ecrire(out)
    }
}
