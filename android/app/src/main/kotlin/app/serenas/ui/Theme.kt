package app.serenas.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import app.serenas.core.Kind

/*
 * Visual language: warm white cards on a cream background (dark: warm grey cards on warm black),
 * a small grey label on top of every card, one big number per card, soft category colors.
 * Neutrals come from the app icon (D63). Green, "green is life" (D64), is a dark warm moss (D88) and only an accent:
 * the selected day and the lived-time marks; other days are sand (D65).
 * No red anywhere (D23): nothing on the main screen should read as a warning.
 */

private val Light = lightColorScheme(
    background = Color(0xFFF5EFE4),
    surface = Color(0xFFFFFCF7),
    surfaceVariant = Color(0xFFF5EFE4),
    onBackground = Color(0xFF2B2622),
    onSurface = Color(0xFF2B2622),
    // At least 4.5:1 on the background too: the weekday letters of the date strip sit there.
    onSurfaceVariant = Color(0xFF716458),
    outline = Color(0xFFE2D8C8),
    outlineVariant = Color(0xFFECE4D6),
    primary = Color(0xFF445F25),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE1ECD8),
    onPrimaryContainer = Color(0xFF1E2B0F),
    // Warnings (a missing permission) in the terracotta of the icon's shadow, not Material's cold red.
    error = Color(0xFFA84B35),
    // Material's defaults for these are lavender greys (switch track, menus): keep them warm.
    surfaceContainerLowest = Color(0xFFFFFCF7),
    surfaceContainerLow = Color(0xFFFBF6EE),
    surfaceContainer = Color(0xFFF8F2E8),
    surfaceContainerHigh = Color(0xFFF3ECE0),
    surfaceContainerHighest = Color(0xFFEAE1D2),
)

private val Dark = darkColorScheme(
    background = Color(0xFF12100D),
    surface = Color(0xFF1F1B17),
    surfaceVariant = Color(0xFF2B2621),
    onBackground = Color(0xFFF3ECDF),
    onSurface = Color(0xFFF3ECDF),
    onSurfaceVariant = Color(0xFFA89B8D),
    outline = Color(0xFF3D362F),
    outlineVariant = Color(0xFF2F2924),
    primary = Color(0xFFA0BC7E),
    onPrimary = Color(0xFF1A230D),
    primaryContainer = Color(0xFF293121),
    onPrimaryContainer = Color(0xFFDAE7CB),
    error = Color(0xFFE08A6F),
    surfaceContainerLowest = Color(0xFF0F0D0A),
    surfaceContainerLow = Color(0xFF1A1713),
    surfaceContainer = Color(0xFF1F1B17),
    surfaceContainerHigh = Color(0xFF2A2520),
    surfaceContainerHighest = Color(0xFF38322B),
)

/** Three text roles for durations, used everywhere: hero, value, caption. */
private val AppTypography = Typography().let { t ->
    t.copy(
        displaySmall = t.displaySmall.copy(fontWeight = FontWeight.Bold, fontSize = 40.sp, lineHeight = 46.sp),
        titleLarge = t.titleLarge.copy(fontWeight = FontWeight.Bold, fontSize = 26.sp, lineHeight = 32.sp),
        titleMedium = t.titleMedium.copy(fontWeight = FontWeight.SemiBold),
        labelLarge = t.labelLarge.copy(fontWeight = FontWeight.Medium, fontSize = 15.sp),
    )
}

/** Card label above the content (small grey text). */
val CardLabel: TextStyle @Composable get() = MaterialTheme.typography.labelLarge.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) Dark else Light,
        typography = AppTypography,
        content = content,
    )
}

/** Bars of days other than the selected one: sand from the icon, so that green stays an accent. */
val OtherDayBar: Color
    @Composable @ReadOnlyComposable get() = if (isSystemInDarkTheme()) Color(0xFF3A342E) else Color(0xFFE3D9C9)

/** One soft color per category, shared by legends, charts and the day strip. */
@Composable
@ReadOnlyComposable
fun kindColor(kind: Kind): Color = when (kind) {
    Kind.JUST_LIVED, Kind.DEVICE_OFF -> if (isSystemInDarkTheme()) Color(0xFF8FAE69) else Color(0xFF53712F)
    Kind.CALL -> Color(0xFFE8A33D)
    Kind.WORKOUT -> Color(0xFFE0703F)
    Kind.AUDIO -> Color(0xFF9C6B8E)
    Kind.SLEEP -> Color(0xFF7F88B0)
    // Phone time and gaps stay the quietest marks in both themes (D73): on the dark card a light
    // beige would be the brightest thing on the chart.
    Kind.PHONE -> if (isSystemInDarkTheme()) Color(0xFF4A433C) else Color(0xFFD3CABD)
    Kind.UNKNOWN -> if (isSystemInDarkTheme()) Color(0xFF332D27) else Color(0xFFECE5DA)
}

/**
 * Sleep in charts and markers: the full lavender, clearly darker than phone time (3.4:1 on the
 * card against 1.6:1 for phone) so the two differ by lightness, not only by hue (D73).
 */
@Composable
@ReadOnlyComposable
fun sleepColor(): Color = kindColor(Kind.SLEEP)
