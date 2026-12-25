package com.classroomrobot.app.ui.screens

import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.classroomrobot.app.ui.components.GlossyButton
import com.classroomrobot.app.ui.components.GlossyCard
import com.classroomrobot.app.ui.components.SectionHeader
import com.classroomrobot.app.ui.components.StatusPill
import com.classroomrobot.app.ui.theme.LocalRobotPalette
import com.classroomrobot.app.viewmodel.RobotUiState
import kotlin.math.roundToInt

@Composable
fun ManualDriveScreen(
    uiState: RobotUiState,
    onStartDrive: (String) -> Unit,
    onStopDrive: () -> Unit,
    onSpeedChange: (Float) -> Unit,
    onHeadLift: (Boolean) -> Unit,
    onPanChange: (Float, Boolean) -> Unit,
    onChinChange: (Float, Boolean) -> Unit,
    onChinPreset: (String) -> Unit,
    onQuickAction: (String) -> Unit,
    onSpeak: (String) -> Unit,
    onToggleObstacleAvoidance: (Boolean) -> Unit,
    onToggleLiveCamera: (Boolean) -> Unit,
    onClearEstop: () -> Unit
) {
    val p = LocalRobotPalette.current
    val status = uiState.snapshot.status
    val motors = status.motors
    val cam = uiState.snapshot.liveCamera
    var announcement by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
            .testTag("control_screen"),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Live Camera Vision + Obstacle & Ultrasonic HUD
        SectionHeader(
            title = "Live Camera Vision",
            subtitle = "Pi Camera Module 3 feed, L/C/R obstacle clearances & ultrasonic distance"
        )
        GlossyCard(accentColor = if (cam.blocked) p.error else p.accent, contentPadding = 12.dp) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                StatusPill(
                    label = if (uiState.liveCameraEnabled) "LIVE STREAM" else "PAUSED",
                    color = if (uiState.liveCameraEnabled) p.success else p.warning,
                    showDot = uiState.liveCameraEnabled
                )
                status.ultrasonicCm?.let { dist ->
                    StatusPill(
                        label = "US: ${dist.roundToInt()} cm",
                        color = if (dist <= 35.0) p.error else p.accent
                    )
                }
                StatusPill(
                    label = if (cam.blocked) "BLOCKED" else "CLEAR",
                    color = if (cam.blocked) p.error else p.success
                )
            }

            LiveCameraViewport(
                frameB64 = cam.frameB64,
                enabled = uiState.liveCameraEnabled,
                blocked = cam.blocked,
                panDeg = motors.panAngleDeg,
                tick = uiState.liveCameraTick,
                leftClearance = cam.leftClearance,
                centerClearance = cam.centerClearance,
                rightClearance = cam.rightClearance
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                ClearanceBar("LEFT", cam.leftClearance, Modifier.weight(1f))
                ClearanceBar("CENTER", cam.centerClearance, Modifier.weight(1f))
                ClearanceBar("RIGHT", cam.rightClearance, Modifier.weight(1f))
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = { onToggleLiveCamera(!uiState.liveCameraEnabled) },
                    modifier = Modifier.weight(1f)
                ) { Text(if (uiState.liveCameraEnabled) "Pause" else "Resume") }
                OutlinedButton(
                    onClick = { onQuickAction("autofocus") },
                    modifier = Modifier.weight(1f)
                ) { Text("Autofocus") }
                Button(
                    onClick = { onQuickAction("snapshot") },
                    modifier = Modifier.weight(1f)
                ) { Text("Snapshot") }
            }
        }

        // 2. Drive Base, Quick Maneuvers & Safety Controls
        SectionHeader(
            title = "Movement & Obstacle Controls",
            subtitle = "Hold D-pad to drive (3s safety watchdog) or tap quick turns"
        )
        GlossyCard(accentColor = p.accent, contentPadding = 16.dp) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                HoldDriveButton(
                    icon = Icons.Default.KeyboardArrowUp,
                    label = "FWD",
                    active = uiState.activeDriveDirection == "forward",
                    onHoldStart = { onStartDrive("forward") },
                    onHoldEnd = onStopDrive
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    HoldDriveButton(
                        icon = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                        label = "LEFT",
                        active = uiState.activeDriveDirection == "left",
                        onHoldStart = { onStartDrive("left") },
                        onHoldEnd = onStopDrive
                    )
                    FilledTonalButton(
                        onClick = onStopDrive,
                        modifier = Modifier
                            .size(80.dp)
                            .border(1.dp, p.accent.copy(alpha = 0.35f), RoundedCornerShape(16.dp)),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(Icons.Default.Close, null)
                            Text("STOP", fontWeight = FontWeight.Bold)
                        }
                    }
                    HoldDriveButton(
                        icon = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        label = "RIGHT",
                        active = uiState.activeDriveDirection == "right",
                        onHoldStart = { onStartDrive("right") },
                        onHoldEnd = onStopDrive
                    )
                }
                HoldDriveButton(
                    icon = Icons.Default.KeyboardArrowDown,
                    label = "BACK",
                    active = uiState.activeDriveDirection == "backward",
                    onHoldStart = { onStartDrive("backward") },
                    onHoldEnd = onStopDrive
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(onClick = { onQuickAction("rotate_left_90") }, modifier = Modifier.weight(1f)) { Text("90° Left") }
                OutlinedButton(onClick = { onQuickAction("turn_180") }, modifier = Modifier.weight(1f)) { Text("180° Turn") }
                OutlinedButton(onClick = { onQuickAction("rotate_right_90") }, modifier = Modifier.weight(1f)) { Text("90° Right") }
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("PWM Drive Speed", fontWeight = FontWeight.SemiBold, color = p.textPrimary)
                Text("${(uiState.driveSpeed * 100).roundToInt()}%", color = p.accent, fontWeight = FontWeight.Bold)
            }
            Slider(value = uiState.driveSpeed, onValueChange = onSpeedChange, valueRange = 0.2f..1.0f)

            HorizontalDivider(color = p.divider)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Camera Obstacle Avoidance", fontWeight = FontWeight.SemiBold, color = p.textPrimary)
                    Text("Auto-backup & detour around obstacles", style = MaterialTheme.typography.bodySmall, color = p.textMuted)
                }
                Switch(checked = status.obstacleAvoidance, onCheckedChange = onToggleObstacleAvoidance)
            }

            if (motors.estopActive) {
                GlossyButton(
                    text = "Clear Emergency Stop & Resume",
                    icon = Icons.Default.Check,
                    gradientColors = listOf(p.success, Color(0xFF047857)),
                    contentColor = Color.White,
                    onClick = onClearEstop,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        // 3. Head-Lift, 180° Pan Servo & Chin Tilt Servo (GPIO 12)
        SectionHeader(
            title = "Head-Lift, 180° Pan & Chin Tilt Servo",
            subtitle = "Raise camera mast, sweep 180°, or tilt chin up/down"
        )
        GlossyCard(accentColor = p.accentDeep, contentPadding = 16.dp) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Persisted Head State", fontWeight = FontWeight.SemiBold, color = p.textPrimary)
                StatusPill(status.headState.state, p.success, showDot = true)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                Button(onClick = { onHeadLift(true) }, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Default.KeyboardArrowUp, null)
                    Spacer(Modifier.width(4.dp))
                    Text("Lift UP")
                }
                OutlinedButton(onClick = { onHeadLift(false) }, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Default.KeyboardArrowDown, null)
                    Spacer(Modifier.width(4.dp))
                    Text("Lower DOWN")
                }
            }

            HorizontalDivider(color = p.divider)

            // 180° Pan Servo
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("180° Pan Servo (GPIO 18)", fontWeight = FontWeight.SemiBold, color = p.textPrimary)
                Text("${uiState.panAngle.roundToInt()}°", color = p.accent, fontWeight = FontWeight.Bold)
            }
            Slider(
                value = uiState.panAngle,
                onValueChange = { onPanChange(it, false) },
                onValueChangeFinished = { onPanChange(uiState.panAngle, true) },
                valueRange = -90f..90f
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                listOf(-90f to "-90°", -45f to "-45°", 0f to "0°", 45f to "+45°", 90f to "+90°").forEach { (deg, txt) ->
                    OutlinedButton(
                        onClick = { onPanChange(deg, true) },
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp),
                        modifier = Modifier.weight(1f)
                    ) { Text(txt, fontSize = 11.sp) }
                }
            }
            GlossyButton(
                text = "Run Full 180° Pan Sweep",
                icon = Icons.Default.Refresh,
                onClick = { onQuickAction("sweep") },
                modifier = Modifier.fillMaxWidth()
            )

            HorizontalDivider(color = p.divider)

            // Chin Tilt Servo (GPIO 12)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Chin Tilt Servo (GPIO 12)", fontWeight = FontWeight.SemiBold, color = p.textPrimary)
                StatusPill("${motors.chinState} (${uiState.chinAngle.roundToInt()}°)", p.accent)
            }
            Slider(
                value = uiState.chinAngle,
                onValueChange = { onChinChange(it, false) },
                onValueChangeFinished = { onChinChange(uiState.chinAngle, true) },
                valueRange = -45f..45f
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = { onChinPreset("chin_up") },
                    modifier = Modifier.weight(1f).testTag("chin_up_btn")
                ) { Text("Chin UP") }
                OutlinedButton(
                    onClick = { onChinPreset("chin_center") },
                    modifier = Modifier.weight(1f).testTag("chin_center_btn")
                ) { Text("Center") }
                OutlinedButton(
                    onClick = { onChinPreset("chin_down") },
                    modifier = Modifier.weight(1f).testTag("chin_down_btn")
                ) { Text("Chin DOWN") }
            }
        }

        // 4. Live Bilingual Voice Announcements
        SectionHeader(
            title = "Robot Voice & Announcements",
            subtitle = "Make the robot speak Tamil or English through its speaker"
        )
        GlossyCard(accentColor = p.success) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = announcement,
                    onValueChange = { announcement = it },
                    label = { Text("Type announcement (Tamil or English)") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                Button(onClick = {
                    if (announcement.isNotBlank()) {
                        onSpeak(announcement)
                        announcement = ""
                    }
                }) { Icon(Icons.AutoMirrored.Filled.Send, null) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = { onSpeak("வணக்கம் மாணவர்களே! வகுப்பு தொடங்கப் போகிறது.") },
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 6.dp)
                ) { Text("வணக்கம்", fontSize = 12.sp) }
                OutlinedButton(
                    onClick = { onSpeak("Attention class, taking attendance now.") },
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 6.dp)
                ) { Text("Attendance", fontSize = 12.sp) }
                OutlinedButton(
                    onClick = { onSpeak("Please maintain silence in the classroom.") },
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 6.dp)
                ) { Text("Silence", fontSize = 12.sp) }
            }
        }

        Spacer(modifier = Modifier.height(76.dp))
    }
}

