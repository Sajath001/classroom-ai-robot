package com.classroomrobot.app.ui.components

import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.classroomrobot.app.ui.theme.LocalRobotPalette

/**
 * Cross-version layered soft drop shadow that renders rich, floating 3D popup depth
 * reliably on every Android GPU/OEM (where Compose colored `spotColor` shadows look faint).
 */
fun Modifier.floatingShadow(
    color: Color,
    cornerRadius: Dp,
    blurRadius: Dp = 18.dp,
    offsetY: Dp = 8.dp,
    spread: Dp = 0.dp,
    layers: Int = 7
): Modifier = this.drawBehind {
    val maxExpand = blurRadius.toPx()
    val baseOffsetY = offsetY.toPx()
    val baseSpread = spread.toPx()
    val baseCorner = cornerRadius.toPx()

    for (i in layers downTo 1) {
        val fraction = i.toFloat() / layers.toFloat()
        val expand = baseSpread + maxExpand * fraction
        val layerOffsetY = baseOffsetY * (0.45f + 0.55f * fraction)
        // Smooth quadratic falloff so outer layers blend invisibly into the background
        val layerAlpha = color.alpha * ((1f - fraction * 0.72f) / (layers * 0.52f))
        if (layerAlpha > 0.002f) {
            drawRoundRect(
                color = color.copy(alpha = layerAlpha.coerceIn(0f, 1f)),
                topLeft = Offset(-expand * 0.65f, -expand * 0.25f + layerOffsetY),
                size = Size(
                    width = size.width + expand * 1.3f,
                    height = size.height + expand * 0.9f
                ),
                cornerRadius = CornerRadius(
                    x = baseCorner + expand * 0.55f,
                    y = baseCorner + expand * 0.55f
                )
            )
        }
    }
}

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
                    center = Offset(w * 0.12f, h * 0.06f),
                    radius = w * 0.78f
                ),
                center = Offset(w * 0.12f, h * 0.06f),
                radius = w * 0.78f
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(p.orbSecondary, Color.Transparent),
                    center = Offset(w * 0.88f, h * 0.54f),
                    radius = w * 0.72f
                ),
                center = Offset(w * 0.88f, h * 0.54f),
                radius = w * 0.72f
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(p.orbPrimary.copy(alpha = if (p.isDark) 0.10f else 0.08f), Color.Transparent),
                    center = Offset(w * 0.25f, h * 0.92f),
                    radius = w * 0.60f
                ),
                center = Offset(w * 0.25f, h * 0.92f),
                radius = w * 0.60f
            )
        }
        content()
    }
}

