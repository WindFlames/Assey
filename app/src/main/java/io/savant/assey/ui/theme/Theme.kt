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
import io.savant.assey.domain.AppPalette

/**
 * 固定品牌配色，**不跟随系统取色**（Monet）。
 *
 * 取舍：动态取色会让 App 的代码块、状态色随壁纸漂移，阅读类界面更需要稳定的对比关系。
 * 三档配色由设置里的 [AppPalette] 决定，深浅色再由 ThemeMode 决定——两个维度正交。
 */

// ---- 靛紫（默认，与启动器图标同源） ----
private val VioletLight = lightColorScheme(
    primary = VioletInk,
    onPrimary = Color.White,
    primaryContainer = VioletInkContainer,
    onPrimaryContainer = OnVioletInkContainer,
    secondary = SlateViolet,
    onSecondary = Color.White,
    secondaryContainer = SlateVioletContainer,
    onSecondaryContainer = OnSlateVioletContainer,
    tertiary = SignalIndigo,
    onTertiary = Color.White,
    tertiaryContainer = SignalIndigoContainer,
    onTertiaryContainer = OnSignalIndigoContainer,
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
    surfaceContainerLow = Color(0xFFF6F2FC),
    surfaceContainer = Color(0xFFEFEBF7),
    surfaceContainerHigh = Color(0xFFE9E5F1),
    surfaceContainerHighest = Color(0xFFE3E0EB),
    outline = OutlineLight,
    outlineVariant = OutlineVariantLight,
    inverseSurface = Color(0xFF303036),
    inverseOnSurface = Color(0xFFF1EFF7),
    inversePrimary = VioletBright
)

private val VioletDark = darkColorScheme(
    primary = VioletBright,
    onPrimary = Color(0xFF312077),
    primaryContainer = VioletBrightContainer,
    onPrimaryContainer = OnVioletBrightContainer,
    secondary = SlateVioletDark,
    onSecondary = Color(0xFF181A2B),
    secondaryContainer = SlateVioletContainerDark,
    onSecondaryContainer = OnSlateVioletContainerDark,
    tertiary = SignalIndigoDark,
    onTertiary = Color(0xFF00105C),
    tertiaryContainer = SignalIndigoContainerDark,
    onTertiaryContainer = OnSignalIndigoContainerDark,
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
    surfaceContainerLowest = Color(0xFF0E0E12),
    surfaceContainerLow = Color(0xFF1A1A1F),
    surfaceContainer = Color(0xFF1E1E24),
    surfaceContainerHigh = Color(0xFF29292F),
    surfaceContainerHighest = Color(0xFF34343A),
    outline = OutlineDark,
    outlineVariant = MistDark,
    inverseSurface = InkDark,
    inverseOnSurface = Color(0xFF303036),
    inversePrimary = VioletInk
)

// ---- 墨绿（历史配色） ----
private val GreenLight = lightColorScheme(
    primary = Color(0xFF14655C),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFA7F2E7),
    onPrimaryContainer = Color(0xFF00201C),
    secondary = Color(0xFF4A635F),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFCCE8E3),
    onSecondaryContainer = Color(0xFF06201D),
    tertiary = Color(0xFF43607B),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFD1E4FF),
    onTertiaryContainer = Color(0xFF001D33),
    error = ErrorLight,
    onError = Color.White,
    errorContainer = ErrorContainerLight,
    onErrorContainer = OnErrorContainerLight,
    background = Color(0xFFF6FBF8),
    onBackground = Color(0xFF171D1B),
    surface = Color(0xFFF6FBF8),
    onSurface = Color(0xFF171D1B),
    surfaceVariant = Color(0xFFDAE5E1),
    onSurfaceVariant = Color(0xFF3F4947),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF0F7F4),
    surfaceContainer = Color(0xFFEAF2EF),
    surfaceContainerHigh = Color(0xFFE4EDEA),
    surfaceContainerHighest = Color(0xFFDEE8E4),
    outline = Color(0xFF6F7977),
    outlineVariant = Color(0xFFBEC9C6),
    inverseSurface = Color(0xFF2B3230),
    inverseOnSurface = Color(0xFFECF2EF),
    inversePrimary = Color(0xFF8AD5C9)
)