@Composable
private fun LiveCameraViewport(
    frameB64: String,
    enabled: Boolean,
    blocked: Boolean,
    panDeg: Float,
    tick: Int,
    leftClearance: Float,
    centerClearance: Float,
    rightClearance: Float
) {
    val p = LocalRobotPalette.current
    val decodedBitmap = remember(frameB64) {
        if (frameB64.isBlank()) null
        else runCatching {
            val bytes = Base64.decode(frameB64, Base64.DEFAULT)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
        }.getOrNull()
    }

    val camShape = RoundedCornerShape(12.dp)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(190.dp)
            .clip(camShape)
            .background(Color(0xFF141312))
            .border(1.5.dp, p.accent.copy(alpha = 0.45f), camShape)
    ) {
        if (!enabled) {
            Text("Camera Stream Paused", color = Color(0xFFB8A99F), modifier = Modifier.align(Alignment.Center))
        } else if (decodedBitmap != null) {
            Image(
                bitmap = decodedBitmap,
                contentDescription = "Robot Live Camera Feed",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val roiTop = h * 0.45f
                val roiH = h * 0.48f
                val bandW = w / 3f
                val colors = listOf(
                    if (leftClearance < 0.55f) Color(0xFFEF4444) else Color(0xFF22C55E),
                    if (blocked) Color(0xFFEF4444) else Color(0xFF22C55E),
                    if (rightClearance < 0.55f) Color(0xFFEF4444) else Color(0xFF22C55E)
                )
                colors.forEachIndexed { idx, c ->
                    drawRect(
                        color = c.copy(alpha = 0.75f),
                        topLeft = Offset(idx * bandW + 4f, roiTop),
                        size = Size(bandW - 8f, roiH),
                        style = Stroke(width = 2.5f)
                    )
                }
                val cx = w / 2f + (panDeg / 90f) * (w * 0.18f)
                val cy = h * 0.42f
                val hudAccent = Color(0xFFFFB77C)
                drawCircle(hudAccent, radius = 18f, center = Offset(cx, cy), style = Stroke(width = 2f))
                drawLine(hudAccent, Offset(cx - 26f, cy), Offset(cx + 26f, cy), strokeWidth = 1.5f)
                drawLine(hudAccent, Offset(cx, cy - 26f), Offset(cx, cy + 26f), strokeWidth = 1.5f)
            }
            Column(modifier = Modifier.align(Alignment.TopStart).padding(10.dp)) {
                Text(
                    text = "PI CAM 3 • LIVE VISION (FRAME #$tick)",
                    color = Color(0xFFFFB77C),
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "PAN ${panDeg.roundToInt()}° | 1280x720",
                    color = Color(0xFFEDE0DB),
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp
                )
            }
        }
    }
}