@Composable
fun GlossyCard(
    modifier: Modifier = Modifier,
    accentColor: Color? = null,
    cornerRadius: Dp = 22.dp,
    contentPadding: Dp = 16.dp,
    elevation: Dp = 9.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    val p = LocalRobotPalette.current
    val shape = RoundedCornerShape(cornerRadius)
    val tint = accentColor ?: p.accent

    val baseFill = if (accentColor != null) {
        Brush.verticalGradient(
            colors = listOf(
                accentColor.copy(alpha = if (p.isDark) 0.16f else 0.065f),
                p.cardSurface,
                p.cardSurfaceElevated
            )
        )
    } else {
        Brush.verticalGradient(colors = listOf(p.cardSurface, p.cardSurfaceElevated))
    }

    val sheenBrush = Brush.verticalGradient(
        colors = listOf(
            Color.White.copy(alpha = if (p.isDark) 0.08f else 0.78f),
            Color.Transparent
        )
    )
    val borderBrush = Brush.linearGradient(
        colors = listOf(
            if (p.isDark) Color.White.copy(alpha = 0.18f) else Color.White,
            tint.copy(alpha = if (p.isDark) 0.42f else 0.28f),
            p.borderSubtle
        )
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .floatingShadow(
                color = if (p.isDark) Color(0x99000000) else tint.copy(alpha = 0.24f),
                cornerRadius = cornerRadius,
                blurRadius = if (p.isDark) 14.dp else 16.dp,
                offsetY = if (p.isDark) 6.dp else 7.dp
            )
            .shadow(
                elevation = if (p.isDark) elevation * 0.7f else elevation * 0.6f,
                shape = shape,
                ambientColor = if (p.isDark) p.shadowAmbient else tint.copy(alpha = 0.22f),
                spotColor = if (p.isDark) tint.copy(alpha = 0.30f) else tint.copy(alpha = 0.28f)
            )
            .clip(shape)
            .background(baseFill)
            .background(sheenBrush)
            .border(width = 1.15.dp, brush = borderBrush, shape = shape)
    ) {
        // Subtle top-edge specular accent strip
        if (accentColor != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth(0.45f)
                    .height(2.5.dp)
                    .clip(RoundedCornerShape(bottomStart = 6.dp, bottomEnd = 6.dp))
                    .background(
                        Brush.horizontalGradient(
                            listOf(
                                Color.Transparent,
                                accentColor.copy(alpha = 0.75f),
                                Color.Transparent
                            )
                        )
                    )
            )
        }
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
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val isHovered by interactionSource.collectIsHoveredAsState()
    val active = enabled && !loading

    val scale by animateFloatAsState(
        targetValue = when {
            !active -> 1f
            isPressed -> 0.965f
            isHovered -> 1.02f
            else -> 1f
        },
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "btn_scale"
    )
    val shadowElev by animateDpAsState(
        targetValue = when {
            !active -> 0.dp
            isPressed -> 2.dp
            isHovered -> 12.dp
            else -> 7.dp
        },
        label = "btn_shadow"
    )

    val colors = gradientColors ?: if (p.isDark) {
        listOf(p.accent, p.accentDeep)
    } else {
        listOf(Color(0xFFEA580C), p.accent)
    }
    val resolvedContentColor = contentColor ?: p.onAccentButton
    val shape = RoundedCornerShape(16.dp)
    val gradBrush = Brush.horizontalGradient(
        colors = if (active) colors else listOf(p.progressTrack, p.borderSubtle)
    )
    val highlightBrush = Brush.verticalGradient(
        colors = listOf(Color.White.copy(alpha = if (isHovered) 0.36f else 0.28f), Color.Transparent)
    )

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .scale(scale)
            .height(52.dp)
            .shadow(
                elevation = shadowElev,
                shape = shape,
                ambientColor = colors.first().copy(alpha = 0.28f),
                spotColor = colors.last().copy(alpha = 0.34f)
            )
            .clip(shape)
            .alpha(if (active) 1f else 0.68f)
            .background(gradBrush)
            .background(highlightBrush)
            .border(
                width = if (isHovered && active) 1.5.dp else 1.dp,
                color = Color.White.copy(alpha = if (active) (if (isHovered) 0.65f else 0.44f) else 0.14f),
                shape = shape
            )
            .hoverable(interactionSource = interactionSource, enabled = active)
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(color = Color.White.copy(alpha = 0.35f)),
                enabled = active,
                onClick = onClick
            )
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
                Spacer(modifier = Modifier.width(7.dp))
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
    size: Dp = 44.dp
) {
    val p = LocalRobotPalette.current
    val shape = RoundedCornerShape(14.dp)
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(size)
            .shadow(
                elevation = if (p.isDark) 3.dp else 4.dp,
                shape = shape,
                ambientColor = tint.copy(alpha = 0.20f),
                spotColor = tint.copy(alpha = 0.25f)
            )
            .clip(shape)
            .background(
                Brush.verticalGradient(
                    listOf(
                        tint.copy(alpha = if (p.isDark) 0.26f else 0.16f),
                        tint.copy(alpha = if (p.isDark) 0.14f else 0.08f)
                    )
                )
            )
            .border(1.dp, tint.copy(alpha = 0.34f), shape)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(size * 0.52f)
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
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier = modifier
            .shadow(
                elevation = if (p.isDark) 2.dp else 3.dp,
                shape = shape,
                ambientColor = accent.copy(alpha = 0.12f),
                spotColor = accent.copy(alpha = 0.16f)
            )
            .clip(shape)
            .background(
                Brush.verticalGradient(
                    listOf(
                        accent.copy(alpha = if (p.isDark) 0.16f else 0.09f),
                        p.cardSurfaceElevated.copy(alpha = if (p.isDark) 0.90f else 0.96f)
                    )
                )
            )
            .border(1.dp, accent.copy(alpha = 0.28f), shape)
            .padding(horizontal = 12.dp, vertical = 11.dp),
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
                        .height(7.dp)
                        .clip(RoundedCornerShape(50))
                        .background(if (isDone || isActive) color else p.progressTrack)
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
    GlossyCard(contentPadding = 24.dp, cornerRadius = 24.dp) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            IconBadge(icon = icon, tint = p.accent, size = 56.dp)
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
            .shadow(
                elevation = if (p.isDark) 0.dp else 1.5.dp,
                shape = shape,
                ambientColor = color.copy(alpha = 0.14f),
                spotColor = color.copy(alpha = 0.18f)
            )
            .clip(shape)
            .background(color.copy(alpha = if (p.isDark) 0.20f else 0.12f))
            .border(1.dp, color.copy(alpha = 0.40f), shape)
            .padding(horizontal = 10.dp, vertical = 4.dp)
    ) {
        if (showDot) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(color.copy(alpha = 0.26f))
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
        val shape = RoundedCornerShape(16.dp)
        Image(
            bitmap = imageBitmap,
            contentDescription = "Robot Camera Snapshot",
            contentScale = ContentScale.Crop,
            modifier = modifier
                .fillMaxWidth()
                .height(175.dp)
                .shadow(5.dp, shape, ambientColor = p.shadowAmbient, spotColor = p.shadowSpot)
                .clip(shape)
                .border(1.2.dp, p.accent.copy(alpha = 0.40f), shape)
        )
    }
}