private val GreenDark = darkColorScheme(
    primary = Color(0xFF8AD5C9),
    onPrimary = Color(0xFF003731),
    primaryContainer = Color(0xFF005048),
    onPrimaryContainer = Color(0xFFA7F2E7),
    secondary = Color(0xFFB0CCC7),
    onSecondary = Color(0xFF1B3531),
    secondaryContainer = Color(0xFF324B47),
    onSecondaryContainer = Color(0xFFCCE8E3),
    tertiary = Color(0xFFAAC7EA),
    onTertiary = Color(0xFF102F49),
    tertiaryContainer = Color(0xFF2A4763),
    onTertiaryContainer = Color(0xFFD1E4FF),
    error = ErrorDark,
    onError = Color(0xFF690005),
    errorContainer = ErrorContainerDark,
    onErrorContainer = OnErrorContainerDark,
    background = Color(0xFF0F1513),
    onBackground = Color(0xFFDEE4E1),
    surface = Color(0xFF0F1513),
    onSurface = Color(0xFFDEE4E1),
    surfaceVariant = Color(0xFF3F4947),
    onSurfaceVariant = Color(0xFFBEC9C6),
    surfaceContainerLowest = Color(0xFF0A100E),
    surfaceContainerLow = Color(0xFF141B19),
    surfaceContainer = Color(0xFF181F1D),
    surfaceContainerHigh = Color(0xFF232A28),
    surfaceContainerHighest = Color(0xFF2D3533),
    outline = Color(0xFF899390),
    outlineVariant = Color(0xFF3F4947),
    inverseSurface = Color(0xFFDEE4E1),
    inverseOnSurface = Color(0xFF2B3230),
    inversePrimary = Color(0xFF14655C)
)

// ---- 蔚蓝 ----
private val BlueLight = lightColorScheme(
    primary = Color(0xFF415F91),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD8E2FF),
    onPrimaryContainer = Color(0xFF001A41),
    secondary = Color(0xFF565F71),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFDAE2F9),
    onSecondaryContainer = Color(0xFF131C2B),
    tertiary = Color(0xFF4B5392),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFDDE1FF),
    onTertiaryContainer = Color(0xFF00105C),
    error = ErrorLight,
    onError = Color.White,
    errorContainer = ErrorContainerLight,
    onErrorContainer = OnErrorContainerLight,
    background = Color(0xFFF9F9FF),
    onBackground = Color(0xFF191C20),
    surface = Color(0xFFF9F9FF),
    onSurface = Color(0xFF191C20),
    surfaceVariant = Color(0xFFDFE2EB),
    onSurfaceVariant = Color(0xFF43474E),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF2F3FA),
    surfaceContainer = Color(0xFFECEEF5),
    surfaceContainerHigh = Color(0xFFE6E8EF),
    surfaceContainerHighest = Color(0xFFE1E2E9),
    outline = Color(0xFF74777F),
    outlineVariant = Color(0xFFC3C6D0),
    inverseSurface = Color(0xFF2E3036),
    inverseOnSurface = Color(0xFFF0F0F7),
    inversePrimary = Color(0xFFAAC3FF)
)

private val BlueDark = darkColorScheme(
    primary = Color(0xFFAAC3FF),
    onPrimary = Color(0xFF002F6C),
    primaryContainer = Color(0xFF274771),
    onPrimaryContainer = Color(0xFFD8E2FF),
    secondary = Color(0xFFBEC6DC),
    onSecondary = Color(0xFF283141),
    secondaryContainer = Color(0xFF3E4759),
    onSecondaryContainer = Color(0xFFDAE2F9),
    tertiary = Color(0xFFBDC2FF),
    onTertiary = Color(0xFF00105C),
    tertiaryContainer = Color(0xFF333B75),
    onTertiaryContainer = Color(0xFFDDE1FF),
    error = ErrorDark,
    onError = Color(0xFF690005),
    errorContainer = ErrorContainerDark,
    onErrorContainer = OnErrorContainerDark,
    background = Color(0xFF111318),
    onBackground = Color(0xFFE1E2E8),
    surface = Color(0xFF111318),
    onSurface = Color(0xFFE1E2E8),
    surfaceVariant = Color(0xFF43474E),
    onSurfaceVariant = Color(0xFFC3C6D0),
    surfaceContainerLowest = Color(0xFF0C0E12),
    surfaceContainerLow = Color(0xFF1A1C21),
    surfaceContainer = Color(0xFF1E2025),
    surfaceContainerHigh = Color(0xFF292A30),
    surfaceContainerHighest = Color(0xFF34353B),
    outline = Color(0xFF8D9199),
    outlineVariant = Color(0xFF43474E),
    inverseSurface = Color(0xFFE1E2E8),
    inverseOnSurface = Color(0xFF2E3036),
    inversePrimary = Color(0xFF415F91)
)

@Composable
fun AsseyTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    palette: AppPalette = AppPalette.VIOLET,
    content: @Composable () -> Unit
) {
    val colorScheme = when (palette) {
        AppPalette.VIOLET -> if (darkTheme) VioletDark else VioletLight
        AppPalette.GREEN -> if (darkTheme) GreenDark else GreenLight
        AppPalette.BLUE -> if (darkTheme) BlueDark else BlueLight
    }
    MaterialExpressiveTheme (
        colorScheme = colorScheme,
        motionScheme = MotionScheme.expressive(),
        typography = Typography,
        content = content
    )
}
