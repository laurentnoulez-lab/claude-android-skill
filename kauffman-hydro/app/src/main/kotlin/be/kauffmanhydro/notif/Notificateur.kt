package be.kauffmanhydro.notif

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import be.kauffmanhydro.MainActivity
import be.kauffmanhydro.R
import be.kauffmanhydro.core.Longueurs
import be.kauffmanhydro.core.Temps
import be.kauffmanhydro.data.Situation

class Notificateur(private val context: Context) {

    fun creerCanaux() {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CANAL_MESURE, "Aller mesurer", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Le niveau de la station n'a encore aucune mesure de terrain correspondante."
            },
        )
    }

    fun autorisees(): Boolean {
        val permission = Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        return permission && NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    @SuppressLint("MissingPermission")
    fun aMesurer(s: Situation, rare: Boolean) {
        if (!autorisees()) return
        val n = s.niveau ?: return
        val cote = n.coteMm ?: return
        val station = s.principale?.let { "${it.code} ${it.nom}" } ?: s.reglages.stationPrincipale
        val tendance = s.tendance?.tendance?.let { " ${it.symbole} ${it.libelle.lowercase()}" } ?: ""
        val texte = "$station : ${Longueurs.texte(cote, 2)} m à ${Temps.heure(n.t)}$tendance.\n" +
            "Aucune mesure à ce niveau : allez mesurer." +
            if (rare) "\nNiveau rare (hautes eaux) : moins de ${s.reglages.seuilRarePct.toString().replace('.', ',')} % du temps." else ""
        val ouvrir = PendingIntent.getActivity(
            context, 10,
            Intent(context, MainActivity::class.java).setAction(MainActivity.ACTION_NOUVELLE_MESURE).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(context, CANAL_MESURE)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(if (rare) "Hautes eaux : allez mesurer" else "Allez mesurer")
            .setContentText("${Longueurs.texte(cote, 2)} m – aucune mesure à ce niveau")
            .setStyle(NotificationCompat.BigTextStyle().bigText(texte))
            .setContentIntent(ouvrir)
            .addAction(0, "Nouvelle mesure", ouvrir)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .build()
        NotificationManagerCompat.from(context).notify(ID_MESURE, notification)
    }

    companion object {
        const val CANAL_MESURE = "a_mesurer"
        const val ID_MESURE = 1
    }
}
