package sillon.ui

import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/** Vrai quand la place permet une barre latérale et des colonnes. */
internal val LocalLarge = staticCompositionLocalOf { false }

/** [tertiary] : ce qui demande un coup d'œil sans être un échec, comme un morceau à compléter. */
private val CLAIR = lightColorScheme(
    primary = Color(0xFF4F5BD5), onPrimary = Color.White, primaryContainer = Color(0xFFE0E2FF), onPrimaryContainer = Color(0xFF1B2475),
    secondary = Color(0xFF565A7D), onSecondary = Color.White, secondaryContainer = Color(0xFFDDE0FA), onSecondaryContainer = Color(0xFF2B359C),
    tertiary = Color(0xFF8A5200), onTertiary = Color.White, tertiaryContainer = Color(0xFFFFE0B8), onTertiaryContainer = Color(0xFF5C3600),
    error = Color(0xFFBA1A1A), onError = Color.White, errorContainer = Color(0xFFFFE1DD), onErrorContainer = Color(0xFF7D1210),
    background = Color.White, onBackground = Color(0xFF1B1B1F), surface = Color.White, onSurface = Color(0xFF1B1B1F),
    surfaceVariant = Color(0xFFE4E5F2), onSurfaceVariant = Color(0xFF5B5D6B), outline = Color(0xFF777A92), outlineVariant = Color(0xFFDADBE8),
    surfaceTint = Color(0xFF4F5BD5), inverseSurface = Color(0xFF2F3040), inverseOnSurface = Color(0xFFF2F1FA), inversePrimary = Color(0xFFBDC2FF),
    surfaceBright = Color.White, surfaceDim = Color(0xFFDCDCE8), surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFF7F7FC),
    surfaceContainer = Color(0xFFF3F3FA), surfaceContainerHigh = Color(0xFFECEEFB), surfaceContainerHighest = Color(0xFFE3E5F5),
)

private val SOMBRE = darkColorScheme(
    primary = Color(0xFFBDC2FF), onPrimary = Color(0xFF1D2780), primaryContainer = Color(0xFF363F9E), onPrimaryContainer = Color(0xFFE0E2FF),
    secondary = Color(0xFFC1C5EA), onSecondary = Color(0xFF2B2F4D), secondaryContainer = Color(0xFF383E70), onSecondaryContainer = Color(0xFFDDE0FA),
    tertiary = Color(0xFFFFBA66), onTertiary = Color(0xFF492900), tertiaryContainer = Color(0xFF5A3A0C), onTertiaryContainer = Color(0xFFFFE0B8),
    error = Color(0xFFFFB4AB), onError = Color(0xFF690005), errorContainer = Color(0xFF5E1A18), onErrorContainer = Color(0xFFFFDAD6),
    background = Color(0xFF13131A), onBackground = Color(0xFFE5E4EC), surface = Color(0xFF13131A), onSurface = Color(0xFFE5E4EC),
    surfaceVariant = Color(0xFF454656), onSurfaceVariant = Color(0xFFB9BACB), outline = Color(0xFF8E90A6), outlineVariant = Color(0xFF383A49),
    surfaceTint = Color(0xFFBDC2FF), inverseSurface = Color(0xFFE5E4EC), inverseOnSurface = Color(0xFF2F3040), inversePrimary = Color(0xFF4F5BD5),
    surfaceBright = Color(0xFF393A48), surfaceDim = Color(0xFF13131A), surfaceContainerLowest = Color(0xFF0E0E14), surfaceContainerLow = Color(0xFF191A22),
    surfaceContainer = Color(0xFF1D1E28), surfaceContainerHigh = Color(0xFF252733), surfaceContainerHighest = Color(0xFF30323F),
)

private fun typographie(police: FontFamily): Typography {
    val t = Typography()
    fun TextStyle.en(graisse: FontWeight = fontWeight ?: FontWeight.Normal) = copy(fontFamily = police, fontWeight = graisse, letterSpacing = 0.sp)
    return Typography(
        t.displayLarge.en(), t.displayMedium.en(), t.displaySmall.en(),
        t.headlineLarge.en(FontWeight.Bold), t.headlineMedium.en(FontWeight.Bold), t.headlineSmall.en(FontWeight.Medium),
        t.titleLarge.en(FontWeight.Bold), t.titleMedium.en(FontWeight.Medium), t.titleSmall.en(FontWeight.Medium),
        t.bodyLarge.en(), t.bodyMedium.en(), t.bodySmall.en(), t.labelLarge.en(), t.labelMedium.en(), t.labelSmall.en(),
    )
}

@Composable
internal fun Theme(police: FontFamily, sombre: Boolean, contenu: @Composable () -> Unit) =
    MaterialTheme(if (sombre) SOMBRE else CLAIR, typography = typographie(police), content = contenu)
