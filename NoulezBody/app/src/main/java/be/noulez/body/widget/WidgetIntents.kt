package be.noulez.body.widget

import android.content.Context
import android.content.Intent
import androidx.core.net.toUri
import be.noulez.body.MainActivity

/**
 * Intentions envoyées par les widgets à l'application. Chaque intention porte une adresse propre
 * (`noulezbody://widget/…`) : Android distingue ainsi les actions des différentes séances.
 */
object WidgetIntents {
    const val ACTION_START_SESSION = "be.noulez.body.widget.START_SESSION"
    const val ACTION_START_FREE = "be.noulez.body.widget.START_FREE"
    const val ACTION_OPEN_STATS = "be.noulez.body.widget.OPEN_STATS"
    const val EXTRA_SESSION_ID = "session_id"

    private fun base(context: Context, action: String, path: String) =
        Intent(context, MainActivity::class.java)
            .setAction(action)
            .setData("noulezbody://widget/$path".toUri())
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)

    /** Démarre la séance de l'entraînement (ou reprend la séance déjà en cours). */
    fun startSession(context: Context, sessionId: Long): Intent =
        base(context, ACTION_START_SESSION, "session/$sessionId").putExtra(EXTRA_SESSION_ID, sessionId)

    /** Démarre une séance libre (ou reprend la séance déjà en cours). */
    fun startFree(context: Context): Intent = base(context, ACTION_START_FREE, "free")

    /** Reprend la séance en cours. */
    fun openWorkout(context: Context, workoutId: Long): Intent =
        base(context, MainActivity.ACTION_OPEN_WORKOUT, "workout/$workoutId").putExtra(MainActivity.EXTRA_WORKOUT_ID, workoutId)

    /** Ouvre l'onglet Statistiques. */
    fun openStats(context: Context): Intent = base(context, ACTION_OPEN_STATS, "stats")

    /** Ouvre l'application sur l'accueil. */
    fun openApp(context: Context): Intent =
        Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
}
