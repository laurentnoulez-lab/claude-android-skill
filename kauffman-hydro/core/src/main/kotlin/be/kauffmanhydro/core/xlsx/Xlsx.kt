package be.kauffmanhydro.core.xlsx

import java.io.OutputStream
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Écriture minimale d'un classeur .xlsx (Office Open XML, ECMA-376), sans dépendance :
 * feuilles, styles de base, formules avec valeur en cache, et graphique natif en nuage de points
 * avec courbe de tendance linéaire calculée par le tableur (équation et R² affichés).
 */
enum class Style(val index: Int) {
    NORMAL(0), DATE_HEURE(1), DEC2(2), DEC3(3), ENTETE(4), DATE(5), HEURE(6), ENTIER(7), TEXTE_GRAS(8), DEC4(9), POURCENT(10)
}

sealed interface Cellule {
    data class Texte(val v: String, val style: Style = Style.NORMAL) : Cellule
    data class Nombre(val v: Double, val style: Style = Style.NORMAL) : Cellule
    /** Formule (syntaxe anglaise du format de fichier, ex. SLOPE). [cache] null = valeur #N/A. */
    data class Formule(val f: String, val cache: Double?, val style: Style = Style.NORMAL) : Cellule
}

fun txt(v: String?, style: Style = Style.NORMAL): Cellule? = v?.let { Cellule.Texte(it, style) }
fun num(v: Double?, style: Style = Style.NORMAL): Cellule? = v?.let { Cellule.Nombre(it, style) }

data class SerieNuage(
    val nom: String,
    val refX: String,
    val refY: String,
    val cacheX: List<Double?>,
    val cacheY: List<Double?>,
    /** Couleur RRGGBB. */
    val couleur: String,
    val marqueurs: Boolean = true,
    val tendanceLineaire: Boolean = false,
    val masquerDansLegende: Boolean = false,
)

/** Ancrage du graphique (colonnes/lignes indexées à partir de 0). */
data class Ancre(val col1: Int, val lig1: Int, val col2: Int, val lig2: Int)

data class GraphiqueNuage(
    val titre: String,
    val titreX: String,
    val titreY: String,
    val series: List<SerieNuage>,
    val ancre: Ancre,
    val formatAxes: String = "0.00",
)

class Feuille(val nom: String) {
    internal val lignes = mutableListOf<List<Cellule?>>()
    internal val largeurs = mutableMapOf<Int, Double>()
    var figerPremiereLigne = false
    var filtreAuto = false
    var graphique: GraphiqueNuage? = null

    fun ligne(vararg cellules: Cellule?) { lignes += cellules.toList() }
    fun ligneVide() { lignes += emptyList<Cellule?>() }
    fun largeur(colonne: Int, largeur: Double) { largeurs[colonne] = largeur }
    val nbLignes: Int get() = lignes.size
}

class Classeur {
    private val feuilles = mutableListOf<Feuille>()
    var titre: String = ""
    var auteur: String = ""

    fun feuille(nom: String, bloc: Feuille.() -> Unit): Feuille {
        require(nom.length <= 31 && nom.none { it in "[]:*?/\\" }) { "Nom de feuille invalide : $nom" }
        return Feuille(nom).apply(bloc).also { feuilles += it }
    }

