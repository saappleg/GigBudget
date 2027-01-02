package com.steven.nightlybudget.ui.theme

import android.content.Context
import android.content.res.Configuration
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.steven.nightlybudget.domain.ThemeMode

/**
 * Deep Space and Neon Lime, using Material 3 Expressive roles. Surfaces stay quiet while the lime
 * identifies the target, primary actions and progress. Dynamic wallpaper colors remain available
 * to explicit callers, while the app uses this stable palette so its screens, widget and shade agree.
 */
// Neon lime stays on the instrument panel and dark surfaces. The foreground role on
// light surfaces must be dark enough for text, icons, focus rings and controls.
internal val LightScheme = lightColorScheme(
    primary = Color(0xFF355B26),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFDDFBC8),
    onPrimaryContainer = Color(0xFF19320F),
    secondary = Color(0xFF506347),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFE0EAD6),
    onSecondaryContainer = Color(0xFF182112),
    tertiary = Color(0xFF006B64),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFC0F2E9),
    onTertiaryContainer = Color(0xFF00201D),
    background = Color(0xFFF5F7F1),
    onBackground = Color(0xFF11151A),
    surface = Color(0xFFF5F7F1),
    onSurface = Color(0xFF11151A),
    surfaceVariant = Color(0xFFE0E6DA),
    onSurfaceVariant = Color(0xFF41493E),
    surfaceTint = Color(0xFF3F6B2D),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF0F3EB),
    surfaceContainer = Color(0xFFEBEFE5),
    surfaceContainerHigh = Color(0xFFE5EADD),
    surfaceContainerHighest = Color(0xFFDDE4D4),
    outline = Color(0xFF70796A),
    outlineVariant = Color(0xFFCDD5C5),
    error = Color(0xFFBA1A1A),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
    inverseSurface = Color(0xFF292D25),
    inverseOnSurface = Color(0xFFF1F4EC),
    inversePrimary = Color(0xFF4B7739),
    primaryFixed = Color(0xFFDDFBC8),
    primaryFixedDim = Color(0xFFB9F29B),
    onPrimaryFixed = Color(0xFF19320F),
    onPrimaryFixedVariant = Color(0xFF355B26),
    secondaryFixed = Color(0xFFE0EAD6),
    secondaryFixedDim = Color(0xFFC4D2B8),
    onSecondaryFixed = Color(0xFF182112),
    onSecondaryFixedVariant = Color(0xFF394832),
    tertiaryFixed = Color(0xFFC0F2E9),
    tertiaryFixedDim = Color(0xFFA4D8D0),
    onTertiaryFixed = Color(0xFF00201D),
    onTertiaryFixedVariant = Color(0xFF164E49),
    surfaceBright = Color(0xFFFCFDF9),
    surfaceDim = Color(0xFFD9E0D2),
    scrim = Color(0xFF000000),
)

internal val DarkScheme = darkColorScheme(
    primary = Color(0xFFA1F373),
    onPrimary = Color(0xFF0A0A14),
    primaryContainer = Color(0xFF355B26),
    onPrimaryContainer = Color(0xFFDDFBC8),
    secondary = Color(0xFFB9C8AD),
    onSecondary = Color(0xFF24301E),
    secondaryContainer = Color(0xFF354430),
    onSecondaryContainer = Color(0xFFDCE9D2),
    tertiary = Color(0xFF88D9D0),
    onTertiary = Color(0xFF003732),
    tertiaryContainer = Color(0xFF15534D),
    onTertiaryContainer = Color(0xFFB8F2E9),
    background = Color(0xFF0A0A14),
    onBackground = Color(0xFFF0F2F4),
    surface = Color(0xFF0A0A14),
    onSurface = Color(0xFFF0F2F4),
    surfaceVariant = Color(0xFF343642),
    onSurfaceVariant = Color(0xFFC1C3CC),
    surfaceTint = Color(0xFFA1F373),
    surfaceContainerLowest = Color(0xFF07070F),
    surfaceContainerLow = Color(0xFF10111A),
    surfaceContainer = Color(0xFF151621),
    surfaceContainerHigh = Color(0xFF1E202C),
    surfaceContainerHighest = Color(0xFF282A37),
    outline = Color(0xFF898B96),
    outlineVariant = Color(0xFF373945),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    inverseSurface = Color(0xFFE8EBE4),
    inverseOnSurface = Color(0xFF20231D),
    inversePrimary = Color(0xFF4A7537),
    primaryFixed = Color(0xFFDDFBC8),
    primaryFixedDim = Color(0xFFB9F29B),
    onPrimaryFixed = Color(0xFF19320F),
    onPrimaryFixedVariant = Color(0xFF355B26),
    secondaryFixed = Color(0xFFE0EAD6),
    secondaryFixedDim = Color(0xFFC4D2B8),
    onSecondaryFixed = Color(0xFF182112),
    onSecondaryFixedVariant = Color(0xFF394832),
    tertiaryFixed = Color(0xFFC0F2E9),
    tertiaryFixedDim = Color(0xFFA4D8D0),
    onTertiaryFixed = Color(0xFF00201D),
    onTertiaryFixedVariant = Color(0xFF164E49),
    surfaceBright = Color(0xFF333542),
    surfaceDim = Color(0xFF0A0A14),
    scrim = Color(0xFF000000),
)

