package be.kauffmanhydro

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.mutableStateOf
import be.kauffmanhydro.ui.AppHydro
import be.kauffmanhydro.ui.Routes
import be.kauffmanhydro.ui.theme.ThemeHydro

class MainActivity : ComponentActivity() {
    private val destination = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) destination.value = destinationDe(intent)
        setContent {
            ThemeHydro {
                AppHydro(destination.value, onDestinationTraitee = { destination.value = null })
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        destination.value = destinationDe(intent)
    }

    private fun destinationDe(intent: Intent?): String? = when (intent?.action) {
        ACTION_NOUVELLE_MESURE -> Routes.NOUVELLE
        ACTION_GRAPHIQUE -> Routes.GRAPHIQUE
        else -> null
    }

    companion object {
        const val ACTION_NOUVELLE_MESURE = "be.kauffmanhydro.NOUVELLE_MESURE"
        const val ACTION_GRAPHIQUE = "be.kauffmanhydro.GRAPHIQUE"
    }
}
