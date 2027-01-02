package com.classroomrobot.app.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.classroomrobot.app.model.RobotConfig
import com.classroomrobot.app.model.UserRole
import com.classroomrobot.app.ui.components.GlossyButton
import com.classroomrobot.app.ui.components.GlossyCard
import com.classroomrobot.app.ui.components.SectionHeader
import com.classroomrobot.app.ui.components.StatusPill
import com.classroomrobot.app.ui.theme.LocalRobotPalette
import com.classroomrobot.app.viewmodel.RobotUiState
import kotlin.math.roundToInt

@Composable
fun CalibrationScreen(
    uiState: RobotUiState,
    onSaveConfig: (RobotConfig) -> Unit,
    onChinPreset: (String) -> Unit,
    onQuickAction: (String) -> Unit
) {
    val p = LocalRobotPalette.current
    val haptics = LocalHapticFeedback.current
    val isAdmin = uiState.userRole == UserRole.ADMIN
    val motors = uiState.snapshot.status.motors
    var cfg by remember(uiState.config) { mutableStateOf(uiState.config) }

    LazyColumn(
        modifier = Modifier.fillMaxSize().testTag("calibration_screen"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            SectionHeader(
                title = "Hardware Calibration",
                subtitle = "Wireless tuning for drive motors, head-lift mast & servos"
            )
            GlossyCard(accentColor = p.accent, contentPadding = 14.dp) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Live Robot Telemetry", fontWeight = FontWeight.Bold, color = p.textPrimary)
                    StatusPill(
                        label = if (uiState.snapshot.status.online) "ONLINE" else "DB SYNCED",
                        color = if (uiState.snapshot.status.online) p.success else p.accent,
                        showDot = true
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    StatusPill("Head: ${motors.headState}", p.accentDeep)
                    StatusPill("Pan: ${motors.panAngleDeg.roundToInt()}°", p.accent)
                    StatusPill("Chin: ${motors.chinAngleDeg.roundToInt()}°", p.success)
                }
            }
        }

        if (!isAdmin) {
            item {
                GlossyCard(accentColor = p.warning) {
                    Text("Admin-Only Calibration", fontWeight = FontWeight.Bold, color = p.warning)
                    Text(
                        "You are signed in as Staff. Viewing current values is allowed, but saving motor, head-lift, and chin calibration requires an Admin account.",
                        style = MaterialTheme.typography.bodySmall,
                        color = p.textMuted
                    )
                }
            }
        }

        // 1. Motor & Drive Speed Calibration
        item {
            SectionHeader(
                title = "Motor & Drive Calibration",
                subtitle = "SmartElex 15D drive speed, patrol speed & obstacle backup"
            )
            GlossyCard(accentColor = p.accent) {
                CalibrationSliderRow(
                    title = "Default Drive Speed",
                    value = cfg.defaultDriveSpeed,
                    range = 0.2f..1.0f,
                    unit = "%",
                    enabled = isAdmin
                ) { cfg = cfg.copy(defaultDriveSpeed = it) }

                CalibrationSliderRow(
                    title = "Turn Speed",
                    value = cfg.turnSpeed,
                    range = 0.2f..1.0f,
                    unit = "%",
                    enabled = isAdmin
                ) { cfg = cfg.copy(turnSpeed = it) }

                CalibrationSliderRow(
                    title = "Patrol Speed",
                    value = cfg.patrolSpeed,
                    range = 0.2f..1.0f,
                    unit = "%",
                    enabled = isAdmin
                ) { cfg = cfg.copy(patrolSpeed = it) }

                CalibrationSliderRow(
                    title = "Obstacle Backup Duration",
                    value = cfg.obstacleBackupSec,
                    range = 0.2f..3.0f,
                    unit = "s",
                    enabled = isAdmin
                ) { cfg = cfg.copy(obstacleBackupSec = it) }

                CalibrationSliderRow(
                    title = "Manual Drive Watchdog Timeout",
                    value = cfg.manualDriveTimeoutSec,
                    range = 1.0f..10.0f,
                    unit = "s",
                    enabled = isAdmin
                ) { cfg = cfg.copy(manualDriveTimeoutSec = it) }
            }
        }

        // 2. Head-Lift & Chin Servo Calibration
        item {
            SectionHeader(
                title = "Head-Lift & Chin Calibration",
                subtitle = "Telescoping mast travel durations & GPIO 12 / 18 servo limits"
            )
            GlossyCard(accentColor = p.accentDeep) {
                CalibrationSliderRow(
                    title = "Head-Lift UP Duration",
                    value = cfg.headLiftUpSec,
                    range = 0.5f..8.0f,
                    unit = "s",
                    enabled = isAdmin
                ) { cfg = cfg.copy(headLiftUpSec = it) }

                CalibrationSliderRow(
                    title = "Head-Lift DOWN Duration",
                    value = cfg.headLiftDownSec,
                    range = 0.5f..8.0f,
                    unit = "s",
                    enabled = isAdmin
                ) { cfg = cfg.copy(headLiftDownSec = it) }

                CalibrationSliderRow(
                    title = "180° Pan Scan Step",
                    value = cfg.servoStepDeg.toFloat(),
                    range = 10f..60f,
                    unit = "°",
                    enabled = isAdmin
                ) { cfg = cfg.copy(servoStepDeg = it.roundToInt()) }

                CalibrationSliderRow(
                    title = "Chin UP Preset Angle",
                    value = cfg.chinUpAngle,
                    range = 10f..45f,
                    unit = "°",
                    enabled = isAdmin
                ) { cfg = cfg.copy(chinUpAngle = it) }

                CalibrationSliderRow(
                    title = "Chin DOWN Preset Angle",
                    value = cfg.chinDownAngle,
                    range = -45f..-10f,
                    unit = "°",
                    enabled = isAdmin
                ) { cfg = cfg.copy(chinDownAngle = it) }

                HorizontalDivider(color = p.divider)
                Text("Quick Servo Test", fontWeight = FontWeight.SemiBold, color = p.textPrimary)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onChinPreset("chin_up")
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    ) { Text("Chin UP") }
                    OutlinedButton(
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onChinPreset("chin_center")
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    ) { Text("Center") }
                    OutlinedButton(
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onChinPreset("chin_down")
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    ) { Text("Down") }
                }
                OutlinedButton(
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        onQuickAction("sweep")
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.Refresh, null)
                    Spacer(Modifier.width(6.dp))
                    Text("Test 180° Pan Servo Sweep")
                }
            }
        }

        if (isAdmin) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = {
                            cfg = RobotConfig(
                                languageMode = cfg.languageMode,
                                tamilVoice = cfg.tamilVoice,
                                englishVoice = cfg.englishVoice,
                                enableResearch = cfg.enableResearch,
                                obstacleAvoidanceEnabled = cfg.obstacleAvoidanceEnabled
                            )
                        },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.weight(0.8f).height(52.dp)
                    ) { Text("Reset") }
                    GlossyButton(
                        text = "Apply Calibration",
                        icon = Icons.Default.Build,
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            onSaveConfig(cfg)
                        },
                        modifier = Modifier.weight(1.4f).testTag("apply_config_btn")
                    )
                }
            }
        }

        item { Spacer(modifier = Modifier.height(100.dp)) }
    }
}

@Composable
private fun CalibrationSliderRow(
    title: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    unit: String,
    enabled: Boolean,
    onChange: (Float) -> Unit
) {
    val p = LocalRobotPalette.current
    val display = when (unit) {
        "%" -> "${(value * 100).roundToInt()}%"
        "°" -> "${value.roundToInt()}°"
        else -> String.format("%.1f%s", value, unit)
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, style = MaterialTheme.typography.bodyMedium, color = p.textPrimary)
        StatusPill(display, p.accent)
    }
    Slider(
        value = value.coerceIn(range.start, range.endInclusive),
        onValueChange = onChange,
        valueRange = range,
        enabled = enabled
    )
}
