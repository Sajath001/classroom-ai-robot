package com.classroomrobot.app.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.classroomrobot.app.model.*
import com.classroomrobot.app.ui.components.SectionHeader
import com.classroomrobot.app.ui.components.StatusPill
import com.classroomrobot.app.ui.theme.*
import com.classroomrobot.app.viewmodel.RobotUiState
import kotlin.math.roundToInt

@Composable
fun CalibrationLogsScreen(
    uiState: RobotUiState,
    onSaveConfig: (RobotConfig) -> Unit,
    onUpdateConnection: (Boolean, String, String) -> Unit,
    onSignOut: () -> Unit
) {
    var cfg by remember(uiState.config) { mutableStateOf(uiState.config) }
    var demoMode by remember(uiState.connection) { mutableStateOf(uiState.connection.demoMode) }
    var firebaseUrl by remember(uiState.connection) { mutableStateOf(uiState.connection.firebaseUrl) }
    var authToken by remember(uiState.connection) { mutableStateOf(uiState.connection.authToken) }
    var tamilVoiceExpanded by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Voice & Research Settings
        item {
            SectionHeader("Bilingual Voice & AI Research", "Applied live to Pi 5 /robot/config")
            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Enable Web Research Grounding", fontWeight = FontWeight.SemiBold)
                            Text("Gemini researches questions outside syllabus", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(
                            checked = cfg.enableResearch,
                            onCheckedChange = { cfg = cfg.copy(enableResearch = it) }
                        )
                    }

                    Text("Tamil Neural Voice", fontWeight = FontWeight.SemiBold)
                    Box {
                        OutlinedButton(
                            onClick = { tamilVoiceExpanded = true },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            val label = TAMIL_VOICES.firstOrNull { it.id == cfg.tamilVoice }?.displayName ?: cfg.tamilVoice
                            Text(label)
                        }
                        DropdownMenu(
                            expanded = tamilVoiceExpanded,
                            onDismissRequest = { tamilVoiceExpanded = false }
                        ) {
                            TAMIL_VOICES.forEach { v ->
                                DropdownMenuItem(
                                    text = { Text("${v.displayName} (${v.id})") },
                                    onClick = {
                                        cfg = cfg.copy(tamilVoice = v.id)
                                        tamilVoiceExpanded = false
                                    }
                                )
                            }
                        }
                    }

                    Text("Indian English Voice", fontWeight = FontWeight.SemiBold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        ENGLISH_VOICES.forEach { v ->
                            FilterChip(
                                selected = cfg.englishVoice == v.id,
                                onClick = { cfg = cfg.copy(englishVoice = v.id) },
                                label = { Text(v.displayName) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }

        // Motor & Timing Sliders
        item {
            SectionHeader("Motor & Head-Lift Calibration", "Tune physical Pi 5 hardware timings wirelessly")
            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    CalibrationSlider("Default Drive Speed", cfg.defaultDriveSpeed, 0.2f..1.0f, "%") {
                        cfg = cfg.copy(defaultDriveSpeed = it)
                    }
                    CalibrationSlider("Patrol Speed", cfg.patrolSpeed, 0.2f..1.0f, "%") {
                        cfg = cfg.copy(patrolSpeed = it)
                    }
                    CalibrationSlider("Head-Lift UP Duration", cfg.headLiftUpSec, 0.5f..8.0f, "s") {
                        cfg = cfg.copy(headLiftUpSec = it)
                    }
                    CalibrationSlider("Head-Lift DOWN Duration", cfg.headLiftDownSec, 0.5f..8.0f, "s") {
                        cfg = cfg.copy(headLiftDownSec = it)
                    }
                    CalibrationSlider("Lab Bench Drive Time", cfg.labBenchDriveSec, 1.0f..12.0f, "s") {
                        cfg = cfg.copy(labBenchDriveSec = it)
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Camera Obstacle Avoidance", style = MaterialTheme.typography.bodyMedium)
                        Switch(
                            checked = cfg.obstacleAvoidanceEnabled,
                            onCheckedChange = { cfg = cfg.copy(obstacleAvoidanceEnabled = it) }
                        )
                    }
                    CalibrationSlider("Obstacle Backup Duration", cfg.obstacleBackupSec, 0.2f..3.0f, "s") {
                        cfg = cfg.copy(obstacleBackupSec = it)
                    }
                    Button(
                        onClick = { onSaveConfig(cfg) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Apply Calibration to Robot", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        // Connection Settings
        item {
            SectionHeader("Firebase Connection")
            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Offline Demo Mode", fontWeight = FontWeight.SemiBold)
                        Switch(checked = demoMode, onCheckedChange = { demoMode = it })
                    }
                    if (!demoMode) {
                        OutlinedTextField(
                            value = firebaseUrl,
                            onValueChange = { firebaseUrl = it },
                            label = { Text("Firebase RTDB URL") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = authToken,
                            onValueChange = { authToken = it },
                            label = { Text("Auth Token (optional)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { onUpdateConnection(demoMode, firebaseUrl, authToken) },
                            modifier = Modifier.weight(1f)
                        ) { Text("Save Connection") }
                        OutlinedButton(onClick = onSignOut) { Text("Switch Role") }
                    }
                }
            }
        }

        // Live Logs
        item { SectionHeader("Live Robot Console", "Streaming from /robot/logs") }
        items(uiState.snapshot.logs) { log ->
            val color = when (log.level.uppercase()) {
                "ERROR" -> CrimsonAlert
                "WARNING" -> AmberWarn
                else -> CyanAccent
            }
            Card(
                shape = RoundedCornerShape(10.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Column(modifier = Modifier.padding(10.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StatusPill(log.level, color)
                        StatusPill(log.mode, EmeraldOk)
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(log.message, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
                }
            }
        }
        item { Spacer(modifier = Modifier.height(72.dp)) }
    }
}

@Composable
private fun CalibrationSlider(
    title: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    unit: String,
    onChange: (Float) -> Unit
) {
    val display = if (unit == "%") "${(value * 100).roundToInt()}%" else String.format("%.1f%s", value, unit)
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(title, style = MaterialTheme.typography.bodyMedium)
        Text(display, color = CyanAccent, fontWeight = FontWeight.Bold)
    }
    Slider(value = value, onValueChange = onChange, valueRange = range)
}
