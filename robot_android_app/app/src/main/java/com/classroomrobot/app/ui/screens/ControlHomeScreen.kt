package com.classroomrobot.app.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.classroomrobot.app.model.*
import com.classroomrobot.app.ui.components.SectionHeader
import com.classroomrobot.app.ui.components.StatusPill
import com.classroomrobot.app.ui.theme.*
import com.classroomrobot.app.viewmodel.RobotUiState

@Composable
fun ControlHomeScreen(
    uiState: RobotUiState,
    onTriggerMode: (RobotMode) -> Unit,
    onSelectLanguage: (LanguageMode) -> Unit
) {
    val status = uiState.snapshot.status
    val ack = uiState.snapshot.commandAck
    val isTeacher = uiState.userRole == UserRole.TEACHER

    val launchableModes = if (isTeacher) {
        listOf(
            Triple(RobotMode.TUTOR, Icons.Default.Info, CyanAccent),
            Triple(RobotMode.ATTENDANCE, Icons.Default.Face, EmeraldOk),
            Triple(RobotMode.LAB_ASSISTANT, Icons.Default.ShoppingCart, AmberWarn),
            Triple(RobotMode.CIRCUIT_DEBUG, Icons.Default.Build, CyanAccent),
            Triple(RobotMode.EXAM_PROCTOR, Icons.Default.Warning, CrimsonAlert)
        )
    } else {
        listOf(
            Triple(RobotMode.TUTOR, Icons.Default.Info, CyanAccent),
            Triple(RobotMode.CIRCUIT_DEBUG, Icons.Default.Build, CyanAccent)
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Live Telemetry Header
        item {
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
                        StatusPill(
                            label = if (status.online) "ONLINE" else "OFFLINE",
                            color = if (status.online) EmeraldOk else CrimsonAlert,
                            showDot = true
                        )
                        StatusPill(
                            label = when {
                                uiState.connection.demoMode -> "APP DEMO"
                                status.simulationMode -> "PC SIM"
                                else -> "RASPBERRY PI 5"
                            },
                            color = CyanAccent
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        MetricTile("Active Mode", status.state)
                        MetricTile("Head Lift", status.motors.headState)
                        MetricTile("Pan Servo", "${status.motors.panAngleDeg.toInt()}°")
                        MetricTile("Uptime", "${status.uptimeSec.toInt()}s")
                    }

                    if (ack.mode.isNotBlank()) {
                        Text(
                            text = "Last ACK: ${ack.mode} (${ack.status})",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // Quick Bilingual Language Toggle
        item {
            SectionHeader(
                title = "Voice Language Mode",
                subtitle = "Controls Tamil / English speech & Gemini research answers"
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                LanguageMode.entries.forEach { lm ->
                    val selected = status.languageMode.equals(lm.wireValue, ignoreCase = true)
                    FilterChip(
                        selected = selected,
                        onClick = { onSelectLanguage(lm) },
                        label = { Text(lm.label, maxLines = 1) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // Mode Cards
        item {
            SectionHeader(
                title = "Autonomous Robot Modes",
                subtitle = "Tap Start to switch state or Stop to return to IDLE"
            )
        }

        items(launchableModes) { (mode, icon, accent) ->
            val isRunning = status.state.equals(mode.wireValue, ignoreCase = true)
            ModeLaunchCard(
                mode = mode,
                icon = icon,
                accent = accent,
                isRunning = isRunning,
                onStart = { onTriggerMode(mode) },
                onStop = { onTriggerMode(RobotMode.IDLE) }
            )
        }

        item { Spacer(modifier = Modifier.height(72.dp)) }
    }
}

@Composable
private fun MetricTile(label: String, value: String) {
    Column {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
private fun ModeLaunchCard(
    mode: RobotMode,
    icon: ImageVector,
    accent: androidx.compose.ui.graphics.Color,
    isRunning: Boolean,
    onStart: () -> Unit,
    onStop: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isRunning) accent.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surfaceVariant
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(32.dp)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(mode.title, fontWeight = FontWeight.Bold)
                Text(
                    mode.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            if (isRunning) {
                OutlinedButton(onClick = onStop) {
                    Text("Stop")
                }
            } else {
                Button(onClick = onStart) {
                    Text("Start")
                }
            }
        }
    }
}
