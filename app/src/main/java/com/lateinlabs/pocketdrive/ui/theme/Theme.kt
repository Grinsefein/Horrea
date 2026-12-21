package com.lateinlabs.pocketdrive.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback

@Immutable
data class DriveExtendedColors(
    val docBlue: Color,
    val docBlueContainer: Color,
    val pdfRed: Color,
    val pdfRedContainer: Color,
    val mediaPurple: Color,
    val mediaPurpleContainer: Color,
    val sheetGreen: Color,
    val sheetGreenContainer: Color,
    val starAmber: Color,
    val starAmberContainer: Color,
    val folderGray: Color,
    val folderContainer: Color,
    val surfaceNav: Color,
    val surfaceCard: Color,
    val surfaceLowest: Color
)

private val LightDriveExtendedColors = DriveExtendedColors(
    docBlue = FileBlueTint,
    docBlueContainer = Color(0xFFD3E3FD),
    pdfRed = FileRedPdfTint,
    pdfRedContainer = Color(0xFFFCE8E6),
    mediaPurple = FilePurpleMediaTint,
    mediaPurpleContainer = Color(0xFFF3E8FD),
    sheetGreen = FileGreenAudioSheetTint,
    sheetGreenContainer = Color(0xFFE6F4EA),
    starAmber = FileAmberArchiveStarTint,
    starAmberContainer = Color(0xFFFEF7E0),
    folderGray = FolderNeutralTintLight,
    folderContainer = Color(0xFFE9EEF6),
    surfaceNav = DriveSurfaceContainerLight,
    surfaceCard = DriveSurfaceContainerHighLight,
    surfaceLowest = DriveSurfaceContainerLowestLight
)

private val DarkDriveExtendedColors = DriveExtendedColors(
    docBlue = DriveBlueDark,
    docBlueContainer = Color(0xFF1E3A5F),
    pdfRed = Color(0xFFF28B82),
    pdfRedContainer = Color(0xFF4A211F),
    mediaPurple = Color(0xFFD7AEFB),
    mediaPurpleContainer = Color(0xFF3C2554),
    sheetGreen = DriveTertiaryDark,
    sheetGreenContainer = Color(0xFF153822),
    starAmber = Color(0xFFFDD663),
    starAmberContainer = Color(0xFF423514),
    folderGray = FolderNeutralTintDark,
    folderContainer = Color(0xFF282A2C),
    surfaceNav = DriveSurfaceContainerDark,
    surfaceCard = DriveSurfaceContainerHighDark,
    surfaceLowest = DriveSurfaceContainerLowestDark
)

val LocalDriveColors = staticCompositionLocalOf { LightDriveExtendedColors }
val LocalDriveHapticsEnabled = staticCompositionLocalOf { true }

@Composable
fun rememberDriveHapticFeedback(): (HapticFeedbackType) -> Unit {
    val hapticsEnabled = LocalDriveHapticsEnabled.current
    val haptic = LocalHapticFeedback.current
    return { type ->
        if (hapticsEnabled) {
            haptic.performHapticFeedback(type)
        }
    }
}

