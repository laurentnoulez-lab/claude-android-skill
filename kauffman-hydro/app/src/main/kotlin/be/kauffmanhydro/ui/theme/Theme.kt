package be.kauffmanhydro.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import be.kauffmanhydro.core.Tendance

@Composable
fun ThemeHydro(content: @Composable () -> Unit) {
    val sombre = isSystemInDarkTheme()
    val ctx = LocalContext.current
    val schema = when {
        Build.VERSION.SDK_INT >= 31 -> if (sombre) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        sombre -> darkColorScheme(primary = Color(0xFF8CC8F0), secondary = Color(0xFFAED6F1), tertiary = Color(0xFF82E0AA))
        else -> lightColorScheme(primary = Color(0xFF1A5276), secondary = Color(0xFF2471A3), tertiary = Color(0xFF1E8449))
    }
    MaterialTheme(colorScheme = schema, content = content)
}

/** Couleurs métier, identiques dans l'application, le widget et l'export Excel. */
object CouleursHydro {
    val montee = Color(0xFFC0392B)
    val descente = Color(0xFF2471A3)
    val stable = Color(0xFF7F8C8D)
    val disponible = Color(0xFF1E8449)
    val aMesurer = Color(0xFFD35400)
    val alerte = Color(0xFFB7950B)

    fun tendance(t: Tendance): Color = when (t) {
        Tendance.MONTEE -> montee
        Tendance.DESCENTE -> descente
        else -> stable
    }
}
