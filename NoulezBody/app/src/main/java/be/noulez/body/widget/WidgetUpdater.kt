package be.noulez.body.widget

import android.content.Context
import androidx.glance.appwidget.updateAll
import be.noulez.body.di.ApplicationScope
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Met à jour les widgets dès que leurs données changent (séance terminée, entraînement modifié,
 * pesée…). Démarré une fois par processus, au lancement de l'application. Les widgets se
 * rafraîchissent aussi d'eux-mêmes toutes les heures (changement de jour, de mois).
 */
@Singleton
class WidgetUpdater @Inject constructor(
    @param:ApplicationContext private val context: Context,
    @param:ApplicationScope private val scope: CoroutineScope,
    private val loader: WidgetDataLoader,
) {
    private val started = AtomicBoolean(false)

    @OptIn(FlowPreview::class)
    fun start() {
        if (!started.compareAndSet(false, true)) return
        scope.launch {
            loader.trainingFlow().safeForWidget().debounce(DEBOUNCE_MS).collect { runCatching { TrainingWidget().updateAll(context) } }
        }
        scope.launch {
            loader.statsFlow().safeForWidget().debounce(DEBOUNCE_MS).collect { runCatching { StatsWidget().updateAll(context) } }
        }
    }

    private companion object {
        const val DEBOUNCE_MS = 500L
    }
}
