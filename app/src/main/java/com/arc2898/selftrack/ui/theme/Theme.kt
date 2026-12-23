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
import androidx.compose.ui.graphics.lerp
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
        goodSignal = Color(0xFF007AFF),
        badSignal = Color(0xFFFF3B30),
        silverBorder = Color(0xFFE5E5EA)
    )
}

object SelfTrackColors {
    val ChargeGreen = Color(0xFF34C759)
    val DrainAmber = Color(0xFFFF9F0A)
    val HotCoral = Color(0xFFFF3B30)
    val WifiCyan = Color(0xFF5AC8FA)
    val WifiBlue = Color(0xFF007AFF)
    val MobileViolet = Color(0xFF5856D6)
    val MobilePink = Color(0xFFFF2D55)
    val MintTeal = Color(0xFF30D5C8)
}

object SelfTrackThemeColors {
    val signal: SignalColors
        @Composable
        @ReadOnlyComposable
        get() = LocalSignalColors.current

    val LimeGreen = Color(0xFF84CC16)
    val CharcoalBlack = Color(0xFF1C1C1E)
    val PaleGreenishWhite = Color(0xFFF2F2F7)
    val SilverBorder = Color(0xFFE5E5EA)
}

private fun buildDarkColorScheme(accent: Color): ColorScheme {
    val surface = Color(0xFF1C1C1E)
    return darkColorScheme(
        primary = accent,
        onPrimary = Color.White,
        primaryContainer = lerp(surface, accent, 0.30f),
        onPrimaryContainer = Color.White,
        secondary = accent,
        onSecondary = Color.White,
        secondaryContainer = Color(0xFF2C2C2E),
        onSecondaryContainer = Color(0xFFF2F2F7),
        tertiary = Color(0xFF30D5C8),
        onTertiary = Color(0xFF001F1D),
        background = Color(0xFF000000),
        onBackground = Color(0xFFF5F5F7),
        surface = surface,
        onSurface = Color(0xFFF5F5F7),
        surfaceVariant = Color(0xFF2C2C2E),
        onSurfaceVariant = Color(0xFFAEAEB2),
        outline = Color(0xFF48484A),
        outlineVariant = Color(0xFF38383A),
        error = Color(0xFFFF453A)
    )
}

private fun buildLightColorScheme(accent: Color): ColorScheme {
    return lightColorScheme(
        primary = accent,
        onPrimary = Color.White,
        primaryContainer = lerp(Color.White, accent, 0.12f),
        onPrimaryContainer = Color(0xFF1C1C1E),
        secondary = accent,
        onSecondary = Color.White,
        secondaryContainer = Color(0xFFE5E5EA),
        onSecondaryContainer = Color(0xFF1C1C1E),
        tertiary = Color(0xFF30B0C7),
        onTertiary = Color.White,
        background = Color(0xFFF2F2F7),
        onBackground = Color(0xFF1C1C1E),
        surface = Color.White,
        onSurface = Color(0xFF1C1C1E),
        surfaceVariant = Color(0xFFF2F2F7),
        onSurfaceVariant = Color(0xFF6D6D72),
        outline = Color(0xFFC7C7CC),
        outlineVariant = Color(0xFFE5E5EA),
        error = Color(0xFFFF3B30)
    )
}

@Composable
fun SelfTrackTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    accentPreset: AccentPreset = AccentPreset.OCEAN,
    content: @Composable () -> Unit
) {
    val darkTheme = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val accent = Color(accentPreset.hex)
    val colorScheme = if (darkTheme) buildDarkColorScheme(accent)
    else buildLightColorScheme(accent)
    val view = LocalView.current

    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !darkTheme
            controller.isAppearanceLightNavigationBars = !darkTheme
        }
    }

    CompositionLocalProvider(
        LocalSignalColors provides SignalColors(
            goodSignal = accent,
            badSignal = colorScheme.error,
            silverBorder = colorScheme.outlineVariant
        )
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            content = content
        )
    }
}
