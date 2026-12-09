package com.maxobdpro.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

object AutoColors {
    val Background = Color(0xFFEAF1FB)
    val BackgroundMid = Color(0xFFF4F7FC)
    val Surface = Color(0xB8FFFFFF)
    val SurfaceElevated = Color(0xD9FFFFFF)
    val PrimaryCyan = Color(0xFF007AFF)   // Apple System Blue
    val AccentIndigo = Color(0xFF5856D6)  // Apple System Indigo
    val OkGreen = Color(0xFF28CD41)       // Apple System Green
    val WarningAmber = Color(0xFFFF9500)  // Apple System Orange
    val FaultRed = Color(0xFFFF3B30)      // Apple System Red
    val TextPrimary = Color(0xFF0F172A)
    val TextSecondary = Color(0xFF526075)
    val Border = Color(0xCCFFFFFF)
}

private val AppleLiquidColorScheme = lightColorScheme(
    primary = AutoColors.PrimaryCyan,
    onPrimary = Color.White,
    background = AutoColors.Background,
    onBackground = AutoColors.TextPrimary,
    surface = AutoColors.Surface,
    onSurface = AutoColors.TextPrimary,
    surfaceVariant = AutoColors.SurfaceElevated,
    onSurfaceVariant = AutoColors.TextSecondary,
    error = AutoColors.FaultRed
)

@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 24.dp,
    accentBorder: Color? = null,
    content: @Composable BoxScope.() -> Unit
) {
    val shape = RoundedCornerShape(cornerRadius)
    val fillBrush = Brush.verticalGradient(
        colors = listOf(
            Color.White.copy(alpha = 0.78f),
            Color.White.copy(alpha = 0.48f)
        )
    )
    val borderBrush = if (accentBorder != null) {
        Brush.linearGradient(
            colors = listOf(
                accentBorder.copy(alpha = 0.75f),
                Color.White.copy(alpha = 0.85f),
                accentBorder.copy(alpha = 0.45f)
            )
        )
    } else {
        Brush.linearGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.95f),
                Color.White.copy(alpha = 0.40f),
                Color(0xFF93C5FD).copy(alpha = 0.55f)
            )
        )
    }

    Box(
        modifier = modifier
            .shadow(
                elevation = 10.dp,
                shape = shape,
                ambientColor = Color(0xFF64748B).copy(alpha = 0.16f),
                spotColor = Color(0xFF3B82F6).copy(alpha = 0.12f)
            )
            .clip(shape)
            .background(fillBrush)
            .border(width = 1.2.dp, brush = borderBrush, shape = shape),
        content = content
    )
}

@Composable
fun MaxOBDProTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = AppleLiquidColorScheme,
        content = content
    )
}
