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
 * Marigold on warm paper, Material 3 Expressive: a vivid burnt-marigold primary, a dusty olive
 * secondary and a cool teal tertiary for contrast, with paper-toned surfaces that step up in
 * saturation as a container rises instead of gaining a shadow. Wallpaper colours still win on
 * Android 12+; the ink hero keeps this identity either way.
 */
private val LightScheme = lightColorScheme(
    primary = Color(0xFF9B4B00),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFFFDDB6),
    onPrimaryContainer = Color(0xFF321300),
    secondary = Color(0xFF5F5B40),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFE8E2C0),
    onSecondaryContainer = Color(0xFF1C1B05),
    tertiary = Color(0xFF00696E),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFF9CF1F6),
    onTertiaryContainer = Color(0xFF002022),
    background = Color(0xFFFDF8F0),
    onBackground = Color(0xFF1D1B16),
    surface = Color(0xFFFDF8F0),
    onSurface = Color(0xFF1D1B16),
    surfaceVariant = Color(0xFFEDE0CE),
    onSurfaceVariant = Color(0xFF4E4536),
    surfaceTint = Color(0xFF9B4B00),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF9F2E7),
    surfaceContainer = Color(0xFFF4EBDD),
    surfaceContainerHigh = Color(0xFFEEE4D4),
    surfaceContainerHighest = Color(0xFFE8DDCB),
    outline = Color(0xFF807567),
    outlineVariant = Color(0xFFD4C6B2),
    error = Color(0xFFBA1A1A),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
    inverseSurface = Color(0xFF332F28),
    inverseOnSurface = Color(0xFFF7EFE3),
    inversePrimary = Color(0xFFFFB870),
    // The fixed roles are the same in both schemes by definition: a bright, always-legible
    // marigold/olive/teal set for anything that must not follow the wallpaper (a badge on a
    // photograph, a chip over ink) and must not dim in the dark either.
    primaryFixed = Color(0xFFFFDDB6),
    primaryFixedDim = Color(0xFFFFB870),
    onPrimaryFixed = Color(0xFF321300),
    onPrimaryFixedVariant = Color(0xFF743400),
    secondaryFixed = Color(0xFFE8E2C0),
    secondaryFixedDim = Color(0xFFCCC6A4),
    onSecondaryFixed = Color(0xFF1C1B05),
    onSecondaryFixedVariant = Color(0xFF494729),
    tertiaryFixed = Color(0xFF9CF1F6),
    tertiaryFixedDim = Color(0xFF80D4DA),
    onTertiaryFixed = Color(0xFF002022),
    onTertiaryFixedVariant = Color(0xFF004F53),
    // Paper has no scrim of its own; the surface tones give the sheet its depth instead.
    surfaceBright = Color(0xFFFFFBF5),
    surfaceDim = Color(0xFFE4DACB),
    scrim = Color(0xFF000000),
)

private val DarkScheme = darkColorScheme(
    primary = Color(0xFFFFB870),
    onPrimary = Color(0xFF522300),
    primaryContainer = Color(0xFF743400),
    onPrimaryContainer = Color(0xFFFFDCBE),
    secondary = Color(0xFFCCC6A4),
    onSecondary = Color(0xFF323117),
    secondaryContainer = Color(0xFF494729),
    onSecondaryContainer = Color(0xFFE8E2C0),
    tertiary = Color(0xFF80D4DA),
    onTertiary = Color(0xFF00373A),
    tertiaryContainer = Color(0xFF004F53),
    onTertiaryContainer = Color(0xFF9CF1F6),
    background = Color(0xFF14120E),
    onBackground = Color(0xFFE9E1D5),
    surface = Color(0xFF14120E),
    onSurface = Color(0xFFE9E1D5),
    surfaceVariant = Color(0xFF4E4536),
    onSurfaceVariant = Color(0xFFD2C4B0),
    surfaceTint = Color(0xFFFFB870),
    surfaceContainerLowest = Color(0xFF0F0D09),
    surfaceContainerLow = Color(0xFF1C1913),
    surfaceContainer = Color(0xFF211E17),
    surfaceContainerHigh = Color(0xFF2B271F),
    surfaceContainerHighest = Color(0xFF373229),
    outline = Color(0xFF9B8F7E),
    outlineVariant = Color(0xFF4E4536),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    inverseSurface = Color(0xFFE9E1D5),
    inverseOnSurface = Color(0xFF332F28),
    inversePrimary = Color(0xFF9B4B00),
    primaryFixed = Color(0xFFFFDDB6),
    primaryFixedDim = Color(0xFFFFB870),
    onPrimaryFixed = Color(0xFF321300),
    onPrimaryFixedVariant = Color(0xFF743400),
    secondaryFixed = Color(0xFFE8E2C0),
    secondaryFixedDim = Color(0xFFCCC6A4),
    onSecondaryFixed = Color(0xFF1C1B05),
    onSecondaryFixedVariant = Color(0xFF494729),
    tertiaryFixed = Color(0xFF9CF1F6),
    tertiaryFixedDim = Color(0xFF80D4DA),
    onTertiaryFixed = Color(0xFF002022),
    onTertiaryFixedVariant = Color(0xFF004F53),
    surfaceBright = Color(0xFF3A352B),
    surfaceDim = Color(0xFF14120E),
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
    container = Color(0xFF101419),
    content = Color(0xFFFBF6EC),
    muted = Color(0xFFADB6C4),
    accent = Color(0xFFFFC24B),
    accentAlt = Color(0xFF63D8CB),
    accentSoft = Color(0xFFFFE2A6),
)

private val DarkHero = HeroColors(
    container = Color(0xFF1A1E25),
    content = Color(0xFFFBF6EC),
    muted = Color(0xFFA7B0BD),
    accent = Color(0xFFFFC24B),
    accentAlt = Color(0xFF6FE0D2),
    accentSoft = Color(0xFFFFE7B4),
)

val LocalHeroColors = staticCompositionLocalOf { LightHero }

/**
 * The same palette the app uses, including wallpaper-based dynamic colors on Android 12+,
 * exposed so the home-screen widget can match the app exactly.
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
 * Deliberately the fixed marigold-on-ink set rather than the wallpaper's: the live update borrowed
 * the phone's dynamic primary, and on this driver's phone that was a magenta belonging to no screen
 * of ours — a pink bar under an amber app, with a red tile beside it. The shade now looks like the
 * app, on every phone, and follows only light and dark.
 */
fun shadeColors(context: Context): ShadeColors {
    val night = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
        Configuration.UI_MODE_NIGHT_YES
    val scheme = if (night) DarkScheme else LightScheme
    return ShadeColors(
        accent = scheme.primary.toArgb(),
        track = scheme.surfaceVariant.toArgb(),
        // Both are the same warm family as the accent: burnt marigold into pale gold in the light
        // scheme, and the reverse in the dark one.
        accentSoft = scheme.primaryContainer.toArgb(),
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

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun NightlyBudgetTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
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
