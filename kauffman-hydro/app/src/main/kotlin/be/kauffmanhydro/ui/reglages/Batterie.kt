package be.kauffmanhydro.ui.reglages

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import be.kauffmanhydro.ui.accueil.batterieOptimisee
import be.kauffmanhydro.ui.commun.CarteSection
import be.kauffmanhydro.ui.theme.CouleursHydro

/** Explications Doze / économie d'énergie et accès aux réglages utiles. */
@SuppressLint("BatteryLife")
@Composable
fun RouteBatterie() {
    val context = LocalContext.current
    var rafraichir by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) { rafraichir++; onPauseOrDispose { } }
    val optimisee = remember(rafraichir) { batterieOptimisee(context) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        CarteSection("Pourquoi ?") {
            Text(
                "La collecte toutes les 15 minutes est confiée au planificateur d'Android (WorkManager). " +
                    "Quand le téléphone est immobile, écran éteint (mode « Doze »), Android regroupe les tâches dans des fenêtres de maintenance espacées : " +
                    "la nuit, une collecte peut être retardée d'une heure ou plus. Aucune donnée n'est perdue : l'application rattrape les valeurs manquées " +
                    "et signale le retard (« Collecte retardée ») dans les anomalies.",
            )
        }
        CarteSection("1. Optimisation de batterie Android", couleur = if (optimisee) CouleursHydro.alerte.copy(alpha = 0.12f) else CouleursHydro.disponible.copy(alpha = 0.12f)) {
            Text(if (optimisee) "État : l'application est optimisée (collectes plus souvent retardées)." else "État : l'application n'est pas optimisée. ✓")
            if (optimisee) Button(onClick = {
                runCatching {
                    context.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${context.packageName}")))
                }.onFailure { context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
            }) { Text("Ne pas optimiser cette application") }
            OutlinedButton(onClick = {
                context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")))
            }) { Text("Ouvrir les informations de l'application") }
        }
        CarteSection("2. Réglages propres au fabricant") {
            Text("Certains fabricants ajoutent leurs propres restrictions. Intitulés indicatifs : ils varient selon la version du système.", style = MaterialTheme.typography.bodySmall)
            Text("• Google Pixel : Paramètres › Applications › Hydro Kauffman › Utilisation de la batterie par l'appli › Autoriser l'utilisation en arrière-plan › « Sans restriction ».")
            Text("• Motorola, Nokia, Sony (Android d'origine) : Informations sur l'application › Batterie › « Sans restriction ».")
            Text("• Samsung (One UI) : Paramètres › Batterie (ou Batterie et maintenance de l'appareil › Batterie) › Limites d'utilisation en arrière-plan : ajouter Hydro Kauffman aux « Applications jamais en veille » ; Informations sur l'application › Batterie › « Non restreinte ».")
            Text("• Xiaomi, Redmi, POCO (MIUI / HyperOS) : Informations sur l'application › activer « Démarrage automatique » ; Économiseur de batterie › « Aucune restriction ».")
            Text("• Huawei, Honor : Paramètres › Batterie › Lancement d'applications › Hydro Kauffman : gestion manuelle, tout autoriser (lancement automatique, secondaire, en arrière-plan).")
            Text("• OPPO, Realme, OnePlus (ColorOS / OxygenOS) : Informations sur l'application › Utilisation de la batterie › autoriser l'activité en arrière-plan (et le démarrage automatique).")
            Text("Détails par modèle : dontkillmyapp.com (site communautaire, non officiel).", style = MaterialTheme.typography.bodySmall)
        }
        CarteSection("3. Bon à savoir") {
            Text("• Le mode « Économie d'énergie » du téléphone peut suspendre la collecte tant qu'il est actif.")
            Text("• Un téléphone redémarré reprend la collecte automatiquement (aucune action nécessaire).")
            Text("• La dernière collecte réussie est affichée sur l'écran d'accueil ; « Collecter maintenant » force une mise à jour.")
        }
    }
}