private val DarkColorScheme = darkColorScheme(
    primary = DriveBlueDark,
    onPrimary = DriveOnBlueDark,
    primaryContainer = DriveBlueContainerDark,
    onPrimaryContainer = DriveOnBlueContainerDark,
    secondary = DriveSecondaryDark,
    onSecondary = DriveOnSecondaryDark,
    secondaryContainer = DriveSecondaryContainerDark,
    onSecondaryContainer = DriveOnSecondaryContainerDark,
    tertiary = DriveTertiaryDark,
    onTertiary = DriveOnTertiaryDark,
    tertiaryContainer = DriveTertiaryContainerDark,
    onTertiaryContainer = DriveOnTertiaryContainerDark,
    background = DriveBackgroundDark,
    onBackground = DriveOnSurfaceDark,
    surface = DriveSurfaceDark,
    onSurface = DriveOnSurfaceDark,
    surfaceBright = DriveSurfaceBrightDark,
    surfaceDim = DriveSurfaceDimDark,
    surfaceVariant = DriveSurfaceContainerHighDark,
    onSurfaceVariant = DriveOnSurfaceVariantDark,
    surfaceContainerLowest = DriveSurfaceContainerLowestDark,
    surfaceContainerLow = DriveSurfaceContainerLowDark,
    surfaceContainer = DriveSurfaceContainerDark,
    surfaceContainerHigh = DriveSurfaceContainerHighDark,
    surfaceContainerHighest = DriveSurfaceContainerHighestDark,
    outline = DriveOutlineDark,
    outlineVariant = DriveOutlineVariantDark,
    error = DriveErrorDark,
    onError = DriveOnErrorDark,
    errorContainer = DriveErrorContainerDark,
    onErrorContainer = DriveOnErrorContainerDark
)

private val LightColorScheme = lightColorScheme(
    primary = DriveBlueLight,
    onPrimary = DriveOnBlueLight,
    primaryContainer = DriveBlueContainerLight,
    onPrimaryContainer = DriveOnBlueContainerLight,
    secondary = DriveSecondaryLight,
    onSecondary = DriveOnSecondaryLight,
    secondaryContainer = DriveSecondaryContainerLight,
    onSecondaryContainer = DriveOnSecondaryContainerLight,
    tertiary = DriveTertiaryLight,
    onTertiary = DriveOnTertiaryLight,
    tertiaryContainer = DriveTertiaryContainerLight,
    onTertiaryContainer = DriveOnTertiaryContainerLight,
    background = DriveBackgroundLight,
    onBackground = DriveOnSurfaceLight,
    surface = DriveSurfaceLight,
    onSurface = DriveOnSurfaceLight,
    surfaceBright = DriveSurfaceBrightLight,
    surfaceDim = DriveSurfaceDimLight,
    surfaceVariant = DriveSurfaceContainerHighLight,
    onSurfaceVariant = DriveOnSurfaceVariantLight,
    surfaceContainerLowest = DriveSurfaceContainerLowestLight,
    surfaceContainerLow = DriveSurfaceContainerLowLight,
    surfaceContainer = DriveSurfaceContainerLight,
    surfaceContainerHigh = DriveSurfaceContainerHighLight,
    surfaceContainerHighest = DriveSurfaceContainerHighestLight,
    outline = DriveOutlineLight,
    outlineVariant = DriveOutlineVariantLight,
    error = DriveErrorLight,
    onError = DriveOnErrorLight,
    errorContainer = DriveErrorContainerLight,
    onErrorContainer = DriveOnErrorContainerLight
)

enum class ThemeMode {
    SYSTEM,
    LIGHT,
    DARK
}

enum class ThemeColorPreset(
    val label: String,
    val primaryPreviewColor: Color,
    val secondaryPreviewColor: Color
) {
    DRIVE_BLUE("Drive Blue", Color(0xFF0B57D0), Color(0xFF146C2E)),
    DYNAMIC("Wallpaper Dynamic", Color(0xFF4285F4), Color(0xFF7B5EA7)),
    EMERALD_TEAL("Emerald & Teal", Color(0xFF0E6B47), Color(0xFF00677D)),
    VIOLET_ROSE("Violet & Berry", Color(0xFF6750A4), Color(0xFFB3266E)),
    AMBER_OCHRE("Amber & Terracotta", Color(0xFF9C4221), Color(0xFF7D5800))
}

