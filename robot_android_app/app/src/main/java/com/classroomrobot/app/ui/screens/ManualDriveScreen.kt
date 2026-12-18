package com.classroomrobot.app.ui.screens

import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.classroomrobot.app.ui.components.SectionHeader
import com.classroomrobot.app.ui.components.StatusPill
import com.classroomrobot.app.ui.theme.*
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
    onQuickAction: (String) -> Unit,
    onSpeak: (String) -> Unit,
    onToggleObstacleAvoidance: (Boolean) -> Unit,
    onToggleLiveCamera: (Boolean) -> Unit,
    onClearEstop: () -> Unit
) {
    val status = uiState.snapshot.status
    val motors = status.motors
    val cam = uiState.snapshot.liveCamera
    var announcement by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Live Camera Vision Monitor
        SectionHeader(
            title = "Live Camera Vision",
            subtitle = "Real-time Pi Camera Module 3 view & L/C/R obstacle clearances"
        )
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    StatusPill(
                        label = if (uiState.liveCameraEnabled) "LIVE STREAM" else "PAUSED",
                        color = if (uiState.liveCameraEnabled) EmeraldOk else AmberWarn,
                        showDot = uiState.liveCameraEnabled
                    )
                    StatusPill(
                        label = if (cam.blocked) "BLOCKED (${cam.reason})" else "PATH CLEAR",
                        color = if (cam.blocked) CrimsonAlert else EmeraldOk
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

                // L / C / R Obstacle Clearance Bars
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    ClearanceBar("LEFT", cam.leftClearance, Modifier.weight(1f))
                    ClearanceBar("CENTER", cam.centerClearance, Modifier.weight(1f))
                    ClearanceBar("RIGHT", cam.rightClearance, Modifier.weight(1f))
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = { onToggleLiveCamera(!uiState.liveCameraEnabled) },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(if (uiState.liveCameraEnabled) "Pause" else "Resume")
                    }
                    OutlinedButton(
                        onClick = { onQuickAction("autofocus") },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Autofocus")
                    }
                    Button(
                        onClick = { onQuickAction("snapshot") },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Snapshot")
                    }
                }
            }
        }

        // 2. Drive Base, Quick Maneuvers & Safety Controls
        SectionHeader(
            title = "Movement & Obstacle Controls",
            subtitle = "Hold D-pad to drive (3s watchdog) or tap quick turns"
        )
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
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
                        modifier = Modifier.size(80.dp),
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

                // Quick Rotation Maneuvers
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = { onQuickAction("rotate_left_90") },
                        modifier = Modifier.weight(1f)
                    ) { Text("90° Left") }
                    OutlinedButton(
                        onClick = { onQuickAction("turn_180") },
                        modifier = Modifier.weight(1f)
                    ) { Text("180° Turn") }
                    OutlinedButton(
                        onClick = { onQuickAction("rotate_right_90") },
                        modifier = Modifier.weight(1f)
                    ) { Text("90° Right") }
                }

                // Speed Slider
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("PWM Drive Speed", fontWeight = FontWeight.SemiBold)
                    Text("${(uiState.driveSpeed * 100).roundToInt()}%", color = CyanAccent)
                }
                Slider(
                    value = uiState.driveSpeed,
                    onValueChange = onSpeedChange,
                    valueRange = 0.2f..1.0f
                )

                HorizontalDivider()

                // Camera Obstacle Avoidance Switch
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Camera Obstacle Avoidance", fontWeight = FontWeight.SemiBold)
                        Text(
                            "Auto-backup & detour around obstacles",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = status.obstacleAvoidance,
                        onCheckedChange = onToggleObstacleAvoidance
                    )
                }

                if (motors.estopActive) {
                    Button(
                        onClick = onClearEstop,
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = EmeraldOk)
                    ) {
                        Icon(Icons.Default.Check, null)
                        Spacer(Modifier.width(6.dp))
                        Text("Clear Emergency Stop & Resume", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        // 3. Timed DC Head-Lift & 180° Pan Servo Controls
        SectionHeader(
            title = "Head-Lift & 180° Pan Servo",
            subtitle = "Raise camera mast or sweep classroom view"
        )
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Head Position", fontWeight = FontWeight.SemiBold)
                    StatusPill(motors.headState, EmeraldOk, showDot = true)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = { onHeadLift(true) },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.KeyboardArrowUp, null)
                        Spacer(Modifier.width(4.dp))
                        Text("Lift UP")
                    }
                    OutlinedButton(
                        onClick = { onHeadLift(false) },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.KeyboardArrowDown, null)
                        Spacer(Modifier.width(4.dp))
                        Text("Lower DOWN")
                    }
                }

                HorizontalDivider()

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Pan Servo Angle", fontWeight = FontWeight.SemiBold)
                    Text("${uiState.panAngle.roundToInt()}°", color = CyanAccent, fontWeight = FontWeight.Bold)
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
                Button(
                    onClick = { onQuickAction("sweep") },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.Refresh, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Run Full 180° Pan Sweep")
                }
            }
        }

        // 4. Live Voice & Classroom Announcement Control
        SectionHeader(
            title = "Robot Voice & Announcements",
            subtitle = "Make the robot speak Tamil or English through its speaker"
        )
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
                    }) {
                        Icon(Icons.AutoMirrored.Filled.Send, null)
                    }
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
        }

        Spacer(modifier = Modifier.height(72.dp))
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
    val decodedBitmap = remember(frameB64) {
        if (frameB64.isBlank()) null
        else runCatching {
            val bytes = Base64.decode(frameB64, Base64.DEFAULT)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
        }.getOrNull()
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(190.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0xFF0A0F1C))
    ) {
        if (!enabled) {
            Text(
                text = "Camera Stream Paused",
                color = TextMuted,
                modifier = Modifier.align(Alignment.Center)
            )
        } else if (decodedBitmap != null) {
            Image(
                bitmap = decodedBitmap,
                contentDescription = "Robot Live Camera Feed",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            // Simulated live camera HUD when running in Offline Demo Mode
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val gridStep = 48f
                var gx = 0f
                while (gx < w) {
                    drawLine(Color(0xFF1D283A), Offset(gx, 0f), Offset(gx, h), strokeWidth = 1f)
                    gx += gridStep
                }
                var gy = 0f
                while (gy < h) {
                    drawLine(Color(0xFF1D283A), Offset(0f, gy), Offset(w, gy), strokeWidth = 1f)
                    gy += gridStep
                }

                // Obstacle ROI L / C / R zones
                val roiTop = h * 0.45f
                val roiH = h * 0.48f
                val bandW = w / 3f
                val colors = listOf(
                    if (leftClearance < 0.55f) CrimsonAlert else EmeraldOk,
                    if (blocked) CrimsonAlert else EmeraldOk,
                    if (rightClearance < 0.55f) CrimsonAlert else EmeraldOk
                )
                colors.forEachIndexed { idx, c ->
                    drawRect(
                        color = c.copy(alpha = 0.75f),
                        topLeft = Offset(idx * bandW + 4f, roiTop),
                        size = Size(bandW - 8f, roiH),
                        style = Stroke(width = 2.5f)
                    )
                }

                // Center optical crosshair shifted gently with pan angle
                val cx = w / 2f + (panDeg / 90f) * (w * 0.18f)
                val cy = h * 0.42f
                drawCircle(CyanAccent, radius = 18f, center = Offset(cx, cy), style = Stroke(width = 2f))
                drawLine(CyanAccent, Offset(cx - 26f, cy), Offset(cx + 26f, cy), strokeWidth = 1.5f)
                drawLine(CyanAccent, Offset(cx, cy - 26f), Offset(cx, cy + 26f), strokeWidth = 1.5f)
            }

            Column(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(10.dp)
            ) {
                Text(
                    text = "PI CAM 3 • LIVE VISION (FRAME #$tick)",
                    color = CyanAccent,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "PAN ${panDeg.roundToInt()}° | 1280x720",
                    color = TextMuted,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp
                )
            }
        }
    }
}

@Composable
private fun ClearanceBar(label: String, value: Float, modifier: Modifier = Modifier) {
    val clamped = value.coerceIn(0f, 1f)
    val barColor = if (clamped < 0.55f) CrimsonAlert else EmeraldOk
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, fontSize = 10.sp, fontWeight = FontWeight.Bold)
            Text("${(clamped * 100).roundToInt()}%", fontSize = 10.sp, color = barColor)
        }
        LinearProgressIndicator(
            progress = { clamped },
            color = barColor,
            trackColor = Color(0xFF243047),
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(4.dp))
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
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = if (active) CyanAccent else MaterialTheme.colorScheme.surface,
        contentColor = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
        modifier = Modifier
            .size(80.dp)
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
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(icon, contentDescription = label, modifier = Modifier.size(30.dp))
            Text(label, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
        }
    }
}
