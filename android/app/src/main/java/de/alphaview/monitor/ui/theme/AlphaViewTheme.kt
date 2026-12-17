package de.alphaview.monitor.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import de.alphaview.monitor.model.AlphaViewThemeMode

/** Exklusives Signalrot (#D93025) NUR für aktive Videoaufnahme (REC-Button + 00:00:00-Timer). */
val SignalRecRed = Color(0xFFD93025)

/** Dunkleres feines Salbeigrün als ruhiger, sonnenlichttauglicher Hauptakzent */
private val PureWhiteScheme = lightColorScheme(
    primary = Color(0xFF3F5A4A),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE9F0EC),
    onPrimaryContainer = Color(0xFF23382C),
    background = Color(0xFFFFFFFF),
    onBackground = Color(0xFF141916),
    surface = Color(0xFFF4F6F4),
    onSurface = Color(0xFF141916),
    surfaceVariant = Color(0xFFE8EDE9),
    onSurfaceVariant = Color(0xFF525D56),
    outline = Color(0xFFD5DED8),
)

private val GoogleTonalScheme = lightColorScheme(
    primary = Color(0xFF365041),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDCE7E0),
    onPrimaryContainer = Color(0xFF1E3227),
    background = Color(0xFFF4F7F5),
    onBackground = Color(0xFF171E1A),
    surface = Color(0xFFE9EFEA),
    onSurface = Color(0xFF171E1A),
    surfaceVariant = Color(0xFFDDE6E0),
    onSurfaceVariant = Color(0xFF4B5850),
    outline = Color(0xFFC8D4CC),
)

private val DaylightContrastScheme = lightColorScheme(
    primary = Color(0xFF274032),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDDEAE2),
    onPrimaryContainer = Color(0xFF112219),
    background = Color(0xFFFFFFFF),
    onBackground = Color(0xFF000000),
    surface = Color(0xFFEFF2F0),
    onSurface = Color(0xFF000000),
    surfaceVariant = Color(0xFFDFE5E1),
    onSurfaceVariant = Color(0xFF242E28),
    outline = Color(0xFF1A211D),
)

private val CinemaNeutralScheme = lightColorScheme(
    primary = Color(0xFF3D5246),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD0DBD4),
    onPrimaryContainer = Color(0xFF161A17),
    background = Color(0xFFE7E9E8),
    onBackground = Color(0xFF161A17),
    surface = Color(0xFFDADCD9),
    onSurface = Color(0xFF161A17),
    surfaceVariant = Color(0xFFCBCFCC),
    onSurfaceVariant = Color(0xFF4A524D),
    outline = Color(0xFFB5BCB7),
)

val RalewayFontFamily = FontFamily.SansSerif // Lege raleway_regular/medium/semibold/bold.ttf in res/font ab

val AlphaViewTypography = Typography(
    titleMedium = TextStyle(fontFamily = RalewayFontFamily, fontWeight = FontWeight.Bold, fontSize = 16.sp, fontFeatureSettings = "lnum"),
    bodyMedium = TextStyle(fontFamily = RalewayFontFamily, fontWeight = FontWeight.Medium, fontSize = 14.sp, fontFeatureSettings = "lnum"),
    bodySmall = TextStyle(fontFamily = RalewayFontFamily, fontWeight = FontWeight.Normal, fontSize = 12.sp, fontFeatureSettings = "lnum"),
    labelLarge = TextStyle(fontFamily = RalewayFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, fontFeatureSettings = "lnum"),
    labelMedium = TextStyle(fontFamily = RalewayFontFamily, fontWeight = FontWeight.Medium, fontSize = 11.sp, fontFeatureSettings = "lnum"),
)

val TelemetryTextStyle = TextStyle(
    fontFamily = RalewayFontFamily,
    fontWeight = FontWeight.SemiBold,
    fontSize = 13.sp,
    fontFeatureSettings = "lnum, tnum",
)

@Composable
fun AlphaViewTheme(
    themeMode: AlphaViewThemeMode,
    content: @Composable () -> Unit,
) {
    val scheme = when (themeMode) {
        AlphaViewThemeMode.PURE_WHITE -> PureWhiteScheme
        AlphaViewThemeMode.GOOGLE_TONAL -> GoogleTonalScheme
        AlphaViewThemeMode.DAYLIGHT_CONTRAST -> DaylightContrastScheme
        AlphaViewThemeMode.CINEMA_NEUTRAL -> CinemaNeutralScheme
    }
    MaterialTheme(
        colorScheme = scheme,
        typography = AlphaViewTypography,
        content = content,
    )
}