@Composable
private fun ClearanceBar(label: String, value: Float, modifier: Modifier = Modifier) {
    val p = LocalRobotPalette.current
    val clamped = value.coerceIn(0f, 1f)
    val barColor = if (clamped < 0.55f) p.error else p.success
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = p.textPrimary)
            Text("${(clamped * 100).roundToInt()}%", fontSize = 10.sp, color = barColor, fontWeight = FontWeight.SemiBold)
        }
        LinearProgressIndicator(
            progress = { clamped },
            color = barColor,
            trackColor = p.progressTrack,
            modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(4.dp))
        )
    }
}

@Composable
private fun HoldDriveButton(
    icon: ImageVector,
    label: String,
    active: Boolean,
    onHoldStart: () -> Unit,
    onHoldEnd: () -> Unit
) {
    val p = LocalRobotPalette.current
    val shape = RoundedCornerShape(16.dp)
    val fillBrush = if (active) {
        Brush.verticalGradient(listOf(p.accent, p.accentDeep))
    } else {
        Brush.verticalGradient(listOf(p.cardSurface, p.cardSurfaceElevated))
    }
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(80.dp)
            .clip(shape)
            .background(fillBrush)
            .border(1.dp, if (active) p.accent else p.borderSubtle, shape)
            .pointerInput(label) {
                detectTapGestures(
                    onPress = {
                        onHoldStart()
                        tryAwaitRelease()
                        onHoldEnd()
                    }
                )
            }
    ) {
        val tint = if (active) p.onAccentButton else p.textPrimary
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(30.dp))
            Text(label, color = tint, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
        }
    }
}