    fun ecrire(out: OutputStream) {
        val zip = ZipOutputStream(out)
        fun entree(nom: String, contenu: String) {
            zip.putNextEntry(ZipEntry(nom))
            zip.write(contenu.toByteArray(Charsets.UTF_8))
            zip.closeEntry()
        }
        val graphiques = feuilles.withIndex().filter { it.value.graphique != null }
        entree("[Content_Types].xml", contentTypes(graphiques.size))
        entree("_rels/.rels", rels())
        entree("docProps/core.xml", core())
        entree("docProps/app.xml", app())
        entree("xl/workbook.xml", workbook())
        entree("xl/_rels/workbook.xml.rels", workbookRels())
        entree("xl/styles.xml", STYLES)
        var numGraphique = 0
        feuilles.forEachIndexed { i, f ->
            val g = f.graphique
            val numDessin = if (g != null) ++numGraphique else 0
            entree("xl/worksheets/sheet${i + 1}.xml", feuilleXml(f, numDessin))
            if (g != null) {
                entree("xl/worksheets/_rels/sheet${i + 1}.xml.rels", relation("rId1", "$R/drawing", "../drawings/drawing$numDessin.xml"))
                entree("xl/drawings/drawing$numDessin.xml", dessin(g, numDessin))
                entree("xl/drawings/_rels/drawing$numDessin.xml.rels", relation("rId1", "$R/chart", "../charts/chart$numDessin.xml"))
                entree("xl/charts/chart$numDessin.xml", graphique(g))
            }
        }
        zip.finish()
    }

    // ---------------------------------------------------------------- parties du paquet

