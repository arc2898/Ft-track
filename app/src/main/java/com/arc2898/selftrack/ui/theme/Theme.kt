package com.arc2898.selftrack.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.arc2898.selftrack.model.AccentPreset
import com.arc2898.selftrack.model.ThemeMode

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

private fun buildDarkColorScheme(accent: AccentPreset): ColorScheme {
    val (primary, onPrimary, container, onContainer, secondary) = when (accent) {
        AccentPreset.CYAN -> AccentTokens(
            Color(0xFF22D3EE), Color(0xFF00242B), Color(0xFF0E4A5C), Color(0xFFCFFAFE), Color(0xFF38BDF8)
        )
        AccentPreset.OCEAN -> AccentTokens(
            Color(0xFF38BDF8), Color(0xFF002538), Color(0xFF0C4A6E), Color(0xFFE0F2FE), Color(0xFF2DD4BF)
        )
        AccentPreset.EMERALD -> AccentTokens(
            Color(0xFF34D399), Color(0xFF002819), Color(0xFF065F46), Color(0xFFD1FAE5), Color(0xFF2DD4BF)
        )
        AccentPreset.VIOLET -> AccentTokens(
            Color(0xFFA78BFA), Color(0xFF200C4D), Color(0xFF4C1D95), Color(0xFFEDE9FE), Color(0xFFC084FC)
        )
        AccentPreset.AMBER -> AccentTokens(
            Color(0xFFFBBF24), Color(0xFF382200), Color(0xFF78350F), Color(0xFFFEF3C7), Color(0xFFF59E0B)
        )
        AccentPreset.ROSE -> AccentTokens(
            Color(0xFFFB7185), Color(0xFF3F0614), Color(0xFF881337), Color(0xFFFFE4E6), Color(0xFFF472B6)
        )
    }

    return darkColorScheme(
        primary = primary,
        onPrimary = onPrimary,
        primaryContainer = container,
        onPrimaryContainer = onContainer,
        secondary = secondary,
        onSecondary = Color(0xFF00201C),
        secondaryContainer = Color(0xFF115E59),
        onSecondaryContainer = Color(0xFFCCFBF1),
        tertiary = Color(0xFFC084FC),
        onTertiary = Color(0xFF2E1065),
        background = Color(0xFF0B111A),
        onBackground = Color(0xFFE2E8F0),
        surface = Color(0xFF111824),
        onSurface = Color(0xFFE2E8F0),
        surfaceVariant = Color(0xFF1B2433),
        onSurfaceVariant = Color(0xFF94A3B8),
        outline = Color(0xFF334155),
        outlineVariant = Color(0xFF1E293B),
        error = Color(0xFFF87171)
    )
}

private fun buildLightColorScheme(accent: AccentPreset): ColorScheme {
    val (primary, onPrimary, container, onContainer, secondary) = when (accent) {
        AccentPreset.CYAN -> AccentTokens(
            Color(0xFF0891B2), Color.White, Color(0xFFCFFAFE), Color(0xFF083344), Color(0xFF0284C7)
        )
        AccentPreset.OCEAN -> AccentTokens(
            Color(0xFF0284C7), Color.White, Color(0xFFE0F2FE), Color(0xFF082F49), Color(0xFF0D9488)
        )
        AccentPreset.EMERALD -> AccentTokens(
            Color(0xFF059669), Color.White, Color(0xFFD1FAE5), Color(0xFF022C22), Color(0xFF0D9488)
        )
        AccentPreset.VIOLET -> AccentTokens(
            Color(0xFF7C3AED), Color.White, Color(0xFFEDE9FE), Color(0xFF2E1065), Color(0xFF9333EA)
        )
        AccentPreset.AMBER -> AccentTokens(
            Color(0xFFD97706), Color.White, Color(0xFFFEF3C7), Color(0xFF451A03), Color(0xFF0D9488)
        )
        AccentPreset.ROSE -> AccentTokens(
            Color(0xFFE11D48), Color.White, Color(0xFFFFE4E6), Color(0xFF4C0519), Color(0xFF9333EA)
        )
    }

    return lightColorScheme(
        primary = primary,
        onPrimary = onPrimary,
        primaryContainer = container,
        onPrimaryContainer = onContainer,
        secondary = secondary,
        onSecondary = Color.White,
        secondaryContainer = Color(0xFFCCFBF1),
        onSecondaryContainer = Color(0xFF042F2E),
        tertiary = Color(0xFF9333EA),
        onTertiary = Color.White,
        background = Color(0xFFF8FAFC),
        onBackground = Color(0xFF0F172A),
        surface = Color(0xFFFFFFFF),
        onSurface = Color(0xFF0F172A),
        surfaceVariant = Color(0xFFE2E8F0),
        onSurfaceVariant = Color(0xFF475569),
        outline = Color(0xFFCBD5E1),
        outlineVariant = Color(0xFFE2E8F0),
        error = Color(0xFFDC2626)
    )
}

private data class AccentTokens(
    val primary: Color,
    val onPrimary: Color,
    val container: Color,
    val onContainer: Color,
    val secondary: Color
)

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
        buildDarkColorScheme(accentPreset)
    } else {
        buildLightColorScheme(accentPreset)
    }

    MaterialTheme(
        colorScheme = colorScheme,
        content = content
    )
}
