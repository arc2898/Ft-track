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
        goodSignal = Color(0xFF2563EB),
        badSignal = Color(0xFFEF4444),
        silverBorder = Color(0xFFCBD5E1)
    )
}

object SelfTrackColors {
    val ChargeGreen = Color(0xFF22C55E)
    val DrainAmber = Color(0xFFF59E0B)
    val HotCoral = Color(0xFFEF4444)
    val WifiCyan = Color(0xFF06B6D4)
    val WifiBlue = Color(0xFF3B82F6)
    val MobileViolet = Color(0xFFA855F7)
    val MobilePink = Color(0xFFEC4899)
    val MintTeal = Color(0xFF14B8A6)
}

object SelfTrackThemeColors {
    val signal: SignalColors
        @Composable
        @ReadOnlyComposable
        get() = LocalSignalColors.current

    val LimeGreen = Color(0xFF84CC16)
    val CharcoalBlack = Color(0xFF121212)
    val PaleGreenishWhite = Color(0xFFF3F7F3)
    val SilverBorder = Color(0xFF52525B)
}

private fun buildDarkColorScheme(): ColorScheme {
    return darkColorScheme(
        primary = Color(0xFF84CC16), // Lime Green
        onPrimary = Color(0xFF121212),
        primaryContainer = Color(0xFF273515),
        onPrimaryContainer = Color(0xFFECFCCB),
        secondary = Color(0xFF22C55E), // Green good signal
        onSecondary = Color(0xFF121212),
        secondaryContainer = Color(0xFF14381C),
        onSecondaryContainer = Color(0xFFDCFCE7),
        tertiary = Color(0xFFA1A1AA),
        onTertiary = Color(0xFF18181B),
        background = Color(0xFF121212), // Charcoal Black
        onBackground = Color(0xFFF4F4F5),
        surface = Color(0xFF18181B), // Dark Charcoal
        onSurface = Color(0xFFF4F4F5),
        surfaceVariant = Color(0xFF27272A),
        onSurfaceVariant = Color(0xFFA1A1AA),
        outline = Color(0xFF52525B), // Silver White border
        outlineVariant = Color(0xFF3F3F46),
        error = Color(0xFFEF4444) // Bad signal red
    )
}

private fun buildLightColorScheme(): ColorScheme {
    return lightColorScheme(
        primary = Color(0xFF65A30D), // Lime Green
        onPrimary = Color.White,
        primaryContainer = Color(0xFFECFCCB),
        onPrimaryContainer = Color(0xFF1A2E05),
        secondary = Color(0xFF2563EB), // Blue good signal in light theme
        onSecondary = Color.White,
        secondaryContainer = Color(0xFFDBEAFE),
        onSecondaryContainer = Color(0xFF1E3A8A),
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
            goodSignal = Color(0xFF3B82F6), // Blue in dark theme
            badSignal = Color(0xFFEF4444),  // Red in dark theme
            silverBorder = Color(0xFF52525B) // Silver white border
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
