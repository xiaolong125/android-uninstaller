package io.github.xiaolong125.uninstaller.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

@Immutable
data class TaperColors(
    val isDark: Boolean,
    val skyTop: Color,
    val skyMid: Color,
    val canvas: Color,
    val surface: Color,
    val surfaceMuted: Color,
    val ink: Color,
    val text: Color,
    val secondary: Color,
    val tertiary: Color,
    val hairline: Color,
    val blue: Color,
    val tick: Color,
    val blueWash: Color,
    val blueSoft: Color,
    val shadow: Color,
    val mint: Color,
    val amber: Color,
    val danger: Color,
    val dangerWash: Color,
)

private val LightTaperColors = TaperColors(
    isDark = false,
    skyTop = Color(0xFF9EC6F8),
    skyMid = Color(0xFFD3E4F8),
    canvas = Color(0xFFF1F2F5),
    surface = Color(0xFFFFFFFF),
    surfaceMuted = Color(0xFFF6F7FA),
    ink = Color(0xFF0A0B0F),
    text = Color(0xFF24262C),
    secondary = Color(0xFF70747E),
    tertiary = Color(0xFFA9ADB6),
    hairline = Color(0xFFDFE1E6),
    blue = Color(0xFF0A7AFF),
    tick = Color(0xFF1C8FE6),
    blueWash = Color(0xFFE4EFFD),
    blueSoft = Color(0xFFBBD6F7),
    shadow = Color(0xFF1F3A5F),
    mint = Color(0xFF22B573),
    amber = Color(0xFFE89A1C),
    danger = Color(0xFFD92D20),
    dangerWash = Color(0xFFFEECEB),
)

private val DarkTaperColors = TaperColors(
    isDark = true,
    skyTop = Color(0xFF14325C),
    skyMid = Color(0xFF0F1F38),
    canvas = Color(0xFF0B0C10),
    surface = Color(0xFF1A1C22),
    surfaceMuted = Color(0xFF14161B),
    ink = Color(0xFFF5F6F8),
    text = Color(0xFFDCDEE3),
    secondary = Color(0xFF9498A2),
    tertiary = Color(0xFF5F636D),
    hairline = Color(0xFF2A2D35),
    blue = Color(0xFF2E8FFF),
    tick = Color(0xFF4AA8F0),
    blueWash = Color(0xFF15263F),
    blueSoft = Color(0xFF24456F),
    shadow = Color(0xFF000000),
    mint = Color(0xFF35C987),
    amber = Color(0xFFF0AD3D),
    danger = Color(0xFFF04438),
    dangerWash = Color(0xFF331616),
)

val LocalTaperColors = staticCompositionLocalOf { LightTaperColors }

private val LightScheme = lightColorScheme(
    primary = LightTaperColors.blue,
    onPrimary = Color.White,
    primaryContainer = LightTaperColors.blueWash,
    onPrimaryContainer = LightTaperColors.ink,
    secondary = LightTaperColors.tick,
    secondaryContainer = LightTaperColors.surface,
    onSecondaryContainer = LightTaperColors.ink,
    background = LightTaperColors.canvas,
    onBackground = LightTaperColors.ink,
    surface = LightTaperColors.surface,
    onSurface = LightTaperColors.ink,
    surfaceVariant = LightTaperColors.surfaceMuted,
    onSurfaceVariant = LightTaperColors.secondary,
    outline = LightTaperColors.hairline,
    error = LightTaperColors.danger,
)

private val DarkScheme = darkColorScheme(
    primary = DarkTaperColors.blue,
    onPrimary = Color.White,
    primaryContainer = DarkTaperColors.blueWash,
    onPrimaryContainer = DarkTaperColors.ink,
    secondary = DarkTaperColors.tick,
    secondaryContainer = DarkTaperColors.surface,
    onSecondaryContainer = DarkTaperColors.ink,
    background = DarkTaperColors.canvas,
    onBackground = DarkTaperColors.ink,
    surface = DarkTaperColors.surface,
    onSurface = DarkTaperColors.ink,
    surfaceVariant = DarkTaperColors.surfaceMuted,
    onSurfaceVariant = DarkTaperColors.secondary,
    outline = DarkTaperColors.hairline,
    error = DarkTaperColors.danger,
)

@Composable
fun UninstallerTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val taperColors = if (darkTheme) DarkTaperColors else LightTaperColors
    CompositionLocalProvider(LocalTaperColors provides taperColors) {
        MaterialTheme(
            colorScheme = if (darkTheme) DarkScheme else LightScheme,
            content = content,
        )
    }
}

@Composable
fun SkyWashBackground(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val colors = LocalTaperColors.current
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(colors.canvas),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(420.dp)
                .background(
                    Brush.verticalGradient(
                        0.0f to colors.skyTop,
                        0.42f to colors.skyMid,
                        1.0f to colors.canvas,
                    ),
                ),
        )
        content()
    }
}

