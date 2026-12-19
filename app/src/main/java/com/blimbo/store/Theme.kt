package com.blimbo.store

import android.graphics.Typeface
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.LayoutDirection

data class ThemePrefs(val mode: Int = 0, val accent: Int = 0, val font: Int = 0)

val modeNames = listOf("الافتراضي (أحمر وأسود)", "أبيض مثل بلاي ستور", "أسود خالص")

val accentColors = listOf(
    Color(0xFFE50914), Color(0xFF1E88E5), Color(0xFF43A047), Color(0xFF8E24AA),
    Color(0xFFFB8C00), Color(0xFFD81B60), Color(0xFF00897B), Color(0xFFFDD835)
)

val fontList: List<Pair<String, FontFamily>> = listOf(
    "افتراضي" to FontFamily.Default,
    "Serif" to FontFamily.Serif,
    "Monospace" to FontFamily.Monospace,
    "Cursive" to FontFamily.Cursive,
    "Condensed" to FontFamily(Typeface.create("sans-serif-condensed", Typeface.NORMAL)),
    "Light" to FontFamily(Typeface.create("sans-serif-light", Typeface.NORMAL)),
    "Medium" to FontFamily(Typeface.create("sans-serif-medium", Typeface.NORMAL)),
    "Black" to FontFamily(Typeface.create("sans-serif-black", Typeface.NORMAL)),
    "Casual" to FontFamily(Typeface.create("casual", Typeface.NORMAL))
)

private fun typographyWith(ff: FontFamily): Typography {
    val d = Typography()
    fun TextStyle.f() = copy(fontFamily = ff)
    return Typography(
        displayLarge = d.displayLarge.f(), displayMedium = d.displayMedium.f(), displaySmall = d.displaySmall.f(),
        headlineLarge = d.headlineLarge.f(), headlineMedium = d.headlineMedium.f(), headlineSmall = d.headlineSmall.f(),
        titleLarge = d.titleLarge.f(), titleMedium = d.titleMedium.f(), titleSmall = d.titleSmall.f(),
        bodyLarge = d.bodyLarge.f(), bodyMedium = d.bodyMedium.f(), bodySmall = d.bodySmall.f(),
        labelLarge = d.labelLarge.f(), labelMedium = d.labelMedium.f(), labelSmall = d.labelSmall.f()
    )
}

@Composable
fun BlimboTheme(p: ThemePrefs, content: @Composable () -> Unit) {
    val accent = accentColors[p.accent.coerceIn(0, accentColors.lastIndex)]
    val ff = fontList[p.font.coerceIn(0, fontList.lastIndex)].second
    val scheme = when (p.mode) {
        1 -> lightColorScheme(
            primary = accent, onPrimary = if (accent == accentColors[7]) Color.Black else Color.White,
            background = Color.White, onBackground = Color(0xFF202124),
            surface = Color.White, onSurface = Color(0xFF202124),
            surfaceVariant = Color(0xFFF1F3F4), onSurfaceVariant = Color(0xFF5F6368),
            secondaryContainer = accent.copy(alpha = 0.15f).compositeOver(Color.White),
            onSecondaryContainer = Color(0xFF202124), outline = Color(0xFFDADCE0)
        )
        2 -> darkColorScheme(
            primary = accent, onPrimary = if (accent == accentColors[7]) Color.Black else Color.White,
            background = Color.Black, onBackground = Color.White,
            surface = Color(0xFF0D0D0D), onSurface = Color.White,
            surfaceVariant = Color(0xFF1A1A1A), onSurfaceVariant = Color(0xFFB0B0B0),
            secondaryContainer = accent.copy(alpha = 0.25f).compositeOver(Color.Black),
            onSecondaryContainer = Color.White, outline = Color(0xFF333333)
        )
        else -> darkColorScheme(
            primary = accent, onPrimary = if (accent == accentColors[7]) Color.Black else Color.White,
            background = Color(0xFF0B0B0B), onBackground = Color.White,
            surface = Color(0xFF151515), onSurface = Color.White,
            surfaceVariant = Color(0xFF222222), onSurfaceVariant = Color(0xFFB0B0B0),
            secondaryContainer = accent.copy(alpha = 0.25f).compositeOver(Color(0xFF0B0B0B)),
            onSecondaryContainer = Color.White, outline = Color(0xFF3A3A3A)
        )
    }
    MaterialTheme(colorScheme = scheme, typography = typographyWith(ff)) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl, content = content)
    }
}
