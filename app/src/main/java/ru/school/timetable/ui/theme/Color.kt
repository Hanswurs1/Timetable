package ru.school.timetable.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import ru.school.timetable.data.prefs.AccentChoice

private data class AccentPalette(
    val lightPrimary: Color,
    val lightOnPrimary: Color,
    val lightContainer: Color,
    val lightOnContainer: Color,
    val darkPrimary: Color,
    val darkOnPrimary: Color,
    val darkContainer: Color,
    val darkOnContainer: Color,
)

private val accents: Map<AccentChoice, AccentPalette> = mapOf(
    AccentChoice.BLUE to AccentPalette(
        lightPrimary = Color(0xFF2E5BFF),
        lightOnPrimary = Color.White,
        lightContainer = Color(0xFFDDE5FF),
        lightOnContainer = Color(0xFF00164E),
        darkPrimary = Color(0xFFB8C4FF),
        darkOnPrimary = Color(0xFF002585),
        darkContainer = Color(0xFF1B3BB8),
        darkOnContainer = Color(0xFFDDE5FF),
    ),
    AccentChoice.TEAL to AccentPalette(
        lightPrimary = Color(0xFF00695C),
        lightOnPrimary = Color.White,
        lightContainer = Color(0xFFB2DFDB),
        lightOnContainer = Color(0xFF00251F),
        darkPrimary = Color(0xFF80CBC4),
        darkOnPrimary = Color(0xFF00382F),
        darkContainer = Color(0xFF005046),
        darkOnContainer = Color(0xFFB2DFDB),
    ),
    AccentChoice.PURPLE to AccentPalette(
        lightPrimary = Color(0xFF6750A4),
        lightOnPrimary = Color.White,
        lightContainer = Color(0xFFEADDFF),
        lightOnContainer = Color(0xFF21005D),
        darkPrimary = Color(0xFFD0BCFF),
        darkOnPrimary = Color(0xFF381E72),
        darkContainer = Color(0xFF4F378B),
        darkOnContainer = Color(0xFFEADDFF),
    ),
    AccentChoice.ORANGE to AccentPalette(
        lightPrimary = Color(0xFFB45309),
        lightOnPrimary = Color.White,
        lightContainer = Color(0xFFFFE0B2),
        lightOnContainer = Color(0xFF3A1D00),
        darkPrimary = Color(0xFFFFB86B),
        darkOnPrimary = Color(0xFF5B2E00),
        darkContainer = Color(0xFF8A4B00),
        darkOnContainer = Color(0xFFFFE0B2),
    ),
    AccentChoice.ROSE to AccentPalette(
        lightPrimary = Color(0xFFC2185B),
        lightOnPrimary = Color.White,
        lightContainer = Color(0xFFFFD9E2),
        lightOnContainer = Color(0xFF400014),
        darkPrimary = Color(0xFFFFB1C8),
        darkOnPrimary = Color(0xFF65002D),
        darkContainer = Color(0xFF8E0A40),
        darkOnContainer = Color(0xFFFFD9E2),
    ),
)

fun timetableColorScheme(
    accent: AccentChoice,
    darkTheme: Boolean,
    amoled: Boolean,
): ColorScheme {
    val palette = accents[accent] ?: accents.getValue(AccentChoice.BLUE)
    return if (darkTheme) {
        val base = darkColorScheme(
            primary = palette.darkPrimary,
            onPrimary = palette.darkOnPrimary,
            primaryContainer = palette.darkContainer,
            onPrimaryContainer = palette.darkOnContainer,
            inversePrimary = palette.lightPrimary,
        )
        if (amoled) {
            base.copy(
                background = Color.Black,
                onBackground = Color(0xFFE6E1E5),
                surface = Color.Black,
                onSurface = Color(0xFFE6E1E5),
                surfaceVariant = Color(0xFF141318),
                onSurfaceVariant = Color(0xFFCAC4D0),
                surfaceContainerLowest = Color.Black,
                surfaceContainerLow = Color(0xFF08080A),
                surfaceContainer = Color(0xFF0D0D10),
                surfaceContainerHigh = Color(0xFF141318),
                surfaceContainerHighest = Color(0xFF1B1B1F),
                outline = Color(0xFF4A454F),
            )
        } else {
            base
        }
    } else {
        lightColorScheme(
            primary = palette.lightPrimary,
            onPrimary = palette.lightOnPrimary,
            primaryContainer = palette.lightContainer,
            onPrimaryContainer = palette.lightOnContainer,
            inversePrimary = palette.darkPrimary,
        )
    }
}
