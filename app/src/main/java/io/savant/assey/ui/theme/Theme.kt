package io.savant.assey.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color

/**
 * 固定品牌配色，**不跟随系统取色**（Monet）。
 *
 * 取舍：动态取色会让 App 的代码块、状态色随壁纸漂移，阅读类界面更需要稳定的对比关系；
 * 而且 Molehill 取色在低饱和壁纸下会把「已完成」的绿压成灰，反而不容易辨认。
 */
private val LightColorScheme = lightColorScheme(
    primary = InkTeal,
    onPrimary = Color.White,
    primaryContainer = InkTealContainer,
    onPrimaryContainer = OnInkTealContainer,
    secondary = SlateGreen,
    onSecondary = Color.White,
    secondaryContainer = SlateGreenContainer,
    onSecondaryContainer = OnSlateGreenContainer,
    tertiary = SignalBlue,
    onTertiary = Color.White,
    tertiaryContainer = SignalBlueContainer,
    onTertiaryContainer = OnSignalBlueContainer,
    error = ErrorLight,
    onError = Color.White,
    errorContainer = ErrorContainerLight,
    onErrorContainer = OnErrorContainerLight,
    background = PaperLight,
    onBackground = InkLight,
    surface = PaperLight,
    onSurface = InkLight,
    surfaceVariant = MistLight,
    onSurfaceVariant = MistOnLight,
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF0F7F4),
    surfaceContainer = Color(0xFFEAF2EF),
    surfaceContainerHigh = Color(0xFFE4EDEA),
    surfaceContainerHighest = Color(0xFFDEE8E4),
    outline = OutlineLight,
    outlineVariant = OutlineVariantLight,
    inverseSurface = Color(0xFF2B3230),
    inverseOnSurface = Color(0xFFECF2EF),
    inversePrimary = Mint
)

private val DarkColorScheme = darkColorScheme(
    primary = Mint,
    onPrimary = Color(0xFF003731),
    primaryContainer = MintContainer,
    onPrimaryContainer = OnMintContainer,
    secondary = SlateGreenDark,
    onSecondary = Color(0xFF1B3531),
    secondaryContainer = SlateGreenContainerDark,
    onSecondaryContainer = OnSlateGreenContainerDark,
    tertiary = SignalBlueDark,
    onTertiary = Color(0xFF102F49),
    tertiaryContainer = SignalBlueContainerDark,
    onTertiaryContainer = OnSignalBlueContainerDark,
    error = ErrorDark,
    onError = Color(0xFF690005),
    errorContainer = ErrorContainerDark,
    onErrorContainer = OnErrorContainerDark,
    background = PaperDark,
    onBackground = InkDark,
    surface = PaperDark,
    onSurface = InkDark,
    surfaceVariant = MistDark,
    onSurfaceVariant = MistOnDark,
    surfaceContainerLowest = Color(0xFF0A100E),
    surfaceContainerLow = Color(0xFF141B19),
    surfaceContainer = Color(0xFF181F1D),
    surfaceContainerHigh = Color(0xFF232A28),
    surfaceContainerHighest = Color(0xFF2D3533),
    outline = OutlineDark,
    outlineVariant = MistDark,
    inverseSurface = InkDark,
    inverseOnSurface = Color(0xFF2B3230),
    inversePrimary = InkTeal
)

@Composable
fun AsseyTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    MaterialExpressiveTheme (
        colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme,
        motionScheme = MotionScheme.expressive(),
        typography = Typography,
        content = content
    )
}
