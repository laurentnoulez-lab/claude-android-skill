package be.kauffmanhydro

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.Text

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { Text("Hydro Kauffman") }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
    }

    companion object {
        const val ACTION_NOUVELLE_MESURE = "be.kauffmanhydro.NOUVELLE_MESURE"
        const val ACTION_GRAPHIQUE = "be.kauffmanhydro.GRAPHIQUE"
    }
}
