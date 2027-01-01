package com.classroomrobot.app.ui.screens

import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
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
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import com.classroomrobot.app.model.ServoPreset
import com.classroomrobot.app.ui.components.GlossyButton
import com.classroomrobot.app.ui.components.GlossyCard
import com.classroomrobot.app.ui.components.KpiMetricTile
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
    onSaveServoPreset: (String, Float, Float) -> Unit = { _, _, _ -> },
    onDeleteServoPreset: (String) -> Unit = {},
    onApplyServoPreset: (ServoPreset) -> Unit = {},
    onQuickAction: (String) -> Unit,
    onSpeak: (String) -> Unit,
    onToggleObstacleAvoidance: (Boolean) -> Unit,
    onToggleLiveCamera: (Boolean) -> Unit,
    onClearEstop: () -> Unit,
    onLaunchVoice: () -> Unit = {}
) {
    val p = LocalRobotPalette.current
    val haptics = LocalHapticFeedback.current
    val status = uiState.snapshot.status
    val motors = status.motors
    val controls = status.controls
    val cam = uiState.snapshot.liveCamera
    var announcement by remember { mutableStateOf("") }
    var presetName by remember { mutableStateOf("") }
    val defaultPresets = remember {
        listOf(
            ServoPreset("DEF_BOARD", "Blackboard", 0f, 25f),
            ServoPreset("DEF_FRONT", "Front Desk", 0f, -15f),
            ServoPreset("DEF_BACK", "Back Row", 0f, 10f)
        )
    }
    val allPresets = remember(uiState.snapshot.servoPresets) {
        defaultPresets + uiState.snapshot.servoPresets
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
            .testTag("control_screen"),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 0. Real-Time Robot Controls Status (Synced Live from Firebase /robot/status/controls)
        SectionHeader(
            title = "Real-Time Robot Controls Status",
            subtitle = "Live Firebase sync (/robot/status/controls) — all motors, servos & safety states"
        )
        GlossyCard(
            accentColor = if (controls.estopActive) p.error else p.accent,
            contentPadding = 14.dp,
            modifier = Modifier.testTag("realtime_controls_card")
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                StatusPill(
                    label = when {
                        status.online -> "FIREBASE LIVE"
                        uiState.firebaseConnected -> "DB SYNCED"
                        else -> "OFFLINE"
                    },
                    color = when {
                        status.online -> p.success
                        uiState.firebaseConnected -> p.accent
                        else -> p.error
                    },
                    showDot = status.online || uiState.firebaseConnected
                )
                StatusPill(
                    label = controls.activeMode,
                    color = if (controls.estopActive) p.error else p.accentDeep
                )
                StatusPill(
                    label = controls.currentLocation,
                    color = p.accent
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                KpiMetricTile(
                    label = "Drive",
                    value = controls.driveDirection,
                    accent = if (controls.driveDirection == "STOPPED") p.textMuted else p.success,
                    sublabel = "L ${(controls.leftMotorPwm * 100).roundToInt()}% • R ${(controls.rightMotorPwm * 100).roundToInt()}%",
                    modifier = Modifier.weight(1f).testTag("rt_drive_tile")
                )
                KpiMetricTile(
                    label = "Head Lift",
                    value = status.headState.state,
                    accent = if (status.headState.isUp) p.success else p.accent,
                    sublabel = "Speed ${controls.driveSpeedPct}%",
                    modifier = Modifier.weight(1f).testTag("rt_head_tile")
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                KpiMetricTile(
                    label = "Pan Servo",
                    value = "${controls.panAngleDeg.roundToInt()}°",
                    accent = p.accent,
                    sublabel = if (controls.isSweeping) "SWEEPING 180°" else "GPIO 18",
                    modifier = Modifier.weight(1f).testTag("rt_pan_tile")
                )
                KpiMetricTile(
                    label = "Chin Servo",
                    value = "${controls.chinState} ${controls.chinAngleDeg.roundToInt()}°",
                    accent = p.accentDeep,
                    sublabel = "GPIO 12",
                    modifier = Modifier.weight(1f).testTag("rt_chin_tile")
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                KpiMetricTile(
                    label = "Safety",
                    value = if (controls.estopActive) "E-STOP" else "READY",
                    accent = if (controls.estopActive) p.error else p.success,
                    sublabel = "Obstacle ${if (controls.obstacleAvoidance) "ON" else "OFF"}",
                    modifier = Modifier.weight(1f)
                )
                KpiMetricTile(
                    label = "Voice & Cam",
                    value = controls.languageMode.uppercase(),
                    accent = p.accent,
                    sublabel = if (controls.cameraActive) "Camera ACTIVE" else "Camera OFF",
                    modifier = Modifier.weight(1f)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Last Control: ${controls.lastAction}",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = p.textPrimary,
                    modifier = Modifier.testTag("rt_last_action_text")
                )
                controls.ultrasonicCm?.let { cm ->
                    Text(
                        text = "US ${cm.roundToInt()} cm",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (cm <= 35.0) p.error else p.textMuted
                    )
                }
            }
            if (controls.lastAnnouncement.isNotBlank()) {
                Text(
                    text = "Last Spoken: \"${controls.lastAnnouncement}\"",
                    style = MaterialTheme.typography.bodySmall,
                    color = p.textMuted,
                    maxLines = 2
                )
            }
        }

        // 1. Live Camera Vision + Obstacle & Ultrasonic HUD
        SectionHeader(
            title = "Live Camera Vision",
            subtitle = "Pi Camera Module 3 feed, L/C/R clearances & ultrasonic sensor"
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
                    label = if (cam.blocked) "BLOCKED" else "PATH CLEAR",
                    color = if (cam.blocked) p.error else p.success
                )
            }

            LiveCameraViewport(
                frameB64 = cam.frameB64,
                enabled = uiState.liveCameraEnabled,
                blocked = cam.blocked,
                panDeg = motors.panAngleDeg,
                chinDeg = motors.chinAngleDeg,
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
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f)
                ) { Text(if (uiState.liveCameraEnabled) "Pause" else "Resume") }
                OutlinedButton(
                    onClick = { onQuickAction("autofocus") },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f)
                ) { Text("Autofocus") }
                Button(
                    onClick = { onQuickAction("snapshot") },
                    shape = RoundedCornerShape(12.dp),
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
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = p.error.copy(alpha = 0.16f),
                            contentColor = p.error
                        ),
                        modifier = Modifier
                            .size(82.dp)
                            .border(1.5.dp, p.error.copy(alpha = 0.40f), RoundedCornerShape(20.dp)),
                        shape = RoundedCornerShape(20.dp)
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(Icons.Default.Close, null)
                            Text("STOP", fontWeight = FontWeight.ExtraBold)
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
                OutlinedButton(onClick = { onQuickAction("rotate_left_90") }, shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(1f)) { Text("90° Left") }
                OutlinedButton(onClick = { onQuickAction("turn_180") }, shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(1f)) { Text("180° Turn") }
                OutlinedButton(onClick = { onQuickAction("rotate_right_90") }, shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(1f)) { Text("90° Right") }
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("PWM Drive Speed", fontWeight = FontWeight.SemiBold, color = p.textPrimary)
                StatusPill("${(uiState.driveSpeed * 100).roundToInt()}%", p.accent)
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
                Button(onClick = { onHeadLift(true) }, shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(1f)) {
                    Icon(Icons.Default.KeyboardArrowUp, null)
                    Spacer(Modifier.width(4.dp))
                    Text("Lift UP")
                }
                OutlinedButton(onClick = { onHeadLift(false) }, shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(1f)) {
                    Icon(Icons.Default.KeyboardArrowDown, null)
                    Spacer(Modifier.width(4.dp))
                    Text("Lower DOWN")
                }
            }

            HorizontalDivider(color = p.divider)

            // 180° Pan Servo
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("180° Pan Servo (GPIO 18)", fontWeight = FontWeight.SemiBold, color = p.textPrimary)
                StatusPill("${uiState.panAngle.roundToInt()}°", p.accent)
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
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp),
                        modifier = Modifier.weight(1f)
                    ) { Text(txt, fontSize = 11.sp) }
                }
            }
            GlossyButton(
                text = "Run Full 180° Pan Sweep",
                icon = Icons.Default.Refresh,
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    onQuickAction("sweep")
                },
                modifier = Modifier.fillMaxWidth()
            )

            // Saved Custom Servo Presets (Blackboard, Front Desk, Back Row + custom)
            HorizontalDivider(color = p.divider)
            Text("Saved Camera Aim Presets", fontWeight = FontWeight.SemiBold, color = p.textPrimary)
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
            ) {
                allPresets.forEach { preset ->
                    val isCustom = !preset.id.startsWith("DEF_")
                    AssistChip(
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onApplyServoPreset(preset)
                        },
                        label = {
                            Text(
                                if (isCustom) "${preset.name} ×" else preset.name,
                                fontSize = 11.sp
                            )
                        }
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = presetName,
                    onValueChange = { presetName = it },
                    label = { Text("New Preset Name") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f)
                )
                Button(
                    onClick = {
                        if (presetName.isNotBlank()) {
                            onSaveServoPreset(presetName, uiState.panAngle, uiState.chinAngle)
                            presetName = ""
                        }
                    },
                    shape = RoundedCornerShape(12.dp)
                ) { Text("Save") }
            }
            OutlinedButton(
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    onLaunchVoice()
                },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Default.PlayArrow, null)
                Spacer(Modifier.width(6.dp))
                Text("Speak Tamil / English Robot Command")
            }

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
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f).testTag("chin_up_btn")
                ) { Text("Chin UP") }
                OutlinedButton(
                    onClick = { onChinPreset("chin_center") },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f).testTag("chin_center_btn")
                ) { Text("Center") }
                OutlinedButton(
                    onClick = { onChinPreset("chin_down") },
                    shape = RoundedCornerShape(12.dp),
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
                    label = { Text("Announcement (Tamil / English)") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.weight(1f)
                )
                Button(
                    onClick = {
                        if (announcement.isNotBlank()) {
                            onSpeak(announcement)
                            announcement = ""
                        }
                    },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.height(54.dp)
                ) { Icon(Icons.AutoMirrored.Filled.Send, null) }
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
            ) {
                AssistChip(
                    onClick = { onSpeak("வணக்கம் மாணவர்களே! வகுப்பு தொடங்கப் போகிறது.") },
                    label = { Text("வணக்கம்") }
                )
                AssistChip(
                    onClick = { onSpeak("Attention class, taking attendance now.") },
                    label = { Text("Attendance") }
                )
                AssistChip(
                    onClick = { onSpeak("Please maintain silence in the classroom.") },
                    label = { Text("Silence") }
                )
                AssistChip(
                    onClick = { onSpeak("Exam time is over. Please stop writing.") },
                    label = { Text("Exam Over") }
                )
            }
        }

        Spacer(modifier = Modifier.height(80.dp))
    }
}