    private fun contentTypes(nbGraphiques: Int) = buildString {
        append(XML_DECL).append("<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">")
        append("<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>")
        append("<Default Extension=\"xml\" ContentType=\"application/xml\"/>")
        append("<Override PartName=\"/xl/workbook.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml\"/>")
        append("<Override PartName=\"/xl/styles.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml\"/>")
        append("<Override PartName=\"/docProps/core.xml\" ContentType=\"application/vnd.openxmlformats-package.core-properties+xml\"/>")
        append("<Override PartName=\"/docProps/app.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.extended-properties+xml\"/>")
        feuilles.indices.forEach {
            append("<Override PartName=\"/xl/worksheets/sheet${it + 1}.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/>")
        }
        for (n in 1..nbGraphiques) {
            append("<Override PartName=\"/xl/drawings/drawing$n.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.drawing+xml\"/>")
            append("<Override PartName=\"/xl/charts/chart$n.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.drawingml.chart+xml\"/>")
        }
        append("</Types>")
    }

    private fun rels() = XML_DECL + "<Relationships xmlns=\"$P\">" +
        "<Relationship Id=\"rId1\" Type=\"$R/officeDocument\" Target=\"xl/workbook.xml\"/>" +
        "<Relationship Id=\"rId2\" Type=\"http://schemas.openxmlformats.org/package/2006/relationships/metadata/core-properties\" Target=\"docProps/core.xml\"/>" +
        "<Relationship Id=\"rId3\" Type=\"$R/extended-properties\" Target=\"docProps/app.xml\"/>" +
        "</Relationships>"

    private fun core() = XML_DECL +
        "<cp:coreProperties xmlns:cp=\"http://schemas.openxmlformats.org/package/2006/metadata/core-properties\" " +
        "xmlns:dc=\"http://purl.org/dc/elements/1.1/\" xmlns:dcterms=\"http://purl.org/dc/terms/\" " +
        "xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\">" +
        "<dc:title>${esc(titre)}</dc:title><dc:creator>${esc(auteur)}</dc:creator></cp:coreProperties>"

    private fun app() = XML_DECL +
        "<Properties xmlns=\"http://schemas.openxmlformats.org/officeDocument/2006/extended-properties\">" +
        "<Application>Hydro Kauffman</Application></Properties>"

    private fun workbook() = buildString {
        append(XML_DECL)
        append("<workbook xmlns=\"$S\" xmlns:r=\"$R\"><bookViews><workbookView activeTab=\"0\"/></bookViews><sheets>")
        feuilles.forEachIndexed { i, f -> append("<sheet name=\"${esc(f.nom)}\" sheetId=\"${i + 1}\" r:id=\"rId${i + 1}\"/>") }
        append("</sheets>")
        val filtres = feuilles.withIndex().filter { it.value.filtreAuto && it.value.lignes.isNotEmpty() }
        if (filtres.isNotEmpty()) {
            append("<definedNames>")
            filtres.forEach { (i, f) ->
                val nbCol = f.lignes.maxOf { it.size }.coerceAtLeast(1)
                append("<definedName name=\"_xlnm._FilterDatabase\" localSheetId=\"$i\" hidden=\"1\">")
                append(esc("${refFeuille(f.nom)}!\$A\$1:\$${colonne(nbCol - 1)}\$${f.lignes.size}"))
                append("</definedName>")
            }
            append("</definedNames>")
        }
        append("<calcPr calcId=\"191029\" fullCalcOnLoad=\"1\"/></workbook>")
    }

    private fun workbookRels() = buildString {
        append(XML_DECL).append("<Relationships xmlns=\"$P\">")
        feuilles.indices.forEach { append("<Relationship Id=\"rId${it + 1}\" Type=\"$R/worksheet\" Target=\"worksheets/sheet${it + 1}.xml\"/>") }
        append("<Relationship Id=\"rId${feuilles.size + 1}\" Type=\"$R/styles\" Target=\"styles.xml\"/>")
        append("</Relationships>")
    }

    private fun relation(id: String, type: String, cible: String) =
        XML_DECL + "<Relationships xmlns=\"$P\"><Relationship Id=\"$id\" Type=\"$type\" Target=\"$cible\"/></Relationships>"

    private fun feuilleXml(f: Feuille, numDessin: Int) = buildString {
        append(XML_DECL).append("<worksheet xmlns=\"$S\" xmlns:r=\"$R\">")
        if (f.figerPremiereLigne) {
            append("<sheetViews><sheetView workbookViewId=\"0\"><pane ySplit=\"1\" topLeftCell=\"A2\" activePane=\"bottomLeft\" state=\"frozen\"/></sheetView></sheetViews>")
        }
        if (f.largeurs.isNotEmpty()) {
            append("<cols>")
            f.largeurs.toSortedMap().forEach { (c, w) -> append("<col min=\"${c + 1}\" max=\"${c + 1}\" width=\"${fmt(w)}\" customWidth=\"1\"/>") }
            append("</cols>")
        }
        append("<sheetData>")
        f.lignes.forEachIndexed { i, ligne ->
            val r = i + 1
            append("<row r=\"$r\">")
            ligne.forEachIndexed { c, cel ->
                if (cel != null) append(celluleXml("${colonne(c)}$r", cel))
            }
            append("</row>")
        }
        append("</sheetData>")
        if (f.filtreAuto && f.lignes.isNotEmpty()) {
            val nbCol = f.lignes.maxOf { it.size }.coerceAtLeast(1)
            append("<autoFilter ref=\"A1:${colonne(nbCol - 1)}${f.lignes.size}\"/>")
        }
        append("<pageMargins left=\"0.7\" right=\"0.7\" top=\"0.75\" bottom=\"0.75\" header=\"0.3\" footer=\"0.3\"/>")
        append("<pageSetup orientation=\"landscape\" paperSize=\"9\"/>")
        if (numDessin > 0) append("<drawing r:id=\"rId1\"/>")
        append("</worksheet>")
    }

    private fun celluleXml(ref: String, c: Cellule): String = when (c) {
        is Cellule.Texte -> "<c r=\"$ref\" s=\"${c.style.index}\" t=\"inlineStr\"><is><t xml:space=\"preserve\">${esc(c.v)}</t></is></c>"
        is Cellule.Nombre -> if (c.v.isFinite()) "<c r=\"$ref\" s=\"${c.style.index}\"><v>${fmt(c.v)}</v></c>"
            else "<c r=\"$ref\" s=\"${c.style.index}\" t=\"e\"><v>#N/A</v></c>"
        is Cellule.Formule -> if (c.cache != null && c.cache.isFinite()) "<c r=\"$ref\" s=\"${c.style.index}\"><f>${esc(c.f)}</f><v>${fmt(c.cache)}</v></c>"
            else "<c r=\"$ref\" s=\"${c.style.index}\" t=\"e\"><f>${esc(c.f)}</f><v>#N/A</v></c>"
    }

    private fun dessin(g: GraphiqueNuage, num: Int) = XML_DECL +
        "<xdr:wsDr xmlns:xdr=\"http://schemas.openxmlformats.org/drawingml/2006/spreadsheetDrawing\" xmlns:a=\"$A\">" +
        "<xdr:twoCellAnchor editAs=\"oneCell\">" +
        "<xdr:from><xdr:col>${g.ancre.col1}</xdr:col><xdr:colOff>0</xdr:colOff><xdr:row>${g.ancre.lig1}</xdr:row><xdr:rowOff>0</xdr:rowOff></xdr:from>" +
        "<xdr:to><xdr:col>${g.ancre.col2}</xdr:col><xdr:colOff>0</xdr:colOff><xdr:row>${g.ancre.lig2}</xdr:row><xdr:rowOff>0</xdr:rowOff></xdr:to>" +
        "<xdr:graphicFrame macro=\"\"><xdr:nvGraphicFramePr><xdr:cNvPr id=\"${num + 1}\" name=\"Graphique $num\"/><xdr:cNvGraphicFramePr/></xdr:nvGraphicFramePr>" +
        "<xdr:xfrm><a:off x=\"0\" y=\"0\"/><a:ext cx=\"0\" cy=\"0\"/></xdr:xfrm>" +
        "<a:graphic><a:graphicData uri=\"$C\"><c:chart xmlns:c=\"$C\" xmlns:r=\"$R\" r:id=\"rId1\"/></a:graphicData></a:graphic>" +
        "</xdr:graphicFrame><xdr:clientData/></xdr:twoCellAnchor></xdr:wsDr>"

    private fun graphique(g: GraphiqueNuage) = buildString {
        append(XML_DECL)
        append("<c:chartSpace xmlns:c=\"$C\" xmlns:a=\"$A\" xmlns:r=\"$R\">")
        append("<c:roundedCorners val=\"0\"/><c:chart>")
        append(titreXml(g.titre, 1400))
        append("<c:autoTitleDeleted val=\"0\"/><c:plotArea><c:layout/>")
        append("<c:scatterChart><c:scatterStyle val=\"lineMarker\"/><c:varyColors val=\"0\"/>")
        g.series.forEachIndexed { i, s -> append(serieXml(i, s)) }
        append("<c:axId val=\"50010\"/><c:axId val=\"50020\"/></c:scatterChart>")
        append(axeXml(50010, 50020, "b", g.titreX, g.formatAxes))
        append(axeXml(50020, 50010, "l", g.titreY, g.formatAxes))
        append("</c:plotArea><c:legend><c:legendPos val=\"b\"/>")
        g.series.forEachIndexed { i, s ->
            if (s.masquerDansLegende) append("<c:legendEntry><c:idx val=\"$i\"/><c:delete val=\"1\"/></c:legendEntry>")
        }
        append("<c:overlay val=\"0\"/></c:legend><c:plotVisOnly val=\"1\"/><c:dispBlanksAs val=\"gap\"/></c:chart>")
        append("</c:chartSpace>")
    }

    private fun titreXml(t: String, taille: Int) =
        "<c:title><c:tx><c:rich><a:bodyPr/><a:lstStyle/><a:p><a:pPr><a:defRPr sz=\"$taille\" b=\"1\"/></a:pPr><a:r><a:rPr lang=\"fr-BE\" sz=\"$taille\" b=\"1\"/><a:t>${esc(t)}</a:t></a:r></a:p></c:rich></c:tx><c:overlay val=\"0\"/></c:title>"

    private fun serieXml(i: Int, s: SerieNuage) = buildString {
        append("<c:ser><c:idx val=\"$i\"/><c:order val=\"$i\"/><c:tx><c:v>${esc(s.nom)}</c:v></c:tx>")
        append("<c:spPr><a:ln w=\"19050\"><a:noFill/></a:ln></c:spPr>")
        if (s.marqueurs) {
            append("<c:marker><c:symbol val=\"circle\"/><c:size val=\"6\"/><c:spPr><a:solidFill><a:srgbClr val=\"${s.couleur}\"/></a:solidFill>")
            append("<a:ln w=\"6350\"><a:solidFill><a:srgbClr val=\"FFFFFF\"/></a:solidFill></a:ln></c:spPr></c:marker>")
        } else {
            append("<c:marker><c:symbol val=\"none\"/></c:marker>")
        }
        if (s.tendanceLineaire) {
            append("<c:trendline><c:name>Régression linéaire</c:name>")
            append("<c:spPr><a:ln w=\"19050\"><a:solidFill><a:srgbClr val=\"404040\"/></a:solidFill><a:prstDash val=\"dash\"/></a:ln></c:spPr>")
            append("<c:trendlineType val=\"linear\"/><c:dispRSqr val=\"1\"/><c:dispEq val=\"1\"/>")
            append("<c:trendlineLbl><c:numFmt formatCode=\"0.0000\" sourceLinked=\"0\"/></c:trendlineLbl></c:trendline>")
        }
        append("<c:xVal><c:numRef><c:f>${esc(s.refX)}</c:f>${cache(s.cacheX)}</c:numRef></c:xVal>")
        append("<c:yVal><c:numRef><c:f>${esc(s.refY)}</c:f>${cache(s.cacheY)}</c:numRef></c:yVal>")
        append("<c:smooth val=\"0\"/></c:ser>")
    }

    private fun cache(v: List<Double?>) = buildString {
        append("<c:numCache><c:formatCode>General</c:formatCode><c:ptCount val=\"${v.size}\"/>")
        v.forEachIndexed { i, x -> if (x != null && x.isFinite()) append("<c:pt idx=\"$i\"><c:v>${fmt(x)}</c:v></c:pt>") }
        append("</c:numCache>")
    }

    private fun axeXml(id: Int, croise: Int, pos: String, titre: String, format: String) =
        "<c:valAx><c:axId val=\"$id\"/><c:scaling><c:orientation val=\"minMax\"/></c:scaling><c:delete val=\"0\"/>" +
            "<c:axPos val=\"$pos\"/><c:majorGridlines><c:spPr><a:ln w=\"6350\"><a:solidFill><a:srgbClr val=\"D9D9D9\"/></a:solidFill></a:ln></c:spPr></c:majorGridlines>" +
            titreXml(titre, 1000) +
            "<c:numFmt formatCode=\"${esc(format)}\" sourceLinked=\"0\"/><c:majorTickMark val=\"out\"/><c:minorTickMark val=\"none\"/>" +
            "<c:tickLblPos val=\"low\"/><c:crossAx val=\"$croise\"/><c:crosses val=\"autoZero\"/><c:crossBetween val=\"midCat\"/></c:valAx>"

    companion object {
        private const val XML_DECL = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"
        private const val S = "http://schemas.openxmlformats.org/spreadsheetml/2006/main"
        private const val R = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
        private const val P = "http://schemas.openxmlformats.org/package/2006/relationships"
        private const val A = "http://schemas.openxmlformats.org/drawingml/2006/main"
        private const val C = "http://schemas.openxmlformats.org/drawingml/2006/chart"

        /** Styles dans l'ordre de l'énumération [Style]. */
        private val STYLES = XML_DECL +
            "<styleSheet xmlns=\"$S\">" +
            "<numFmts count=\"6\">" +
            "<numFmt numFmtId=\"164\" formatCode=\"dd/mm/yyyy hh:mm\"/>" +
            "<numFmt numFmtId=\"165\" formatCode=\"0.000\"/>" +
            "<numFmt numFmtId=\"166\" formatCode=\"dd/mm/yyyy\"/>" +
            "<numFmt numFmtId=\"167\" formatCode=\"hh:mm\"/>" +
            "<numFmt numFmtId=\"168\" formatCode=\"0.0000\"/>" +
            "<numFmt numFmtId=\"169\" formatCode=\"0.00%\"/>" +
            "</numFmts>" +
            "<fonts count=\"2\"><font><sz val=\"11\"/><name val=\"Calibri\"/><family val=\"2\"/></font>" +
            "<font><b/><sz val=\"11\"/><name val=\"Calibri\"/><family val=\"2\"/></font></fonts>" +
            "<fills count=\"3\"><fill><patternFill patternType=\"none\"/></fill><fill><patternFill patternType=\"gray125\"/></fill>" +
            "<fill><patternFill patternType=\"solid\"><fgColor rgb=\"FFDDEBF7\"/><bgColor indexed=\"64\"/></patternFill></fill></fills>" +
            "<borders count=\"1\"><border><left/><right/><top/><bottom/><diagonal/></border></borders>" +
            "<cellStyleXfs count=\"1\"><xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\"/></cellStyleXfs>" +
            "<cellXfs count=\"11\">" +
            "<xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\"/>" +
            "<xf numFmtId=\"164\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyNumberFormat=\"1\"/>" +
            "<xf numFmtId=\"2\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyNumberFormat=\"1\"/>" +
            "<xf numFmtId=\"165\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyNumberFormat=\"1\"/>" +
            "<xf numFmtId=\"0\" fontId=\"1\" fillId=\"2\" borderId=\"0\" xfId=\"0\" applyFont=\"1\" applyFill=\"1\" applyAlignment=\"1\"><alignment wrapText=\"1\" vertical=\"center\"/></xf>" +
            "<xf numFmtId=\"166\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyNumberFormat=\"1\"/>" +
            "<xf numFmtId=\"167\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyNumberFormat=\"1\"/>" +
            "<xf numFmtId=\"1\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyNumberFormat=\"1\"/>" +
            "<xf numFmtId=\"0\" fontId=\"1\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyFont=\"1\"/>" +
            "<xf numFmtId=\"168\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyNumberFormat=\"1\"/>" +
            "<xf numFmtId=\"169\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyNumberFormat=\"1\"/>" +
            "</cellXfs>" +
            "<cellStyles count=\"1\"><cellStyle name=\"Normal\" xfId=\"0\" builtinId=\"0\"/></cellStyles>" +
            "</styleSheet>"

        fun esc(s: String): String = buildString(s.length) {
            for (ch in s) when {
                ch == '&' -> append("&amp;")
                ch == '<' -> append("&lt;")
                ch == '>' -> append("&gt;")
                ch == '"' -> append("&quot;")
                ch.code < 0x20 && ch != '\n' && ch != '\t' && ch != '\r' -> {} // caractères interdits en XML
                else -> append(ch)
            }
        }

        fun fmt(v: Double): String {
            if (v == Math.rint(v) && kotlin.math.abs(v) < 1e15) return v.toLong().toString()
            return String.format(Locale.ROOT, "%.15g", v).let { s ->
                if (s.contains('e') || s.contains('E')) s else s.trimEnd('0').trimEnd('.')
            }
        }

        /** Lettre(s) de colonne pour un index 0-based : 0 → A, 26 → AA. */
        fun colonne(i: Int): String {
            var n = i + 1
            val sb = StringBuilder()
            while (n > 0) { val r = (n - 1) % 26; sb.append('A' + r); n = (n - 1) / 26 }
            return sb.reverse().toString()
        }

        /** Nom de feuille entre apostrophes pour les références. */
        fun refFeuille(nom: String) = "'" + nom.replace("'", "''") + "'"
    }
}
