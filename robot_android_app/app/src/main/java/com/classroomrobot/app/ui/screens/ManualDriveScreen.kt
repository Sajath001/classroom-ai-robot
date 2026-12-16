package com.classroomrobot.app.ui.screens

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.classroomrobot.app.ui.components.SectionHeader
import com.classroomrobot.app.ui.components.StatusPill
import com.classroomrobot.app.ui.theme.CyanAccent
import com.classroomrobot.app.ui.theme.EmeraldOk
import com.classroomrobot.app.viewmodel.RobotUiState
import kotlin.math.roundToInt

@Composable
fun ManualDriveScreen(
    uiState: RobotUiState,
    onStartDrive: (String) -> Unit,
    onStopDrive: () -> Unit,
    onSpeedChange: (Float) -> Unit,
    onHeadLift: (Boolean) -> Unit,
    onPanChange: (Float, Boolean) -> Unit
) {
    val motors = uiState.snapshot.status.motors

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        SectionHeader(
            title = "Manual Drive D-Pad",
            subtitle = "Press & hold to drive (3s dead-man safety watchdog active)"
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
                        modifier = Modifier.size(84.dp),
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

                Spacer(modifier = Modifier.height(4.dp))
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
            }
        }

        // Timed DC Head-Lift Controls
        SectionHeader(
            title = "Timed DC Head-Lift",
            subtitle = "Raises camera mast for Attendance & clears desk height"
        )
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Current Head Position", fontWeight = FontWeight.SemiBold)
                    StatusPill(motors.headState, EmeraldOk, showDot = true)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = { onHeadLift(true) },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.KeyboardArrowUp, null)
                        Spacer(Modifier.width(6.dp))
                        Text("Lift UP")
                    }
                    OutlinedButton(
                        onClick = { onHeadLift(false) },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.KeyboardArrowDown, null)
                        Spacer(Modifier.width(6.dp))
                        Text("Lower DOWN")
                    }
                }
            }
        }

        // 180-Degree Pan Servo
        SectionHeader(
            title = "180° Pan Servo",
            subtitle = "Rotate camera mast between -90° (Left) and +90° (Right)"
        )
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Target Angle", fontWeight = FontWeight.SemiBold)
                    Text("${uiState.panAngle.roundToInt()}°", color = CyanAccent, fontWeight = FontWeight.Bold)
                }
                Slider(
                    value = uiState.panAngle,
                    onValueChange = { onPanChange(it, false) },
                    onValueChangeFinished = { onPanChange(uiState.panAngle, true) },
                    valueRange = -90f..90f
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    listOf(-90f to "-90° Left", 0f to "0° Center", 90f to "+90° Right").forEach { (deg, txt) ->
                        OutlinedButton(
                            onClick = { onPanChange(deg, true) },
                            modifier = Modifier.weight(1f)
                        ) { Text(txt) }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(72.dp))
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
            .size(84.dp)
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
            Icon(icon, contentDescription = label, modifier = Modifier.size(32.dp))
            Text(label, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
        }
    }
}
