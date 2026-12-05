package be.kauffmanhydro.travail

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import be.kauffmanhydro.HydroApp
import be.kauffmanhydro.core.Temps
import be.kauffmanhydro.data.TypeCollecte
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.concurrent.TimeUnit

class CollecteWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val c = (applicationContext as HydroApp).conteneur
        val type = inputData.getString(CLE_TYPE)?.let { runCatching { TypeCollecte.valueOf(it) }.getOrNull() } ?: TypeCollecte.PERIODIQUE
        val (maxBlocs, budget) = when (type) {
            TypeCollecte.RATTRAPAGE -> 40 to 7 * Temps.MINUTE
            TypeCollecte.PERIODIQUE -> 4 to 2 * Temps.MINUTE
            else -> 8 to 3 * Temps.MINUTE
        }
        val bilan = c.service.executer(type, maxBlocs, budget)
        if (bilan.rattrapageRestant) Planification.rattrapage(applicationContext, enchainer = type == TypeCollecte.RATTRAPAGE)
        return when {
            bilan.succes -> Result.success(workDataOf(CLE_MESSAGE to bilan.message))
            // Collecte périodique : nouvel essai à la période suivante (l'échec est consigné).
            type == TypeCollecte.PERIODIQUE -> Result.success(workDataOf(CLE_MESSAGE to bilan.message))
            runAttemptCount < 3 -> Result.retry()
            else -> Result.failure(workDataOf(CLE_MESSAGE to bilan.message))
        }
    }

    companion object {
        const val CLE_TYPE = "type"
        const val CLE_MESSAGE = "message"
    }
}

object Planification {
    private const val PERIODIQUE = "collecte-periodique"
    private const val RATTRAPAGE = "rattrapage-historique"
    private const val TAG = "collecte"

    private val contraintes = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    /** Collecte périodique (minimum Android : 15 min). [remplacer] : appliquer une nouvelle période. */
    fun planifier(context: Context, periodeMin: Int, remplacer: Boolean) {
        val req = PeriodicWorkRequestBuilder<CollecteWorker>(periodeMin.coerceAtLeast(15).toLong(), TimeUnit.MINUTES)
            .setConstraints(contraintes)
            .setInputData(workDataOf(CollecteWorker.CLE_TYPE to TypeCollecte.PERIODIQUE.name))
            .addTag(TAG)
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            PERIODIQUE, if (remplacer) ExistingPeriodicWorkPolicy.UPDATE else ExistingPeriodicWorkPolicy.KEEP, req,
        )
    }

    /** Rattrapage d'historique par lots successifs, enchaînés jusqu'à la fin. */
    fun rattrapage(context: Context, enchainer: Boolean) {
        val req = OneTimeWorkRequestBuilder<CollecteWorker>()
            .setConstraints(contraintes)
            .setInputData(workDataOf(CollecteWorker.CLE_TYPE to TypeCollecte.RATTRAPAGE.name))
            .setInitialDelay(if (enchainer) 5L else 0L, TimeUnit.SECONDS)
            .addTag(TAG)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            RATTRAPAGE, if (enchainer) ExistingWorkPolicy.APPEND_OR_REPLACE else ExistingWorkPolicy.KEEP, req,
        )
    }

    fun enCours(context: Context): Flow<Boolean> =
        WorkManager.getInstance(context).getWorkInfosByTagFlow(TAG).map { l -> l.any { it.state == WorkInfo.State.RUNNING } }
}
