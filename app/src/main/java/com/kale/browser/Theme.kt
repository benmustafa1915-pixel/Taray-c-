package com.kale.browser

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density

fun accentColor(id: String): Color = when (id) {
    "blue" -> Color(0xFF4C8DFF)
    "green" -> Color(0xFF34C38F)
    "orange" -> Color(0xFFFF9F43)
    "red" -> Color(0xFFFF5C6C)
    "pink" -> Color(0xFFFF7EB6)
    else -> Color(0xFF9B6BFF)
}

@Composable
fun KaleTheme(content: @Composable () -> Unit) {
    val ctx = LocalContext.current
    val mode = P.s("theme")
    val sysDark = isSystemInDarkTheme()
    val dark = when (mode) {
        "light" -> false
        "dark", "amoled" -> true
        else -> sysDark
    }
    val accent = accentColor(P.s("accent"))
    val base = if (P.b("dynamic") && Build.VERSION.SDK_INT >= 31) {
        if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
    } else if (dark) {
        darkColorScheme(primary = accent, secondary = accent, tertiary = accent)
    } else {
        lightColorScheme(primary = accent, secondary = accent, tertiary = accent)
    }
    val scheme = if (mode == "amoled") {
        base.copy(
            background = Color.Black,
            surface = Color.Black,
            surfaceContainerLowest = Color.Black,
            surfaceContainerLow = Color(0xFF0A0A0A),
            surfaceContainer = Color(0xFF111111),
            surfaceContainerHigh = Color(0xFF161616),
            surfaceContainerHighest = Color(0xFF1C1C1C)
        )
    } else base

    val d = LocalDensity.current
    CompositionLocalProvider(
        LocalDensity provides Density(d.density, d.fontScale * P.i("ui_font") / 100f)
    ) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}
