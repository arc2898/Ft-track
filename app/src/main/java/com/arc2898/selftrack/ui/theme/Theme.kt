package com.arc2898.selftrack.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.arc2898.selftrack.model.AccentPreset
import com.arc2898.selftrack.model.ThemeMode

data class SignalColors(
    val goodSignal: Color,
    val badSignal: Color,
    val silverBorder: Color
)

val LocalSignalColors = staticCompositionLocalOf {
    SignalColors(
        goodSignal = Color(0xFFE2E2E2),
        badSignal = Color(0xFFEF4444),
        silverBorder = Color(0xFFCBD5E1)
    )
}

object SelfTrackColors {
    val ChargeGreen = Color(0xFF22C55E)
    val DrainAmber = Color(0xFFF59E0B)
    val HotCoral = Color(0xFFEF4444)
    val WifiCyan = Color(0xFFE2E2E2)
    val WifiBlue = Color(0xFFE2E2E2)
    val MobileViolet = Color(0xFFE2E2E2)
    val MobilePink = Color(0xFFEC4899)
    val MintTeal = Color(0xFFE2E2E2)
}

object SelfTrackThemeColors {
    val signal: SignalColors
        @Composable
        @ReadOnlyComposable
        get() = LocalSignalColors.current

    val LimeGreen = Color(0xFF84CC16)
    val CharcoalBlack = Color(0xFF121212)
    val PaleGreenishWhite = Color(0xFFF3F7F3)
    val SilverBorder = Color(0xFFE2E2E2)
}

private fun buildDarkColorScheme(): ColorScheme {
    return darkColorScheme(
        primary = Color(0xFFE2E2E2), // Shining Silver
        onPrimary = Color(0xFF000000),
        primaryContainer = Color(0xFF27272A),
        onPrimaryContainer = Color(0xFFFFFFFF),
        secondary = Color(0xFFE2E2E2),
        onSecondary = Color(0xFF000000),
        secondaryContainer = Color(0xFF18181B),
        onSecondaryContainer = Color(0xFFFFFFFF),
        tertiary = Color(0xFFE2E2E2),
        onTertiary = Color(0xFF000000),
        background = Color(0xFF000000), // Pure Black
        onBackground = Color(0xFFFFFFFF), // White
        surface = Color(0xFF121212), // Dark Gray
        onSurface = Color(0xFFFFFFFF), // White
        surfaceVariant = Color(0xFF18181B), // Gray
        onSurfaceVariant = Color(0xFFE2E2E2), // Shining Silver
        outline = Color(0xFFE2E2E2), // Shining Silver border
        outlineVariant = Color(0xFF52525B),
        error = Color(0xFFEF4444)
    )
}

private fun buildLightColorScheme(): ColorScheme {
    return lightColorScheme(
        primary = Color(0xFF65A30D), // Lime Green
        onPrimary = Color.White,
        primaryContainer = Color(0xFFECFCCB),
        onPrimaryContainer = Color(0xFF1A2E05),
        secondary = Color(0xFF22C55E), // Green good signal in light theme
        onSecondary = Color.White,
        secondaryContainer = Color(0xFFDCFCE7),
        onSecondaryContainer = Color(0xFF14381C),
        tertiary = Color(0xFF64748B),
        onTertiary = Color.White,
        background = Color(0xFFF3F7F3), // Pale Greenish White
        onBackground = Color(0xFF0F172A),
        surface = Color(0xFFF8FAF8),
        onSurface = Color(0xFF0F172A),
        surfaceVariant = Color(0xFFE2E8F0),
        onSurfaceVariant = Color(0xFF475569),
        outline = Color(0xFFCBD5E1), // Silver border
        outlineVariant = Color(0xFFE2E8F0),
        error = Color(0xFFEF4444) // Bad signal red
    )
}

@Composable
fun SelfTrackTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    accentPreset: AccentPreset = AccentPreset.OCEAN,
    content: @Composable () -> Unit
) {
    val systemDark = isSystemInDarkTheme()
    val darkTheme = when (themeMode) {
        ThemeMode.SYSTEM -> systemDark
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !darkTheme
            controller.isAppearanceLightNavigationBars = !darkTheme
        }
    }

    val colorScheme = if (darkTheme) {
        buildDarkColorScheme()
    } else {
        buildLightColorScheme()
    }

    val signalColors = if (darkTheme) {
        SignalColors(
            goodSignal = Color(0xFFE2E2E2), // Shining Silver in dark theme
            badSignal = Color(0xFFEF4444),  // Red in dark theme
            silverBorder = Color(0xFFE2E2E2) // Shining Silver border
        )
    } else {
        SignalColors(
            goodSignal = Color(0xFF22C55E), // Green in light theme
            badSignal = Color(0xFFEF4444),  // Red in light theme
            silverBorder = Color(0xFFCBD5E1) // Silver border
        )
    }

    CompositionLocalProvider(
        LocalSignalColors provides signalColors
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            content = content
        )
    }
}
