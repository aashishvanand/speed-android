package me.aashishvanand.speed.ui

import android.app.UiModeManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.sp
import androidx.tv.material3.LocalContentColor as TvLocalContentColor
import androidx.tv.material3.MaterialTheme as TvMaterialTheme
import androidx.tv.material3.Typography as TvTypography
import androidx.tv.material3.darkColorScheme as tvDarkColorScheme
import me.aashishvanand.speed.engine.QualityGrade

val CfOrange = Color(0xFFF6821F)
val DownloadBlue = Color(0xFF2F7CF6)
val UploadPurple = Color(0xFF9B51E0)

/** Android TV / Google TV: a 10-foot layout and D-pad input, whatever the window size. */
val LocalIsTv = staticCompositionLocalOf { false }

/** The system's "Remove animations" setting: number and title changes become instant. */
val LocalReduceMotion = staticCompositionLocalOf { false }

/** Android 14+ contrast setting at medium or high: grade colours switch to the ≥ 7:1 set. */
val LocalHighContrast = staticCompositionLocalOf { false }

fun Context.isTelevision(): Boolean {
    val uiMode = getSystemService(UiModeManager::class.java)
    return uiMode?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION ||
        packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
}

private fun Context.animationsRemoved(): Boolean =
    Settings.Global.getFloat(contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f

private fun Context.highContrast(): Boolean {
    if (Build.VERSION.SDK_INT < 34) return false
    return (getSystemService(UiModeManager::class.java)?.contrast ?: 0f) >= 0.5f
}

private val LightColors = lightColorScheme(
    primary = Color(0xFFB34E00),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFDBC8),
    onPrimaryContainer = Color(0xFF341000),
    secondary = DownloadBlue
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFFFB68D),
    onPrimary = Color(0xFF552000),
    primaryContainer = Color(0xFF7A3000),
    onPrimaryContainer = Color(0xFFFFDBC8),
    secondary = Color(0xFF9CC2FF)
)

private val TvDarkColors = tvDarkColorScheme(
    primary = Color(0xFFFFB68D),
    onPrimary = Color(0xFF552000),
    primaryContainer = Color(0xFF7A3000),
    onPrimaryContainer = Color(0xFFFFDBC8),
    secondary = Color(0xFF9CC2FF)
)

private val TvTypography = TvTypography().let { base ->
    base.copy(
        bodyMedium = base.bodyLarge,
        bodyLarge = base.titleMedium.copy(fontSize = 20.sp),
        labelLarge = base.titleMedium,
        titleMedium = base.titleLarge,
        titleLarge = base.headlineSmall,
        headlineSmall = base.headlineMedium
    )
}

@Composable
fun EdgeSpeedTheme(isTv: Boolean = LocalContext.current.let { remember(it) { it.isTelevision() } }, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val dark = isSystemInDarkTheme()
    // Read on each configuration change, which the settings toggles cause.
    val configuration = LocalConfiguration.current
    val reduceMotion = remember(context, configuration) { context.animationsRemoved() }
    val highContrast = remember(context, configuration) { context.highContrast() }
    val colors: ColorScheme = when {
        // Material You colours on phones and tablets; TV keeps the fixed palette.
        Build.VERSION.SDK_INT >= 31 && !isTv && !highContrast -> if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)

        dark || isTv -> DarkColors

        else -> LightColors
    }
    val base = Typography()
    // TV is read from across the room: everything one step larger.
    val typography = if (isTv) {
        base.copy(
            bodyMedium = base.bodyLarge,
            bodyLarge = base.titleMedium.copy(fontSize = 20.sp),
            labelLarge = base.titleMedium,
            titleMedium = base.titleLarge,
            titleLarge = base.headlineSmall,
            headlineSmall = base.headlineMedium
        )
    } else {
        base
    }
    CompositionLocalProvider(
        LocalIsTv provides isTv,
        LocalReduceMotion provides reduceMotion,
        LocalHighContrast provides highContrast
    ) {
        if (isTv) {
            TvMaterialTheme(colorScheme = TvDarkColors, typography = TvTypography) {
                MaterialTheme(colorScheme = colors, typography = typography, content = content)
            }
        } else {
            MaterialTheme(colorScheme = colors, typography = typography, content = content)
        }
    }
}

/**
 * Lets shared Material 3 `Text`/`Icon` children inside `androidx.tv.material3`
 * interactive containers inherit the TV component's animated/focused content color.
 */
@Composable
internal fun BridgeTvContentColor(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalContentColor provides TvLocalContentColor.current, content = content)
}

/**
 * Grade text colours, ported from the iOS `QualityGradeColor`. Light mode uses
 * darker shades that clear 4.5:1 on a light card; high contrast darkens them
 * further (≥ 7:1) in light mode and switches to paler ones in dark mode. The
 * grade is always a word too, so colour is never the only cue.
 */
fun QualityGrade.textColor(dark: Boolean, highContrast: Boolean): Color = when {
    // Light: ≥ 4.5:1 on white.
    !dark && !highContrast -> when (this) {
        QualityGrade.GREAT -> Color(0.11f, 0.48f, 0.20f)

        // 5.4:1
        QualityGrade.GOOD -> Color(0.00f, 0.35f, 0.72f)

        // 6.7:1
        QualityGrade.AVERAGE -> Color(0.55f, 0.40f, 0.00f)

        // 5.2:1
        QualityGrade.POOR -> Color(0.70f, 0.28f, 0.00f)

        // 5.5:1
        QualityGrade.BAD -> Color(0.75f, 0.10f, 0.10f) // 6.2:1
    }

    // Light, high contrast: ≥ 7:1 on white.
    !dark -> when (this) {
        QualityGrade.GREAT -> Color(0.05f, 0.35f, 0.12f)

        // 8.5:1
        QualityGrade.GOOD -> Color(0.00f, 0.26f, 0.58f)

        // 9.5:1
        QualityGrade.AVERAGE -> Color(0.42f, 0.30f, 0.00f)

        // 7.9:1
        QualityGrade.POOR -> Color(0.55f, 0.20f, 0.00f)

        // 8.1:1
        QualityGrade.BAD -> Color(0.60f, 0.05f, 0.05f) // 8.7:1
    }

    // Dark: ≥ 4.5:1 on the dark card.
    !highContrast -> when (this) {
        QualityGrade.GREAT -> Color(0xFF30D158)
        QualityGrade.GOOD -> Color(0xFF64A8FF)
        QualityGrade.AVERAGE -> Color(0xFFFFD60A)
        QualityGrade.POOR -> Color(0xFFFF9F0A)
        QualityGrade.BAD -> Color(0xFFFF6961)
    }

    // Dark, high contrast: ≥ 7:1 on #2C2C2E.
    else -> when (this) {
        QualityGrade.GREAT -> Color(52, 222, 94)

        // 7.8:1
        QualityGrade.GOOD -> Color(135, 195, 255)

        // 7.5:1
        QualityGrade.AVERAGE -> Color(255, 224, 80)

        // 10.6:1
        QualityGrade.POOR -> Color(255, 190, 100)

        // 8.5:1
        QualityGrade.BAD -> Color(255, 160, 150) // 7.1:1
    }
}