@Composable
private fun LiveCameraViewport(
    frameB64: String,
    enabled: Boolean,
    blocked: Boolean,
    panDeg: Float,
    chinDeg: Float,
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

    val camShape = RoundedCornerShape(14.dp)
    var zoomScale by remember { mutableStateOf(1f) }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(200.dp)
            .clip(camShape)
            .background(Color(0xFF141312))
            .border(1.5.dp, p.accent.copy(alpha = 0.45f), camShape)
            .pointerInput(Unit) {
                detectTransformGestures { _, _, zoom, _ ->
                    zoomScale = (zoomScale * zoom).coerceIn(1f, 3f)
                }
            }
    ) {
        if (!enabled) {
            Text("Camera Stream Paused", color = Color(0xFFB8A99F), modifier = Modifier.align(Alignment.Center))
        } else if (decodedBitmap != null) {
            Image(
                bitmap = decodedBitmap,
                contentDescription = "Robot Live Camera Feed",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().graphicsLayer {
                    scaleX = zoomScale
                    scaleY = zoomScale
                }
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
                        color = c.copy(alpha = 0.72f),
                        topLeft = Offset(idx * bandW + 4f, roiTop),
                        size = Size(bandW - 8f, roiH),
                        style = Stroke(width = 2.5f)
                    )
                }
                val cx = w / 2f + (panDeg / 90f) * (w * 0.18f)
                val cy = h * 0.42f - (chinDeg / 45f) * (h * 0.12f)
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
                    text = "PAN ${panDeg.roundToInt()}° | CHIN ${chinDeg.roundToInt()}° | 1280x720",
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
    val shape = RoundedCornerShape(22.dp)
    val scale by animateFloatAsState(
        targetValue = if (active) 0.93f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "dpad_scale"
    )
    val elev by animateDpAsState(
        targetValue = if (active) 2.dp else 8.dp,
        label = "dpad_elev"
    )
    val fillBrush = if (active) {
        Brush.verticalGradient(listOf(p.accent, p.accentDeep))
    } else {
        Brush.verticalGradient(listOf(p.cardSurface, p.cardSurfaceElevated))
    }
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(84.dp)
            .scale(scale)
            .shadow(
                elevation = elev,
                shape = shape,
                ambientColor = if (active) p.accent.copy(alpha = 0.45f) else p.shadowAmbient,
                spotColor = if (active) p.accent.copy(alpha = 0.50f) else p.shadowSpot
            )
            .clip(shape)
            .background(fillBrush)
            .border(
                width = if (active) 1.8.dp else 1.2.dp,
                color = if (active) Color.White.copy(alpha = 0.65f) else p.borderSubtle,
                shape = shape
            )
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
