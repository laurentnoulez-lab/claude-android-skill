package be.noulez.body

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import be.noulez.body.domain.model.AppSettings
import be.noulez.body.ui.MainViewModel
import be.noulez.body.ui.navigation.NoulezApp
import be.noulez.body.ui.theme.NoulezTheme
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        val splash = installSplashScreen()
        super.onCreate(savedInstanceState)
        // L'écran de démarrage reste affiché jusqu'au chargement des réglages (évite un flash de thème).
        splash.setKeepOnScreenCondition { viewModel.settings.value == null }
        enableEdgeToEdge()
        setContent {
            val settings by viewModel.settings.collectAsStateWithLifecycle()
            val s = settings ?: AppSettings()
            NoulezTheme(themeMode = s.themeMode, dynamicColor = s.dynamicColor) {
                NoulezApp()
            }
        }
    }
}
