package be.kauffmanhydro.core

import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.math.roundToLong

/**
 * Toutes les longueurs sont manipulées en millimètres entiers (Int) afin que les comparaisons
 * (bornes de fenêtre, tranches) soient exactes. 1 m = 1000 mm.
 */
object Longueurs {

    sealed interface Saisie {
        data class Ok(val mm: Int) : Saisie
        data class Erreur(val message: String) : Saisie
    }

    /**
     * Lit une valeur saisie en mètres : virgule ou point acceptés, signe + ou - accepté,
     * espaces ignorés. Au plus [maxDecimales] décimales (3 = millimètre).
     */
    fun lireMetres(saisie: String, maxDecimales: Int = 3): Saisie {
        val brut = saisie.trim().replace(" ", "").replace(" ", "").replace(" ", "")
        if (brut.isEmpty()) return Saisie.Erreur("Valeur vide")
        val normalise = brut.replace(',', '.')
        if (normalise.count { it == '.' } > 1) return Saisie.Erreur("Séparateur décimal en double")
        if (!Regex("^[+-]?(\\d+(\\.\\d*)?|\\.\\d+)$").matches(normalise)) {
            return Saisie.Erreur("Nombre invalide : « $saisie »")
        }
        val decimales = normalise.substringAfter('.', "").length
        if (decimales > maxDecimales) {
            return Saisie.Erreur("Trop de décimales (maximum $maxDecimales, soit le millimètre)")
        }
        val bd = BigDecimal(normalise)
        val mm = bd.movePointRight(3).setScale(0, RoundingMode.HALF_UP)
        if (mm.abs() > BigDecimal(1_000_000_000)) return Saisie.Erreur("Valeur hors limites")
        return Saisie.Ok(mm.toInt())
    }

    /** Conversion mètres (double, p.ex. réponse SPW à 3 décimales) → mm entiers. */
    fun metresEnMm(m: Double): Int = (m * 1000.0).roundToLong().toInt()

    fun mmEnMetres(mm: Int): Double = mm / 1000.0

    /**
     * Formate des mm en mètres, à la française (virgule), arrondi demi-supérieur.
     * Ex. 126265 mm, 2 décimales → « 126,27 ».
     */
    fun texte(mm: Int, decimales: Int = 2, signe: Boolean = false): String {
        val bd = BigDecimal(mm).movePointLeft(3).setScale(decimales, RoundingMode.HALF_UP)
        val s = bd.toPlainString().replace('.', ',')
        return if (signe && bd.signum() > 0) "+$s" else s
    }

    /** Idem pour une valeur en mm non entière (résultat d'interpolation). */
    fun texte(mm: Double, decimales: Int = 2, signe: Boolean = false): String {
        val bd = BigDecimal(mm).movePointLeft(3).setScale(decimales, RoundingMode.HALF_UP)
        val s = bd.toPlainString().replace('.', ',')
        return if (signe && bd.signum() > 0) "+$s" else s
    }

    /** Texte « 126,27 m ». */
    fun texteM(mm: Int?, decimales: Int = 2): String = if (mm == null) "—" else "${texte(mm, decimales)} m"

    /** Formate un débit (m³/s) avec 2 décimales et la virgule. */
    fun texteDebit(q: Double?): String =
        if (q == null) "—" else BigDecimal(q).setScale(2, RoundingMode.HALF_UP).toPlainString().replace('.', ',') + " m³/s"
}
