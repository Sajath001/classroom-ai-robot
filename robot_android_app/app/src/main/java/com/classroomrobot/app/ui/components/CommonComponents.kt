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
import com.classroomrobot.app.ui.theme.*

@Composable
fun GlossyBackground(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(WarmWhiteTop, WarmWhiteMid, WarmWhiteBot)
                )
            )
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(OrangePrimary.copy(alpha = 0.16f), Color.Transparent),
                    center = Offset(w * 0.14f, h * 0.12f),
                    radius = w * 0.72f
                ),
                center = Offset(w * 0.14f, h * 0.12f),
                radius = w * 0.72f
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(OrangeLight.copy(alpha = 0.14f), Color.Transparent),
                    center = Offset(w * 0.88f, h * 0.48f),
                    radius = w * 0.68f
                ),
                center = Offset(w * 0.88f, h * 0.48f),
                radius = w * 0.68f
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(AmberWarn.copy(alpha = 0.10f), Color.Transparent),
                    center = Offset(w * 0.22f, h * 0.88f),
                    radius = w * 0.65f
                ),
                center = Offset(w * 0.22f, h * 0.88f),
                radius = w * 0.65f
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
    contentPadding: Dp = 14.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = RoundedCornerShape(cornerRadius)
    val tintColor = accentColor ?: OrangePrimary
    val baseFill = if (accentColor != null) {
        Brush.verticalGradient(
            colors = listOf(
                accentColor.copy(alpha = 0.08f),
                Color.White.copy(alpha = 0.92f),
                Color(0xF5FFFBF7)
            )
        )
    } else {
        Brush.verticalGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.94f),
                Color(0xF2FFFBF7)
            )
        )
    }
    val sheenBrush = Brush.verticalGradient(
        colors = listOf(
            Color.White.copy(alpha = 0.65f),
            Color.White.copy(alpha = 0.12f),
            Color.Transparent
        )
    )
    val borderBrush = Brush.linearGradient(
        colors = listOf(
            Color.White,
            tintColor.copy(alpha = 0.35f),
            tintColor.copy(alpha = 0.15f)
        )
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .shadow(
                elevation = 4.dp,
                shape = shape,
                ambientColor = OrangePrimary.copy(alpha = 0.12f),
                spotColor = OrangeDeep.copy(alpha = 0.16f)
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
            verticalArrangement = Arrangement.spacedBy(8.dp),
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
    gradientColors: List<Color> = listOf(OrangeLight, OrangeDeep),
    contentColor: Color = Color.White,
    icon: ImageVector? = null
) {
    val shape = RoundedCornerShape(14.dp)
    val gradBrush = Brush.horizontalGradient(
        colors = if (enabled) gradientColors else listOf(Color(0xFFE2E8F0), Color(0xFFCBD5E1))
    )
    val highlightBrush = Brush.verticalGradient(
        colors = listOf(
            Color.White.copy(alpha = 0.32f),
            Color.Transparent
        )
    )
    val borderBrush = Brush.verticalGradient(
        colors = listOf(
            Color.White.copy(alpha = if (enabled) 0.65f else 0.25f),
            OrangeDeep.copy(alpha = if (enabled) 0.25f else 0.10f)
        )
    )

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .height(48.dp)
            .shadow(
                elevation = if (enabled) 3.dp else 0.dp,
                shape = shape,
                ambientColor = OrangePrimary.copy(alpha = 0.18f),
                spotColor = OrangeDeep.copy(alpha = 0.22f)
            )
            .clip(shape)
            .alpha(if (enabled) 1f else 0.72f)
            .background(gradBrush)
            .background(highlightBrush)
            .border(1.dp, borderBrush, shape)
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
                    tint = if (enabled) contentColor else TextMuted,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
            }
            Text(
                text = text,
                color = if (enabled) contentColor else TextMuted,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                maxLines = 1
            )
        }
    }
}

@Composable
fun StatusPill(label: String, color: Color, showDot: Boolean = false) {
    val shape = RoundedCornerShape(50)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .clip(shape)
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        color.copy(alpha = 0.14f),
                        color.copy(alpha = 0.06f)
                    )
                )
            )
            .border(1.dp, color.copy(alpha = 0.35f), shape)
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
                .border(1.dp, OrangePrimary.copy(alpha = 0.30f), shape)
        )
    }
}

@Composable
fun SectionHeader(title: String, subtitle: String? = null) {
    Column(modifier = Modifier.padding(vertical = 4.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = TextPrimary
        )
        if (!subtitle.isNullOrBlank()) {
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
