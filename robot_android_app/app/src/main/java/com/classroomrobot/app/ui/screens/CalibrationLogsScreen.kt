package com.classroomrobot.app.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.classroomrobot.app.model.*
import com.classroomrobot.app.ui.components.ElevatedPopupDialog
import com.classroomrobot.app.ui.components.GlossyButton
import com.classroomrobot.app.ui.components.GlossyCard
import com.classroomrobot.app.ui.components.SectionHeader
import com.classroomrobot.app.ui.components.StatusPill
import com.classroomrobot.app.ui.theme.LocalRobotPalette
import com.classroomrobot.app.viewmodel.RobotUiState
import kotlin.math.roundToInt

@Composable
fun CalibrationLogsScreen(
    uiState: RobotUiState,
    onSaveConfig: (RobotConfig) -> Unit,
    onPowerAction: (String) -> Unit,
    onCreateStaff: (email: String, password: String, name: String, department: String) -> Unit,
    onToggleUserActive: (ManagedUser) -> Unit,
    onSyncStaffDirectory: () -> Unit = {},
    onSelectTheme: (ThemeMode) -> Unit,
    onSignOut: () -> Unit
) {
    val p = LocalRobotPalette.current
    val isAdmin = uiState.userRole == UserRole.ADMIN
    var cfg by remember(uiState.config) { mutableStateOf(uiState.config) }
    var tamilVoiceExpanded by remember { mutableStateOf(false) }
    var logFilter by remember { mutableStateOf("ALL") }

    var newStaffEmail by remember { mutableStateOf("") }
    var newStaffPass by remember { mutableStateOf("") }
    var newStaffName by remember { mutableStateOf("") }
    var newStaffDept by remember { mutableStateOf("ECE") }

    var pendingPowerAction by remember { mutableStateOf<String?>(null) }

    val filteredLogs = remember(uiState.snapshot.logs, logFilter) {
        if (logFilter == "ALL") uiState.snapshot.logs
        else uiState.snapshot.logs.filter { it.level.equals(logFilter, ignoreCase = true) }
    }

    pendingPowerAction?.let { action ->
        ElevatedPopupDialog(
            title = if (action == "reboot") "Confirm Safe Reboot" else "Confirm Safe Shutdown",
            message = "This will stop all robot motors and safely ${if (action == "reboot") "reboot" else "power off"} the Raspberry Pi 5.",
            accentColor = p.error,
            icon = Icons.Default.Warning,
            confirmText = if (action == "reboot") "Reboot Pi 5" else "Shut Down",
            dismissText = "Cancel",
            onConfirm = {
                onPowerAction(action)
                pendingPowerAction = null
            },
            onDismiss = { pendingPowerAction = null }
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().testTag("admin_screen"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. Appearance (Light / Dark / System Mode)
        item {
            SectionHeader("App Appearance", "WCAG 2.2 AA Light & Dark Material 3 theme")
            GlossyCard(accentColor = p.accent) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    ThemeMode.entries.forEach { mode ->
                        FilterChip(
                            selected = uiState.themeMode == mode,
                            onClick = { onSelectTheme(mode) },
                            label = { Text(mode.label, maxLines = 1) },
                            modifier = Modifier.weight(1f).testTag("theme_chip_${mode.wireValue}")
                        )
                    }
                }
            }
        }

        // 2. Admin-Only Safe Power Controls
        if (isAdmin) {
            item {
                SectionHeader("Raspberry Pi 5 Power Controls (Admin Only)", "Safely shut down or reboot before cutting battery power")
                GlossyCard(accentColor = p.error) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = { pendingPowerAction = "reboot" },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.weight(1f).height(50.dp).testTag("reboot_pi_btn")
                        ) { Text("Safe Reboot") }
                        GlossyButton(
                            text = "Safe Shutdown",
                            gradientColors = listOf(Color(0xFFDC2626), Color(0xFF991B1B)),
                            contentColor = Color.White,
                            onClick = { pendingPowerAction = "safe_shutdown" },
                            modifier = Modifier.weight(1f).testTag("shutdown_pi_btn")
                        )
                    }
                }
            }
        } else {
            item {
                GlossyCard(accentColor = p.warning) {
                    Text("Staff Read-Only Notice", fontWeight = FontWeight.Bold, color = p.warning)
                    Text(
                        "Hardware calibration, voice config, power controls, and Staff account management are restricted to Admin.",
                        style = MaterialTheme.typography.bodySmall,
                        color = p.textMuted
                    )
                }
            }
        }

        // 3. Admin-Only Voice & Hardware Calibration
        if (isAdmin) {
            item {
                SectionHeader("Bilingual Voice & AI Research", "Applied live to Pi 5 /robot/config")
                GlossyCard(accentColor = p.accentDeep) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Enable Web Research Grounding", fontWeight = FontWeight.SemiBold, color = p.textPrimary)
                            Text("Gemini researches questions outside syllabus", style = MaterialTheme.typography.bodySmall, color = p.textMuted)
                        }
                        Switch(checked = cfg.enableResearch, onCheckedChange = { cfg = cfg.copy(enableResearch = it) })
                    }

                    Text("Tamil Neural Voice", fontWeight = FontWeight.SemiBold, color = p.textPrimary)
                    Box {
                        OutlinedButton(
                            onClick = { tamilVoiceExpanded = true },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            val label = TAMIL_VOICES.firstOrNull { it.id == cfg.tamilVoice }?.displayName ?: cfg.tamilVoice
                            Text(label)
                        }
                        DropdownMenu(expanded = tamilVoiceExpanded, onDismissRequest = { tamilVoiceExpanded = false }) {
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

                    Text("Indian English Voice", fontWeight = FontWeight.SemiBold, color = p.textPrimary)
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

            item {
                SectionHeader("Motor, Head-Lift & Chin Calibration", "Tune Pi 5 hardware timings wirelessly")
                GlossyCard(accentColor = p.accent) {
                    CalibrationSlider("Default Drive Speed", cfg.defaultDriveSpeed, 0.2f..1.0f, "%") { cfg = cfg.copy(defaultDriveSpeed = it) }
                    CalibrationSlider("Patrol Speed", cfg.patrolSpeed, 0.2f..1.0f, "%") { cfg = cfg.copy(patrolSpeed = it) }
                    CalibrationSlider("Head-Lift UP Duration", cfg.headLiftUpSec, 0.5f..8.0f, "s") { cfg = cfg.copy(headLiftUpSec = it) }
                    CalibrationSlider("Head-Lift DOWN Duration", cfg.headLiftDownSec, 0.5f..8.0f, "s") { cfg = cfg.copy(headLiftDownSec = it) }
                    CalibrationSlider("Chin UP Preset Angle", cfg.chinUpAngle, 10f..45f, "°") { cfg = cfg.copy(chinUpAngle = it) }
                    CalibrationSlider("Chin DOWN Preset Angle", cfg.chinDownAngle, -45f..-10f, "°") { cfg = cfg.copy(chinDownAngle = it) }
                    CalibrationSlider("Obstacle Backup Duration", cfg.obstacleBackupSec, 0.2f..3.0f, "s") { cfg = cfg.copy(obstacleBackupSec = it) }
                    GlossyButton(
                        text = "Apply Calibration to Robot",
                        onClick = { onSaveConfig(cfg) },
                        modifier = Modifier.fillMaxWidth().testTag("apply_config_btn")
                    )
                }
            }

            // 4. Admin-Only Staff Account Management
            item {
                SectionHeader("Staff Account Management (Admin Only)", "Create or enable/disable authorized Staff logins")
                GlossyCard(accentColor = p.success) {
                    OutlinedTextField(
                        value = newStaffName,
                        onValueChange = { newStaffName = it },
                        label = { Text("Staff Full Name") },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = newStaffEmail,
                            onValueChange = { newStaffEmail = it },
                            label = { Text("Staff Email") },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.weight(1.4f)
                        )
                        OutlinedTextField(
                            value = newStaffDept,
                            onValueChange = { newStaffDept = it },
                            label = { Text("Dept") },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.weight(0.8f)
                        )
                    }
                    OutlinedTextField(
                        value = newStaffPass,
                        onValueChange = { newStaffPass = it },
                        label = { Text("Initial Password (8+ chars)") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    GlossyButton(
                        text = "Create Staff Account",
                        enabled = newStaffEmail.isNotBlank() && newStaffPass.length >= 8 && newStaffName.isNotBlank(),
                        onClick = {
                            onCreateStaff(newStaffEmail, newStaffPass, newStaffName, newStaffDept)
                            newStaffEmail = ""
                            newStaffPass = ""
                            newStaffName = ""
                        },
                        modifier = Modifier.fillMaxWidth().testTag("create_staff_btn")
                    )
                    OutlinedButton(
                        onClick = onSyncStaffDirectory,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Sync Readable /staff_directory in Firebase")
                    }

                    if (uiState.snapshot.managedUsers.isNotEmpty()) {
                        HorizontalDivider(color = p.divider)
                        uiState.snapshot.managedUsers.forEach { u ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("${u.name} (${u.role.uppercase()})", fontWeight = FontWeight.SemiBold, color = p.textPrimary)
                                    Text("${u.email} • ${u.department}", style = MaterialTheme.typography.bodySmall, color = p.textMuted)
                                }
                                if (u.role == "staff") {
                                    Switch(checked = u.active, onCheckedChange = { onToggleUserActive(u) })
                                } else {
                                    StatusPill(if (u.active) "ACTIVE" else "OFF", p.success)
                                }
                            }
                        }
                    }
                }
            }
        }

        // 5. Account & Session
        item {
            OutlinedButton(
                onClick = onSignOut,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().height(48.dp)
            ) {
                Text("Sign Out (${uiState.currentUser?.email?.ifBlank { uiState.currentUser.name } ?: ""})")
            }
        }

        // 6. Live Robot Console Logs with Level Filter
        item {
            SectionHeader("Live Robot Console", "Streaming from /robot/logs")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                listOf("ALL", "INFO", "WARNING", "ERROR").forEach { lvl ->
                    FilterChip(
                        selected = logFilter == lvl,
                        onClick = { logFilter = lvl },
                        label = { Text(lvl, maxLines = 1) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
        items(filteredLogs) { log ->
            val color = when (log.level.uppercase()) {
                "ERROR" -> p.error
                "WARNING" -> p.warning
                else -> p.accent
            }
            GlossyCard(accentColor = color, cornerRadius = 14.dp, contentPadding = 12.dp) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatusPill(log.level, color)
                    StatusPill(log.mode, p.success)
                }
                Text(log.message, fontFamily = FontFamily.Monospace, fontSize = 12.sp, color = p.textPrimary)
            }
        }
        item { Spacer(modifier = Modifier.height(80.dp)) }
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
    Slider(value = value, onValueChange = onChange, valueRange = range)
}