private fun applyPresetPalette(base: ColorScheme, preset: ThemeColorPreset, darkTheme: Boolean): ColorScheme {
    return when (preset) {
        ThemeColorPreset.DRIVE_BLUE, ThemeColorPreset.DYNAMIC -> base
        ThemeColorPreset.EMERALD_TEAL -> if (darkTheme) {
            base.copy(
                primary = Color(0xFF7AD8AB),
                onPrimary = Color(0xFF003823),
                primaryContainer = Color(0xFF005135),
                onPrimaryContainer = Color(0xFF96F5C6),
                secondary = Color(0xFF81D3EB),
                onSecondary = Color(0xFF003642),
                secondaryContainer = Color(0xFF184D5B),
                onSecondaryContainer = Color(0xFFBBEFFF)
            )
        } else {
            base.copy(
                primary = Color(0xFF0E6B47),
                onPrimary = Color.White,
                primaryContainer = Color(0xFFAEF2CF),
                onPrimaryContainer = Color(0xFF002113),
                secondary = Color(0xFF00677D),
                onSecondary = Color.White,
                secondaryContainer = Color(0xFFBBEFFF),
                onSecondaryContainer = Color(0xFF001F27)
            )
        }
        ThemeColorPreset.VIOLET_ROSE -> if (darkTheme) {
            base.copy(
                primary = Color(0xFFD0BCFF),
                onPrimary = Color(0xFF381E72),
                primaryContainer = Color(0xFF4F378B),
                onPrimaryContainer = Color(0xFFEADDFF),
                secondary = Color(0xFFFFB0CE),
                onSecondary = Color(0xFF5E1138),
                secondaryContainer = Color(0xFF7B294E),
                onSecondaryContainer = Color(0xFFFFD8E6)
            )
        } else {
            base.copy(
                primary = Color(0xFF6750A4),
                onPrimary = Color.White,
                primaryContainer = Color(0xFFEADDFF),
                onPrimaryContainer = Color(0xFF21005D),
                secondary = Color(0xFFB3266E),
                onSecondary = Color.White,
                secondaryContainer = Color(0xFFFFD8E6),
                onSecondaryContainer = Color(0xFF3D0020)
            )
        }
        ThemeColorPreset.AMBER_OCHRE -> if (darkTheme) {
            base.copy(
                primary = Color(0xFFFFB59C),
                onPrimary = Color(0xFF5D1900),
                primaryContainer = Color(0xFF812809),
                onPrimaryContainer = Color(0xFFFFDBD0),
                secondary = Color(0xFFF3BF48),
                onSecondary = Color(0xFF412D00),
                secondaryContainer = Color(0xFF5E4200),
                onSecondaryContainer = Color(0xFFFFDF9B)
            )
        } else {
            base.copy(
                primary = Color(0xFF9C4221),
                onPrimary = Color.White,
                primaryContainer = Color(0xFFFFDBD0),
                onPrimaryContainer = Color(0xFF380C00),
                secondary = Color(0xFF7D5800),
                onSecondary = Color.White,
                secondaryContainer = Color(0xFFFFDF9B),
                onSecondaryContainer = Color(0xFF271900)
            )
        }
    }
}

@Composable
fun PocketDriveTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    colorPreset: ThemeColorPreset = ThemeColorPreset.DRIVE_BLUE,
    hapticsEnabled: Boolean = true,
    appLanguage: com.lateinlabs.pocketdrive.data.local.AppLanguage = com.lateinlabs.pocketdrive.data.local.AppLanguage.SYSTEM,
    content: @Composable () -> Unit
) {
    val darkTheme = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }

    val context = LocalContext.current
    val baseScheme = when {
        colorPreset == ThemeColorPreset.DYNAMIC && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> DarkColorScheme
        else -> LightColorScheme
    }
    val colorScheme = applyPresetPalette(baseScheme, colorPreset, darkTheme)
    val extendedColors = if (darkTheme) DarkDriveExtendedColors else LightDriveExtendedColors
    val strings = resolveAppStrings(appLanguage)

    CompositionLocalProvider(
        LocalDriveColors provides extendedColors,
        LocalDriveHapticsEnabled provides hapticsEnabled,
        LocalAppStrings provides strings
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            shapes = ExpressiveShapes,
            content = content
        )
    }
}