@Composable
fun LiftedCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 18.dp,
    content: @Composable BoxScope.() -> Unit,
) {
    val colors = LocalTaperColors.current
    val shape = RoundedCornerShape(cornerRadius)
    Surface(
        modifier = modifier
            .shadow(
                elevation = if (colors.isDark) 4.dp else 10.dp,
                shape = shape,
                ambientColor = colors.shadow.copy(alpha = if (colors.isDark) 0.4f else 0.14f),
                spotColor = colors.shadow.copy(alpha = if (colors.isDark) 0.4f else 0.14f),
            )
            .border(
                width = 1.dp,
                color = colors.hairline.copy(alpha = if (colors.isDark) 0.9f else 0.45f),
                shape = shape,
            ),
        shape = shape,
        color = colors.surface,
    ) {
        Box(content = content)
    }
}

@Composable
fun CircleActionButton(
    icon: ImageVector,
    contentDescription: String,
    enabled: Boolean = true,
    tint: Color? = null,
    onClick: () -> Unit,
) {
    val colors = LocalTaperColors.current
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .shadow(
                    elevation = if (colors.isDark) 3.dp else 8.dp,
                    shape = CircleShape,
                    ambientColor = colors.shadow.copy(alpha = 0.18f),
                    spotColor = colors.shadow.copy(alpha = 0.18f),
                )
                .background(colors.surface, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = (tint ?: colors.ink).copy(alpha = if (enabled) 1f else 0.4f),
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
fun GradientAppTile(
    icon: ImageVector,
    size: Dp = 44.dp,
    warm: Boolean = false,
    mint: Boolean = false,
) {
    val colors = LocalTaperColors.current
    val brush = when {
        mint -> Brush.linearGradient(listOf(colors.mint, colors.mint.copy(alpha = 0.72f)))
        warm -> Brush.linearGradient(listOf(colors.amber, colors.amber.copy(alpha = 0.72f)))
        else -> Brush.linearGradient(listOf(colors.blue, colors.tick))
    }
    Box(
        modifier = Modifier
            .size(size)
            .clip(RoundedCornerShape(size * 0.24f))
            .background(brush),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier.size(size * 0.46f),
        )
    }
}

object AppIcons {
    val Shield: ImageVector by lazy {
        ImageVector.Builder(
            name = "Shield",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(12f, 3f)
                lineTo(4.5f, 6.2f)
                verticalLineTo(11.4f)
                curveTo(4.5f, 16.3f, 7.7f, 20.4f, 12f, 21.6f)
                curveTo(16.3f, 20.4f, 19.5f, 16.3f, 19.5f, 11.4f)
                verticalLineTo(6.2f)
                close()
            }
        }.build()
    }

    val Terminal: ImageVector by lazy {
        ImageVector.Builder(
            name = "Terminal",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(4f, 5f)
                horizontalLineTo(20f)
                arcTo(1.5f, 1.5f, 0f, false, true, 21.5f, 6.5f)
                verticalLineTo(17.5f)
                arcTo(1.5f, 1.5f, 0f, false, true, 20f, 19f)
                horizontalLineTo(4f)
                arcTo(1.5f, 1.5f, 0f, false, true, 2.5f, 17.5f)
                verticalLineTo(6.5f)
                arcTo(1.5f, 1.5f, 0f, false, true, 4f, 5f)
                close()
                moveTo(6.5f, 9.5f)
                lineTo(10f, 12.5f)
                lineTo(6.5f, 15.5f)
                moveTo(12.5f, 15.5f)
                horizontalLineTo(17.5f)
            }
        }.build()
    }

    val People: ImageVector by lazy {
        ImageVector.Builder(
            name = "People",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(9f, 11f)
                arcTo(3.2f, 3.2f, 0f, true, true, 9f, 4.6f)
                arcTo(3.2f, 3.2f, 0f, true, true, 9f, 11f)
                close()
                moveTo(3.5f, 19.2f)
                curveTo(3.5f, 16.4f, 6.0f, 14.5f, 9f, 14.5f)
                curveTo(12.0f, 14.5f, 14.5f, 16.4f, 14.5f, 19.2f)
                moveTo(16.2f, 11.2f)
                arcTo(2.5f, 2.5f, 0f, true, true, 16.2f, 6.2f)
                moveTo(16.8f, 14.8f)
                curveTo(18.9f, 15.2f, 20.5f, 16.8f, 20.5f, 19.2f)
            }
        }.build()
    }

    val Restore: ImageVector by lazy {
        ImageVector.Builder(
            name = "Restore",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(4.5f, 9.5f)
                verticalLineTo(5f)
                moveTo(4.5f, 9.5f)
                horizontalLineTo(9f)
                moveTo(4.8f, 9.2f)
                curveTo(6.0f, 6.2f, 8.8f, 4.2f, 12.2f, 4.2f)
                curveTo(16.6f, 4.2f, 20.0f, 7.7f, 20.0f, 12.0f)
                curveTo(20.0f, 16.3f, 16.5f, 19.8f, 12.2f, 19.8f)
                curveTo(8.5f, 19.8f, 5.5f, 17.3f, 4.6f, 13.9f)
            }
        }.build()
    }
}
