package com.classroomrobot.app.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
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
    onSelectLanguage: (LanguageMode) -> Unit,
    onBookClass: (className: String, subject: String, timeSlot: String, mode: RobotMode) -> Unit,
    onStartBooking: (ClassBooking) -> Unit,
    onCompleteBooking: (ClassBooking) -> Unit,
    onCancelBooking: (ClassBooking) -> Unit
) {
    val status = uiState.snapshot.status
    val ack = uiState.snapshot.commandAck
    val bookings = uiState.snapshot.bookings
    val currentUser = uiState.currentUser
    val activeBooking = bookings.firstOrNull { it.status == "IN_PROGRESS" }
    val nextBooked = bookings.firstOrNull { it.status == "BOOKED" }

    var classNameInput by remember { mutableStateOf("") }
    var subjectInput by remember { mutableStateOf("") }
    var timeSlotInput by remember { mutableStateOf("10:30 - 11:20") }
    var bookingMode by remember { mutableStateOf(RobotMode.TUTOR) }

    val launchableModes = listOf(
        Triple(RobotMode.TUTOR, Icons.Default.Info, CyanAccent),
        Triple(RobotMode.ATTENDANCE, Icons.Default.Face, EmeraldOk),
        Triple(RobotMode.LAB_ASSISTANT, Icons.Default.ShoppingCart, AmberWarn),
        Triple(RobotMode.CIRCUIT_DEBUG, Icons.Default.Build, CyanAccent),
        Triple(RobotMode.EXAM_PROCTOR, Icons.Default.Warning, CrimsonAlert)
    )

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. Live Current Robot Work & Availability Card
        item {
            val availabilityLabel = when {
                status.motors.estopActive -> "E-STOP LOCKED"
                activeBooking != null -> "IN CLASS"
                nextBooked != null -> "BOOKED"
                else -> "AVAILABLE"
            }
            val availabilityColor = when (availabilityLabel) {
                "E-STOP LOCKED" -> CrimsonAlert
                "IN CLASS" -> AmberWarn
                "BOOKED" -> CyanAccent
                else -> EmeraldOk
            }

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
                            label = availabilityLabel,
                            color = availabilityColor,
                            showDot = true
                        )
                        StatusPill(
                            label = when {
                                uiState.connection.demoMode -> "DEMO"
                                status.simulationMode -> "PC SIM"
                                else -> "PI 5"
                            },
                            color = CyanAccent
                        )
                    }

                    Text(
                        text = "Current Robot Work",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )

                    if (activeBooking != null) {
                        Surface(
                            color = AmberWarn.copy(alpha = 0.14f),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = "${activeBooking.className} • ${activeBooking.subject}",
                                    fontWeight = FontWeight.Bold,
                                    color = AmberWarn
                                )
                                Text(
                                    text = "Staff: ${activeBooking.staffName} (${activeBooking.department}) • ${activeBooking.timeSlot}",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                    } else {
                        Text(
                            text = "Running: ${status.state} • No active class lock",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        MetricTile("Mode", status.state)
                        MetricTile("Head", status.motors.headState)
                        MetricTile("Pan", "${status.motors.panAngleDeg.toInt()}°")
                        MetricTile("Avoidance", if (status.obstacleAvoidance) "ON" else "OFF")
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

        // 2. Mark Robot as Booked for Class
        item {
            SectionHeader(
                title = "Book Robot for Class",
                subtitle = "Reserve the robot so other staff see it marked as BOOKED"
            )
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = classNameInput,
                        onValueChange = { classNameInput = it },
                        label = { Text("Class / Room (e.g. II-ECE Room 102)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = subjectInput,
                            onValueChange = { subjectInput = it },
                            label = { Text("Subject / Topic") },
                            singleLine = true,
                            modifier = Modifier.weight(1.3f)
                        )
                        OutlinedTextField(
                            value = timeSlotInput,
                            onValueChange = { timeSlotInput = it },
                            label = { Text("Time Slot") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Text("Class Purpose / Mode", style = MaterialTheme.typography.labelMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        listOf(
                            RobotMode.TUTOR to "Tutor",
                            RobotMode.ATTENDANCE to "Attend",
                            RobotMode.CIRCUIT_DEBUG to "Circuit",
                            RobotMode.EXAM_PROCTOR to "Exam"
                        ).forEach { (m, shortLabel) ->
                            FilterChip(
                                selected = bookingMode == m,
                                onClick = { bookingMode = m },
                                label = { Text(shortLabel, maxLines = 1) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    Button(
                        onClick = {
                            onBookClass(classNameInput, subjectInput, timeSlotInput, bookingMode)
                            classNameInput = ""
                            subjectInput = ""
                        },
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = CyanAccent, contentColor = Color(0xFF00242C))
                    ) {
                        Icon(Icons.Default.Check, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Mark Robot as Booked", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        // 3. Class Bookings Queue (Staff & HOD)
        if (bookings.isNotEmpty()) {
            item {
                SectionHeader(
                    title = "Class Bookings & Schedule",
                    subtitle = if (uiState.userRole == UserRole.HOD) "HOD can start, release, or override any booking"
                    else "Staff can manage their own bookings"
                )
            }
            items(bookings) { bk ->
                val canManage = uiState.userRole == UserRole.HOD || bk.staffId == currentUser?.userId
                val pillColor = when (bk.status) {
                    "IN_PROGRESS" -> AmberWarn
                    "BOOKED" -> CyanAccent
                    "COMPLETED" -> EmeraldOk
                    else -> CrimsonAlert
                }
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("${bk.className} • ${bk.timeSlot}", fontWeight = FontWeight.Bold)
                            StatusPill(bk.status, pillColor)
                        }
                        Text("${bk.subject} (${bk.mode})", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "Booked by: ${bk.staffName} (${bk.department})",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        if (canManage && (bk.status == "BOOKED" || bk.status == "IN_PROGRESS")) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (bk.status == "BOOKED") {
                                    Button(onClick = { onStartBooking(bk) }) {
                                        Text("Start Class")
                                    }
                                }
                                OutlinedButton(onClick = { onCompleteBooking(bk) }) {
                                    Text("Release")
                                }
                                TextButton(onClick = { onCancelBooking(bk) }) {
                                    Text(if (uiState.userRole == UserRole.HOD && bk.staffId != currentUser?.userId) "HOD Override" else "Cancel", color = CrimsonAlert)
                                }
                            }
                        }
                    }
                }
            }
        }

        // 4. Quick Bilingual Language Toggle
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

        // 5. Autonomous Mode Cards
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
    accent: Color,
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
