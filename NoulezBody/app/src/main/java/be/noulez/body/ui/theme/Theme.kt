package be.noulez.body.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import be.noulez.body.domain.model.ThemeMode

// Palette de marque : orange énergique, neutres chauds. Contrastes vérifiés WCAG AA
// (texte blanc sur primaire clair ≈ 5,3:1 ; texte sombre sur primaire sombre ≈ 8:1).
private val LightColors = lightColorScheme(
    primary = Color(0xFFB8400B),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFDBCC),
    onPrimaryContainer = Color(0xFF3A0B00),
    secondary = Color(0xFF6E5A50),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFF7DDD2),
    onSecondaryContainer = Color(0xFF271810),
    tertiary = Color(0xFF1E5FA8),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFD5E3FF),
    onTertiaryContainer = Color(0xFF001B3C),
    error = Color(0xFFBA1A1A),
    onError = Color.White,
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
    background = Color(0xFFFCF8F5),
    onBackground = Color(0xFF1F1A17),
    surface = Color(0xFFFCF8F5),
    onSurface = Color(0xFF1F1A17),
    surfaceVariant = Color(0xFFF2E4DD),
    onSurfaceVariant = Color(0xFF53443D),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF8F1ED),
    surfaceContainer = Color(0xFFF3ECE8),
    surfaceContainerHigh = Color(0xFFEDE6E2),
    surfaceContainerHighest = Color(0xFFE7E0DC),
    outline = Color(0xFF85736B),
    outlineVariant = Color(0xFFD8C2B9),
    inverseSurface = Color(0xFF352F2B),
    inverseOnSurface = Color(0xFFFBEEE9),
    inversePrimary = Color(0xFFFFB59A),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFFFB59A),
    onPrimary = Color(0xFF5B1A00),
    primaryContainer = Color(0xFF8A2E06),
    onPrimaryContainer = Color(0xFFFFDBCC),
    secondary = Color(0xFFE7BEAE),
    onSecondary = Color(0xFF442B21),
    secondaryContainer = Color(0xFF5D4036),
    onSecondaryContainer = Color(0xFFFFDBCF),
    tertiary = Color(0xFFA7C8FF),
    onTertiary = Color(0xFF003061),
    tertiaryContainer = Color(0xFF004788),
    onTertiaryContainer = Color(0xFFD5E3FF),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    background = Color(0xFF171310),
    onBackground = Color(0xFFECE0DB),
    surface = Color(0xFF171310),
    onSurface = Color(0xFFECE0DB),
    surfaceVariant = Color(0xFF53443D),
    onSurfaceVariant = Color(0xFFD8C2B9),
    surfaceContainerLowest = Color(0xFF110D0B),
    surfaceContainerLow = Color(0xFF201A17),
    surfaceContainer = Color(0xFF241E1B),
    surfaceContainerHigh = Color(0xFF2F2925),
    surfaceContainerHighest = Color(0xFF3A3330),
    outline = Color(0xFFA08D85),
    outlineVariant = Color(0xFF53443D),
    inverseSurface = Color(0xFFECE0DB),
    inverseOnSurface = Color(0xFF352F2B),
    inversePrimary = Color(0xFFB8400B),
)

/** Couleurs sémantiques complémentaires (écarts de poids, réussite). */
@Immutable
data class ExtraColors(
    val success: Color,
    val onSuccessContainer: Color,
    val successContainer: Color,
    val increase: Color,
    val decrease: Color,
)

private val LightExtra = ExtraColors(
    success = Color(0xFF1B6E3A), successContainer = Color(0xFFC8F0D2), onSuccessContainer = Color(0xFF002110),
    increase = Color(0xFFB8400B), decrease = Color(0xFF1E5FA8),
)
private val DarkExtra = ExtraColors(
    success = Color(0xFF8DD9A4), successContainer = Color(0xFF0F5229), onSuccessContainer = Color(0xFFC8F0D2),
    increase = Color(0xFFFFB59A), decrease = Color(0xFFA7C8FF),
)

val LocalExtraColors = staticCompositionLocalOf { LightExtra }

private val AppTypography = Typography().let { t ->
    t.copy(
        displayLarge = t.displayLarge.copy(fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum"),
        displayMedium = t.displayMedium.copy(fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum"),
        displaySmall = t.displaySmall.copy(fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum"),
        headlineLarge = t.headlineLarge.copy(fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"),
        headlineMedium = t.headlineMedium.copy(fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"),
        headlineSmall = t.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
        titleLarge = t.titleLarge.copy(fontWeight = FontWeight.SemiBold),
        titleMedium = t.titleMedium.copy(fontWeight = FontWeight.SemiBold),
    )
}

/** Style des grands chiffres (poids, reps, minuteur). */
val BigNumberStyle = TextStyle(fontSize = 34.sp, fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum")
val TimerStyle = TextStyle(fontSize = 64.sp, fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum")

@Composable
fun NoulezTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit,
) {
    val dark = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val context = LocalContext.current
    val colors: ColorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> DarkColors
        else -> LightColors
    }
    androidx.compose.runtime.CompositionLocalProvider(LocalExtraColors provides if (dark) DarkExtra else LightExtra) {
        MaterialTheme(colorScheme = colors, typography = AppTypography, content = content)
    }
}
