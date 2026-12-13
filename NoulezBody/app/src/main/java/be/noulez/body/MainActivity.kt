package be.noulez.body

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.core.content.IntentCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import be.noulez.body.data.share.IncomingShare
import be.noulez.body.domain.model.AppSettings
import be.noulez.body.ui.MainViewModel
import be.noulez.body.ui.navigation.NoulezApp
import be.noulez.body.ui.theme.NoulezTheme
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()

    @Inject lateinit var incomingShare: IncomingShare

    /** Séance à rouvrir (appui sur la notification du minuteur). */
    private val openWorkout = mutableStateOf<Long?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        val splash = installSplashScreen()
        super.onCreate(savedInstanceState)
        // L'écran de démarrage reste affiché jusqu'au chargement des réglages (évite un flash de thème).
        splash.setKeepOnScreenCondition { viewModel.settings.value == null }
        enableEdgeToEdge()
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
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncoming(intent)
    }

    /** Fichier d'entraînement ouvert ou partagé depuis une autre application. */
    private fun handleIncoming(intent: Intent?) {
        if (intent?.action == ACTION_OPEN_WORKOUT) {
            intent.getLongExtra(EXTRA_WORKOUT_ID, -1L).takeIf { it > 0 }?.let { openWorkout.value = it }
            return
        }
        val uri = when (intent?.action) {
            Intent.ACTION_VIEW -> intent.data
            Intent.ACTION_SEND -> IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
            else -> null
        } ?: return
        incomingShare.offer(uri)
    }

    companion object {
        const val ACTION_OPEN_WORKOUT = "be.noulez.body.OPEN_WORKOUT"
        const val EXTRA_WORKOUT_ID = "workout_id"
    }
}