@Composable
fun SectionHeader(title: String, subtitle: String? = null) {
    val p = LocalRobotPalette.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(top = 8.dp, bottom = 2.dp)
    ) {
        Box(
            modifier = Modifier
                .width(4.dp)
                .height(if (subtitle.isNullOrBlank()) 18.dp else 32.dp)
                .clip(RoundedCornerShape(50))
                .background(Brush.verticalGradient(listOf(p.accent, p.accentDeep)))
        )
        Spacer(modifier = Modifier.width(10.dp))
        Column {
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
}

data class FloatingNavItem(
    val id: String,
    val label: String,
    val icon: ImageVector,
    val badgeCount: Int = 0
)

/**
 * Detached floating rounded capsule bottom navigation bar with soft drop shadows,
 * frosted border, hover/press scale animation, and active pill indicator.
 */
@Composable
fun FloatingBottomNavBar(
    items: List<FloatingNavItem>,
    selectedId: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val p = LocalRobotPalette.current
    val outerShape = RoundedCornerShape(28.dp)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 14.dp, vertical = 10.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(68.dp)
                .floatingShadow(
                    color = if (p.isDark) Color(0xB3000000) else Color(0x3D8A3810),
                    cornerRadius = 28.dp,
                    blurRadius = 22.dp,
                    offsetY = 10.dp,
                    layers = 8
                )
                .shadow(
                    elevation = if (p.isDark) 12.dp else 10.dp,
                    shape = outerShape,
                    ambientColor = p.shadowAmbient,
                    spotColor = p.shadowSpot
                )
                .clip(outerShape)
                .background(p.navFloatingBg)
                .border(
                    width = 1.2.dp,
                    brush = Brush.linearGradient(
                        listOf(
                            if (p.isDark) Color.White.copy(alpha = 0.18f) else Color.White,
                            p.accent.copy(alpha = if (p.isDark) 0.34f else 0.24f),
                            p.borderSubtle
                        )
                    ),
                    shape = outerShape
                )
                .padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            items.forEach { item ->
                val selected = item.id == selectedId
                val interactionSource = remember { MutableInteractionSource() }
                val isPressed by interactionSource.collectIsPressedAsState()
                val isHovered by interactionSource.collectIsHoveredAsState()

                val pillColor by animateColorAsState(
                    targetValue = when {
                        selected -> p.accentSoft.copy(alpha = if (p.isDark) 0.85f else 0.90f)
                        isHovered -> p.accent.copy(alpha = 0.10f)
                        else -> Color.Transparent
                    },
                    label = "nav_pill_bg"
                )
                val contentTint by animateColorAsState(
                    targetValue = if (selected) p.accent else p.textMuted,
                    label = "nav_tint"
                )
                val itemScale by animateFloatAsState(
                    targetValue = when {
                        isPressed -> 0.91f
                        isHovered -> 1.05f
                        selected -> 1.02f
                        else -> 1f
                    },
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioMediumBouncy,
                        stiffness = Spring.StiffnessMedium
                    ),
                    label = "nav_scale"
                )

                val itemShape = RoundedCornerShape(22.dp)
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .scale(itemScale)
                        .clip(itemShape)
                        .background(pillColor)
                        .hoverable(interactionSource)
                        .clickable(
                            interactionSource = interactionSource,
                            indication = ripple(color = p.accent.copy(alpha = 0.22f)),
                            onClick = { onSelect(item.id) }
                        )
                        .testTag("nav_${item.id}")
                        .padding(horizontal = 4.dp)
                ) {
                    Box(contentAlignment = Alignment.TopEnd) {
                        Icon(
                            imageVector = item.icon,
                            contentDescription = item.label,
                            tint = contentTint,
                            modifier = Modifier.size(22.dp)
                        )
                        if (item.badgeCount > 0) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .offset(x = 8.dp, y = (-4).dp)
                                    .defaultMinSize(minWidth = 16.dp, minHeight = 16.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xFFDC2626))
                                    .border(1.dp, p.navFloatingBg, CircleShape)
                                    .padding(horizontal = 3.dp)
                            ) {
                                Text(
                                    text = if (item.badgeCount > 9) "9+" else "${item.badgeCount}",
                                    color = Color.White,
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.ExtraBold
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = item.label,
                        color = contentTint,
                        fontSize = 11.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

/**
 * Elevated glossy popup dialog with rounded 28dp corners, header icon badge,
 * soft shadow glow, and crisp tactile action buttons.
 */
@Composable
fun ElevatedPopupDialog(
    title: String,
    message: String,
    accentColor: Color,
    icon: ImageVector,
    confirmText: String,
    dismissText: String = "Dismiss",
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val p = LocalRobotPalette.current
    val shape = RoundedCornerShape(28.dp)

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .floatingShadow(
                    color = if (p.isDark) Color(0xB8000000) else Color(0x454A2008),
                    cornerRadius = 28.dp,
                    blurRadius = 26.dp,
                    offsetY = 14.dp,
                    layers = 8
                )
                .shadow(
                    elevation = 20.dp,
                    shape = shape,
                    ambientColor = p.shadowAmbient,
                    spotColor = accentColor.copy(alpha = 0.40f)
                )
                .clip(shape)
                .background(
                    Brush.verticalGradient(
                        listOf(
                            accentColor.copy(alpha = if (p.isDark) 0.16f else 0.07f),
                            p.popupSurface
                        )
                    )
                )
                .border(
                    width = 1.4.dp,
                    brush = Brush.linearGradient(
                        listOf(
                            if (p.isDark) Color.White.copy(alpha = 0.22f) else Color.White,
                            accentColor.copy(alpha = 0.45f),
                            p.borderSubtle
                        )
                    ),
                    shape = shape
                )
                .padding(22.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    IconBadge(icon = icon, tint = accentColor, size = 48.dp)
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.ExtraBold,
                        color = p.textPrimary,
                        modifier = Modifier.weight(1f)
                    )
                }

                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = p.textMuted
                )

                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.weight(1f).height(48.dp)
                    ) {
                        Text(dismissText, fontWeight = FontWeight.SemiBold)
                    }
                    GlossyButton(
                        text = confirmText,
                        gradientColors = listOf(accentColor, accentColor.copy(alpha = 0.85f)),
                        contentColor = Color.White,
                        onClick = onConfirm,
                        modifier = Modifier.weight(1f).height(48.dp)
                    )
                }
            }
        }
    }
}
