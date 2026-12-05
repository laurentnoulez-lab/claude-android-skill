package be.kauffmanhydro.widget

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import androidx.core.graphics.createBitmap
import be.kauffmanhydro.core.Longueurs
import be.kauffmanhydro.core.Temps

/** Courbe 48 h de la cote (bitmap pour le widget : Glance n'a pas de dessin vectoriel libre). */
object CourbeBitmap {
    fun dessiner(
        points: List<Pair<Long, Int>>,
        largeurPx: Int,
        hauteurPx: Int,
        densite: Float,
        couleurLigne: Int,
        couleurTexte: Int,
        couleurBande: Int,
        bande: Pair<Double, Double>?,
        maintenant: Long,
    ): Bitmap {
        val bmp = createBitmap(largeurPx.coerceAtLeast(10), hauteurPx.coerceAtLeast(10))
        val c = Canvas(bmp)
        val texte = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = couleurTexte; textSize = 10f * densite }
        if (points.size < 2) {
            c.drawText("Pas encore de données sur 48 h", 4f * densite, hauteurPx / 2f, texte)
            return bmp
        }
        val margeG = texte.measureText("000,00") + 6f * densite
        val margeB = texte.textSize + 4f * densite
        val w = largeurPx - margeG - 2f * densite
        val h = hauteurPx - margeB - 4f * densite
        val t0 = maintenant - 48 * Temps.HEURE
        var min = points.minOf { it.second }.toDouble()
        var max = points.maxOf { it.second }.toDouble()
        bande?.let { (b, hte) -> if (b >= min - 100 && hte <= max + 100) { min = minOf(min, b); max = maxOf(max, hte) } }
        if (max - min < 50) { val m = (max + min) / 2; min = m - 25; max = m + 25 }
        fun x(t: Long) = margeG + w * ((t - t0).toFloat() / (48 * Temps.HEURE).toFloat())
        fun y(v: Double) = 2f * densite + h * (1f - ((v - min) / (max - min)).toFloat())

        bande?.let { (b, hte) ->
            val p = Paint().apply { color = couleurBande; style = Paint.Style.FILL }
            c.drawRect(margeG, y(hte).coerceIn(0f, h + 2f * densite), margeG + w, y(b).coerceIn(0f, h + 2f * densite), p)
        }
        val axe = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = couleurTexte; alpha = 90; strokeWidth = densite }
        c.drawLine(margeG, 2f * densite, margeG, 2f * densite + h, axe)
        c.drawLine(margeG, 2f * densite + h, margeG + w, 2f * densite + h, axe)
        c.drawText(Longueurs.texte(max.toInt(), 2), 2f * densite, y(max) + texte.textSize * 0.8f, texte)
        c.drawText(Longueurs.texte(min.toInt(), 2), 2f * densite, y(min), texte)
        // Repères de jour (−48 h, −24 h, maintenant)
        listOf(48, 24, 0).forEach { hAgo ->
            val t = maintenant - hAgo * Temps.HEURE
            val xx = x(t)
            c.drawLine(xx, 2f * densite + h, xx, 2f * densite + h + 3f * densite, axe)
            val lib = if (hAgo == 0) Temps.heure(t) else "−$hAgo h"
            val lw = texte.measureText(lib)
            c.drawText(lib, (xx - lw / 2).coerceIn(margeG, largeurPx - lw), hauteurPx - 2f * densite, texte)
        }
        val ligne = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = couleurLigne; strokeWidth = 2f * densite; style = Paint.Style.STROKE; strokeJoin = Paint.Join.ROUND
        }
        val path = Path()
        var precedent: Long? = null
        points.filter { it.first >= t0 }.forEach { (t, v) ->
            val xx = x(t); val yy = y(v.toDouble())
            if (precedent == null || t - precedent!! > 2 * Temps.HEURE) path.moveTo(xx, yy) else path.lineTo(xx, yy)
            precedent = t
        }
        c.drawPath(path, ligne)
        return bmp
    }
}
