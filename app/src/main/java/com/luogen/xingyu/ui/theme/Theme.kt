package com.luogen.xingyu.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

val Brand = Color(0xFF5B6CFF)
val BrandDeep = Color(0xFF3846C9)
val BrandSoft = Color(0xFFE8EBFF)
val Accent = Color(0xFF13C2A8)
val Warn = Color(0xFFFF6B6B)

private val LightColors = lightColorScheme(
    primary = Brand,
    onPrimary = Color.White,
    primaryContainer = BrandSoft,
    onPrimaryContainer = Color(0xFF141A4A),
    secondary = Accent,
    onSecondary = Color.White,
    background = Color(0xFFF7F8FC),
    onBackground = Color(0xFF14161C),
    surface = Color.White,
    onSurface = Color(0xFF14161C),
    surfaceVariant = Color(0xFFEDEFF6),
    onSurfaceVariant = Color(0xFF5A5F70),
    outline = Color(0xFFD5D9E6),
    error = Warn
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF8C97FF),
    onPrimary = Color(0xFF0B1030),
    primaryContainer = Color(0xFF232A5C),
    onPrimaryContainer = Color(0xFFDDE1FF),
    secondary = Color(0xFF4FDCC4),
    onSecondary = Color(0xFF00332B),
    background = Color(0xFF0F1116),
    onBackground = Color(0xFFE8EAF2),
    surface = Color(0xFF181B23),
    onSurface = Color(0xFFE8EAF2),
    surfaceVariant = Color(0xFF232732),
    onSurfaceVariant = Color(0xFFA8AEC0),
    outline = Color(0xFF32384A),
    error = Color(0xFFFF8A8A)
)

@Composable
fun XingYuTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamic: Boolean = false,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val colors = when {
        dynamic && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        darkTheme -> DarkColors
        else -> LightColors
    }
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            window.statusBarColor = Color.Transparent.toArgb()
            WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = !darkTheme
        }
    }
    MaterialTheme(colorScheme = colors, typography = XingYuTypography, shapes = XingYuShapes, content = content)
}