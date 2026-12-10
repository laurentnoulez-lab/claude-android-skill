package be.kauffmanhydro.widget

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.Button
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import be.kauffmanhydro.HydroApp
import be.kauffmanhydro.MainActivity
import be.kauffmanhydro.core.Longueurs
import be.kauffmanhydro.core.Temps
import be.kauffmanhydro.data.Situation

/** Widget redimensionnable : petit (cote + indicateur), moyen (+ aval, bouton), grand (+ courbe 48 h). */
class WidgetHydro : GlanceAppWidget() {

    override val sizeMode = SizeMode.Responsive(setOf(PETIT, MOYEN, GRAND))

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val s = runCatching { (context.applicationContext as HydroApp).conteneur.mesures.situationActuelle() }.getOrNull()
        provideContent {
            GlanceTheme { Contenu(s) }
        }
    }

    @Composable
    private fun Contenu(s: Situation?) {
        val context = LocalContext.current
        val taille = LocalSize.current
        val ouvrirGraphique = actionStartActivity(Intent(context, MainActivity::class.java).setAction(MainActivity.ACTION_GRAPHIQUE))
        val nouvelleMesure = actionStartActivity(Intent(context, MainActivity::class.java).setAction(MainActivity.ACTION_NOUVELLE_MESURE))
        val texte = GlanceTheme.colors.onSurface
        Column(
            modifier = GlanceModifier.fillMaxSize().background(GlanceTheme.colors.widgetBackground).cornerRadius(16.dp).padding(10.dp).clickable(ouvrirGraphique),
        ) {
            if (s?.niveau == null) {
                Text("Hydro Kauffman", style = TextStyle(fontWeight = FontWeight.Bold, color = texte))
                Text("Pas encore de données : ouvrez l'application.", style = TextStyle(fontSize = 12.sp, color = texte))
                return@Column
            }
            val n = s.niveau
            Row(verticalAlignment = Alignment.CenterVertically, modifier = GlanceModifier.fillMaxWidth()) {
                Column(modifier = GlanceModifier.defaultWeight()) {
                    Text(
                        "${s.principale?.code ?: ""} ${s.principale?.nom ?: ""}".trim(),
                        style = TextStyle(fontSize = 11.sp, color = texte), maxLines = 1,
                    )
                    Text(
                        (n.coteMm?.let { "${Longueurs.texte(it, 2)} m" } ?: "H ${Longueurs.texte(n.hauteurMm, 2)} m") +
                            (s.tendance?.tendance?.symbole?.let { " $it" } ?: ""),
                        style = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.Bold, color = texte),
                    )
                    Text(
                        "à ${Temps.heure(n.t)}" + if (s.donneeAncienne) " (ancienne)" else "",
                        style = TextStyle(fontSize = 11.sp, color = if (s.donneeAncienne) ColorProvider(ORANGE) else texte),
                    )
                }
                Indicateur(s)
            }
            if (taille.height >= MOYEN.height) {
                Spacer(GlanceModifier.height(4.dp))
                val a = s.niveauAval
                Text(
                    "Aval ${s.aval?.code ?: ""} : " + (a?.coteMm?.let { "${Longueurs.texte(it, 2)} m" } ?: a?.let { "H ${Longueurs.texte(it.hauteurMm, 2)} m" } ?: "—") +
                        " · " + Longueurs.texteDebit(s.debitAval) + (a?.let { " (${Temps.heure(it.t)})" } ?: ""),
                    style = TextStyle(fontSize = 12.sp, color = texte), maxLines = 1,
                )
            }
            if (taille.height >= GRAND.height) {
                Spacer(GlanceModifier.height(4.dp))
                val d = context.resources.displayMetrics.density
                val lPx = ((taille.width.value - 20) * d).toInt()
                val hPx = ((taille.height.value - 150).coerceAtLeast(60f) * d).toInt()
                val bande = s.fenetre?.let { it.basseMm to it.hauteMm }
                val bmp = CourbeBitmap.dessiner(
                    s.courbe, lPx, hPx, d,
                    couleurLigne = BLEU.toArgb(), couleurTexte = Color.Gray.toArgb(), couleurBande = Color(0x3327AE60).toArgb(),
                    bande = bande, maintenant = s.maintenant,
                )
                Image(ImageProvider(bmp), contentDescription = "Cote sur 48 heures", modifier = GlanceModifier.fillMaxWidth().defaultWeight())
            }
            if (taille.height >= MOYEN.height) {
                Spacer(GlanceModifier.height(4.dp))
                Button("Nouvelle mesure", onClick = nouvelleMesure, modifier = GlanceModifier.fillMaxWidth())
            }
        }
    }

    @Composable
    private fun Indicateur(s: Situation) {
        val f = s.fenetre
        val (libelle, couleur) = when {
            f == null -> "Zéro ?" to Color.Gray
            s.mesureRecenteEnAttente -> "Mesure en attente" to Color.Gray
            f.mesureDisponible -> "Mesure\ndisponible" to VERT
            else -> "À mesurer" to ORANGE
        }
        Column(
            modifier = GlanceModifier.background(ColorProvider(couleur)).cornerRadius(10.dp).padding(horizontal = 8.dp, vertical = 6.dp).width(92.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(libelle, style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Bold, color = ColorProvider(Color.White)), maxLines = 2)
        }
    }

    companion object {
        val PETIT = DpSize(160.dp, 70.dp)
        val MOYEN = DpSize(220.dp, 140.dp)
        val GRAND = DpSize(250.dp, 260.dp)
        val VERT = Color(0xFF1E8449)
        val ORANGE = Color(0xFFD35400)
        val BLEU = Color(0xFF2471A3)

        suspend fun majTous(context: Context) = WidgetHydro().updateAll(context)
    }
}

class RecepteurWidget : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = WidgetHydro()
}
