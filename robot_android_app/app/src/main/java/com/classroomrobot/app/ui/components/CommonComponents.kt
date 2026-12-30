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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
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
                    center = Offset(w * 0.10f, h * 0.08f),
                    radius = w * 0.75f
                ),
                center = Offset(w * 0.10f, h * 0.08f),
                radius = w * 0.75f
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(p.orbSecondary, Color.Transparent),
                    center = Offset(w * 0.90f, h * 0.56f),
                    radius = w * 0.68f
                ),
                center = Offset(w * 0.90f, h * 0.56f),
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
    cornerRadius: Dp = 20.dp,
    contentPadding: Dp = 16.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    val p = LocalRobotPalette.current
    val shape = RoundedCornerShape(cornerRadius)
    val tint = accentColor ?: p.accent

    val baseFill = if (accentColor != null) {
        Brush.verticalGradient(
            colors = listOf(
                accentColor.copy(alpha = if (p.isDark) 0.14f else 0.06f),
                p.cardSurface
            )
        )
    } else {
        Brush.verticalGradient(colors = listOf(p.cardSurface, p.cardSurfaceElevated))
    }

    val sheenBrush = Brush.verticalGradient(
        colors = listOf(
            Color.White.copy(alpha = if (p.isDark) 0.07f else 0.65f),
            Color.Transparent
        )
    )
    val borderBrush = Brush.linearGradient(
        colors = listOf(
            if (p.isDark) Color.White.copy(alpha = 0.14f) else Color.White,
            tint.copy(alpha = if (p.isDark) 0.34f else 0.24f),
            p.borderSubtle
        )
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .shadow(
                elevation = if (p.isDark) 2.dp else 5.dp,
                shape = shape,
                ambientColor = tint.copy(alpha = 0.12f),
                spotColor = tint.copy(alpha = 0.16f)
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
    loading: Boolean = false,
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
    val active = enabled && !loading
    val gradBrush = Brush.horizontalGradient(
        colors = if (active) colors else listOf(p.progressTrack, p.borderSubtle)
    )
    val highlightBrush = Brush.verticalGradient(
        colors = listOf(Color.White.copy(alpha = 0.28f), Color.Transparent)
    )

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .height(50.dp)
            .shadow(
                elevation = if (active && !p.isDark) 4.dp else 0.dp,
                shape = shape,
                ambientColor = colors.first().copy(alpha = 0.22f),
                spotColor = colors.last().copy(alpha = 0.24f)
            )
            .clip(shape)
            .alpha(if (active) 1f else 0.68f)
            .background(gradBrush)
            .background(highlightBrush)
            .border(1.dp, Color.White.copy(alpha = if (active) 0.42f else 0.12f), shape)
            .clickable(enabled = active, onClick = onClick)
            .padding(horizontal = 16.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            if (loading) {
                CircularProgressIndicator(
                    strokeWidth = 2.dp,
                    color = resolvedContentColor,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
            } else if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (active) resolvedContentColor else p.textMuted,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
            }
            Text(
                text = text,
                color = if (active) resolvedContentColor else p.textMuted,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun IconBadge(
    icon: ImageVector,
    tint: Color,
    size: Dp = 42.dp
) {
    val p = LocalRobotPalette.current
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(size)
            .clip(RoundedCornerShape(12.dp))
            .background(tint.copy(alpha = if (p.isDark) 0.18f else 0.12f))
            .border(1.dp, tint.copy(alpha = 0.30f), RoundedCornerShape(12.dp))
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(size * 0.54f)
        )
    }
}

@Composable
fun KpiMetricTile(
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier,
    sublabel: String? = null
) {
    val p = LocalRobotPalette.current
    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier = modifier
            .clip(shape)
            .background(accent.copy(alpha = if (p.isDark) 0.12f else 0.07f))
            .border(1.dp, accent.copy(alpha = 0.24f), shape)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = label.uppercase(),
            style = MaterialTheme.typography.labelSmall,
            color = p.textMuted,
            maxLines = 1
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.ExtraBold,
            color = accent,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (!sublabel.isNullOrBlank()) {
            Text(
                text = sublabel,
                style = MaterialTheme.typography.labelSmall,
                color = p.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun StepProgressRow(
    steps: List<String>,
    completedSteps: Int,
    activeStep: Int
) {
    val p = LocalRobotPalette.current
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        steps.forEachIndexed { index, label ->
            val stepNum = index + 1
            val isDone = stepNum <= completedSteps
            val isActive = stepNum == activeStep && !isDone
            val color = when {
                isDone -> p.success
                isActive -> p.accent
                else -> p.textMuted
            }
            Column(
                modifier = Modifier.weight(1f),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(
                            if (isDone || isActive) color else p.progressTrack
                        )
                )
                Text(
                    text = "$stepNum. $label",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (isDone || isActive) FontWeight.Bold else FontWeight.Medium,
                    color = color,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
fun EmptyStateCard(
    icon: ImageVector,
    title: String,
    subtitle: String
) {
    val p = LocalRobotPalette.current
    GlossyCard(contentPadding = 24.dp) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            IconBadge(icon = icon, tint = p.accent, size = 52.dp)
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = p.textPrimary,
                textAlign = TextAlign.Center
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = p.textMuted,
                textAlign = TextAlign.Center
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
        val shape = RoundedCornerShape(14.dp)
        Image(
            bitmap = imageBitmap,
            contentDescription = "Robot Camera Snapshot",
            contentScale = ContentScale.Crop,
            modifier = modifier
                .fillMaxWidth()
                .height(175.dp)
                .clip(shape)
                .border(1.dp, p.accent.copy(alpha = 0.35f), shape)
        )
    }
}

@Composable
fun SectionHeader(title: String, subtitle: String? = null) {
    val p = LocalRobotPalette.current
    Column(modifier = Modifier.padding(top = 6.dp, bottom = 2.dp)) {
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
