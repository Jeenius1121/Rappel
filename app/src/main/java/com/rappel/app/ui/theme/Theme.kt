package com.rappel.app.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

val Brand = Color(0xFF5B5BD6)
val BrandDark = Color(0xFFB9B8FF)
val Danger = Color(0xFFD64545)

private val Light = lightColorScheme(
    primary = Brand,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE4E2FF),
    onPrimaryContainer = Color(0xFF16135E),
    secondary = Color(0xFF00897B),
    secondaryContainer = Color(0xFFCDEFEA),
    tertiary = Color(0xFFE5793A),
    tertiaryContainer = Color(0xFFFFE0CC),
    error = Danger,
)

private val Dark = darkColorScheme(
    primary = BrandDark,
    onPrimary = Color(0xFF1E1A75),
    primaryContainer = Color(0xFF3A38A6),
    onPrimaryContainer = Color(0xFFE4E2FF),
    secondary = Color(0xFF7FD6CA),
    tertiary = Color(0xFFFFB68A),
    error = Color(0xFFFF8A80),
)

@Composable
fun RappelTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val context = LocalContext.current
    val colors = when {
        Build.VERSION.SDK_INT >= 31 -> if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> Dark
        else -> Light
    }
    MaterialTheme(colorScheme = colors, typography = Typography(), content = content)
}