/**
 * One nested corner scale on the 4dp grid, sized for Expressive: a chip at 12, a panel at 28, the
 * hero at 36. Everything rounder than stock Material is the point.
 */
private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(28.dp),
    extraLarge = RoundedCornerShape(36.dp),
)

/**
 * The fixed colours of the "instrument panel" hero card. It deliberately does not follow wallpaper
 * colours: the nightly target is the one number the app is about, so it always reads as an
 * illuminated dial on ink.
 */
data class HeroColors(
    val container: Color,
    val content: Color,
    val muted: Color,
    val accent: Color,
    /** A cooler second light, so the ink carries two hues instead of one wash. */
    val accentAlt: Color,
    /** The pale end of the accent's own gradient, for the dial and the coverage track. */
    val accentSoft: Color,
)

private val LightHero = HeroColors(
    container = Color(0xFF0A0A14),
    content = Color(0xFFF4F5F6),
    muted = Color(0xFFB4B8C3),
    accent = Color(0xFFA1F373),
    accentAlt = Color(0xFF63D9CD),
    accentSoft = Color(0xFFDDFBC8),
)

private val DarkHero = HeroColors(
    container = Color(0xFF0A0A14),
    content = Color(0xFFF4F5F6),
    muted = Color(0xFFB4B8C3),
    accent = Color(0xFFA1F373),
    accentAlt = Color(0xFF63D9CD),
    accentSoft = Color(0xFFC7F5A9),
)

val LocalHeroColors = staticCompositionLocalOf { LightHero }

/**
 * The same palette the app uses, with wallpaper colors available to explicit callers that opt in.
 */
fun appColorScheme(context: Context, dark: Boolean): ColorScheme {
    val supportsDynamic = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    return when {
        supportsDynamic && dark -> dynamicDarkColorScheme(context)
        supportsDynamic -> dynamicLightColorScheme(context)
        dark -> DarkScheme
        else -> LightScheme
    }
}

/**
 * The palette a notification is drawn with.
 *
 * The shade is drawn by the system, outside Compose, so it cannot read the theme — these are the
 * same roles the app paints with, resolved once for whichever mode the shade is in, so the live
 * update belongs to the app on that phone instead of a colour hard-coded in the notifier.
 */
data class ShadeColors(
    /** The part of the night already covered, and what the system tints the card with. */
    val accent: Int,
    /** The part still to earn. */
    val track: Int,
    /**
     * The pale end of the accent, so the covered part of the bar can be a lit gradient instead of
     * one flat line. The card is the only place the app paints a bar, and a single colour there read
     * as a progress widget rather than an instrument.
     */
    val accentSoft: Int = accent,
    /** A deeper end for the same gradient, used by the dial's glow. */
    val accentDeep: Int = accent,
)

/**
 * The app's own colours, for the surfaces Android draws outside Compose.
 *
 * The fixed lime-on-ink set keeps the live update, widget and app on one palette on every phone.
 */
fun shadeColors(context: Context): ShadeColors {
    val night = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
        Configuration.UI_MODE_NIGHT_YES
    val scheme = if (night) DarkScheme else LightScheme
    val hero = if (night) DarkHero else LightHero
    return ShadeColors(
        accent = hero.accent.toArgb(),
        track = scheme.surfaceVariant.toArgb(),
        // Match the hero's light gradient end instead of using a dark-mode container highlight.
        accentSoft = hero.accentSoft.toArgb(),
        accentDeep = scheme.onPrimaryContainer.toArgb(),
    )
}

/**
 * The one place the three-way setting becomes a boolean. Kept pure so the matrix can be tested
 * without a composition or a device.
 */
fun resolveDark(mode: ThemeMode, systemDark: Boolean): Boolean = when (mode) {
    ThemeMode.SYSTEM -> systemDark
    ThemeMode.LIGHT -> false
    ThemeMode.DARK -> true
}

/** The theme as the app asks for it: the setting, applied to what the phone is doing. */
@Composable
fun darkThemeFor(mode: ThemeMode): Boolean = resolveDark(mode, isSystemInDarkTheme())

/**
 * The colour behind the first Compose frame. The window and the splash screen otherwise follow the
 * phone's theme until Compose starts, which flashes paper on a night driver's phone and ink on a
 * light one when the app's own choice differs.
 */
fun windowBackgroundColor(dark: Boolean): Int =
    (if (dark) DarkScheme else LightScheme).background.toArgb()

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun NightlyBudgetTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val colorScheme = if (dynamicColor) {
        appColorScheme(context, darkTheme)
    } else {
        if (darkTheme) DarkScheme else LightScheme
    }
    CompositionLocalProvider(LocalHeroColors provides if (darkTheme) DarkHero else LightHero) {
        // The real Material 3 Expressive theme: its motion scheme makes presses, indicators and
        // screens spring with the platform"s expressive curves, and components read the expressive
        // shape/type/colour roles set here.
        MaterialExpressiveTheme(
            colorScheme = colorScheme,
            motionScheme = MotionScheme.expressive(),
            shapes = AppShapes,
            typography = AppTypography,
            content = content,
        )
    }
}
