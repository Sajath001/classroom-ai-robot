package com.classroomrobot.app.ui.components

import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.classroomrobot.app.ui.theme.LocalRobotPalette

@Composable
fun GlossyBackground(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val p = LocalRobotPalette.current
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(colors = listOf(p.bgTop, p.bgMid, p.bgBot)))
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(p.orbPrimary, Color.Transparent),
                    center = Offset(w * 0.12f, h * 0.10f),
                    radius = w * 0.72f
                ),
                center = Offset(w * 0.12f, h * 0.10f),
                radius = w * 0.72f
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(p.orbSecondary, Color.Transparent),
                    center = Offset(w * 0.88f, h * 0.52f),
                    radius = w * 0.68f
                ),
                center = Offset(w * 0.88f, h * 0.52f),
                radius = w * 0.68f
            )
        }
        content()
    }
}

@Composable
fun GlossyCard(
    modifier: Modifier = Modifier,
    accentColor: Color? = null,
    cornerRadius: Dp = 18.dp,
    contentPadding: Dp = 16.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    val p = LocalRobotPalette.current
    val shape = RoundedCornerShape(cornerRadius)
    val tint = accentColor ?: p.accent

    val baseFill = if (accentColor != null) {
        Brush.verticalGradient(
            colors = listOf(
                accentColor.copy(alpha = if (p.isDark) 0.14f else 0.07f),
                p.cardSurface
            )
        )
    } else {
        Brush.verticalGradient(colors = listOf(p.cardSurface, p.cardSurfaceElevated))
    }

    val sheenBrush = Brush.verticalGradient(
        colors = listOf(
            Color.White.copy(alpha = if (p.isDark) 0.08f else 0.60f),
            Color.Transparent
        )
    )
    val borderBrush = Brush.linearGradient(
        colors = listOf(
            if (p.isDark) Color.White.copy(alpha = 0.14f) else Color.White,
            tint.copy(alpha = if (p.isDark) 0.36f else 0.28f),
            p.borderSubtle
        )
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .shadow(
                elevation = if (p.isDark) 2.dp else 4.dp,
                shape = shape,
                ambientColor = tint.copy(alpha = 0.14f),
                spotColor = tint.copy(alpha = 0.18f)
            )
            .clip(shape)
            .background(baseFill)
            .background(sheenBrush)
            .border(width = 1.dp, brush = borderBrush, shape = shape)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(contentPadding),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            content = content
        )
    }
}

@Composable
fun GlossyButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    gradientColors: List<Color>? = null,
    contentColor: Color? = null,
    icon: ImageVector? = null
) {
    val p = LocalRobotPalette.current
    val colors = gradientColors ?: if (p.isDark) {
        listOf(p.accent, p.accentDeep)
    } else {
        listOf(Color(0xFFEA580C), p.accent)
    }
    val resolvedContentColor = contentColor ?: p.onAccentButton
    val shape = RoundedCornerShape(14.dp)
    val gradBrush = Brush.horizontalGradient(
        colors = if (enabled) colors else listOf(p.progressTrack, p.borderSubtle)
    )
    val highlightBrush = Brush.verticalGradient(
        colors = listOf(Color.White.copy(alpha = 0.26f), Color.Transparent)
    )

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .height(48.dp)
            .shadow(
                elevation = if (enabled && !p.isDark) 3.dp else 0.dp,
                shape = shape,
                ambientColor = colors.first().copy(alpha = 0.2f),
                spotColor = colors.last().copy(alpha = 0.22f)
            )
            .clip(shape)
            .alpha(if (enabled) 1f else 0.65f)
            .background(gradBrush)
            .background(highlightBrush)
            .border(
                1.dp,
                Color.White.copy(alpha = if (enabled) 0.40f else 0.12f),
                shape
            )
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (enabled) resolvedContentColor else p.textMuted,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
            }
            Text(
                text = text,
                color = if (enabled) resolvedContentColor else p.textMuted,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                maxLines = 1
            )
        }
    }
}

@Composable
fun StatusPill(label: String, color: Color, showDot: Boolean = false) {
    val p = LocalRobotPalette.current
    val shape = RoundedCornerShape(50)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .clip(shape)
            .background(color.copy(alpha = if (p.isDark) 0.18f else 0.12f))
            .border(1.dp, color.copy(alpha = 0.38f), shape)
            .padding(horizontal = 10.dp, vertical = 4.dp)
    ) {
        if (showDot) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(color.copy(alpha = 0.25f))
            ) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(color)
                )
            }
            Spacer(modifier = Modifier.width(6.dp))
        }
        Text(
            text = label,
            color = color,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
    }
}

@Composable
fun Base64SnapshotImage(base64: String, modifier: Modifier = Modifier) {
    val p = LocalRobotPalette.current
    val imageBitmap = remember(base64) {
        if (base64.isBlank()) null
        else runCatching {
            val bytes = Base64.decode(base64, Base64.DEFAULT)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
        }.getOrNull()
    }

    if (imageBitmap != null) {
        val shape = RoundedCornerShape(12.dp)
        Image(
            bitmap = imageBitmap,
            contentDescription = "Robot Camera Snapshot",
            contentScale = ContentScale.Crop,
            modifier = modifier
                .fillMaxWidth()
                .height(170.dp)
                .clip(shape)
                .border(1.dp, p.accent.copy(alpha = 0.35f), shape)
        )
    }
}

@Composable
fun SectionHeader(title: String, subtitle: String? = null) {
    val p = LocalRobotPalette.current
    Column(modifier = Modifier.padding(top = 4.dp, bottom = 2.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = p.textPrimary
        )
        if (!subtitle.isNullOrBlank()) {
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = p.textMuted
            )
        }
    }
}
