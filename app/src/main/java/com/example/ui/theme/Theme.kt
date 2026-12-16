package com.example.ui.theme

import android.app.Activity
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

private val FluxDarkColorScheme = darkColorScheme(
    primary = LuminousPeriwinkle,
    onPrimary = DeepInk,
    primaryContainer = LuminousPeriwinkleDeep,
    onPrimaryContainer = PeriwinkleGlow,
    secondary = AuroraMint,
    onSecondary = DeepInk,
    secondaryContainer = AuroraMintDeep,
    onSecondaryContainer = AuroraMint,
    tertiary = WarmChampagne,
    onTertiary = DeepInk,
    tertiaryContainer = WarmChampagneDeep,
    onTertiaryContainer = WarmChampagne,
    error = SoftCoral,
    onError = DeepInk,
    errorContainer = SoftCoralDeep,
    onErrorContainer = SoftCoral,
    background = ObsidianBackground,
    onBackground = PureAlabaster,
    surface = SmokedSlateSurface,
    onSurface = PureAlabaster,
    surfaceVariant = SurfaceContainer,
    onSurfaceVariant = CoolSilver,
    surfaceContainerLowest = SurfaceContainerLowest,
    surfaceContainerLow = SurfaceContainerLow,
    surfaceContainer = SurfaceContainer,
    surfaceContainerHigh = SurfaceContainerHigh,
    surfaceContainerHighest = SurfaceContainerHighest,
    outline = HairlineMist,
    outlineVariant = HairlineSubtle
)

val FluxShapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(26.dp),
    extraLarge = RoundedCornerShape(32.dp)
)

@Composable
fun FluxTheme(
    content: @Composable () -> Unit
) {
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = false
                isAppearanceLightNavigationBars = false
            }
        }
    }

    MaterialTheme(
        colorScheme = FluxDarkColorScheme,
        typography = Typography,
        shapes = FluxShapes,
        content = content
    )
}
