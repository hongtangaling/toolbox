package com.al.jmsearcher.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

/**
 * 品牌色与表面层级。
 *
 * 关键点：页面背景与卡片容器必须拉开明度差，并配合 outlineVariant 边框，
 * 避免深色模式下卡片“融进”背景。
 */
internal val LightColors = lightColorScheme(
    primary = Color(0xFF0F766E),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFCCFBF1),
    onPrimaryContainer = Color(0xFF134E4A),
    secondary = Color(0xFF4F46E5),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFE0E7FF),
    onSecondaryContainer = Color(0xFF312E81),
    tertiary = Color(0xFFB45309),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFFEF3C7),
    onTertiaryContainer = Color(0xFF78350F),

    background = Color(0xFFEEF2F9),
    onBackground = Color(0xFF0F172A),
    surface = Color(0xFFEEF2F9),
    onSurface = Color(0xFF0F172A),
    surfaceVariant = Color(0xFFE3E9F2),
    onSurfaceVariant = Color(0xFF52606F),

    // 卡片使用 surfaceContainerLow（白色），页面使用 surface（浅灰蓝）
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFFFFFF),
    surfaceContainer = Color(0xFFF7FAFD),
    surfaceContainerHigh = Color(0xFFE3E9F2),
    surfaceContainerHighest = Color(0xFFDCE4EF),

    outline = Color(0xFFC3CEDD),
    outlineVariant = Color(0xFFDDE5F0),
    error = Color(0xFFDC2626),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFEE2E2),
    onErrorContainer = Color(0xFF7F1D1D),
)

internal val DarkColors = darkColorScheme(
    primary = Color(0xFF5EEAD4),
    onPrimary = Color(0xFF042F2E),
    primaryContainer = Color(0xFF115E59),
    onPrimaryContainer = Color(0xFFCCFBF1),
    secondary = Color(0xFFA5B4FC),
    onSecondary = Color(0xFF1E1B4B),
    secondaryContainer = Color(0xFF312E81),
    onSecondaryContainer = Color(0xFFE0E7FF),
    tertiary = Color(0xFFFCD34D),
    onTertiary = Color(0xFF422006),
    tertiaryContainer = Color(0xFF78350F),
    onTertiaryContainer = Color(0xFFFEF3C7),

    background = Color(0xFF0B1220),
    onBackground = Color(0xFFF1F5F9),
    surface = Color(0xFF0B1220),
    onSurface = Color(0xFFF1F5F9),
    surfaceVariant = Color(0xFF1E293B),
    onSurfaceVariant = Color(0xFFA7B4C6),

    // 卡片 #151F2E，与页面 #0B1220 有明确层次
    surfaceContainerLowest = Color(0xFF080E18),
    surfaceContainerLow = Color(0xFF151F2E),
    surfaceContainer = Color(0xFF192434),
    surfaceContainerHigh = Color(0xFF1F2B3D),
    surfaceContainerHighest = Color(0xFF263449),

    outline = Color(0xFF4A5A72),
    outlineVariant = Color(0xFF2C3A4E),
    error = Color(0xFFFCA5A5),
    onError = Color(0xFF450A0A),
    errorContainer = Color(0xFF7F1D1D),
    onErrorContainer = Color(0xFFFEE2E2),
)