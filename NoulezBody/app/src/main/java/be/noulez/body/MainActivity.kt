package be.noulez.body

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.annotation.VisibleForTesting
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.core.content.IntentCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import be.noulez.body.data.share.IncomingShare
import be.noulez.body.domain.model.AppSettings
import be.noulez.body.domain.usecase.StartWorkoutResult
import be.noulez.body.domain.usecase.StartWorkoutUseCase
import be.noulez.body.ui.MainViewModel
import be.noulez.body.ui.navigation.NoulezApp
import be.noulez.body.ui.theme.NoulezTheme
import be.noulez.body.widget.WidgetIntents
import be.noulez.body.widget.WidgetUpdater
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.launch

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()

    @Inject lateinit var incomingShare: IncomingShare
    @Inject lateinit var startWorkout: StartWorkoutUseCase
    @Inject lateinit var widgetUpdater: WidgetUpdater

    /** Séance à rouvrir (appui sur la notification du minuteur). */
    private val openWorkout = mutableStateOf<Long?>(null)

    /** Onglet Statistiques à ouvrir (appui sur le widget Statistiques). */
    private val openStats = mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        val splash = installSplashScreen()
        super.onCreate(savedInstanceState)
        // L'écran de démarrage reste affiché jusqu'au chargement des réglages (évite un flash de thème).
        splash.setKeepOnScreenCondition { viewModel.settings.value == null }
        enableEdgeToEdge()
        widgetUpdater.start()
        // Une recréation (rotation…) ne doit pas relancer l'import d'un fichier déjà traité.
        if (savedInstanceState == null) handleIncoming(intent)
        setContent {
            val settings by viewModel.settings.collectAsStateWithLifecycle()
            val incoming by incomingShare.uri.collectAsStateWithLifecycle()
            val s = settings ?: AppSettings()
            NoulezTheme(themeMode = s.themeMode, dynamicColor = s.dynamicColor) {
                NoulezApp(
                    hasIncomingFile = incoming != null,
                    openWorkoutId = openWorkout.value,
                    onWorkoutOpened = { openWorkout.value = null },
                    openStats = openStats.value,
                    onStatsOpened = { openStats.value = false },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncoming(intent)
    }

    /**
     * Intention reçue : notification du minuteur, widgets (1.6.0), ou fichier d'entraînement ouvert
     * ou partagé depuis une autre application.
     */
    @VisibleForTesting
    internal fun handleIncoming(intent: Intent?) {
        when (intent?.action) {
            ACTION_OPEN_WORKOUT -> {
                intent.getLongExtra(EXTRA_WORKOUT_ID, -1L).takeIf { it > 0 }?.let { openWorkout.value = it }
                return
            }
            WidgetIntents.ACTION_START_SESSION -> {
                val sessionId = intent.getLongExtra(WidgetIntents.EXTRA_SESSION_ID, -1L)
                lifecycleScope.launch { onWidgetStart(startWorkout(sessionId)) }
                return
            }
            WidgetIntents.ACTION_START_FREE -> {
                lifecycleScope.launch { onWidgetStart(startWorkout.startFree(getString(R.string.free_workout_name))) }
                return
            }
            WidgetIntents.ACTION_OPEN_STATS -> {
                openStats.value = true
                return
            }
        }
        val uri = when (intent?.action) {
            Intent.ACTION_VIEW -> intent.data
            Intent.ACTION_SEND -> IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
            else -> null
        } ?: return
        incomingShare.offer(uri)
    }

    /** Séance démarrée depuis un widget : ouverte ; si une séance était déjà en cours, c'est elle. */
    private fun onWidgetStart(result: StartWorkoutResult) {
        when (result) {
            is StartWorkoutResult.Started -> openWorkout.value = result.workoutId
            is StartWorkoutResult.AlreadyInProgress -> {
                Toast.makeText(this, R.string.workout_already_running, Toast.LENGTH_LONG).show()
                openWorkout.value = result.workoutId
            }
            StartWorkoutResult.SessionEmpty -> Toast.makeText(this, R.string.session_empty, Toast.LENGTH_LONG).show()
            StartWorkoutResult.SessionNotFound -> Toast.makeText(this, R.string.widget_session_not_found, Toast.LENGTH_LONG).show()
        }
    }

    companion object {
        const val ACTION_OPEN_WORKOUT = "be.noulez.body.OPEN_WORKOUT"
        const val EXTRA_WORKOUT_ID = "workout_id"
    }
}
